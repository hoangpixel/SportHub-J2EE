import { useEffect, useRef, useState } from 'react';
import { Search } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { Avatar, AvatarFallback } from '@/components/ui/avatar';
import { Separator } from '@/components/ui/separator';
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from '@/components/ui/sheet';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { StatusBadge } from '@/components/shared';
import { BookingManagementError } from './booking-error';
import { adminBookingApi, bookingAccess, bookingActions, bookingMoney, bookingState, bookingStates, bookingTimestamp, mapManagedBooking } from '@/services/adminBookingService';

function StateBadge({ status }) {
  const meta = bookingState(status);
  return <StatusBadge tone={meta.tone}>{meta.label} · {status}</StatusBadge>;
}

export function BookingsTable({ rows, result, loading, error, access, page, onPage, onRefresh }) {
  const [filter, setFilter] = useState('all');
  const [query, setQuery] = useState('');
  const [selection, setSelection] = useState(null);
  const normalized = query.trim().toLocaleLowerCase('vi-VN');
  const visible = rows.filter((booking) => (filter === 'all' || booking.status === filter) &&
    [booking.code, booking.id, booking.userId, ...booking.slots.map((slot) => slot.courtName)].some((value) => String(value ?? '').toLocaleLowerCase('vi-VN').includes(normalized)));
  return <div className="flex min-w-0 flex-col gap-4">
    <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
      <Tabs value={filter} onValueChange={setFilter} className="min-w-0 overflow-x-auto">
        <TabsList className="h-9">
          {[['all', 'Tất cả'], ...Object.entries(bookingStates).map(([value, meta]) => [value, meta.label])].map(([value, label]) =>
            <TabsTrigger key={value} value={value} className="gap-1.5 px-2.5">{label}<span className="rounded bg-background/80 px-1 font-mono text-[10px] text-muted-foreground">{value === 'all' ? rows.length : rows.filter((row) => row.status === value).length}</span></TabsTrigger>)}
        </TabsList>
      </Tabs>
      <div className="flex flex-wrap items-center gap-2">
        <div className="relative min-w-0 flex-1"><Search className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Mã phiếu, ID khách, tên sân..." className="h-9 w-full bg-card pl-8 sm:w-64" aria-label="Tìm phiếu đặt" /></div>
        <Button variant="outline" disabled={loading} onClick={onRefresh}>Tải lại danh sách</Button>
      </div>
    </div>
    <p className="text-xs text-muted-foreground">Tìm kiếm, bộ lọc và các số đếm chỉ áp dụng cho trang hiện tại. API hiện hỗ trợ phân trang, chưa hỗ trợ tìm kiếm/lọc toàn bộ. Không có API tạo hộ khách, xác nhận thủ công, check-in hoặc xuất phiếu.</p>
    <Card><CardContent className="min-w-0 p-0">
      <Table>
        <TableHeader><TableRow>
          <TableHead className="pl-4">Mã phiếu</TableHead><TableHead>Người đặt</TableHead><TableHead>Sân / slot</TableHead><TableHead>Ngày chơi</TableHead>
          <TableHead className="text-right">Sau voucher</TableHead><TableHead>Thanh toán</TableHead><TableHead>Trạng thái</TableHead><TableHead className="pr-4 text-right">Tạo lúc</TableHead>
        </TableRow></TableHeader>
        <TableBody>
          {loading ? <TableRow><TableCell colSpan={8} className="p-8 text-center"><p role="status">Đang tải booking...</p></TableCell></TableRow>
            : error ? <TableRow><TableCell colSpan={8} className="p-8 text-center">Không tải được danh sách. Hãy thử tải lại.</TableCell></TableRow>
              : visible.map((booking) => <TableRow key={booking.id} className="cursor-pointer" onClick={() => setSelection({ id: booking.id, scope: access.scope })}>
                <TableCell className="pl-4 font-mono font-semibold"><button className="text-left underline-offset-4 hover:underline" onClick={(event) => { event.stopPropagation(); setSelection({ id: booking.id, scope: access.scope }); }} aria-label={'Xem booking ' + booking.code}>{booking.code}</button></TableCell>
                <TableCell><div className="flex items-center gap-2"><Avatar className="size-7"><AvatarFallback className="bg-accent text-[10px] text-accent-foreground">#{booking.userId}</AvatarFallback></Avatar><span>User #{booking.userId}</span></div></TableCell>
                <TableCell><div className="space-y-1">{booking.slots.map((slot, index) => <div key={index}><span className="font-medium">{slot.courtName}</span><p className="font-mono text-xs text-muted-foreground">{slot.startTime}–{slot.endTime}</p></div>)}</div></TableCell>
                <TableCell className="font-mono">{booking.date}</TableCell>
                <TableCell className="text-right font-mono"><span className="font-semibold">{bookingMoney(booking.total)}</span><p className="text-xs text-muted-foreground">Giảm: {bookingMoney(booking.discount)}</p></TableCell>
                <TableCell className="text-xs text-muted-foreground">DTO chưa cung cấp</TableCell>
                <TableCell><StateBadge status={booking.status} /></TableCell>
                <TableCell className="pr-4 text-right font-mono text-xs text-muted-foreground">{bookingTimestamp(booking.createdAt)}</TableCell>
              </TableRow>)}
          {!loading && !error && visible.length === 0 && <TableRow><TableCell colSpan={8} className="py-10 text-center text-muted-foreground">{rows.length ? 'Không có phiếu phù hợp trong trang này.' : 'Chưa có booking trong trang/phạm vi này.'}</TableCell></TableRow>}
        </TableBody>
      </Table>
    </CardContent></Card>
    <div className="flex flex-wrap items-center gap-3 text-sm">
      <Button variant="outline" disabled={loading || page === 0} onClick={() => { setSelection(null); onPage(page - 1); }}>Trang trước</Button>
      <span>Trang {page + 1}/{Math.max(result?.totalPages || 0, 1)} · {result ? result.totalElements + ' booking trong phạm vi' : 'Chưa có dữ liệu tổng'}</span>
      <Button variant="outline" disabled={loading || !result || result.last || page + 1 >= result.totalPages} onClick={() => { setSelection(null); onPage(page + 1); }}>Trang sau</Button>
    </div>
    {selection && <BookingSheet key={selection.id + ':' + selection.scope} selection={selection} onClose={() => setSelection(null)} onRefresh={onRefresh} />}
  </div>;
}

