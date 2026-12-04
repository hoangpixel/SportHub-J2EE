import { useEffect, useId, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowUpRight, CalendarDays, ChevronDown, ChevronUp, MapPin, Repeat2 } from 'lucide-react';
import { StatusBadge } from '@/components/shared';
import { Button, buttonVariants } from '@/components/ui/button';
import { BookingCard, BookingError } from '@/user/components/booking-ui';
import { apiError, money } from '@/services/bookingService';
import { recurringApi, recurringCustomerError } from '@/services/recurringBookingService';
import BookingCheckInQr from '@/user/components/booking-check-in-qr';
import { BookingHistoryPagination } from './booking-history-pagination';

const statusLabel = {
  PENDING: 'Chờ thanh toán',
  CONFIRMED: 'Đã xác nhận',
  CANCELLED: 'Đã hủy',
  EXPIRED: 'Hết hạn',
  COMPLETED: 'Hoàn thành',
};
const statusTone = {
  PENDING: 'warning',
  CONFIRMED: 'success',
  CANCELLED: 'destructive',
  EXPIRED: 'neutral',
  COMPLETED: 'success',
};

const dateLabel = (value) => value?.split('-').reverse().join('/');

export function RecurringGroups({ scope = 'customer', courtId, reviewed, keyword = '' }) {
  const [page, setPage] = useState(0);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const customer = scope === 'customer';
  useEffect(() => {
    let active = true;
    setResult(null);
    setError('');
    const load =
      scope === 'owner'
        ? recurringApi.owned(courtId, page)
        : scope === 'admin'
          ? recurringApi.admin(page)
          : recurringApi.mine(page, keyword);
    load
      .then((value) => {
        if (active) setResult(value);
      })
      .catch((failure) => {
        if (active)
          setError(
            customer
              ? recurringCustomerError(
                  failure,
                  'Chưa tải được lịch đặt cố định. Hãy bấm Cập nhật để thử lại.',
                )
              : apiError(failure),
          );
      });
    return () => {
      active = false;
    };
  }, [scope, courtId, page, keyword, customer, revision]);

  return (
    <section
      className={customer ? 'mb-recurring-results' : 'space-y-3'}
      aria-label={customer ? 'Lịch cố định đã đặt' : undefined}
    >
      {customer && (
        <div className="mb-results">
          <h2>Lịch cố định đã đặt</h2>
          {result && <span>{result.totalElements} nhóm</span>}
        </div>
      )}
      <BookingError message={error} />
      {!result && !error && (
        <p role="status" className={customer ? 'mb-empty' : undefined}>
          Đang tải lịch đặt cố định…
        </p>
      )}
      {result?.content.length === 0 &&
        (customer ? (
          <div className="mb-empty">
            <Repeat2 size={30} aria-hidden="true" />
            <h3>{keyword ? 'Không tìm thấy nhóm phù hợp' : 'Chưa có nhóm đặt sân cố định'}</h3>
            <p>
              {keyword
                ? 'Thử tìm bằng mã nhóm, tên sân hoặc tên cơ sở khác.'
                : 'Nhóm sẽ xuất hiện tại đây sau khi bạn đồng ý đề nghị của chủ sân.'}
            </p>
            {!keyword && (
              <Link
                className={buttonVariants({ variant: 'outline' })}
                to="/my-bookings?tab=recurring&view=requests"
              >
                Xem yêu cầu và đề nghị
              </Link>
            )}
          </div>
        ) : (
          <p>Chưa có lịch đặt cố định.</p>
        ))}
      {customer ? (
        <>
          {!!result?.content.length && (
            <ul className="mb-list">
              {result.content.map((group) => (
                <li key={group.id}>
                  <Group group={group} scope={scope} reviewed={reviewed} />
                </li>
              ))}
            </ul>
          )}
          <BookingHistoryPagination
            page={page}
            result={result}
            disabled={!result && !error}
            onPageChange={setPage}
            onRefresh={() => setRevision((value) => value + 1)}
          />
        </>
      ) : (
        result?.content.map((group) => (
          <Group key={group.id} group={group} scope={scope} reviewed={reviewed} />
        ))
      )}
      {!customer && result?.totalPages > 1 && (
        <div className="flex items-center gap-3">
          <Button
            variant="outline"
            disabled={page === 0}
            onClick={() => setPage((value) => value - 1)}
          >
            Trang trước
          </Button>
          <span>
            {page + 1} / {result.totalPages}
          </span>
          <Button
            variant="outline"
            disabled={page + 1 >= result.totalPages}
            onClick={() => setPage((value) => value + 1)}
          >
            Trang sau
          </Button>
        </div>
      )}
    </section>
  );
}

