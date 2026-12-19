import { useEffect, useRef, useState } from 'react';
import {
  Upload,
  Download,
  RefreshCw,
  History,
  FileUp,
  FileText,
  X,
  Info,
  ShieldCheck,
  ChevronLeft,
  ChevronRight,
  ChevronDown,
} from 'lucide-react';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Checkbox } from '@/components/ui/checkbox';
import { Tabs, TabsList, TabsTrigger, TabsContent } from '@/components/ui/tabs';
import { hasPermission, getAuthClaims } from '@/services/authz';
import { batchService as api, batchError, saveBatchBlob } from '@/services/batchService';
import { batchPresentations, rowErrorLabels, batchFilterChips } from './batchLabels';
import { BatchSummary, BatchValue, BatchHistoryRow } from './BatchPresentation';
import BatchJobDetailDialog from './BatchJobDetailDialog';

const terminal = new Set(['COMPLETED', 'FAILED', 'STOPPED', 'ABANDONED', 'UNKNOWN']);
export default function BatchImportExportButton({
  resource,
  filters = {},
  presentation,
  onImportComplete,
}) {
  const [open, setOpen] = useState(false),
    display = { ...batchPresentations[resource], ...presentation };
  return (
    <>
      <Button variant="outline" onClick={() => setOpen(true)}>
        <Upload className="size-4" />
        Nhập / Xuất
      </Button>
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="flex max-h-[85dvh] flex-col gap-0 overflow-hidden p-0 sm:max-w-[840px]">
          <header className="shrink-0 border-b p-6 pr-12">
            <div className="flex items-center gap-3">
              <span className="rounded-xl bg-primary/10 p-2.5 text-primary">
                <FileUp className="size-5" />
              </span>
              <div className="min-w-0 space-y-2">
                <DialogTitle>{display.title ?? 'Nhập / Xuất dữ liệu'}</DialogTitle>
                <DialogDescription>
                  {display.description ?? 'Nhập CSV, xuất dữ liệu và theo dõi tác vụ của bạn.'}
                </DialogDescription>
              </div>
            </div>
          </header>
          {open && (
            <BatchDialog
              resource={resource}
              filters={filters}
              presentation={display}
              onImportComplete={onImportComplete}
            />
          )}
        </DialogContent>
      </Dialog>
    </>
  );
}
export function BatchDialog({ resource, filters = {}, presentation = {}, onImportComplete }) {
  const display = { ...batchPresentations[resource], ...presentation };
  const allDataExport = display.exportScope === 'all';
  const [config, setConfig] = useState(null),
    [tab, setTab] = useState('import'),
    [file, setFile] = useState(null),
    [preview, setPreview] = useState(null),
    [confirmed, setConfirmed] = useState(false),
    [scope, setScope] = useState('filtered'),
    [columns, setColumns] = useState([]),
    [history, setHistory] = useState([]),
    [page, setPage] = useState(0),
    [job, setJob] = useState(null),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false),
    [target, setTarget] = useState(''),
    [notice, setNotice] = useState('');
  const [detailOpen, setDetailOpen] = useState(false);
  const [jobError, setJobError] = useState(''),
    [historyError, setHistoryError] = useState('');
  const returnFocus = useRef(null);
  const completedImports = useRef(new Set()),
    completionCallback = useRef(onImportComplete);
  completionCallback.current = onImportComplete;
  useEffect(() => {
    if (job?.operation !== 'IMPORT' || job.status !== 'COMPLETED' || !(job.success > 0)) return;
    const key = resource + ':' + job.id;
    if (completedImports.current.has(key)) return;
    completedImports.current.add(key);
    completionCallback.current?.(job);
  }, [resource, job?.id, job?.operation, job?.status, job?.success]);
  const lock = useRef(false),
    input = useRef(null),
    alive = useRef(true);
  const [configurationRevision, reloadConfiguration] = useState(0);
  const storageKey =
    'batch-intent:' + location.origin + ':' + String(getAuthClaims().userId ?? '') + ':' + resource;
  const [unknown, setUnknown] = useState(() => {
    try {
      return JSON.parse(sessionStorage.getItem(storageKey) || 'null');
    } catch {
      return { commandId: 'unresolved' };
    }
  });
  useEffect(() => {
    alive.current = true;
    setError('');
    api.configuration(resource).then(
      (c) => {
        if (alive.current) {
          setConfig(c);
          setColumns(c.exportColumns.filter((column) => !(c.secretColumns ?? []).includes(column)));
        }
      },
      (e) => {
        if (alive.current) setError(batchError(e));
      },
    );
    return () => {
      alive.current = false;
    };
  }, [resource, configurationRevision]);
  async function loadHistory() {
    try {
      const rows = await api.history(resource, page);
      if (alive.current) {
        setHistory(rows);
        setHistoryError('');
        const found = unknown && rows.find((row) => row.commandId === unknown.commandId);
        if (found) {
          setJobError('');
          setJob(found);
          setDetailOpen(true);
          setUnknown(null);
          sessionStorage.removeItem(storageKey);
        }
      }
    } catch (e) {
      if (alive.current) setHistoryError(batchError(e, 'history'));
    }
  }
  useEffect(() => {
    if (config) loadHistory();
  }, [config, page, tab]);
  useEffect(() => {
    if (!job || terminal.has(job.status)) return;
    let active = true;
    const timer = setInterval(() => {
      api.job(job.id).then(
        (j) => {
          if (active) {
            setJob(j);
            setJobError('');
          }
        },
        (e) => {
          if (active) setJobError(batchError(e, 'status'));
        },
      );
    }, 1500);
    return () => {
      active = false;
      clearInterval(timer);
    };
  }, [job?.id, job?.status]);
  async function run(action, { target = 'main', kind = 'command' } = {}) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    const report = target === 'job' ? setJobError : setError;
    report('');
    setNotice('');
    try {
      return await action();
    } catch (e) {
      if (alive.current) report(batchError(e, kind));
    } finally {
      lock.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function choose(next) {
    setPreview(null);
    setConfirmed(false);
    setError('');
    setFile(next ?? null);
    if (next && next.size > config.maxBytes) {
      setError('Tệp vượt giới hạn cho phép. Hãy chọn tệp nhỏ hơn.');
      setFile(null);
      if (input.current) input.current.value = '';
    }
  }
  async function inspect() {
    await run(async () => {
      const result = await api.preview(resource, file);
      setPreview(result);
      setFile(null);
      if (input.current) input.current.value = '';
    });
  }
  async function submit(operation) {
    returnFocus.current = document.activeElement;
    await run(async () => {
      const commandId = crypto.randomUUID(),
        marker = { commandId, operation };
      sessionStorage.setItem(storageKey, JSON.stringify(marker));
      setUnknown(marker);
      try {
        const request =
          operation === 'IMPORT'
            ? { commandId, previewToken: preview.token, digest: preview.digest }
            : {
                commandId,
                filters:
                  allDataExport || scope === 'all'
                    ? {}
                    : Object.fromEntries(
                        Object.entries(filters).filter(([, v]) => v !== '' && v != null),
                      ),
                columns,
              };
        const response =
          operation === 'IMPORT'
            ? await api.startImport(resource, request)
            : await api.startExport(resource, request);
        sessionStorage.removeItem(storageKey);
        setUnknown(null);
        setPreview(null);
        setJob(await api.job(String(response.id)));
        setJobError('');
        setDetailOpen(true);
        await loadHistory();
      } catch (e) {
        if (e.response && e.response.status < 500 && e.response.status !== 409) {
          sessionStorage.removeItem(storageKey);
          setUnknown(null);
        }
        throw e;
      }
    });
  }

  if (!config)
    return (
      <div className="p-6" role={error ? 'alert' : 'status'}>
        {error || 'Đang tải cấu hình…'}
        {error && (
          <Button variant="outline" onClick={() => reloadConfiguration((n) => n + 1)}>
            Thử lại
          </Button>
        )}
      </div>
    );
  const disabled = busy || !!unknown || (job && !terminal.has(job.status));
  const label = (key) => display.fields?.[key] ?? key;
  const publicColumns = config.importColumns.filter(
    (c) => !(config.secretColumns ?? []).includes(c),
  );
  const exportColumns = config.exportColumns.filter(
    (c) => !(config.secretColumns ?? []).includes(c),
  );
  const activeFilters = batchFilterChips(filters, display);
  async function showJob(id, trigger) {
    returnFocus.current = trigger;
    await run(
      async () => {
        setJob(await api.job(id));
        setJobError('');
        setDetailOpen(true);
      },
      { kind: 'status' },
    );
  }
  function removeFile() {
    choose(null);
    if (input.current) input.current.value = '';
  }
  const primary =
    tab === 'export' ? (
      <Button
        disabled={disabled || !columns.length || !config.exportAllowed}
        onClick={() => submit('EXPORT')}
      >
        <Download className="size-4" />
        Bắt đầu xuất
      </Button>
    ) : tab === 'import' ? (
      preview ? (
        <Button
          disabled={disabled || !confirmed || preview.valid === 0 || !config.importAllowed}
          onClick={() => submit('IMPORT')}
        >
          <Upload className="size-4" />
          Xác nhận nhập
        </Button>
      ) : (
        <Button disabled={disabled || !file || !config.importAllowed} onClick={inspect}>
          Kiểm tra dữ liệu
        </Button>
      )
    ) : null;
  return (
    <div className="flex min-h-0 min-w-0 flex-1 flex-col">
      <Tabs value={tab} onValueChange={setTab} className="min-h-0 gap-0">
        <div className="shrink-0 border-b px-4 py-3 sm:px-6">
          <TabsList className="grid h-11! w-full grid-cols-3">
            <TabsTrigger value="import" className="gap-2 text-xs sm:text-sm">
              <Upload />
              Nhập dữ liệu
            </TabsTrigger>
            <TabsTrigger value="export" className="gap-2 text-xs sm:text-sm">
              <Download />
              Xuất dữ liệu
            </TabsTrigger>
            <TabsTrigger value="history" className="gap-2 text-xs sm:text-sm">
              <History />
              Lịch sử xử lý
            </TabsTrigger>
          </TabsList>
        </div>
        <div
          className="min-h-0 overflow-y-auto overflow-x-hidden p-4 sm:p-6"
          data-testid="batch-scroll-body"
        >
          <div className="space-y-5">
            {error && (
              <p
                role="alert"
                className="rounded-xl border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive"
              >
                {error}
              </p>
            )}
            {notice && (
              <p role="status" className="rounded-xl bg-primary/10 p-3 text-sm text-primary">
                {notice}
              </p>
            )}
            {unknown && (
              <div
                role="alert"
                className="space-y-3 rounded-xl border border-amber-500/30 bg-amber-500/5 p-4 text-sm"
              >
                <p>Kết quả lệnh chưa rõ. Không tự gửi lại; tải lịch sử để tìm đúng lệnh gốc.</p>
                <Button variant="outline" disabled={busy} onClick={() => run(loadHistory)}>
                  <RefreshCw className="size-4" />
                  Đối chiếu lịch sử
                </Button>
              </div>
            )}
            <TabsContent value="import" className="space-y-5">
              <section className="space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="font-semibold">Tệp dữ liệu</h3>
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={busy || !config.importAllowed}
                    onClick={() =>
                      run(async () => saveBatchBlob(await api.template(resource), 'template.csv'))
                    }
                  >
                    <Download className="size-4" />
                    Tải file mẫu
                  </Button>
                </div>
                <div
                  role="group"
                  aria-label="Khu vực tải CSV"
                  className={`rounded-xl border-2 border-dashed p-5 text-center transition-colors sm:p-6 ${disabled || !config.importAllowed ? 'opacity-60' : 'bg-muted/20 hover:border-primary/50'}`}
                  onDragOver={(e) => e.preventDefault()}
                  onDrop={(e) => {
                    e.preventDefault();
                    if (!disabled && config.importAllowed) choose(e.dataTransfer.files[0]);
                  }}
                >
                  <input
                    ref={input}
                    aria-label="Chọn file CSV"
                    type="file"
                    accept=".csv,text/csv"
                    disabled={disabled || !config.importAllowed}
                    className="sr-only"
                    tabIndex={-1}
                    onChange={(e) => choose(e.target.files[0])}
                  />
                  <FileUp className="mx-auto mb-3 size-9 text-primary" />
                  <p className="font-medium">Kéo thả tệp CSV vào đây</p>
                  <p className="mt-1 text-xs text-muted-foreground">
                    {"Tối đa "}
                    {new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 }).format(
                      config.maxBytes / 1024 / 1024,
                    )}{" MB ("}{new Intl.NumberFormat('vi-VN').format(config.maxBytes)}{" byte) · "}
                    {new Intl.NumberFormat('vi-VN').format(config.maxRows)} dòng
                  </p>
                  <Button
                    variant="outline"
                    className="mt-4"
                    disabled={disabled || !config.importAllowed}
                    onClick={() => input.current?.click()}
                  >
                    {file ? 'Đổi tệp' : 'Chọn tệp'}
                  </Button>
                  {file && (
                    <div className="mt-4 flex min-w-0 items-center gap-2 rounded-lg border bg-background p-3 text-left">
                      <FileText className="size-5 shrink-0 text-primary" />
                      <div className="min-w-0 flex-1">
                        <BatchValue>{file.name}</BatchValue>
                        <p className="text-xs text-muted-foreground">
                          {new Intl.NumberFormat('vi-VN').format(file.size)} byte
                        </p>
                      </div>
                      <Button
                        variant="ghost"
                        size="icon-sm"
                        aria-label="Bỏ tệp đã chọn"
                        disabled={disabled}
                        onClick={removeFile}
                      >
                        <X className="size-4" />
                      </Button>
                    </div>
                  )}
                </div>
              </section>
              <div className="grid gap-3">
                {(config.instructions ?? []).map((line, index) => (
                  <div
                    key={line}
                    className="flex gap-3 rounded-xl border bg-muted/20 p-3 text-xs leading-relaxed"
                  >
                    <span className="pt-0.5 text-primary">
                      {index === 2 ? (
                        <ShieldCheck className="size-4" />
                      ) : (
                        <Info className="size-4" />
                      )}
                    </span>
                    <div>
                      <p className="mb-1 font-semibold">
                        {display.policyTitles?.[index] ?? 'Lưu ý nhập dữ liệu'}
                      </p>
                      <p className="text-muted-foreground">{line}</p>
                    </div>
                  </div>
                ))}
              </div>
              {preview && (
                <section className="space-y-4" aria-label="Kết quả kiểm tra CSV">
                  <BatchSummary
                    total={preview.total}
                    valid={preview.valid}
                    invalid={preview.invalid}
                  />
                  <div className="overflow-x-auto rounded-xl border">
                    <table className="w-full table-fixed text-left text-xs">
                      <thead className="bg-muted/50">
                        <tr>
                          <th className="w-12 px-3 py-3">Dòng</th>
                          {publicColumns.map((c) => (
                            <th className="px-3 py-3" key={c}>
                              {label(c)}
                            </th>
                          ))}
                          <th className="w-[28%] px-3 py-3">Kiểm tra</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y">
                        {preview.rows.map((row) => (
                          <tr
                            key={row.row}
                            className={row.errors.length ? 'bg-amber-500/5' : 'bg-emerald-500/5'}
                          >
                            <td className="px-3 py-3 align-middle tabular-nums">{row.row}</td>
                            {publicColumns.map((c) => (
                              <td className="px-3 py-3 align-middle" key={c}>
                                <BatchValue>{row.values[c]}</BatchValue>
                              </td>
                            ))}
                            <td className="break-words px-3 py-3 align-middle">
                              <span
                                className={
                                  row.errors.length
                                    ? 'text-amber-700 dark:text-amber-400'
                                    : 'text-emerald-700 dark:text-emerald-400'
                                }
                              >
                                {rowErrorLabels(row.errors).join(' · ') || 'Hợp lệ'}
                              </span>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  <label className="flex items-start gap-3 rounded-xl border p-3 text-sm">
                    <Checkbox
                      className="mt-0.5"
                      checked={confirmed}
                      disabled={disabled || preview.valid === 0 || !config.importAllowed}
                      onCheckedChange={setConfirmed}
                    />
                    Xác nhận chỉ nhập những dòng hợp lệ, không ghi đè dữ liệu hiện có.
                  </label>
                  {preview.valid === 0 && (
                    <p className="text-sm text-muted-foreground">
                      Chưa có dòng hợp lệ. Hãy sửa tệp và kiểm tra lại.
                    </p>
                  )}
                </section>
              )}
              {config.catchUp?.path && hasPermission(config.catchUp.permission) && (
                <details className="rounded-xl border">
                  <summary className="flex cursor-pointer list-none items-center justify-between gap-2 p-4 font-medium">
                    {display.catchUp?.title ?? config.catchUp.label}
                    <ChevronDown className="size-4" />
                  </summary>
                  <section className="space-y-3 border-t p-4">
                    <p className="text-sm text-muted-foreground">
                      {display.catchUp?.description ?? config.catchUp.description}
                    </p>
                    <label className="block space-y-2 text-sm">
                      <span>
                        {display.catchUp?.targetLabel ??
                          config.catchUp.targetLabel ??
                          'Mã đối tượng'}
                      </span>
                      <Input
                        aria-label={
                          display.catchUp?.targetLabel ??
                          config.catchUp.targetLabel ??
                          'Mã đối tượng'
                        }
                        value={target}
                        onChange={(e) => setTarget(e.target.value)}
                        inputMode="numeric"
                        placeholder={display.catchUp?.placeholder ?? 'Nhập mã đối tượng'}
                        disabled={disabled}
                      />
                    </label>
                    <Button
                      variant="outline"
                      disabled={disabled || !/^\d+$/.test(target)}
                      onClick={() =>
                        run(async () => {
                          await api.catchUp(resource, config.catchUp, target);
                          setNotice(config.catchUp.successMessage ?? 'Đã xử lý thao tác.');
                        })
                      }
                    >
                      {config.catchUp.label}
                    </Button>
                  </section>
                </details>
              )}
            </TabsContent>
            <TabsContent value="export" className="space-y-5">
              {allDataExport ? (
                <p className="text-sm text-muted-foreground">{display.exportDescription}</p>
              ) : (
                <>
                  <fieldset className="space-y-3">
                    <legend className="mb-3 font-semibold">Phạm vi xuất dữ liệu</legend>
                    <div className="grid gap-3 sm:grid-cols-2">
                      {[
                        [
                          'all',
                          'Tất cả dữ liệu được phép',
                          'Xuất toàn bộ dữ liệu trong phạm vi quyền của bạn.',
                        ],
                        [
                          'filtered',
                          'Xuất theo bộ lọc hiện tại',
                          'Áp dụng bộ lọc đang chọn trên trang danh sách.',
                        ],
                      ].map(([value, title, description]) => (
                        <label
                          key={value}
                          className={`flex cursor-pointer items-start gap-3 rounded-xl border p-4 ${scope === value ? 'border-primary bg-primary/5' : 'bg-background'}`}
                        >
                          <input
                            type="radio"
                            name={`batch-export-scope-${resource}`}
                            value={value}
                            checked={scope === value}
                            disabled={disabled || !config.exportAllowed}
                            onChange={() => setScope(value)}
                            className="mt-1 accent-primary"
                          />
                          <span>
                            <span className="block font-medium">{title}</span>
                            <span className="mt-1 block text-xs leading-relaxed text-muted-foreground">
                              {description}
                            </span>
                          </span>
                        </label>
                      ))}
                    </div>
                  </fieldset>
                  {scope === 'filtered' && (
                    <div className="rounded-xl bg-muted/40 p-3 text-xs text-muted-foreground">
                      <p className="mb-2 font-medium text-foreground">Bộ lọc đang áp dụng</p>
                      {activeFilters.length ? (
                        <div className="flex flex-wrap gap-2">
                          {activeFilters.map(({ key, label, value }) => (
                            <span
                              key={key}
                              className="max-w-full break-all rounded-md border bg-background px-2 py-1"
                            >
                              {label}: {value}
                            </span>
                          ))}
                        </div>
                      ) : (
                        <p>Chưa áp dụng bộ lọc. Kết quả xuất giống với tất cả dữ liệu được phép</p>
                      )}
                    </div>
                  )}
                </>
              )}
              <section className="space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="font-semibold">Các trường dữ liệu</h3>
                  <Button
                    size="sm"
                    variant="ghost"
                    disabled={disabled || !config.exportAllowed}
                    onClick={() =>
                      setColumns(columns.length === exportColumns.length ? [] : exportColumns)
                    }
                  >
                    {columns.length === exportColumns.length ? 'Bỏ chọn tất cả' : 'Chọn tất cả'}
                  </Button>
                </div>
                <div className="grid gap-3 sm:grid-cols-2">
                  {exportColumns.map((c) => (
                    <label
                      key={c}
                      className="flex items-center gap-3 rounded-lg border p-3 text-sm"
                    >
                      <Checkbox
                        checked={columns.includes(c)}
                        disabled={disabled || !config.exportAllowed}
                        onCheckedChange={(checked) =>
                          setColumns((previous) =>
                            checked ? [...previous, c] : previous.filter((v) => v !== c),
                          )
                        }
                      />
                      {label(c)}
                    </label>
                  ))}
                </div>
              </section>
            </TabsContent>
            <TabsContent value="history" className="space-y-4">
              {historyError && (
                <p
                  role="alert"
                  className="rounded-xl border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive"
                >
                  {historyError}
                </p>
              )}
              <div className="flex items-center justify-between gap-2">
                <h3 className="font-semibold">Lịch sử xử lý</h3>
                <Button
                  variant="outline"
                  size="sm"
                  disabled={busy}
                  onClick={() => run(loadHistory)}
                >
                  <RefreshCw className="size-4" />
                  Làm mới
                </Button>
              </div>
              {!history.length ? (
                <div className="rounded-xl border border-dashed p-8 text-center">
                  <History className="mx-auto mb-3 size-8 text-muted-foreground" />
                  <p className="font-medium">Chưa có tác vụ trên trang này.</p>
                  <p className="mt-1 text-xs text-muted-foreground">
                    Các lần nhập và xuất dữ liệu sẽ xuất hiện tại đây.
                  </p>
                </div>
              ) : (
                history.map((j) => (
                  <BatchHistoryRow
                    key={j.id}
                    job={j}
                    disabled={busy}
                    onDetail={(event) => showJob(j.id, event.currentTarget)}
                  />
                ))
              )}
              <nav
                aria-label="Phân trang lịch sử"
                className="flex items-center justify-center gap-3"
              >
                <Button
                  variant="outline"
                  size="sm"
                  disabled={busy || page === 0}
                  onClick={() => setPage((p) => p - 1)}
                >
                  <ChevronLeft className="size-4" />
                  Trước
                </Button>
                <span className="text-xs text-muted-foreground">Trang {page + 1}</span>
                <Button
                  variant="outline"
                  size="sm"
                  disabled={busy || history.length < 20}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Sau
                  <ChevronRight className="size-4" />
                </Button>
              </nav>
            </TabsContent>
          </div>
        </div>
      </Tabs>
      <footer className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-t bg-muted/20 px-4 py-4 sm:px-6">
        <p className="max-w-full text-xs text-muted-foreground">
          {busy
            ? 'Đang gửi yêu cầu…'
            : unknown
              ? 'Cần đối chiếu lệnh trước khi tiếp tục.'
              : 'Chỉ xử lý trong phạm vi quyền của bạn.'}
        </p>
        <div className="flex flex-wrap items-center gap-2">
          {job && (
            <Button
              variant="outline"
              onClick={(event) => {
                returnFocus.current = event.currentTarget;
                setDetailOpen(true);
              }}
            >
              Xem tác vụ #{job.id}
            </Button>
          )}
          {primary}
        </div>
      </footer>
      <BatchJobDetailDialog
        open={detailOpen}
        onOpenChange={setDetailOpen}
        job={job}
        busy={busy}
        error={jobError}
        returnFocus={returnFocus}
        onReport={() =>
          run(
            async () =>
              saveBatchBlob(
                new Blob([JSON.stringify(await api.errors(job.id), null, 2)], {
                  type: 'application/json',
                }),
                'row-report.json',
              ),
            { target: 'job', kind: 'download' },
          )
        }
        onDownload={() =>
          run(async () => saveBatchBlob(await api.download(job.id), 'export.csv'), {
            target: 'job',
            kind: 'download',
          })
        }
      />
    </div>
  );
}
