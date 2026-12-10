import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useId, useRef, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import { Copy, Plus, Search, TicketPercent } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent } from '@/components/ui/card';
import { Textarea } from '@/components/ui/textarea';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
  DialogFooter,
} from '@/components/ui/dialog';
import {
  Sheet,
  SheetContent,
  SheetHeader,
  SheetTitle,
  SheetDescription,
} from '@/components/ui/sheet';
import { PageHeader, StatusBadge } from '@/components/shared';
import {
  voucherAdminApi,
  voucherBody,
  voucherError,
  voucherPage,
  voucherToken,
  subscribeVoucherSession,
  findVoucher,
  usageLabels,
  voucherForm,
  voucherMatches,
} from '@/services/adminVoucherService';
const emptyForm = {
  code: '',
  name: '',
  description: '',
  discountType: 'FIXED',
  discountValue: '',
  minOrderAmount: '0',
  maxDiscountAmount: '',
  startAt: '',
  endAt: '',
  usageLimit: '',
  perUserLimit: '1',
};
const money = (value) => Number(value).toLocaleString('vi-VN', { maximumFractionDigits: 2 }) + 'đ';
const time = (value) => value?.replace('T', ' ') || '—';

function VoucherField({ label, unit, hint, multiline, ...props }) {
  const id = useId();
  const Control = multiline ? Textarea : Input;
  return (
    <div className="min-w-0 space-y-1.5">
      <label htmlFor={id} className="block text-sm font-medium">
        {label}
      </label>
      <div className="relative">
        <Control
          id={id}
          aria-describedby={hint ? id + '-hint' : undefined}
          className={multiline ? 'min-h-20 bg-background' : `h-10 bg-background ${unit ? 'pr-12' : ''}`}
          {...props}
        />
        {unit && (
          <span
            className="pointer-events-none absolute inset-y-0 right-3 flex items-center text-sm text-muted-foreground"
            aria-hidden="true"
          >
            {unit}
          </span>
        )}
      </div>
      {hint && (
        <p id={id + '-hint'} className="text-xs leading-relaxed text-muted-foreground">
          {hint}
        </p>
      )}
    </div>
  );
}

