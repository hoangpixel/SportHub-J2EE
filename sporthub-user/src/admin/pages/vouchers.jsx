import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import { Copy, Plus, Search, TicketPercent } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from '@/components/ui/card';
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
              setForm({ ...emptyForm });
            }}
          >
            <Plus className="size-4" /> Tạo voucher
          </Button>
        )}
      </PageHeader>
      {(error || state.error) && (
        <p role="alert" className="text-sm text-destructive">
          {error || voucherError(state.error)}
        </p>
      )}
      {(state.error?.response?.status === 401 || error.includes('hết hạn')) && (
        <Link to="/login" className="text-primary">
          Đăng nhập lại
        </Link>
      )}
      {notice && (
        <p role="status" className="rounded-lg border bg-card p-3 text-sm">
          {notice}
        </p>
      )}
      {form && (
        <Card>
          <CardHeader>
            <CardTitle>{form.id ? 'Sửa voucher ' + form.code : 'Tạo voucher mới'}</CardTitle>
            <CardDescription>
              Thời gian nhập theo Asia/Ho_Chi_Minh. Để trống quota tổng/trần giảm nếu không giới
              hạn.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form
              className="grid gap-4 sm:grid-cols-2"
              onSubmit={(e) => {
                e.preventDefault();
                try {
                  const body = voucherBody(form);
                  setConfirmation({
                    type: form.id ? 'edit' : 'create',
                    id: form.id,
                    code: body.code,
                    body: form.id ? { ...body, expectedRevision: form.expectedRevision } : body,
                  });
                  setError('');
                } catch (e) {
                  setError(e.message);
                }
              }}
            >
              {Object.entries({
                code: ['Mã voucher', 50],
                name: ['Tên voucher', 150],
                description: ['Mô tả', 500],
                discountValue: ['Giá trị giảm', 13],
                minOrderAmount: ['Đơn tối thiểu', 13],
                maxDiscountAmount: ['Trần giảm', 13],
                usageLimit: ['Quota toàn hệ thống', 10],
                perUserLimit: ['Quota mỗi user', 10],
                startAt: ['Bắt đầu', null],
                endAt: ['Kết thúc', null],
              }).map(([key, [label, max]]) => (
                <label key={key} className="min-w-0 space-y-1 text-sm">
                  <span>{label}</span>
                  <Input
                    type={key.endsWith('At') ? 'datetime-local' : 'text'}
                    step={key.endsWith('At') ? 'any' : undefined}
                    readOnly={Boolean(form.id) && key === 'code'}
                    required={
                      !['name', 'description', 'maxDiscountAmount', 'usageLimit'].includes(key)
                    }
                    maxLength={max || undefined}
                    disabled={busy || Boolean(pending)}
                    value={form[key]}
                    onChange={(e) => setForm({ ...form, [key]: e.target.value })}
                  />
                </label>
              ))}
              <label className="space-y-1 text-sm">
                <span>Loại giảm</span>
                <NativeSearchableSelect
                  aria-label="Loại giảm"
                  disabled={busy || Boolean(pending)}
                  className="h-9 w-full rounded-md border bg-card px-2"
                  value={form.discountType}
                  onChange={(e) => setForm({ ...form, discountType: e.target.value })}
                >
                  <option value="FIXED">Theo số tiền</option>
                  <option value="PERCENTAGE">Theo phần trăm</option>
                </NativeSearchableSelect>
              </label>
              <div className="flex flex-wrap items-end gap-2">
                <Button type="submit" disabled={busy || Boolean(pending)}>
                  {form.id ? 'Kiểm tra và lưu sửa' : 'Kiểm tra và tạo'}
                </Button>
                <Button
                  type="button"
                  variant="outline"
                  disabled={busy || Boolean(pending)}
                  onClick={() => setForm(null)}
                >
                  Đóng form
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>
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
      <Dialog
        open={Boolean(confirmation)}
        onOpenChange={(open) => {
          if (!open && !busy) setConfirmation(null);
        }}
      >
        <DialogContent>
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
    </div>
  );
}
export default function VouchersPage() {
  const token = useSyncExternalStore(subscribeVoucherSession, voucherToken);
  return <VoucherManagement key={token} token={token} />;
}
