import { useEffect, useRef, useState } from 'react';
import { Eye, Search } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { Avatar, AvatarFallback } from '@/components/ui/avatar';
import { Separator } from '@/components/ui/separator';
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { StatusBadge } from '@/components/shared';
import { timeMinutes } from '@/admin/components/schedule/schedule-grid-utils.mjs';
import { selectionRanges } from '@/user/components/court-schedule-view.mjs';
import { BookingManagementError } from './booking-error';
import {
  adminBookingApi,
  bookingAccess,
  bookingActions,
  bookingMoney,
  bookingState,
  bookingStates,
  bookingTimestamp,
  mapManagedBooking,
} from '@/services/adminBookingService';

function StateBadge({ status }) {
  const meta = bookingState(status);
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

function BookingTimeSummary({ slots }) {
  const court = slots[0];
  if (!court) return <span className="text-muted-foreground">Chưa có lịch</span>;
  if (slots.some((slot) => slot.courtId !== court.courtId)) {
    return <span className="text-muted-foreground">Xem lịch trong chi tiết</span>;
  }
  const ranges = selectionRanges(slots);
  const minutes = slots.reduce(
    (sum, slot) => sum + timeMinutes(slot.endTime) - timeMinutes(slot.startTime),
    0,
  );
  const duration = [
    Math.floor(minutes / 60) ? Math.floor(minutes / 60) + ' giờ' : '',
    minutes % 60 ? (minutes % 60) + ' phút' : '',
  ]
    .filter(Boolean)
    .join(' ');
  return (
    <div className="max-w-52 space-y-0.5 whitespace-normal">
      <span className="line-clamp-1 font-semibold [overflow-wrap:anywhere]" title={court.courtName}>
        {court.courtName}
      </span>
      <p className="line-clamp-2 font-medium tabular-nums text-primary" title={ranges}>
        {ranges}
      </p>
      {duration && <p className="text-xs text-muted-foreground">{duration}</p>}
    </div>
  );
}

export function BookingsTable({ rows, result, loading, error, access, page, onPage, onRefresh }) {
  const [filter, setFilter] = useState('all');
  const [query, setQuery] = useState('');
  const [selection, setSelection] = useState(null);
  const detailOpener = useRef(null);

  function openDetails(booking, opener) {
    detailOpener.current = opener;
    setSelection({ id: booking.id, scope: access.scope });
  }
  const normalized = query.trim().toLocaleLowerCase('vi-VN');
  const visible = rows.filter(
    (booking) =>
      (filter === 'all' || booking.status === filter) &&
      [
        booking.code,
        booking.id,
        booking.userId,
        ...booking.slots.map((slot) => slot.courtName),
      ].some((value) =>
        String(value ?? '')
          .toLocaleLowerCase('vi-VN')
          .includes(normalized),
      ),
  );
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
        <Tabs value={filter} onValueChange={setFilter} className="min-w-0 overflow-x-auto">
          <TabsList className="h-9">
            {[
              ['all', 'Tất cả'],
              ...Object.entries(bookingStates).map(([value, meta]) => [value, meta.label]),
            ].map(([value, label]) => (
              <TabsTrigger key={value} value={value} className="gap-1.5 px-2.5">
                {label}
                <span className="rounded bg-background/80 px-1 font-mono text-[10px] text-muted-foreground">
                  {value === 'all'
                    ? rows.length
                    : rows.filter((row) => row.status === value).length}
                </span>
              </TabsTrigger>
            ))}
          </TabsList>
        </Tabs>
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative min-w-0 flex-1">
            <Search className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Mã phiếu, ID khách, tên sân..."
              className="h-9 w-full bg-card pl-8 sm:w-64"
              aria-label="Tìm phiếu đặt"
            />
          </div>
          <Button variant="outline" disabled={loading} onClick={onRefresh}>
            Tải lại danh sách
          </Button>
        </div>
      </div>
      <p className="text-xs text-muted-foreground">
        {visible.length} lượt đặt trong trang đang xem
      </p>
      <Card>
        <CardContent className="min-w-0 p-0">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="pl-4">Mã phiếu</TableHead>
                <TableHead>Người đặt</TableHead>
                <TableHead>Sân và giờ chơi</TableHead>
                <TableHead>Ngày chơi</TableHead>
                <TableHead className="text-right">Sau voucher</TableHead>
                <TableHead>Trạng thái</TableHead>
                <TableHead className="pr-4 text-right">Tạo lúc</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {loading ? (
                <TableRow>
                  <TableCell colSpan={7} className="p-8 text-center">
                    <p role="status">Đang tải booking...</p>
                  </TableCell>
                </TableRow>
              ) : error ? (
                <TableRow>
                  <TableCell colSpan={7} className="p-8 text-center">
                    Không tải được danh sách. Hãy thử tải lại.
                  </TableCell>
                </TableRow>
              ) : (
                visible.map((booking) => (
                  <TableRow
                    key={booking.id}
                    className="cursor-pointer"
                    onClick={(event) =>
                      openDetails(booking, event.currentTarget.querySelector('button'))
                    }
                  >
                    <TableCell className="pl-4">
                      <p
                        className="max-w-40 truncate font-mono text-xs font-semibold sm:max-w-52"
                        title={booking.code}
                      >
                        {booking.code}
                      </p>
                      <button
                        type="button"
                        className="mt-0.5 inline-flex items-center gap-1 rounded py-1 text-xs font-semibold text-primary underline-offset-4 hover:underline focus-visible:outline-2 focus-visible:outline-ring"
                        onClick={(event) => {
                          event.stopPropagation();
                          openDetails(booking, event.currentTarget);
                        }}
                        aria-haspopup="dialog"
                        aria-label={'Xem booking ' + booking.code}
                      >
                        <Eye size={13} aria-hidden="true" />
                        Xem chi tiết
                      </button>
                    </TableCell>
                    <TableCell>
                      <div className="flex items-center gap-2">
                        <Avatar className="size-7">
                          <AvatarFallback className="bg-accent text-[10px] text-accent-foreground">
                            #{booking.userId}
                          </AvatarFallback>
                        </Avatar>
                        <span>User #{booking.userId}</span>
                      </div>
                    </TableCell>
                    <TableCell>
                      <BookingTimeSummary slots={booking.slots} />
                    </TableCell>
                    <TableCell className="font-mono">{booking.date}</TableCell>
                    <TableCell className="text-right font-mono">
                      <span className="font-semibold">{bookingMoney(booking.total)}</span>
                      <p className="text-xs text-muted-foreground">
                        Giảm: {bookingMoney(booking.discount)}
                      </p>
                    </TableCell>
                    <TableCell>
                      <StateBadge status={booking.status} />
                    </TableCell>
                    <TableCell className="pr-4 text-right font-mono text-xs text-muted-foreground">
                      {bookingTimestamp(booking.createdAt)}
                    </TableCell>
                  </TableRow>
                ))
              )}
              {!loading && !error && visible.length === 0 && (
                <TableRow>
                  <TableCell colSpan={7} className="py-10 text-center text-muted-foreground">
                    {rows.length
                      ? 'Không có phiếu phù hợp trong trang này.'
                      : 'Chưa có booking trong trang/phạm vi này.'}
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </CardContent>
      </Card>
      <div className="flex flex-wrap items-center gap-3 text-sm">
        <Button
          variant="outline"
          disabled={loading || page === 0}
          onClick={() => {
            setSelection(null);
            onPage(page - 1);
          }}
        >
          Trang trước
        </Button>
        <span>
          Trang {page + 1}/{Math.max(result?.totalPages || 0, 1)}{" · "}
          {result ? result.totalElements + ' booking trong phạm vi' : 'Chưa có dữ liệu tổng'}
        </span>
        <Button
          variant="outline"
          disabled={loading || !result || result.last || page + 1 >= result.totalPages}
          onClick={() => {
            setSelection(null);
            onPage(page + 1);
          }}
        >
          Trang sau
        </Button>
      </div>
      {selection && (
        <BookingSheet
          key={selection.id + ':' + selection.scope}
          selection={selection}
          openerRef={detailOpener}
          onClose={() => setSelection(null)}
          onRefresh={onRefresh}
        />
      )}
    </div>
  );
}

function BookingSheet({ selection, openerRef, onClose, onRefresh }) {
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
    return () => {
      mounted.current = false;
      clearInterval(timer);
    };
  }, []);
  async function readCurrent() {
    const profile = await adminBookingApi.profile();
    const access = bookingAccess(profile);
    if (access.scope !== selection.scope) throw { response: { status: 403 } };


    const booking = mapManagedBooking(await adminBookingApi.detail(selection.id, selection.scope));
    return { booking, access };
  }
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    setFailure(null);
    setNotice('');
    readCurrent()
      .then((current) => {
        if (active) {
          setState(current);
          setBlocked(false);
        }
      })
      .catch((error) => {
        if (active) {
          setState({ error });
          setBlocked(true);
        }
      });
    return () => {
      active = false;
    };
  }, [retry]);
  const booking = state.booking;
  const actions = booking ? bookingActions(booking, state.access, now) : {};
  const mutate = async (event) => {
    event.preventDefault();
    if (
      inFlight.current ||
      blocked ||
      !booking ||
      !state.access.canManage ||
      (action === 'complete' ? !actions.complete : !actions.cancel)
    )
      return;
    if (action === 'cancel' && (!reason.trim() || reason.length > 500)) return;
    inFlight.current = true;
    setBusy(true);
    setBlocked(true);
    setFailure(null);
    setNotice('');
    let accepted = false;
    try {
      if (action === 'complete') await adminBookingApi.complete(booking.id);
      else await adminBookingApi.cancel(booking.id, reason);
      accepted = true;
      const current = await readCurrent();
      if (mounted.current) {
        setState(current);


        setNotice(
          current.booking.status === (action === 'complete' ? 'COMPLETED' : 'CANCELLED')
            ? 'Đã xác minh trạng thái đã lưu trên server: ' + current.booking.status + '.'
            : 'Server đã phản hồi, nhưng trạng thái hiện tại đã thay đổi. Hãy kiểm tra lại.',
        );
      }
    } catch (error) {
      if (mounted.current) {
        setFailure(error);
        setNotice(
          accepted
            ? 'API đã phản hồi thành công nhưng chưa tải lại được trạng thái. Chưa thể xác minh kết quả cuối.'
            : 'Chưa xác minh được kết quả thao tác. Kiểm tra lại trạng thái trước khi thao tác tiếp.',
        );
        if ([401, 403, 404].includes(error.response?.status)) setState({});
      }
    } finally {
      inFlight.current = false;
      if (mounted.current) {
        setBusy(false);
        setAction(null);
        onRefresh();
      }
    }
  };
  return (
    <Sheet
      open
      onOpenChange={(open) => {
        if (!open && !inFlight.current) onClose();
      }}
    >
      <SheetContent
        finalFocus={openerRef}
        showCloseButton={!busy}
        className="flex w-full flex-col gap-0 overflow-y-auto sm:max-w-md"
      >
        <SheetHeader>
          <SheetTitle>Chi tiết booking #{selection.id}</SheetTitle>
          <SheetDescription>
            Dữ liệu hiện tại từ server · giờ Asia/Ho_Chi_Minh (UTC+07)
          </SheetDescription>
        </SheetHeader>
        <div className="flex flex-col gap-5 px-4 pb-6 min-w-0">
          {state.loading && <p role="status">Đang tải chi tiết...</p>}
          <BookingManagementError error={state.error} />
          <BookingManagementError error={failure} />
          {notice && (
            <p role="status" className="text-sm break-words">
              {notice}
            </p>
          )}
          <Button
            variant="outline"
            disabled={busy || state.loading}
            onClick={() => {
              setRetry((value) => value + 1);
              onRefresh();
            }}
          >
            Kiểm tra lại trạng thái
          </Button>
          {booking && (
            <>
              <section className="rounded-lg border p-3 space-y-2">
                <h3 className="font-mono font-semibold break-all">{booking.code}</h3>
                {booking.bookingGroupId && (
                  <span className="text-sm">Nhóm #{booking.bookingGroupId}</span>
                )}
                <StateBadge status={booking.status} />
                <p>
                  User #{booking.userId} · {booking.type}
                </p>
                <p className="text-xs text-muted-foreground">
                  DTO không cung cấp tên, số điện thoại hay email người đặt.
                </p>
                <p className="text-xs">Tạo: {bookingTimestamp(booking.createdAt)}</p>
                {booking.expiresAt && (
                  <p className="text-xs">Hạn giữ chỗ: {bookingTimestamp(booking.expiresAt)}</p>
                )}
              </section>
              <section className="space-y-2" aria-label="Chi tiết sân và tiền">
                <h3 className="text-xs font-semibold uppercase text-muted-foreground">
                  Chi tiết đặt sân
                </h3>
                <div className="rounded-lg border divide-y">
                  {booking.slots.map((slot, index) => (
                    <div key={index} className="flex justify-between gap-3 px-3 py-2 text-sm">
                      <div className="min-w-0">
                        <p className="font-medium break-words">
                          {slot.courtName} (#{slot.courtId})
                        </p>
                        <p className="font-mono text-xs">
                          {booking.date} · {slot.startTime}–{slot.endTime}
                        </p>
                        <p className="text-xs">Slot #{slot.timeSlotId}</p>
                      </div>
                      <span className="font-mono shrink-0">{bookingMoney(slot.unitPrice)}</span>
                    </div>
                  ))}
                  <div className="bg-muted/50 p-3 text-sm space-y-1">
                    <div className="flex justify-between">
                      <span>Trước voucher</span>
                      <span>{bookingMoney(booking.subtotal)}</span>
                    </div>
                    <div className="flex justify-between">
                      <span>Giảm giá {booking.voucherCode || ''}</span>
                      <span>{bookingMoney(booking.discount)}</span>
                    </div>
                    <div className="flex justify-between font-semibold">
                      <span>Sau voucher</span>
                      <span>{bookingMoney(booking.total)}</span>
                    </div>
                  </div>
                </div>
                {booking.note && (
                  <p className="text-sm whitespace-pre-wrap break-words">Ghi chú: {booking.note}</p>
                )}
              </section>
              <section className="text-sm space-y-2">
                <h3 className="text-xs font-semibold uppercase text-muted-foreground">
                  Thanh toán / hoàn tiền
                </h3>
                <p className="text-muted-foreground">
                  BookingResponse chưa có trạng thái payment, số thực trả, khoản hoàn hoặc mã giao
                  dịch. Không suy ra đã thanh toán từ trạng thái booking.
                </p>
                <p className="text-muted-foreground">
                  Phía sân hủy trước giờ chơi: server hoàn 100% số thực trả nếu đủ điều kiện hoàn
                  MOCK. Booking chưa trả không có khoản hoàn. UI chưa có API quote cho Owner.
                </p>
              </section>
              {booking.cancellationSource && (
                <section className="text-sm space-y-1" aria-label="Thông tin hủy">
                  <h3 className="font-semibold">Thông tin hủy đã lưu</h3>
                  <p>
                    Nguồn: {booking.cancellationSource} · Người hủy #{booking.cancelledBy}
                  </p>
                  <p>{bookingTimestamp(booking.cancelledAt)}</p>
                  <p className="whitespace-pre-wrap break-words">{booking.cancellationReason}</p>
                </section>
              )}
              <p className="text-xs text-muted-foreground">
                API chưa cung cấp lịch sử đầy đủ các lần thay đổi trạng thái.
              </p>
              <Separator />
              <p className="text-xs text-muted-foreground">
                {actions.explanation} Thời gian UI dùng đồng hồ thiết bị; server quyết định cuối
                cùng.
              </p>
              {blocked && (
                <p className="text-sm">
                  Thao tác đang khóa. Dùng “Kiểm tra lại trạng thái” để lấy dữ liệu mới trước khi
                  tiếp tục.
                </p>
              )}
              <div className="flex flex-wrap gap-2">
                <Button
                  disabled={busy || blocked || !actions.complete}
                  onClick={() => {
                    setReason('');
                    setAction('complete');
                  }}
                >
                  Hoàn tất booking
                </Button>
                <Button
                  variant="destructive"
                  disabled={busy || blocked || !actions.cancel}
                  onClick={() => {
                    setReason('');
                    setAction('cancel');
                  }}
                >
                  Hủy phía sân
                </Button>
              </div>
            </>
          )}
        </div>
        <Dialog
          open={Boolean(action)}
          onOpenChange={(open) => {
            if (!open && !inFlight.current) setAction(null);
          }}
        >
          <DialogContent
            showCloseButton={!busy}
            className="sm:max-w-md max-h-[calc(100dvh-2rem)] overflow-y-auto"
          >
            <DialogHeader>
              <DialogTitle>
                {action === 'complete' ? 'Xác nhận hoàn tất booking' : 'Xác nhận hủy phía sân'}
              </DialogTitle>
              <DialogDescription>
                {action === 'complete'
                  ? 'Chỉ hoàn tất CONFIRMED đã hết giờ chơi và có payment COMPLETED. Server kiểm tra lại trước khi lưu.'
                  : 'Hủy toàn bộ booking trước giờ chơi. Nếu đã trả và đủ điều kiện MOCK, server hoàn 100% số thực trả sau voucher.'}
              </DialogDescription>
            </DialogHeader>
            <form onSubmit={mutate} className="min-w-0 space-y-4">
              {action === 'cancel' && (
                <div className="space-y-2">
                  <label htmlFor="court-cancel-reason" className="text-sm font-medium">
                    Lý do hủy (bắt buộc)
                  </label>
                  <Textarea
                    id="court-cancel-reason"
                    rows={4}
                    className="max-h-48 min-w-0 [field-sizing:fixed]"
                    required
                    maxLength={500}
                    disabled={busy}
                    value={reason}
                    onChange={(event) => setReason(event.target.value)}
                  />
                  <p className="text-xs text-right text-muted-foreground">{reason.length}/500</p>
                </div>
              )}
              <div className="flex flex-wrap justify-end gap-2">
                <Button
                  type="button"
                  variant="outline"
                  disabled={busy}
                  onClick={() => setAction(null)}
                >
                  Quay lại
                </Button>
                <Button
                  type="submit"
                  disabled={
                    busy ||
                    blocked ||
                    (action === 'cancel' && (!reason.trim() || reason.length > 500))
                  }
                >
                  {busy ? 'Đang lưu...' : 'Xác nhận lưu'}
                </Button>
              </div>
            </form>
          </DialogContent>
        </Dialog>
      </SheetContent>
    </Sheet>
  );
}
