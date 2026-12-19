import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Users, Search, SlidersHorizontal, Eye, ShieldCheck, CalendarDays } from 'lucide-react';
import { PageHeader, StatusBadge } from '@/components/shared';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
} from '@/components/ui/dialog';
import { VenuePagination, venueMoney } from '@/admin/components/venue-ui';
import { displayOpenPlayTime, openPlayLevels } from '@/services/open-play';
import { openPlayManagement as api, openPlayStates } from '@/services/open-play-management';
import OpenPlayDirectGuests from '@/admin/components/OpenPlayDirectGuests';
import './open-play-admin.css';
const empty = { keyword: '', courtId: '', sportId: '', day: '', status: '' };
const errorMessage = (e, fallback) => e.response?.data?.message || fallback;
const stamp = (value) => (value ? value.slice(0, 16).replace('T', ' ') : '—');
function State({ session }) {
  const [text, tone] = openPlayStates[session.effectiveStatus || session.status] || [
    'Chưa xác định',
    'neutral',
  ];
  return <StatusBadge tone={tone}>{text}</StatusBadge>;
}
function Detail({ id, onClose, onChanged }) {
  const [data, setData] = useState(null),
    [members, setMembers] = useState(null),
    [error, setError] = useState(''),
    [memberError, setMemberError] = useState('');
  const [reason, setReason] = useState(''),
    [confirmed, setConfirmed] = useState(false),
    [closing, setClosing] = useState(false),
    [closeError, setCloseError] = useState('');
  const [guestBusy, setGuestBusy] = useState(false);
  const inFlight = useRef(false);
  useEffect(() => {
    const request = new AbortController();
    api
      .detail(id, request.signal)
      .then((d) => {
        if (!request.signal.aborted) setData(d);
      })
      .catch((e) => {
        if (!request.signal.aborted) setError(errorMessage(e, 'Không tải được chi tiết kèo.'));
      });
    api
      .participants(id, request.signal)
      .then((d) => {
        if (!request.signal.aborted) setMembers(d);
      })
      .catch((e) => {
        if (!request.signal.aborted)
          setMemberError(errorMessage(e, 'Không tải được người tham gia.'));
      });
    return () => request.abort();
  }, [id]);
  async function close(event) {
    event.preventDefault();
    if (inFlight.current || guestBusy || !confirmed || !reason.trim()) return;
    inFlight.current = true;
    setClosing(true);
    setCloseError('');
    try {
      setData(await api.close(id, reason.trim()));
      setReason('');
      setConfirmed(false);
      onChanged();
    } catch (e) {
      setCloseError(errorMessage(e, 'Không đóng được kèo. Vui lòng thử lại.'));
    } finally {
      inFlight.current = false;
      setClosing(false);
    }
  }
  const s = data?.session;
  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open && !closing && !guestBusy) onClose();
      }}
    >
      <DialogContent className="aop-dialog" showCloseButton={!closing && !guestBusy}>
        <DialogHeader>
          <DialogTitle>{s?.title || 'Chi tiết Open Play'}</DialogTitle>
          <DialogDescription>
            Thông tin buổi chơi và lịch sử người tham gia · Giờ Việt Nam (UTC+7)
          </DialogDescription>
        </DialogHeader>
        <div className="aop-dialog-body">
          {error ? (
            <p role="alert" className="aop-error">
              {error}
            </p>
          ) : !s ? (
            <p role="status">Đang tải chi tiết kèo…</p>
          ) : (
            <>
              <div className="aop-detail-top">
                <State session={s} />
                <Link to={'/open-play/' + s.id} target="_blank" rel="noopener noreferrer">
                  Xem trang công khai
                </Link>
              </div>
              <dl className="aop-facts">
                <div>
                  <dt>Môn / trình độ</dt>
                  <dd>
                    {s.sportName} · {openPlayLevels[s.level]}
                  </dd>
                </div>
                <div>
                  <dt>Chủ kèo</dt>
                  <dd>{s.host}</dd>
                </div>
                <div className="aop-wide">
                  <dt>Sân chơi</dt>
                  <dd>
                    {s.venueName} · {s.courtName}
                    <small>{s.address}</small>
                  </dd>
                </div>
                <div className="aop-wide">
                  <dt>Khung giờ đã đặt</dt>
                  <dd>{displayOpenPlayTime(s)}</dd>
                </div>
                <div>
                  <dt>Người hiện tại / tổng</dt>
                  <dd>
                    {s.participants}/{s.capacity} người · Còn {s.remainingSlots} chỗ
                    <small>
                      {s.existingGroupSize} nhóm có sẵn + {s.joinedAccounts}{" tài khoản + "}
                      {s.directGuests || 0} khách trực tiếp
                    </small>
                  </dd>
                </div>
                <div>
                  <dt>Hạn đăng ký</dt>
                  <dd>{stamp(s.joinDeadline)}</dd>
                </div>
                <div>
                  <dt>Phí dự kiến / người</dt>
                  <dd>
                    {venueMoney(s.feePerPersonVnd)}
                    <small>Thu tại sân nếu có</small>
                  </dd>
                </div>
                <div>
                  <dt>Lượt đặt liên quan</dt>
                  <dd>
                    <Link to={'/admin/bookings?venueId=' + s.venueId + '&bookingId=' + s.bookingId}>
                      {s.bookingCode || '#' + s.bookingId}
                    </Link>
                    <small>Trạng thái booking: {s.bookingStatus}</small>
                  </dd>
                </div>
              </dl>
              <section className="aop-notes">
                <h3>Ghi chú buổi chơi</h3>
                <p>{s.description || 'Không có ghi chú.'}</p>
              </section>
              <section className="aop-members">
                <h3>
                  Người tham gia qua SportHub <span>{s.joinedAccounts}</span>
                </h3>
                <p>Nhóm có sẵn: {s.existingGroupSize} người (gồm chủ kèo).</p>
                {memberError ? (
                  <p role="alert" className="aop-error">
                    {memberError}
                  </p>
                ) : !members ? (
                  <p role="status">Đang tải người tham gia…</p>
                ) : members.length === 0 ? (
                  <p>Chưa có tài khoản tham gia thêm.</p>
                ) : (
                  <ul>
                    {members.map((m) => (
                      <li key={m.userId}>
                        <span>
                          {m.name}
                          <small>#{m.userId}</small>
                        </span>
                        <time>{stamp(m.joinedAt)}</time>
                      </li>
                    ))}
                  </ul>
                )}
              </section>
              {data.canManageGuests && (
                <OpenPlayDirectGuests
                  session={s}
                  disabled={closing || guestBusy}
                  onBusyChange={setGuestBusy}
                  onUpdated={async () => {
                    setData(await api.detail(id));
                    onChanged();
                  }}
                />
              )}
              {s.closedAt ? (
                <section className="aop-closed">
                  <h3>Kèo đã đóng</h3>
                  <p>{s.closedReason}</p>
                  <small>
                    {s.closedBy} · {stamp(s.closedAt)}
                  </small>
                </section>
              ) : (
                data.canClose && (
                  <form className="aop-close-form" onSubmit={close}>
                    <h3>Đóng kèo</h3>
                    <p>
                      Dừng nhận người và giữ lịch sử tham gia. Booking và thanh toán không thay đổi.
                    </p>
                    <label htmlFor="aop-reason">
                      Lý do đóng kèo <span>*</span>
                    </label>
                    <textarea
                      id="aop-reason"
                      required
                      maxLength={500}
                      value={reason}
                      onChange={(e) => setReason(e.target.value)}
                      disabled={closing || guestBusy}
                      placeholder="Nhập lý do để người tham gia biết…"
                    />
                    <label className="aop-confirm">
                      <input
                        type="checkbox"
                        required
                        checked={confirmed}
                        onChange={(e) => setConfirmed(e.target.checked)}
                        disabled={closing || guestBusy}
                      />
                      Tôi xác nhận đóng kèo này.
                    </label>
                    {closeError && (
                      <p role="alert" className="aop-error">
                        {closeError}
                      </p>
                    )}
                    <Button
                      type="submit"
                      variant="destructive"
                      disabled={closing || guestBusy || !reason.trim() || !confirmed}
                    >
                      {closing ? 'Đang đóng kèo…' : 'Xác nhận đóng kèo'}
                    </Button>
                  </form>
                )
              )}
            </>
          )}
        </div>
      </DialogContent>
    </Dialog>
  );
}
export default function OpenPlayManagementPage() {
  const [filters, setFilters] = useState(empty),
    [keyword, setKeyword] = useState(''),
    [page, setPage] = useState(0),
    [revision, setRevision] = useState(0);
  const [rows, setRows] = useState(null),
    [courts, setCourts] = useState([]),
    [error, setError] = useState(''),
    [optionsError, setOptionsError] = useState(''),
    [loading, setLoading] = useState(true),
    [selected, setSelected] = useState(null);
  useEffect(() => {
    const timer = setTimeout(() => {
      setFilters((f) => (f.keyword === keyword ? f : { ...f, keyword }));
      setPage(0);
    }, 350);
    return () => clearTimeout(timer);
  }, [keyword]);
  useEffect(() => {
    const request = new AbortController();
    api
      .courts(request.signal)
      .then((d) => {
        if (!request.signal.aborted) {
          setCourts(d);
          setOptionsError('');
        }
      })
      .catch((e) => {
        if (!request.signal.aborted) setOptionsError(errorMessage(e, 'Không tải được bộ lọc sân.'));
      });
    return () => request.abort();
  }, [revision]);
  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError('');
    setRows(null);
    api
      .list(
        {
          ...Object.fromEntries(Object.entries(filters).filter(([, v]) => v !== '')),
          page,
          size: 12,
        },
        request.signal,
      )
      .then((d) => {
        if (!request.signal.aborted) setRows(d);
      })
      .catch((e) => {
        if (!request.signal.aborted)
          setError(errorMessage(e, 'Không tải được danh sách Open Play.'));
      })
      .finally(() => {
        if (!request.signal.aborted) setLoading(false);
      });
    return () => request.abort();
  }, [filters, page, revision]);
  const sports = [
    ...new Map(courts.map((c) => [c.sportId, { id: c.sportId, name: c.sport }])).values(),
  ];
  function change(name, value) {
    setFilters((f) => ({ ...f, [name]: value, ...(name === 'sportId' ? { courtId: '' } : {}) }));
    setPage(0);
  }
  return (
    <main className="venue-module aop-page">
      <PageHeader
        headingAs="h1"
        title="Quản lý Open Play"
        description="Theo dõi buổi chơi, số chỗ và người tham gia tại các sân trong phạm vi quản lý."
      />
      <div className="aop-overview">
        <span className="aop-overview-icon">
          <Users size={23} />
        </span>
        <div>
          <strong>
            {loading ? 'Đang tải…' : rows ? `${rows.totalElements} kèo Open Play` : 'Open Play'}
          </strong>
          <p>Danh sách theo bộ lọc hiện tại</p>
        </div>
        <span className="aop-scope">
          <ShieldCheck size={15} />
          Dữ liệu theo quyền quản lý
        </span>
      </div>
      <section className="aop-filters" aria-label="Bộ lọc Open Play">
        <div className="aop-filter-heading">
          <span>
            <SlidersHorizontal size={16} />
            Bộ lọc
          </span>
          <Button
            variant="ghost"
            size="sm"
            onClick={() => {
              setKeyword('');
              setFilters({ ...empty });
              setPage(0);
            }}
          >
            Xóa bộ lọc
          </Button>
        </div>
        <div className="aop-filter-grid">
          <label className="aop-search">
            <span>Tìm kiếm</span>
            <div>
              <Search size={16} aria-hidden="true" />
              <Input
                value={keyword}
                onChange={(e) => setKeyword(e.target.value)}
                placeholder="Tên kèo hoặc chủ kèo"
                maxLength={150}
              />
            </div>
          </label>
          <label>
            <span>Sân</span>
            <NativeSearchableSelect value={filters.courtId} onChange={(e) => change('courtId', e.target.value)}>
              <option value="">Tất cả sân</option>
              {courts
                .filter((c) => !filters.sportId || String(c.sportId) === filters.sportId)
                .map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.venue} · {c.name}
                  </option>
                ))}
            </NativeSearchableSelect>
          </label>
          <label>
            <span>Môn thể thao</span>
            <NativeSearchableSelect value={filters.sportId} onChange={(e) => change('sportId', e.target.value)}>
              <option value="">Tất cả môn</option>
              {sortSportOptions(sports).map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
          <label>
            <span>Ngày chơi</span>
            <Input
              type="date"
              value={filters.day}
              onChange={(e) => change('day', e.target.value)}
            />
          </label>
          <label>
            <span>Trạng thái kèo</span>
            <NativeSearchableSelect value={filters.status} onChange={(e) => change('status', e.target.value)}>
              <option value="">Tất cả trạng thái</option>
              {Object.entries(openPlayStates).map(([key, [label]]) => (
                <option key={key} value={key}>
                  {label}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
        </div>
        {optionsError && (
          <p role="alert" className="aop-error">
            {optionsError}
          </p>
        )}
      </section>
      <section className="aop-results" aria-label="Danh sách Open Play" aria-busy={loading}>
        <div className="aop-results-heading">
          <h2>
            <CalendarDays size={17} />
            Danh sách kèo
          </h2>
          <span>Giờ Việt Nam · UTC+7</span>
        </div>
        {error ? (
          <div className="venue-empty">
            <p role="alert" className="aop-error">
              {error}
            </p>
            <Button variant="outline" onClick={() => setRevision((n) => n + 1)}>
              Thử lại
            </Button>
          </div>
        ) : loading ? (
          <p role="status" className="venue-empty">
            Đang tải danh sách Open Play…
          </p>
        ) : !rows?.content.length ? (
          <div className="venue-empty">
            <Users size={28} />
            <h3>Không có kèo phù hợp</h3>
            <p>Thử thay đổi sân, ngày chơi hoặc xóa bộ lọc.</p>
          </div>
        ) : (
          <>
            <div
              className="venue-table-wrap aop-table-wrap"
              tabIndex={0}
              aria-label="Bảng kèo, cuộn ngang để xem thêm"
            >
              <table className="venue-table aop-table">
                <thead>
                  <tr>
                    {[
                      'Buổi chơi',
                      'Sân / Chủ kèo',
                      'Ngày giờ',
                      'Số người',
                      'Còn lại',
                      'Trạng thái',
                      'Thao tác',
                    ].map((t) => (
                      <th key={t} scope="col">
                        {t}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {rows.content.map((s) => (
                    <tr key={s.id}>
                      <td>
                        <button className="aop-title" onClick={() => setSelected(s.id)}>
                          {s.title}
                        </button>
                        <small>
                          {s.sportName} · {openPlayLevels[s.level]}
                        </small>
                      </td>
                      <td>
                        <strong>{s.courtName}</strong>
                        <small>{s.venueName}</small>
                        <span className="aop-host">{s.host}</span>
                      </td>
                      <td className="aop-time">{displayOpenPlayTime(s)}</td>
                      <td className="aop-count">
                        <strong>{s.participants}</strong> / {s.capacity}
                      </td>
                      <td>
                        <span
                          className={'aop-remaining' + (s.remainingSlots === 0 ? ' is-full' : '')}
                        >
                          {s.remainingSlots} chỗ
                        </span>
                      </td>
                      <td>
                        <State session={s} />
                      </td>
                      <td>
                        <Button
                          variant="outline"
                          size="sm"
                          onClick={() => setSelected(s.id)}
                          aria-label={'Chi tiết ' + s.title}
                        >
                          <Eye size={14} />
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
        )}
      </section>
      {selected != null && (
        <Detail
          key={selected}
          id={selected}
          onClose={() => setSelected(null)}
          onChanged={() => setRevision((n) => n + 1)}
        />
      )}
    </main>
  );
}
