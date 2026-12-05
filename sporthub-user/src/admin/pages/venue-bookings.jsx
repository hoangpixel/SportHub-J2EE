import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { Link, useSearchParams } from 'react-router-dom';
import { useEffect, useRef, useState } from 'react';
import {
  CalendarDays,
  Clock3,
  Search,
  SlidersHorizontal,
  Eye,
  ClipboardList,
  MapPin,
  UserRound,
} from 'lucide-react';
import { PageHeader, StatusBadge } from '@/components/shared';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
  DialogFooter,
} from '@/components/ui/dialog';
import { VenuePagination, venueMoney } from '@/admin/components/venue-ui';
import { hasRole } from '@/services/authz';
import { canAccessAdminPage } from '@/services/admin-page-access';
import api from '@/config/axiosClient';
import { fetchVenueMapPages } from '@/services/venue-map-api.mjs';
import { RecurringRequests } from '@/components/shared/recurring-requests';
import './bookings.css';
const states = {
  PENDING: ['Chờ thanh toán', 'warning'],
  CONFIRMED: ['Đã xác nhận', 'success'],
  PAID: ['Đã thanh toán', 'success'],
  COMPLETED: ['Đã hoàn tất', 'info'],
  CANCELLED: ['Đã hủy', 'destructive'],
  EXPIRED: ['Hết hiệu lực', 'neutral'],
};
const date = (value) => (value ? value.split('-').reverse().join('/') : '—');
const time = (value) => value?.slice(0, 5) || '—';
const duration = (n) =>
  `${Math.floor(n / 60) ? Math.floor(n / 60) + ' giờ' : ''}${n % 60 ? ' ' + (n % 60) + ' phút' : ''}`.trim() ||
  '0 phút';
