import { useEffect, useRef, useState } from 'react';
import { CalendarDays, ChevronLeft, ChevronRight, CircleAlert, Clock3, Eye, ReceiptText, RefreshCw, Search, UserRound } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { formatVietnamTimestamp } from '@/services/vietnam-time';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogFooter,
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

const bookingDate = (value) => value ? formatVietnamTimestamp(value + 'T00:00:00+07:00', 'date') : '—';
const REFUND_LABELS = {
  NEEDS_DETAILS: 'Chờ thông tin nhận tiền',
  PENDING: 'Chờ hoàn tiền',
  PROCESSING: 'Đang xử lý hoàn tiền',
  RECONCILING: 'Chờ đối soát chuyển khoản',
  REFUNDED: 'Đã hoàn tiền',
};
const TERMINAL_STATES = new Set(['COMPLETED', 'CANCELLED', 'EXPIRED']);
const BOOKING_TYPES = { PRIVATE: 'Đặt sân cá nhân', OPEN_PLAY: 'Open Play' };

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
    <div className="min-w-0">
      <div className="booking-ops-toolbar">
        <div className="relative min-w-0">
          <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true" />
          <Input value={query} onChange={(event) => setQuery(event.target.value)}
            placeholder="Mã lượt đặt, mã khách, tên sân…" className="w-full bg-card pl-9"
            aria-label="Tìm phiếu đặt" />
        </div>
        <NativeSearchableSelect aria-label="Trạng thái lượt đặt" value={filter}
          onChange={(event) => setFilter(event.target.value)}>
          <option value="all">Tất cả trạng thái</option>
          {Object.entries(bookingStates).map(([status, meta]) => (
            <option value={status} key={status}>{meta.label}</option>
          ))}
        </NativeSearchableSelect>
        <Button variant="outline" disabled={loading} onClick={onRefresh}>
          <RefreshCw aria-hidden="true" /> Tải lại <span className="sr-only">danh sách</span>
        </Button>
      </div>
      {!loading && !error && (
        <p className="booking-ops-result-count">{visible.length} lượt đặt trong trang đang xem</p>
      )}
      {error ? (
        <div className="booking-ops-list-state">
          <CircleAlert aria-hidden="true" />
          <strong>Không tải được danh sách</strong>
          <BookingManagementError error={error} />
          <Button type="button" variant="outline" onClick={onRefresh}>Thử lại</Button>
        </div>
      ) : loading ? (
        <div role="status" className="booking-ops-skeletons">
          <span className="sr-only">Đang tải lượt đặt…</span>
          {[1, 2, 3, 4].map((item) => <Skeleton aria-hidden="true" key={item} className="h-12 w-full" />)}
        </div>
      ) : !visible.length ? (
        <div className="booking-ops-list-state">
          <CalendarDays aria-hidden="true" />
          <strong>{rows.length ? 'Không có lượt đặt phù hợp' : 'Chưa có lượt đặt'}</strong>
          <p>{rows.length ? 'Thử đổi từ khóa hoặc trạng thái trong trang hiện tại.' : 'Các lượt đặt thuộc phạm vi của bạn sẽ xuất hiện tại đây.'}</p>
          {rows.length > 0 && <Button variant="outline" onClick={() => { setQuery(''); setFilter('all'); }}>Xóa bộ lọc</Button>}
        </div>
      ) : (
        <Table role="table" className="booking-ops-table">
          <TableHeader role="rowgroup">
            <TableRow role="row">
              <TableHead scope="col">Mã lượt đặt</TableHead>
              <TableHead scope="col">Khách hàng</TableHead>
              <TableHead scope="col">Sân và giờ chơi</TableHead>
              <TableHead scope="col">Ngày chơi</TableHead>
              <TableHead scope="col" className="text-right">Tổng tiền</TableHead>
              <TableHead scope="col">Trạng thái</TableHead>
              <TableHead scope="col">Tạo lúc</TableHead>
              <TableHead scope="col"><span className="sr-only">Thao tác</span></TableHead>
            </TableRow>
          </TableHeader>
          <TableBody role="rowgroup">
            {visible.map((booking) => (
              <TableRow role="row" key={booking.id} className="cursor-pointer"
                onClick={(event) => openDetails(booking, event.currentTarget.querySelector('button'))}>
                <TableCell role="cell" data-cell="code">
                  <span className="font-semibold break-all">{booking.code}</span>
                </TableCell>
                <TableCell role="cell" data-cell="customer" data-label="Khách hàng">
                  {booking.userId == null ? '—' : 'Khách #' + booking.userId}
                </TableCell>
                <TableCell role="cell" data-cell="court" data-label="Sân và giờ chơi">
                  <BookingTimeSummary slots={booking.slots} />
                </TableCell>
                <TableCell role="cell" data-cell="date" data-label="Ngày chơi">{bookingDate(booking.date)}</TableCell>
                <TableCell role="cell" data-cell="total" data-label="Tổng tiền" className="text-right">
                  <span className="font-semibold tabular-nums">{bookingMoney(booking.total)}</span>
                  {booking.discount > 0 && <p className="text-xs text-muted-foreground">Giảm {bookingMoney(booking.discount)}</p>}
                </TableCell>
                <TableCell role="cell" data-cell="status"><StateBadge status={booking.status} /></TableCell>
                <TableCell role="cell" data-cell="created" data-label="Tạo lúc" className="text-xs text-muted-foreground">
                  {bookingTimestamp(booking.createdAt)}
                </TableCell>
                <TableCell role="cell" data-cell="actions">
                  <Button size="sm" variant="ghost" type="button" aria-haspopup="dialog"
                    aria-label={'Xem booking ' + booking.code} onClick={(event) => {
                      event.stopPropagation();
                      openDetails(booking, event.currentTarget);
                    }}>
                    <Eye aria-hidden="true" /> Xem chi tiết
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
      <nav className="booking-ops-pager" aria-label="Phân trang lượt đặt">
        <p>
          <strong>Trang {page + 1}/{Math.max(result?.totalPages || 0, 1)}</strong>
          {result && <span> · {result.totalElements} lượt đặt trong phạm vi</span>}
        </p>
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" size="sm" disabled={loading || page === 0} onClick={() => {
            setSelection(null);
            onPage(page - 1);
          }}><ChevronLeft aria-hidden="true" /> Trang trước</Button>
          <Button variant="outline" size="sm" disabled={loading || !result || result.last || page + 1 >= result.totalPages}
            onClick={() => {
              setSelection(null);
              onPage(page + 1);
            }}>Trang sau <ChevronRight aria-hidden="true" /></Button>
        </div>
      </nav>
      {selection && (
        <BookingDetails key={selection.id + ':' + selection.scope} selection={selection}
          openerRef={detailOpener} onClose={() => setSelection(null)} onRefresh={onRefresh} />
      )}
    </div>
  );
}

function BookingDetails({ selection, openerRef, onClose, onRefresh }) {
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
            ? 'Đã cập nhật trạng thái: ' + bookingState(current.booking.status).label + '.'
            : 'Trạng thái lượt đặt đã thay đổi. Vui lòng kiểm tra lại.',
        );
      }
    } catch (error) {
      if (mounted.current) {
        setFailure(error);
        setNotice(
          accepted
            ? 'Đã gửi thao tác thành công. Vui lòng kiểm tra lại để xác nhận trạng thái.'
            : 'Chưa xác nhận được kết quả. Vui lòng kiểm tra lại trạng thái.',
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
  const refresh = () => {
    setRetry((value) => value + 1);
    onRefresh();
  };
  const actionButton = useRef(null);
  function confirmAction(next, event) {
    actionButton.current = event.currentTarget;
    setReason('');
    setAction(next);
  }

  return (
    <Dialog open onOpenChange={(open, details) => {
      if (!open && inFlight.current) details?.cancel?.();
      else if (!open) onClose();
    }}>
      <DialogContent finalFocus={openerRef} showCloseButton={!busy} className="booking-ops-dialog sm:max-w-[46rem]">
        <DialogHeader>
          <DialogTitle>Chi tiết đặt sân · {booking?.code || '#' + selection.id}</DialogTitle>
          <DialogDescription>Xem thông tin và xử lý lượt đặt. Thời gian hiển thị theo giờ Việt Nam.</DialogDescription>
        </DialogHeader>
        <div className="grid gap-4">
          {state.loading && <p role="status" className="booking-ops-notice">Đang tải chi tiết…</p>}
          <BookingManagementError error={state.error} />
          <BookingManagementError error={failure} />
          {notice && <p role="status" className="booking-ops-notice">{notice}</p>}
          {blocked && (state.error || failure || actions.complete || actions.cancel) && (
            <p className="booking-ops-notice">Vui lòng kiểm tra lại trạng thái trước khi tiếp tục thao tác.</p>
          )}
          {booking && (
            <>
              <div className="booking-ops-detail-grid">
                <section className="booking-ops-block" aria-label="Thông tin lượt đặt">
                  <h3><CalendarDays aria-hidden="true" className="size-4" /> Lượt đặt <StateBadge status={booking.status} /></h3>
                  <dl className="booking-ops-facts">
                    <div>
                      <dt>Loại đặt sân</dt>
                      <dd>{booking.bookingGroupId != null ? 'Đặt sân cố định' : BOOKING_TYPES[booking.type] ?? 'Chưa xác định'}</dd>
                    </div>
                    <div><dt>Ngày chơi</dt><dd>{bookingDate(booking.date)}</dd></div>
                    <div><dt>Tạo lúc</dt><dd>{bookingTimestamp(booking.createdAt)}</dd></div>
                    {booking.expiresAt && <div><dt>Hạn giữ chỗ</dt><dd>{bookingTimestamp(booking.expiresAt)}</dd></div>}
                    {booking.bookingGroupId && <div><dt>Nhóm cố định</dt><dd>#{booking.bookingGroupId}</dd></div>}
                  </dl>
                </section>
                <section className="booking-ops-block" aria-label="Thông tin khách hàng">
                  <h3><UserRound aria-hidden="true" className="size-4" /> Khách hàng</h3>
                  {booking.userId != null ? <p>Mã khách hàng <strong>#{booking.userId}</strong></p> : (
                    <p className="text-muted-foreground">Chưa có thông tin khách hàng.</p>
                  )}
                </section>
                <section className="booking-ops-block" aria-label="Khung giờ đã đặt">
                  <h3><Clock3 aria-hidden="true" className="size-4" /> Khung giờ đã đặt</h3>
                  {booking.slots.length ? (
                    <ul className="divide-y">
                      {booking.slots.map((slot) => (
                        <li key={slot.courtId + ':' + slot.timeSlotId} className="flex flex-wrap justify-between gap-2 py-2">
                          <div className="min-w-0">
                            <p className="font-medium break-words">{slot.courtName}</p>
                            <p className="tabular-nums text-muted-foreground">{slot.startTime.slice(0, 5)}–{slot.endTime.slice(0, 5)}</p>
                          </div>
                          <span className="tabular-nums">{bookingMoney(slot.unitPrice)}</span>
                        </li>
                      ))}
                    </ul>
                  ) : <p className="text-muted-foreground">Chưa có khung giờ.</p>}
                </section>
                <section className="booking-ops-block" aria-label="Chi phí đặt sân">
                  <h3><ReceiptText aria-hidden="true" className="size-4" /> Chi phí đặt sân</h3>
                  <dl className="booking-ops-totals">
                    <div><dt>Tiền sân</dt><dd>{bookingMoney(booking.subtotal)}</dd></div>
                    <div><dt>Giảm giá {booking.voucherCode && '· ' + booking.voucherCode}</dt><dd>{bookingMoney(booking.discount)}</dd></div>
                    <div><dt>Tổng tiền đặt sân</dt><dd>{bookingMoney(booking.total)}</dd></div>
                  </dl>
                </section>
              </div>
              {booking.note && (
                <section className="booking-ops-block">
                  <h3>Ghi chú lượt đặt</h3>
                  <p className="whitespace-pre-wrap break-words">{booking.note}</p>
                </section>
              )}
              {(booking.cancellationSource || REFUND_LABELS[booking.refundStatus]) && (
                <section className="booking-ops-block" aria-label="Hủy và hoàn tiền">
                  <h3>Hủy và hoàn tiền</h3>
                  <dl className="booking-ops-facts">
                    {booking.cancellationSource && <div><dt>Bên hủy</dt><dd>{booking.cancellationSource === 'COURT' ? 'Phía sân' : 'Khách hàng'}</dd></div>}
                    {booking.cancelledBy != null && <div><dt>Mã người hủy</dt><dd>#{booking.cancelledBy}</dd></div>}
                    {booking.cancelledAt && <div><dt>Thời điểm hủy</dt><dd>{bookingTimestamp(booking.cancelledAt)}</dd></div>}
                    {booking.cancellationReason && <div><dt>Lý do</dt><dd className="whitespace-pre-wrap">{booking.cancellationReason}</dd></div>}
                    {REFUND_LABELS[booking.refundStatus] && <div><dt>Yêu cầu hoàn tiền</dt><dd>{REFUND_LABELS[booking.refundStatus]}</dd></div>}
                  </dl>
                </section>
              )}
              {booking.status === 'COMPLETED' && (
                <p className="booking-ops-notice">Lượt đặt sân đã hoàn thành. Khách hàng có thể viết đánh giá nếu đáp ứng đủ điều kiện.</p>
              )}
              {actions.explanation && <p className="booking-ops-notice">{actions.explanation}</p>}
            </>
          )}
        </div>
        <DialogFooter>
          <Button type="button" variant="outline" disabled={busy} onClick={onClose}>Đóng</Button>
          <Button type="button" variant="outline" disabled={busy || state.loading} onClick={refresh}>
            <RefreshCw aria-hidden="true" /> Kiểm tra lại trạng thái
          </Button>
          {booking && !TERMINAL_STATES.has(booking.status) && (
            <>
              <Button variant="outline" className="text-destructive" disabled={busy || blocked || !actions.cancel}
                onClick={(event) => confirmAction('cancel', event)}>Hủy phía sân</Button>
              <Button disabled={busy || blocked || !actions.complete}
                onClick={(event) => confirmAction('complete', event)}>Hoàn tất đặt sân</Button>
            </>
          )}
        </DialogFooter>
        <Dialog open={Boolean(action)} onOpenChange={(open, details) => {
          if (!open && inFlight.current) details?.cancel?.();
          else if (!open) setAction(null);
        }}>
          <DialogContent finalFocus={actionButton} showCloseButton={!busy} className="booking-ops-dialog sm:max-w-md">
            <DialogHeader>
              <DialogTitle>{action === 'complete' ? 'Xác nhận hoàn tất đặt sân' : 'Xác nhận hủy phía sân'}</DialogTitle>
              <DialogDescription>
                {action === 'complete'
                  ? 'Hệ thống kiểm tra lại thời gian chơi và thanh toán trước khi hoàn tất lượt đặt.'
                  : 'Thao tác này hủy toàn bộ lượt đặt. Với lượt đã thanh toán qua PayOS và đủ điều kiện, hệ thống sẽ tạo yêu cầu hoàn tiền theo chính sách để xử lý và đối soát.'}
              </DialogDescription>
            </DialogHeader>
            <form id="booking-action-confirm" onSubmit={mutate}>
              {action === 'cancel' && (
                <div className="grid gap-2">
                  <label htmlFor="court-cancel-reason" className="font-medium">Lý do hủy (bắt buộc)</label>
                  <Textarea id="court-cancel-reason" rows={4} className="max-h-40 min-w-0 [field-sizing:fixed]"
                    required maxLength={500} disabled={busy} value={reason} onChange={(event) => setReason(event.target.value)} />
                  <p className="text-right text-xs text-muted-foreground">{reason.length}/500</p>
                </div>
              )}
            </form>
            <DialogFooter>
              <Button type="button" variant="outline" disabled={busy} onClick={() => setAction(null)}>Quay lại</Button>
              <Button type="submit" form="booking-action-confirm"
                variant={action === 'cancel' ? 'destructive' : 'default'}
                disabled={busy || blocked || (action === 'cancel' && (!reason.trim() || reason.length > 500))}>
                {busy ? 'Đang lưu…' : 'Xác nhận lưu'}
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      </DialogContent>
    </Dialog>
  );
}