function VoucherFormDialog({
  form,
  setForm,
  busy,
  pending,
  error,
  notice,
  close,
  refresh,
  onSubmit,
  confirmation,
  children,
}) {
  const id = useId();
  const blocked = busy || Boolean(pending);
  const percentage = form.discountType === 'PERCENTAGE';
  const valueProps = (key) => ({
    value: form[key],
    disabled: blocked,
    onChange: (e) => setForm({ ...form, [key]: e.target.value }),
  });
  return (
    <Dialog
      open
      onOpenChange={(open, details) => {
        if (open) return;
        if (blocked || confirmation) details.cancel();
        else close();
      }}
    >
      <DialogContent
        scrollBody
        showCloseButton={!blocked}
        className="w-[calc(100%-2rem)] gap-4 rounded-2xl p-4 shadow-xl sm:max-w-[820px] sm:p-6"
      >
        <DialogHeader className="border-b border-border pb-4 pr-8">
          <div className="flex items-start gap-3">
            <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-primary/10 text-primary">
              <TicketPercent className="size-5" aria-hidden="true" />
            </span>
            <div className="space-y-1">
              <DialogTitle className="text-lg leading-tight font-semibold sm:text-xl">
                {form.id ? 'Chỉnh sửa mã giảm giá' : 'Tạo mã giảm giá'}
              </DialogTitle>
              <DialogDescription>
                {form.id
                  ? 'Cập nhật ưu đãi cho mã ' + form.code + '.'
                  : 'Thiết lập ưu đãi áp dụng cho đơn đặt sân.'}
              </DialogDescription>
            </div>
          </div>
          {(error || notice) && (
            <div className="space-y-1 rounded-lg border border-border bg-muted/50 px-3 py-2 text-sm">
              {error && <p role="alert" className="text-destructive">{error}</p>}
              {notice && <p role="status">{notice}</p>}
              {error?.includes('hết hạn') && (
                <Link to="/login" className="text-primary">Đăng nhập lại</Link>
              )}
            </div>
          )}
        </DialogHeader>
        <form id={id} className="space-y-5" onSubmit={onSubmit} aria-busy={busy}>
          <div className="grid gap-4 sm:grid-cols-2">
            <VoucherField
              label="Mã voucher"
              placeholder="VD: DAT_SAN20"
              maxLength={50}
              required
              readOnly={Boolean(form.id)}
              hint={form.id ? 'Mã không thể thay đổi sau khi tạo.' : '3–50 ký tự: chữ cái, số, gạch dưới hoặc gạch ngang.'}
              {...valueProps('code')}
            />
            <label className="block min-w-0 space-y-1.5 text-sm font-medium">
              <span className="block">Hình thức giảm</span>
              <NativeSearchableSelect
                aria-label="Hình thức giảm"
                className="h-10 w-full bg-background"
                {...valueProps('discountType')}
              >
                <option value="FIXED">Theo số tiền</option>
                <option value="PERCENTAGE">Theo phần trăm</option>
              </NativeSearchableSelect>
            </label>
            <VoucherField
              label="Giá trị giảm"
              unit={percentage ? '%' : 'đ'}
              inputMode="decimal"
              placeholder={percentage ? 'VD: 20' : 'VD: 50000'}
              maxLength={13}
              required
              {...valueProps('discountValue')}
            />
            <VoucherField
              label="Trần giảm"
              unit="đ"
              inputMode="decimal"
              placeholder="VD: 100000"
              maxLength={13}
              hint="Để trống nếu không giới hạn mức giảm."
              {...valueProps('maxDiscountAmount')}
            />
          </div>
          <fieldset className="min-w-0 space-y-3 border-t border-border pt-3">
            <legend className="pr-3 text-sm font-semibold">Điều kiện sử dụng</legend>
            <div className="grid gap-4 sm:grid-cols-3">
              <VoucherField
                label="Đơn tối thiểu"
                unit="đ"
                inputMode="decimal"
                placeholder="VD: 200000"
                maxLength={13}
                required
                {...valueProps('minOrderAmount')}
              />
              <VoucherField
                label="Tổng lượt tối đa"
                unit="lượt"
                inputMode="numeric"
                placeholder="VD: 100"
                maxLength={10}
                hint="Để trống nếu không giới hạn lượt."
                {...valueProps('usageLimit')}
              />
              <VoucherField
                label="Lượt dùng mỗi khách"
                unit="lượt"
                inputMode="numeric"
                placeholder="VD: 1"
                maxLength={10}
                required
                {...valueProps('perUserLimit')}
              />
            </div>
          </fieldset>
          <fieldset className="min-w-0 space-y-3 border-t border-border pt-3">
            <legend className="pr-3 text-sm font-semibold">Thời gian áp dụng</legend>
            <p className="text-xs text-muted-foreground">Giờ Việt Nam (UTC+7)</p>
            <div className="grid gap-4 sm:grid-cols-2">
              <VoucherField label="Bắt đầu" type="datetime-local" step="any" required {...valueProps('startAt')} />
              <VoucherField label="Kết thúc" type="datetime-local" step="any" required {...valueProps('endAt')} />
            </div>
          </fieldset>
          <fieldset className="min-w-0 space-y-3 border-t border-border pt-3">
            <legend className="pr-3 text-sm font-semibold">Thông tin bổ sung</legend>
            <VoucherField
              label="Tên voucher"
              placeholder="VD: Ưu đãi đặt sân cuối tuần"
              maxLength={150}
              {...valueProps('name')}
            />
            <VoucherField
              label="Mô tả"
              placeholder="Nhập nội dung ưu đãi (không bắt buộc)"
              maxLength={500}
              multiline
              {...valueProps('description')}
            />
          </fieldset>
        </form>
        <DialogFooter className="flex-row flex-wrap justify-end sm:-mx-6 sm:-mb-6 sm:px-6">
          {pending && (
            <Button type="button" variant="outline" disabled={busy} onClick={refresh}>
              Kiểm tra lại kết quả
            </Button>
          )}
          <Button type="button" variant="outline" disabled={blocked} onClick={close}>
            Đóng form
          </Button>
          <Button type="submit" form={id} disabled={blocked}>
            {form.id ? 'Kiểm tra và lưu sửa' : 'Kiểm tra và tạo'}
          </Button>
        </DialogFooter>
        {children}
      </DialogContent>
    </Dialog>
  );
}