const keyOf = (row) => `${row.bookingId}.${row.courtId}.${row.day}`;
function State({ status }) {
  const [label, tone] = states[status] || [status, 'neutral'];
  return <StatusBadge tone={tone}>{label}</StatusBadge>;
}
const empty = { courtId: '', day: '', status: '', keyword: '' };
export default function BookingsPage() {
  const [params, setParams] = useSearchParams();
  const linkedBooking = params.get('bookingId'),
    linkedVenue = params.get('venueId');
  const owner = hasRole(['ROLE_OWNER']);
  const recurring = owner && params.get('tab') === 'recurring';
  const venue = linkedVenue ?? '';
  const [venues, setVenues] = useState([]),
    [venueError, setVenueError] = useState(''),
    [courts, setCourts] = useState([]),
    [courtError, setCourtError] = useState('');
  const [page, setPage] = useState(0),
    [filters, setFilters] = useState(empty),
    [keyword, setKeyword] = useState(''),
    [rows, setRows] = useState(null),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(''),
    [revision, setRevision] = useState(0),
    [expanded, setExpanded] = useState(null);
  useEffect(() => {
    const request = new AbortController();
    const signal = request.signal;
    const endpoint = hasRole(['ROLE_ADMIN'])
      ? '/venues'
      : hasRole(['ROLE_OWNER'])
        ? '/owner/venues'
        : '/staff/venues';
    const load =
      endpoint === '/staff/venues'
        ? api.get(endpoint, { signal }).then(({ data }) => data.content ?? data)
        : fetchVenueMapPages((params, signal) => api.get(endpoint, { params, signal }), {}, signal);
    load
      .then((list) => {
        if (!signal.aborted) setVenues(list);
      })
      .catch(() => {
        if (!signal.aborted) setVenueError('Không tải được danh sách cơ sở.');
      });
    return () => request.abort();
  }, []);
  useEffect(() => {
    const request = new AbortController();
    setCourts([]);
    setCourtError('');
    if (venue)
      api
        .get(`/operations/venues/${venue}/booking-courts`, { signal: request.signal })
        .then(({ data }) => {
          if (!request.signal.aborted) setCourts(data);
        })
        .catch(() => {
          if (!request.signal.aborted) setCourtError('Không tải được danh sách sân.');
        });
    return () => request.abort();
  }, [venue]);
  useEffect(() => {
    if (keyword === filters.keyword) return;
    const timer = setTimeout(() => {
      setFilters((f) => ({ ...f, keyword }));
      setPage(0);
    }, 300);
    return () => clearTimeout(timer);
  }, [keyword, filters.keyword]);
  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setRows(null);
    setError('');
    setExpanded(null);
    api
      .get(venue ? `/operations/venues/${venue}/bookings` : '/operations/venues/bookings', {
        params: {
          page,
          size: 12,
          ...Object.fromEntries(Object.entries(filters).filter(([, v]) => v !== '')),
          ...(linkedBooking ? { bookingId: linkedBooking } : {}),
        },
        signal: request.signal,
      })
      .then(({ data }) => {
        if (!request.signal.aborted) setRows(data);
      })
      .catch((e) => {
        if (!request.signal.aborted)
          setError(e.response?.data?.message || 'Không tải được lượt đặt sân.');
      })
      .finally(() => {
        if (!request.signal.aborted) setLoading(false);
      });
    return () => request.abort();
  }, [venue, page, filters, linkedBooking, revision]);
  const detailOpener = useRef(null);
  const selected = rows?.content.find((row) => keyOf(row) === expanded);
  const currentVenue = venues.find((item) => String(item.id) === venue);
  function openDetails(row, event) {
    detailOpener.current = event.currentTarget;
    setExpanded(keyOf(row));
  }
  function change(name, value) {
    setFilters((f) => ({ ...f, [name]: value }));
    setPage(0);
  }
  function clear() {
    setFilters({ ...empty });
    setKeyword('');
    setPage(0);
    setParams({});
  }
  return (
    <main className="venue-module abk-page">
      <PageHeader
        headingAs="h1"
        title="Đặt sân theo cơ sở"
        description="Mỗi dòng là một lượt đặt trên cùng sân và ngày. Mở chi tiết để xem từng khung giờ và giá."
      >
        {canAccessAdminPage('/admin/bookings/operations') && (
          <Link
            to="/admin/bookings/operations"
            className="rounded-lg border bg-card px-3 py-2 text-sm font-medium hover:bg-muted"
          >
            Thao tác lượt đặt
          </Link>
        )}
      </PageHeader>
      {owner && (
        <nav className="flex flex-wrap gap-2" aria-label="Quản lý đặt sân">
          <Button variant={recurring ? 'outline' : 'default'} onClick={() => setParams({})}>
            Lượt đặt sân
          </Button>
          <Button
            variant={recurring ? 'default' : 'outline'}
            onClick={() => setParams({ tab: 'recurring' })}
          >
            Đặt sân cố định
          </Button>
        </nav>
      )}
      {recurring ? (
        <RecurringRequests owner />
      ) : (
        <>
          <section className="abk-filter" aria-label="Bộ lọc đặt sân">
            <div className="abk-filter-heading">
              <h2>
                <SlidersHorizontal size={17} />
                Bộ lọc lượt đặt
              </h2>
              <Button variant="ghost" size="sm" onClick={clear}>
                Xóa bộ lọc
              </Button>
            </div>
            <div className="abk-filter-grid">
              <label>
                Cơ sở
                <NativeSearchableSelect
                  value={venue}
                  onChange={(e) => {
                    setFilters({ ...empty });
                    setKeyword('');
                    setPage(0);
                    setParams(e.target.value ? { venueId: e.target.value } : {});
                  }}
                >
                  <option value="">Tất cả cơ sở</option>
                  {venue && !currentVenue && <option value={venue}>Cơ sở đang xem</option>}
                  {venues.map((v) => (
                    <option key={v.id} value={v.id}>
                      {v.name}
                    </option>
                  ))}
                </NativeSearchableSelect>
              </label>
              <label>
                Sân
                <NativeSearchableSelect
                  value={filters.courtId}
                  onChange={(e) => change('courtId', e.target.value)}
                  disabled={!venue}
                >
                  <option value="">{venue ? 'Tất cả sân' : 'Chọn cơ sở để lọc sân'}</option>
                  {courts.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name}
                    </option>
                  ))}
                </NativeSearchableSelect>
              </label>
              <label>
                Ngày chơi
                <Input
                  type="date"
                  value={filters.day}
                  onChange={(e) => change('day', e.target.value)}
                />
              </label>
              <label>
                Trạng thái
                <NativeSearchableSelect value={filters.status} onChange={(e) => change('status', e.target.value)}>
                  <option value="">Tất cả trạng thái</option>
                  {Object.entries(states).map(([key, [label]]) => (
                    <option key={key} value={key}>
                      {label}
                    </option>
                  ))}
                </NativeSearchableSelect>
              </label>
              <label className="abk-search">
                Khách / mã đặt sân
                <div>
                  <Search size={16} />
                  <Input
                    value={keyword}
                    maxLength={150}
                    placeholder="Tìm tên khách hoặc mã đặt…"
                    onChange={(e) => setKeyword(e.target.value)}
                  />
                </div>
              </label>
            </div>
            {(venueError || courtError) && (
              <p role="alert" className="abk-error">
                {venueError || courtError}
              </p>
            )}
          </section>
          {linkedBooking && (
            <div className="abk-linked">
              <ClipboardList size={16} />
              <span>Đang xem lượt đặt liên quan từ trang quản lý.</span>
              <Button variant="ghost" size="sm" onClick={clear}>
                Xem tất cả lượt đặt
              </Button>
            </div>
          )}
          <section className="abk-results" aria-label="Danh sách đặt sân" aria-busy={loading}>
            <header className="abk-results-heading">
              <h2>
                <CalendarDays size={18} />
                Danh sách lượt đặt
              </h2>
              {rows && <span>{rows.totalElements} lượt theo sân/ngày</span>}
            </header>
            {error ? (
              <div className="venue-empty">
                <p role="alert" className="abk-error">
                  {error}
                </p>
                <Button variant="outline" onClick={() => setRevision((n) => n + 1)}>
                  Thử lại
                </Button>
              </div>
            ) : loading ? (
              <p className="venue-empty" role="status">
                Đang tải lượt đặt sân…
              </p>
            ) : rows?.content.length === 0 ? (
              <div className="venue-empty">
                <ClipboardList size={28} />
                <h3>Không có lượt đặt phù hợp</h3>
                <p>
                  {venue
                    ? 'Cơ sở này không có lượt đặt khớp bộ lọc.'
                    : 'Thử đổi ngày, trạng thái hoặc xóa bộ lọc.'}
                </p>
                {venue && (
                  <Button variant="outline" onClick={clear}>
                    Xem tất cả cơ sở
                  </Button>
                )}
              </div>
            ) : rows?.content.length > 0 ? (
              <>
                <div
                  className="abk-table-wrap"
                  tabIndex={0}
                  aria-label="Bảng đặt sân, cuộn ngang để xem thêm"
                >
                  <table className="venue-table abk-table">
                    <thead>
                      <tr>
                        {[
                          'Lượt đặt / ngày chơi',
                          'Sân',
                          'Giờ chơi',
                          'Khách đặt',
                          'Tiền sân',
                          'Trạng thái',
                          'Chi tiết',
                        ].map((t) => (
                          <th key={t} scope="col">
                            {t}
                          </th>
                        ))}
                      </tr>
                    </thead>
                    <tbody>
                      {rows.content.map((row) => (
                        <tr key={keyOf(row)}>
                          <td>
                            <button
                              className="abk-code"
                              onClick={(event) => openDetails(row, event)}
                              aria-haspopup="dialog"
                            >
                              {row.bookingCode}
                            </button>
                            <small>{date(row.day)}</small>
                            {row.bookingGroupId && (
                              <small>Nhóm cố định #{row.bookingGroupId}</small>
                            )}
                          </td>
                          <td className="abk-court">
                            <MapPin size={14} />
                            {row.courtName}
                            {!venue && row.venueName && <small>{row.venueName}</small>}
                          </td>
                          <td>
                            <div className="abk-ranges">
                              {row.ranges.map((range, i) => (
                                <strong key={i}>
                                  {time(range.start)}–{time(range.end)}
                                </strong>
                              ))}
                            </div>
                            <small className="abk-duration">
                              <Clock3 size={12} />
                              {duration(row.durationMinutes)} · {row.slots.length} khung giờ
                            </small>
                          </td>
                          <td className="abk-customer">{row.customerName}</td>
                          <td className="abk-money">{venueMoney(row.courtSubtotal)}</td>
                          <td>
                            <State status={row.status} />
                          </td>
                          <td>
                            <Button
                              size="sm"
                              variant="outline"
                              onClick={(event) => openDetails(row, event)}
                              aria-label={
                                'Chi tiết ' +
                                row.bookingCode +
                                ' ' +
                                row.courtName +
                                ' ' +
                                date(row.day)
                              }
                              aria-haspopup="dialog"
                            >
                              <Eye size={15} />
                              Chi tiết
                            </Button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <VenuePagination
                  page={page}
                  totalPages={rows.totalPages}
                  loading={loading}
                  onChange={setPage}
                />
              </>
            ) : null}
          </section>
          {selected && (
            <Dialog
              open
              onOpenChange={(open) => {
                if (!open) setExpanded(null);
              }}
            >
              <DialogContent
                finalFocus={detailOpener}
                className="abk-dialog max-h-[90dvh] sm:max-w-3xl"
              >
                <DialogHeader>
                  <DialogTitle>Chi tiết đặt sân · {selected.bookingCode}</DialogTitle>
                  <DialogDescription>
                    {[
                      selected.venueName || currentVenue?.name,
                      selected.courtName,
                      date(selected.day),
                    ]
                      .filter(Boolean)
                      .join(' · ')}
                  </DialogDescription>
                </DialogHeader>
                <section className="abk-dialog-summary" aria-label="Thông tin lượt đặt">
                  <div>
                    <span>
                      <UserRound size={15} />
                      Khách đặt
                    </span>
                    <strong>{selected.customerName}</strong>
                  </div>
                  <div>
                    <span>
                      <MapPin size={15} />
                      Sân đã đặt
                    </span>
                    <strong>{selected.courtName}</strong>
                  </div>
                  <div>
                    <span>
                      <CalendarDays size={15} />
                      Ngày chơi
                    </span>
                    <strong>{date(selected.day)}</strong>
                  </div>
                  <div>
                    <span>Trạng thái lượt đặt</span>
                    <State status={selected.status} />
                  </div>
                </section>
                <section className="abk-dialog-time">
                  <div>
                    <Clock3 size={19} />
                    <h3>Khung giờ đã đặt</h3>
                  </div>
                  <div className="abk-ranges">
                    {selected.ranges.map((range, i) => (
                      <strong key={i}>
                        {time(range.start)}–{time(range.end)}
                      </strong>
                    ))}
                  </div>
                  <p>
                    {duration(selected.durationMinutes)} · {selected.slots.length} khung giờ
                  </p>
                </section>
                <div className="abk-detail-grid">
                  <section>
                    <h3 className="abk-dialog-section-title">Chi tiết từng khung giờ</h3>
                    <div className="abk-slots">
                      <table>
                        <thead>
                          <tr>
                            <th scope="col">Khung giờ</th>
                            <th scope="col">Giá sân</th>
                          </tr>
                        </thead>
                        <tbody>
                          {selected.slots.map((slot) => (
                            <tr key={slot.id}>
                              <td>
                                {time(slot.start)}–{time(slot.end)}
                              </td>
                              <td>{venueMoney(slot.price)}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  </section>
                  <section>
                    <h3 className="abk-dialog-section-title">Thông tin thanh toán</h3>
                    <dl className="abk-bill">
                      <div>
                        <dt>Tiền sân tại dòng này</dt>
                        <dd>{venueMoney(selected.courtSubtotal)}</dd>
                      </div>
                      <div>
                        <dt>Tạm tính cả lượt đặt</dt>
                        <dd>{venueMoney(selected.bookingSubtotal)}</dd>
                      </div>
                      <div>
                        <dt>Giảm giá cả lượt đặt</dt>
                        <dd>{venueMoney(selected.discountAmount)}</dd>
                      </div>
                      <div className="abk-bill-total">
                        <dt>Tổng tiền cả lượt đặt</dt>
                        <dd>{venueMoney(selected.totalAmount)}</dd>
                      </div>
                    </dl>
                  </section>
                </div>
                {selected.note && (
                  <section className="abk-note abk-dialog-note">
                    <h3>Ghi chú lượt đặt</h3>
                    <p>{selected.note}</p>
                  </section>
                )}
                <DialogFooter>
                  <Button variant="outline" onClick={() => setExpanded(null)}>
                    Đóng chi tiết
                  </Button>
                </DialogFooter>
              </DialogContent>
            </Dialog>
          )}
        </>
      )}
    </main>
  );
}