function Group({ group, scope, reviewed }) {
  const sessionsId = useId();
  const [open, setOpen] = useState(false);
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState('');
  useEffect(() => {
    if (!open) return;
    let active = true;
    setDetail(null);
    setError('');
    const load =
      scope === 'admin'
        ? recurringApi.adminDetail(group.id)
        : scope === 'owner'
          ? recurringApi.ownerDetail(group.courtId, group.id)
          : recurringApi.detail(group.id);
    load
      .then((value) => {
        if (active) setDetail(value);
      })
      .catch((failure) => {
        if (active) setError(apiError(failure));
      });
    return () => {
      active = false;
    };
  }, [group.courtId, group.id, open, scope]);
  const current = detail?.group ?? group;
  const customer = scope === 'customer';
  const sessions = open && (
    <div id={sessionsId}>
      <BookingError message={error} />
      {!detail && !error && <p role="status">Đang tải các buổi…</p>}
      {detail && (
        <ul
          className="mb-recurring-sessions divide-y"
          aria-label="Các buổi trong nhóm"
          tabIndex={detail.sessions.length > 5 ? 0 : undefined}
        >
          {detail.sessions.map((booking) => (
            <li
              key={booking.id}
              className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 py-2.5 text-sm"
            >
              <span>
                {dateLabel(booking.bookingDate)} · {booking.details[0]?.startTime.slice(0, 5)}{" – "}
                {booking.details.at(-1)?.endTime.slice(0, 5)}
              </span>
              <span>
                {money(booking.totalAmount)} · {statusLabel[booking.status]}
              </span>
              {customer && booking.status === 'CONFIRMED' && (
                <BookingCheckInQr bookingId={booking.id} />
              )}
              {customer &&
                booking.status === 'COMPLETED' &&
                reviewed &&
                (reviewed.has(String(booking.id)) ? (
                  <Link
                    className="font-medium text-primary"
                    to={'/review-court?bookingId=' + booking.id}
                  >
                    Xem đánh giá
                  </Link>
                ) : (
                  <Link
                    className="font-medium text-primary"
                    to={'/review-court/write?bookingId=' + booking.id + '&courtId=' + group.courtId}
                  >
                    Đánh giá
                  </Link>
                ))}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
  if (customer)
    return (
      <article className="mb-booking-card mb-recurring-card">
        <div className="mb-recurring-months">
          <Repeat2 size={20} aria-hidden="true" />
          <strong>{group.months} tháng</strong>
        </div>
        <div className="mb-booking-content">
          <div className="mb-card-top">
            <span className="mb-recurring-label">Lịch cố định</span>
            <StatusBadge tone={statusTone[current.status] ?? 'neutral'}>
              {statusLabel[current.status] ?? current.status}
            </StatusBadge>
          </div>
          <h3>{group.courtName}</h3>
          {group.venueName && (
            <p className="mb-venue">
              <MapPin size={14} aria-hidden="true" />
              {group.venueName}
            </p>
          )}
          <p className="mb-time">
            <CalendarDays size={14} aria-hidden="true" />
            {dateLabel(group.startDate)} – {dateLabel(group.endDate)}
          </p>
          <p className="mb-code">Mã nhóm #{group.id}</p>
        </div>
        <div className="mb-booking-action mb-recurring-action">
          <div className="mb-price">
            <span>Tổng tiền của nhóm</span>
            <strong>{money(group.totalAmount)}</strong>
          </div>
          <Link className="mb-view-play" to={'/payment?bookingGroupId=' + group.id}>
            {current.status === 'PENDING' ? 'Thanh toán nhóm' : 'Chi tiết thanh toán'}{' '}
            <ArrowUpRight size={14} aria-hidden="true" />
          </Link>
          <Button
            type="button"
            variant="outline"
            aria-expanded={open}
            aria-controls={open ? sessionsId : undefined}
            onClick={() => setOpen((value) => !value)}
          >
            {open ? 'Ẩn các buổi' : 'Xem từng buổi'}{' '}
            {open ? (
              <ChevronUp size={15} aria-hidden="true" />
            ) : (
              <ChevronDown size={15} aria-hidden="true" />
            )}
          </Button>
        </div>
        {open && (
          <div className="mb-recurring-detail">
            {current.status === 'CONFIRMED' && (
              <p className="mb-3 text-sm text-muted-foreground">
                Liên hệ chủ sân nếu cần thay đổi lịch sau khi thanh toán.
              </p>
            )}
            {sessions}
          </div>
        )}
      </article>
    );
  return (
    <BookingCard>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h3 className="font-semibold">
            {group.courtName} · Nhóm #{group.id}
          </h3>
          <p className="text-sm">
            {dateLabel(group.startDate)} – {dateLabel(group.endDate)} · {group.months} tháng
          </p>
          <p className="text-sm">Khách đặt: {group.customer}</p>
        </div>
        <div className="text-right">
          <strong>{money(group.totalAmount)}</strong>
          <p className="text-sm">{statusLabel[current.status]}</p>
        </div>
      </div>
      <div className="flex flex-wrap gap-2">
        <Button
          type="button"
          variant="outline"
          aria-expanded={open}
          onClick={() => setOpen((value) => !value)}
        >
          {open ? 'Ẩn các buổi' : 'Xem từng buổi'}
        </Button>
      </div>
      {sessions}
    </BookingCard>
  );
}