function Usage({ voucher, token, close }) {
  const [page, setPage] = useState(0),
    [revision, setRevision] = useState(0),
    [state, setState] = useState({ loading: true });
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    voucherAdminApi
      .usages(voucher.id, page, token)
      .then((data) => {
        if (
          !Array.isArray(data?.usages?.content) ||
          !['reserved', 'consumed', 'released', 'inconsistent', 'quotaOccupied'].every(
            (key) => Number.isSafeInteger(data[key]) && data[key] >= 0,
          )
        )
          throw new Error('VoucherUsageReportResponse không đúng contract.');
        if (active && token === voucherToken()) setState({ data });
      })
      .catch((error) => {
        if (active && token === voucherToken()) setState({ error });
      });
    return () => {
      active = false;
    };
  }, [voucher.id, page, revision, token]);
  return (
    <Sheet
      open
      onOpenChange={(open) => {
        if (!open) close();
      }}
    >
      <SheetContent className="overflow-y-auto data-[side=right]:w-full sm:max-w-lg">
        <SheetHeader>
          <SheetTitle>Lịch sử voucher {voucher.code}</SheetTitle>
          <SheetDescription>
            Toàn bộ voucher · giờ Asia/Ho_Chi_Minh. Mỗi hàng là một booking, không phải một lượt đã
            thanh toán.
          </SheetDescription>
        </SheetHeader>
        <div className="space-y-4 px-4 pb-6">
          <Button
            variant="outline"
            disabled={state.loading}
            onClick={() => setRevision((v) => v + 1)}
          >
            Tải lại usage
          </Button>
          {state.loading ? (
            <p role="status">Đang tải usage...</p>
          ) : state.error ? (
            <p role="alert">{voucherError(state.error)}</p>
          ) : (
            <>
              <dl className="grid grid-cols-2 gap-3 rounded-lg border p-3 text-sm">
                {[
                  ['Đang giữ lượt', state.data.reserved],
                  ['Đã tiêu thụ', state.data.consumed],
                  ['Đã nhả lượt', state.data.released],
                  ['Cần kiểm tra', state.data.inconsistent],
                  ['Quota đang chiếm', state.data.quotaOccupied],
                  ['Tổng lịch sử', state.data.usages.totalElements],
                ].map(([label, value]) => (
                  <div key={label}>
                    <dt className="text-muted-foreground">{label}</dt>
                    <dd className="font-bold">{value}</dd>
                  </div>
                ))}
              </dl>
              <p className="text-xs text-muted-foreground">
                Đã thanh toán rồi hủy/hoàn vẫn tiêu thụ lượt. Booking CONFIRMED/COMPLETED thiếu
                payment hợp lệ được đánh dấu cần kiểm tra, vẫn giữ quota theo chính sách backend
                hiện tại. Chốt số liệu lúc {time(state.data.asOf)}.
              </p>
              {state.data.usages.content.length === 0 ? (
                <p>Chưa có lịch sử sử dụng.</p>
              ) : (
                state.data.usages.content.map((u) => (
                  <Card key={u.id}>
                    <CardContent className="space-y-2 p-3 text-sm">
                      <p className="break-all font-semibold">
                        {u.username} · User #{u.userId}
                      </p>
                      <p>
                        Usage #{u.id} · Booking #{u.bookingId}
                      </p>
                      <StatusBadge tone={u.state === 'CONSUMED' ? 'success' : 'neutral'}>
                        {usageLabels[u.state] || u.state} · {u.state}
                      </StatusBadge>
                      <p>
                        Booking: {u.bookingStatus} · Giảm: {money(u.discountAmount)}
                      </p>
                      <p className="text-xs">Ghi nhận lúc {time(u.usedAt)}</p>
                    </CardContent>
                  </Card>
                ))
              )}
              <div className="flex flex-wrap items-center gap-2">
                <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>
                  Usage trước
                </Button>
                <span>
                  Trang {page + 1}/{Math.max(1, state.data.usages.totalPages)}
                </span>
                <Button
                  variant="outline"
                  disabled={state.data.usages.last}
                  onClick={() => setPage(page + 1)}
                >
                  Usage sau
                </Button>
              </div>
            </>
          )}
        </div>
      </SheetContent>
    </Sheet>
  );
}
function VoucherManagement({ token }) {
  const [state, setState] = useState({ loading: true }),
    [page, setPage] = useState(0),
    [revision, setRevision] = useState(0);
  const [form, setForm] = useState(null),
    [confirmation, setConfirmation] = useState(null),
    [usage, setUsage] = useState(null);
  const [query, setQuery] = useState(''),
    [filter, setFilter] = useState('all'),
    [notice, setNotice] = useState(''),
    [error, setError] = useState('');
  const [search, setSearch] = useState({ keyword: '', status: undefined });
  const [busy, setBusy] = useState(false),
    [pending, setPending] = useState(null);
  const lock = useRef(false),
    mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  const current = () => mounted.current && token === voucherToken();
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    setUsage(null);
    async function load() {
      try {
        const profile = await voucherAdminApi.profile(token);
        if (!active || token !== voucherToken()) return;
        if (!(profile.permissions || []).includes('MANAGE_VOUCHERS')) {
          setState({ denied: true });
          return;
        }
        const result = voucherPage(await voucherAdminApi.list(page, token, 10, search));
        if (active && token === voucherToken()) setState({ result });
      } catch (failure) {
        if (active && token === voucherToken()) setState({ error: failure });
      }
    }
    load();
    return () => {
      active = false;
    };
  }, [page, revision, token, search]);
  async function mutate(action, send = true) {
    if (lock.current || token !== voucherToken()) return;
    lock.current = true;
    setBusy(true);
    setPending(action);
    setError('');
    setNotice('');
    setConfirmation(null);
    setUsage(null);
    let failure = null;
    try {
      if (send) {
        try {
          if (action.type === 'create') await voucherAdminApi.create(action.body, token);
          else if (action.type === 'edit')
            await voucherAdminApi.update(action.id, action.body, token);
          else await voucherAdminApi.status(action.id, action.status, token);
        } catch (e) {
          failure = e;
        }
      }
      if (!current()) return;
      setState({ loading: true });
      const profile = await voucherAdminApi.profile(token);
      if (!current()) return;
      if (!(profile.permissions || []).includes('MANAGE_VOUCHERS')) {
        setState({ denied: true });
        setForm(null);
        setPending(null);
        setError('Quyền đã thay đổi; không thể tiếp tục quản lý voucher.');
        return;
      }
      const result = voucherPage(await voucherAdminApi.list(page, token, 10, search));
      const saved =
        action.type === 'edit'
          ? await voucherAdminApi.detail(action.id, token)
          : await findVoucher(action.code, token);
      if (!current()) return;
      setState({ result });
      const matches =
        action.type === 'status'
          ? saved?.status === action.status
          : voucherMatches(saved, action.body);
      const observed = saved
        ? 'Đọc lại từ server: ' + saved.code + ' · ' + saved.status + '.'
        : 'Chưa tìm thấy mã trong danh sách server.';
      const knownRejected =
        failure?.response && [400, 401, 403, 404, 409].includes(failure.response.status);
      if (saved || knownRejected) setPending(null);
      if (failure) setError(voucherError(failure));
      setNotice(
        observed +
          (failure || !saved
            ? ' Không tự gửi lại; kiểm tra kết quả trước khi thao tác.'
            : !matches
              ? ' Dữ liệu hiện tại khác yêu cầu; hãy mở Sửa để đọc phiên bản mới nhất.'
              : ' Đã xác minh dữ liệu được lưu.'),
      );
      if (saved && !failure && matches && ['create', 'edit'].includes(action.type)) setForm(null);
    } catch (e) {
      if (current()) {
        setState({ error: e });
        setError(voucherError(e));
        setNotice('Chưa rõ kết quả. Dùng Kiểm tra lại kết quả; không gửi lại mutation.');
      }
    } finally {
      if (current()) {
        lock.current = false;
        setBusy(false);
      }
    }
  }
  async function edit(voucher) {
    if (lock.current || pending) return;
    lock.current = true;
    setBusy(true);
    setError('');
    setNotice('');
    setForm(null);
    try {
      const latest = await voucherAdminApi.detail(voucher.id, token);
      if (current()) setForm(voucherForm(latest));
    } catch (failure) {
      if (current()) setError(voucherError(failure));
    } finally {
      if (current()) {
        lock.current = false;
        setBusy(false);
      }
    }
  }
  const rows = state.result?.content || [];
  const refresh = () => {
    if (pending) mutate(pending, false);
    else {
      setState({ loading: true });
      setRevision((v) => v + 1);
    }
  };
  function confirmForm(event) {
    event.preventDefault();
    if (busy || pending || confirmation) return;
    try {
      const body = voucherBody(form);
      setConfirmation({
        type: form.id ? 'edit' : 'create',
        id: form.id,
        code: body.code,
        body: form.id ? { ...body, expectedRevision: form.expectedRevision } : body,
      });
      setError('');
    } catch (failure) {
      setError(failure.message);
    }
  }

  const confirmationDialog = (
    <Dialog
      open={Boolean(confirmation)}
      onOpenChange={(open) => {
        if (!open && !busy) setConfirmation(null);
      }}
    >
      <DialogContent className={form ? 'z-[60]' : undefined}>
        <DialogHeader>
          <DialogTitle>Xác nhận voucher</DialogTitle>
          <DialogDescription>
            {confirmation?.type === 'edit'
              ? 'Lưu điều kiện mới cho ' + confirmation.code + '? Booking đã lưu giữ nguyên giá.'
              : confirmation?.type === 'create'
                ? 'Tạo mã ' + confirmation.code + ' theo các giá trị vừa nhập?'
                : 'Chuyển ' + confirmation?.code + ' sang ' + confirmation?.status + '?'}
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button variant="outline" disabled={busy} onClick={() => setConfirmation(null)}>
            Hủy
          </Button>
          <Button disabled={busy} onClick={() => mutate(confirmation)}>
            Xác nhận lưu voucher
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
  return (
    <div className="flex min-w-0 flex-col gap-6">
      <PageHeader
        title="Mã giảm giá"
        description="Tạo mã giảm giá và theo dõi số lượt khách đã sử dụng."
      >
        <Button variant="outline" disabled={busy || state.loading} onClick={refresh}>
          {pending ? 'Kiểm tra lại kết quả' : 'Tải lại dữ liệu'}
        </Button>
        {!state.denied && (
          <Button
            disabled={busy || pending || !state.result}
            onClick={() => {
              setError('');
              setNotice('');
              setForm({ ...emptyForm });
            }}
          >
            <Plus className="size-4" /> Tạo voucher
          </Button>
        )}
      </PageHeader>
      {!form && (error || state.error) && (
        <p role="alert" className="text-sm text-destructive">
          {error || voucherError(state.error)}
        </p>
      )}
      {!form && (state.error?.response?.status === 401 || error.includes('hết hạn')) && (
        <Link to="/login" className="text-primary">
          Đăng nhập lại
        </Link>
      )}
      {!form && notice && (
        <p role="status" className="rounded-lg border bg-card p-3 text-sm">
          {notice}
        </p>
      )}
      {form && (
        <VoucherFormDialog
          form={form}
          setForm={setForm}
          busy={busy}
          pending={pending}
          error={error || (state.error && voucherError(state.error))}
          notice={notice}
          refresh={refresh}
          close={() => setForm(null)}
          onSubmit={confirmForm}
          confirmation={confirmation}
        >
          {confirmationDialog}
        </VoucherFormDialog>
      )}
      {state.denied ? (
        <p role="alert">
          Cần quyền MANAGE_VOUCHERS. VIEW_VOUCHERS chỉ dành cho xem trước mã khi đặt sân.
        </p>
      ) : (
        <>
          <div className="space-y-2 rounded-xl border bg-card p-4">
            <label htmlFor="voucher-search" className="flex items-center gap-2 text-sm font-medium">
              <Search className="size-4" />
              Tìm theo mã giảm giá
            </label>
            <div className="flex flex-wrap gap-2">
              <Input
                id="voucher-search"
                aria-label="Tìm voucher"
                placeholder="Mã, tên, mô tả trong toàn bộ danh sách..."
                maxLength={150}
                className="min-w-0 basis-full sm:basis-auto sm:flex-1"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
              />
              <NativeSearchableSelect
                aria-label="Lọc trạng thái voucher"
                className="rounded-md border bg-card px-2"
                value={filter}
                onChange={(e) => setFilter(e.target.value)}
              >
                <option value="all">Tất cả trạng thái</option>
                <option>ACTIVE</option>
                <option>INACTIVE</option>
              </NativeSearchableSelect>
              <Button
                disabled={busy || Boolean(pending)}
                onClick={() => {
                  setPage(0);
                  setSearch({
                    keyword: query.trim(),
                    status: filter === 'all' ? undefined : filter,
                  });
                }}
              >
                Tìm kiếm
              </Button>
            </div>
          </div>
          {state.loading ? (
            <p role="status">Đang tải voucher...</p>
          ) : state.error ? (
            <p>Không tải được voucher. Hãy tải lại.</p>
          ) : rows.length === 0 ? (
            <div className="grid justify-items-center gap-3 rounded-xl border bg-card px-4 py-12 text-center">
              <TicketPercent className="size-8 text-muted-foreground" />
              <p className="font-medium">Không tìm thấy mã phù hợp</p>
            </div>
          ) : (
            <section
              className="grid min-w-0 gap-4 md:grid-cols-2 xl:grid-cols-3"
              aria-label="Danh sách voucher"
            >
              {rows.map((v) => (
                <Card
                  key={v.id}
                  className={v.status === 'INACTIVE' ? 'min-w-0 opacity-70' : 'min-w-0'}
                >
                  <CardContent className="space-y-3 pt-4">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <h3 className="flex min-w-0 items-center gap-2 break-all font-mono text-lg font-bold">
                        <TicketPercent className="size-5 shrink-0" />
                        {v.code}
                      </h3>
                      <StatusBadge tone={v.status === 'ACTIVE' ? 'success' : 'neutral'}>
                        {v.status === 'ACTIVE' ? 'Đang bật' : 'Đã tắt'}
                      </StatusBadge>
                    </div>
                    <p className="break-words text-sm">
                      {v.name || 'Chưa có tên'}
                      {v.description ? ' · ' + v.description : ''}
                    </p>
                    <p className="font-mono text-2xl font-bold text-primary">
                      {v.discountType === 'PERCENTAGE'
                        ? v.discountValue + '%'
                        : money(v.discountValue)}
                    </p>
                    <div className="space-y-1 border-y border-dashed py-3 text-xs">
                      <p>Đơn tối thiểu: {money(v.minOrderAmount)}</p>
                      <p>
                        {"Trần giảm: "}
                        {v.maxDiscountAmount == null
                          ? 'Không cấu hình'
                          : money(v.maxDiscountAmount)}
                      </p>
                      <p>
                        Quota tổng: {v.usageLimit ?? 'Không giới hạn'} · mỗi user: {v.perUserLimit}
                      </p>
                      <p>Từ {time(v.startAt)}</p>
                      <p>Đến {time(v.endAt)} (không gồm mốc kết thúc)</p>
                    </div>
                    <div className="flex flex-wrap gap-2">
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={busy || Boolean(pending)}
                        onClick={() => edit(v)}
                      >
                        Sửa {v.code}
                      </Button>
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={busy || Boolean(pending)}
                        onClick={() =>
                          setConfirmation({
                            type: 'status',
                            id: v.id,
                            code: v.code,
                            status: v.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE',
                          })
                        }
                      >
                        {v.status === 'ACTIVE' ? 'Tắt' : 'Bật'} {v.code}
                      </Button>
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={busy}
                        onClick={() => setUsage(v)}
                      >
                        Usage {v.code}
                      </Button>
                      <Button
                        size="sm"
                        variant="ghost"
                        onClick={async () => {
                          try {
                            await navigator.clipboard.writeText(v.code);
                            setNotice('Đã sao chép ' + v.code);
                          } catch {
                            setError('Không sao chép được. Hãy chọn mã và sao chép thủ công.');
                          }
                        }}
                      >
                        <Copy className="size-3" /> Sao chép
                      </Button>
                    </div>
                  </CardContent>
                </Card>
              ))}
            </section>
          )}
          <div className="flex flex-wrap items-center gap-3">
            <Button
              variant="outline"
              disabled={busy || pending || state.loading || page === 0}
              onClick={() => setPage(page - 1)}
            >
              Trang trước
            </Button>
            <span>
              Trang {page + 1}/{Math.max(state.result?.totalPages || 0, 1)}{" · "}
              {state.result?.totalElements ?? '—'} mã
            </span>
            <Button
              variant="outline"
              disabled={busy || pending || state.loading || !state.result || state.result.last}
              onClick={() => setPage(page + 1)}
            >
              Trang sau
            </Button>
          </div>
        </>
      )}
      {usage && <Usage key={usage.id} voucher={usage} token={token} close={() => setUsage(null)} />}
      {!form && confirmationDialog}
    </div>
  );
}
export default function VouchersPage() {
  const token = useSyncExternalStore(subscribeVoucherSession, voucherToken);
  return <VoucherManagement key={token} token={token} />;
}