function BookingSheet({ selection, onClose, onRefresh }) {
  const [state, setState] = useState({ loading: true });
  const [retry, setRetry] = useState(0);
  const [action, setAction] = useState(null);
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [blocked, setBlocked] = useState(false);
  const [failure, setFailure] = useState(null);
  const [notice, setNotice] = useState('');
  const [now, setNow] = useState(Date.now());
  const inFlight = useRef(false);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => { mounted.current = false; clearInterval(timer); };
  }, []);
  async function readCurrent() {
    const profile = await adminBookingApi.profile();
    const access = bookingAccess(profile);
    if (access.scope !== selection.scope) throw { response: { status: 403 } };
    // Selection only comes from the scoped list. The detail endpoint separately
    // enforces all-courts ownership, even for a legacy multi-court booking.
    const booking = mapManagedBooking(await adminBookingApi.detail(selection.id, selection.scope));
    return { booking, access };
  }
  useEffect(() => {
    let active = true;
    setState({ loading: true }); setFailure(null); setNotice('');
    readCurrent().then((current) => { if (active) { setState(current); setBlocked(false); } })
      .catch((error) => { if (active) { setState({ error }); setBlocked(true); } });
    return () => { active = false; };
  }, [retry]);
  const booking = state.booking;
  const actions = booking ? bookingActions(booking, state.access, now) : {};
  const mutate = async (event) => {
    event.preventDefault();
    if (inFlight.current || blocked || !booking || !state.access.canManage ||
      (action === 'complete' ? !actions.complete : !actions.cancel)) return;
    if (action === 'cancel' && (!reason.trim() || reason.length > 500)) return;
    inFlight.current = true; setBusy(true); setBlocked(true); setFailure(null); setNotice('');
    let accepted = false;
    try {
      if (action === 'complete') await adminBookingApi.complete(booking.id);
      else await adminBookingApi.cancel(booking.id, reason);
      accepted = true;
      const current = await readCurrent();
      if (mounted.current) {
        setState(current);
        // Keep mutations locked until a deliberate fresh check after this
        // operation. Never infer success using setState from the old row.
        setNotice(current.booking.status === (action === 'complete' ? 'COMPLETED' : 'CANCELLED')
          ? 'Đã xác minh trạng thái đã lưu trên server: ' + current.booking.status + '.'
          : 'Server đã phản hồi, nhưng trạng thái hiện tại đã thay đổi. Hãy kiểm tra lại.');
      }
    } catch (error) {
      if (mounted.current) {
        setFailure(error);
        setNotice(accepted ? 'API đã phản hồi thành công nhưng chưa tải lại được trạng thái. Chưa thể xác minh kết quả cuối.' : 'Chưa xác minh được kết quả thao tác. Kiểm tra lại trạng thái trước khi thao tác tiếp.');
        if ([401, 403, 404].includes(error.response?.status)) setState({});
      }
    } finally {
      inFlight.current = false;
      if (mounted.current) { setBusy(false); setAction(null); onRefresh(); }
    }
  };
  return <Sheet open onOpenChange={(open) => { if (!open && !inFlight.current) onClose(); }}>
    <SheetContent showCloseButton={!busy} className="flex w-full flex-col gap-0 overflow-y-auto sm:max-w-md">
      <SheetHeader>
        <SheetTitle>Chi tiết booking #{selection.id}</SheetTitle>
        <SheetDescription>Dữ liệu hiện tại từ server · giờ Asia/Ho_Chi_Minh (UTC+07)</SheetDescription>
      </SheetHeader>
      <div className="flex flex-col gap-5 px-4 pb-6 min-w-0">
        {state.loading && <p role="status">Đang tải chi tiết...</p>}
        <BookingManagementError error={state.error} />
        <BookingManagementError error={failure} />
        {notice && <p role="status" className="text-sm break-words">{notice}</p>}
        <Button variant="outline" disabled={busy || state.loading} onClick={() => { setRetry((value) => value + 1); onRefresh(); }}>Kiểm tra lại trạng thái</Button>
        {booking && <>
          <section className="rounded-lg border p-3 space-y-2">
            <h3 className="font-mono font-semibold break-all">{booking.code}</h3><StateBadge status={booking.status} />
            <p>User #{booking.userId} · {booking.type}</p>
            <p className="text-xs text-muted-foreground">DTO không cung cấp tên, số điện thoại hay email người đặt.</p>
            <p className="text-xs">Tạo: {bookingTimestamp(booking.createdAt)}</p>
            {booking.expiresAt && <p className="text-xs">Hạn giữ chỗ: {bookingTimestamp(booking.expiresAt)}</p>}
          </section>
          <section className="space-y-2" aria-label="Chi tiết sân và tiền">
            <h3 className="text-xs font-semibold uppercase text-muted-foreground">Chi tiết đặt sân</h3>
            <div className="rounded-lg border divide-y">{booking.slots.map((slot, index) => <div key={index} className="flex justify-between gap-3 px-3 py-2 text-sm">
              <div className="min-w-0"><p className="font-medium break-words">{slot.courtName} (#{slot.courtId})</p><p className="font-mono text-xs">{booking.date} · {slot.startTime}–{slot.endTime}</p><p className="text-xs">Slot #{slot.timeSlotId}</p></div><span className="font-mono shrink-0">{bookingMoney(slot.unitPrice)}</span>
            </div>)}
              <div className="bg-muted/50 p-3 text-sm space-y-1">
                <div className="flex justify-between"><span>Trước voucher</span><span>{bookingMoney(booking.subtotal)}</span></div>
                <div className="flex justify-between"><span>Giảm giá {booking.voucherCode || ''}</span><span>{bookingMoney(booking.discount)}</span></div>
                <div className="flex justify-between font-semibold"><span>Sau voucher</span><span>{bookingMoney(booking.total)}</span></div>
              </div>
            </div>
            {booking.note && <p className="text-sm whitespace-pre-wrap break-words">Ghi chú: {booking.note}</p>}
          </section>
          <section className="text-sm space-y-2">
            <h3 className="text-xs font-semibold uppercase text-muted-foreground">Thanh toán / hoàn tiền</h3>
            <p className="text-muted-foreground">BookingResponse chưa có trạng thái payment, số thực trả, khoản hoàn hoặc mã giao dịch. Không suy ra đã thanh toán từ trạng thái booking.</p>
            <p className="text-muted-foreground">Phía sân hủy trước giờ chơi: server hoàn 100% số thực trả nếu đủ điều kiện hoàn MOCK. Booking chưa trả không có khoản hoàn. UI chưa có API quote cho Owner.</p>
          </section>
          {booking.cancellationSource && <section className="text-sm space-y-1" aria-label="Thông tin hủy">
            <h3 className="font-semibold">Thông tin hủy đã lưu</h3><p>Nguồn: {booking.cancellationSource} · Người hủy #{booking.cancelledBy}</p>
            <p>{bookingTimestamp(booking.cancelledAt)}</p><p className="whitespace-pre-wrap break-words">{booking.cancellationReason}</p>
          </section>}
          <p className="text-xs text-muted-foreground">API chưa cung cấp lịch sử đầy đủ các lần thay đổi trạng thái.</p>
          <Separator />
          <p className="text-xs text-muted-foreground">{actions.explanation} Thời gian UI dùng đồng hồ thiết bị; server quyết định cuối cùng.</p>
          {blocked && <p className="text-sm">Thao tác đang khóa. Dùng “Kiểm tra lại trạng thái” để lấy dữ liệu mới trước khi tiếp tục.</p>}
          <div className="flex flex-wrap gap-2">
            <Button disabled={busy || blocked || !actions.complete} onClick={() => { setReason(''); setAction('complete'); }}>Hoàn tất booking</Button>
            <Button variant="destructive" disabled={busy || blocked || !actions.cancel} onClick={() => { setReason(''); setAction('cancel'); }}>Hủy phía sân</Button>
          </div>
        </>}
      </div>
      <Dialog open={Boolean(action)} onOpenChange={(open) => { if (!open && !inFlight.current) setAction(null); }}>
        <DialogContent showCloseButton={!busy} className="sm:max-w-md max-h-[calc(100dvh-2rem)] overflow-y-auto">
          <DialogHeader><DialogTitle>{action === 'complete' ? 'Xác nhận hoàn tất booking' : 'Xác nhận hủy phía sân'}</DialogTitle>
            <DialogDescription>{action === 'complete' ? 'Chỉ hoàn tất CONFIRMED đã hết giờ chơi và có payment COMPLETED. Server kiểm tra lại trước khi lưu.' : 'Hủy toàn bộ booking trước giờ chơi. Nếu đã trả và đủ điều kiện MOCK, server hoàn 100% số thực trả sau voucher.'}</DialogDescription></DialogHeader>
          <form onSubmit={mutate} className="min-w-0 space-y-4">
            {action === 'cancel' && <div className="space-y-2"><label htmlFor="court-cancel-reason" className="text-sm font-medium">Lý do hủy (bắt buộc)</label>
              <Textarea id="court-cancel-reason" rows={4} className="max-h-48 min-w-0 [field-sizing:fixed]" required maxLength={500} disabled={busy} value={reason} onChange={(event) => setReason(event.target.value)} />
              <p className="text-xs text-right text-muted-foreground">{reason.length}/500</p>
            </div>}
            <div className="flex flex-wrap justify-end gap-2">
              <Button type="button" variant="outline" disabled={busy} onClick={() => setAction(null)}>Quay lại</Button>
              <Button type="submit" disabled={busy || blocked || (action === 'cancel' && (!reason.trim() || reason.length > 500))}>{busy ? 'Đang lưu...' : 'Xác nhận lưu'}</Button>
            </div>
          </form>
        </DialogContent>
      </Dialog>
    </SheetContent>
  </Sheet>;
}
