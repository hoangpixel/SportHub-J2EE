import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useNearby, sortNearby, distanceKm, distanceLabel } from '@/services/nearby';
import { useOpenPlayClock } from '@/user/components/use-open-play-clock';
import SweetNotice from '@/components/shared/sweet-notice';
import OpenPlayCard from '@/user/components/open-play-card';
import { SportImage } from '@/components/shared/sport-image';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Search,
  SlidersHorizontal,
  Users,
  Plus,
  MapPin,
  RotateCcw,
  ArrowDown,
  Trophy,
} from 'lucide-react';
import { Button, buttonVariants } from '@/components/ui/button';
import { hasPermission, isAuthenticated } from '@/services/authz';
import { openPlayAvailability, openPlayApi, openPlayLevels } from '@/services/open-play';

export default function UserOpenPlayPage() {
  const now = useOpenPlayClock();
  const nearby = useNearby();
  const [sessions, setSessions] = useState(null),
    [search, setSearch] = useState(''),
    [sport, setSport] = useState(''),
    [level, setLevel] = useState(''),
    [date, setDate] = useState(''),
    [mine, setMine] = useState(false),
    [space, setSpace] = useState(false),
    [error, setError] = useState(''),
    [revision, setRevision] = useState(0);
  const loggedIn = isAuthenticated();
  useEffect(() => {
    const request = new AbortController();
    setError('');
    setSessions(null);
    openPlayApi
      .list(request.signal)
      .then((rows) => {
        if (!request.signal.aborted) setSessions(rows);
      })
      .catch(() => {
        if (!request.signal.aborted) setError('Không tải được danh sách Open Play.');
      });
    return () => request.abort();
  }, [revision]);
  const catalog = new Map((sessions ?? []).map((session) => [session.sportId, session.sportName]));
  const matching = (sessions ?? []).filter(
    (session) =>
      (!sport || String(session.sportId) === sport) &&
      (!level || session.level === level) &&
      (!date || session.startAt.startsWith(date)) &&
      (!mine || session.joined || session.hostViewer) &&
      (!space || openPlayAvailability(session, now).canJoin) &&
      [session.title, session.venueName, session.address, session.host]
        .join(' ')
        .toLocaleLowerCase('vi')
        .includes(search.trim().toLocaleLowerCase('vi')),
  );
  const location = (session) => ({
    latitude: session.venueLatitude,
    longitude: session.venueLongitude,
  });
  const visible = nearby.position ? sortNearby(matching, nearby.position, location) : matching;
  const openCount = (sessions ?? []).filter((s) => openPlayAvailability(s, now).canJoin).length;
  const featured = (sessions ?? []).find((s) => s.venueImageUrl);
  const filtered = Boolean(search || sport || level || date || mine || space || nearby.enabled);
  function reset() {
    setSearch('');
    setSport('');
    setLevel('');
    setDate('');
    setMine(false);
    setSpace(false);
    nearby.toggle(false);
  }
  return (
    <main className="op-page">
      <section className="op-hero" aria-labelledby="op-heading">
        <div className="op-hero-copy">
          <span className="op-kicker">
            <span className="op-live-dot" />
            SPORTHUB / OPEN PLAY
          </span>
          <h1 id="op-heading">
            Đủ đam mê.
            <br />
            <span>Thêm đồng đội.</span>
          </h1>
          <p>
            Một chỗ trống trên sân. Một người bạn mới.
            <br className="hidden sm:block" /> Tìm buổi chơi hợp gu và cùng nhau vào trận.
          </p>
          <div className="op-hero-actions">
            <a
              className="op-hero-primary"
              href="#open-play-results"
              onClick={(event) => {
                if (
                  event.button !== 0 ||
                  event.metaKey ||
                  event.ctrlKey ||
                  event.shiftKey ||
                  event.altKey
                )
                  return;
                const target = document.getElementById('open-play-results');
                if (!target) return;
                event.preventDefault();
                target.scrollIntoView({
                  behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches
                    ? 'instant'
                    : 'smooth',
                  block: 'start',
                });
              }}
            >
              <span>Khám phá kèo</span>
              <ArrowDown size={17} aria-hidden="true" />
            </a>
            {hasPermission('CREATE_BOOKING') && (
              <Link className="op-hero-secondary" to="/my-bookings">
                <Plus size={17} aria-hidden="true" />
                <span>Mở kèo từ lượt đặt sân</span>
              </Link>
            )}
          </div>
          <div className="op-hero-stats">
            <div>
              <strong>{sessions ? String(openCount).padStart(2, '0') : '—'}</strong>
              <span>Kèo đang tìm người</span>
            </div>
            <div>
              <strong>{sessions ? String(catalog.size).padStart(2, '0') : '—'}</strong>
              <span>Môn thể thao</span>
            </div>
            <span className="op-hero-note">
              <Users size={17} aria-hidden="true" />
              Chơi cùng nhau, vui hơn.
            </span>
          </div>
        </div>
        <div className={'op-hero-art' + (featured ? ' op-hero-has-photo' : '')} aria-hidden="true">
          {featured ? (
            <SportImage
              src={featured.venueImageUrl}
              alt={featured.venueName}
              className="op-hero-photo"
            />
          ) : (
            <div className="op-court-art">
              <span />
              <span />
              <span />
              <Trophy size={58} strokeWidth={1.3} />
            </div>
          )}
          <div className="op-hero-art-shade" />
          <span className="op-vertical-type">MEET. PLAY. REPEAT.</span>
          <div className="op-hero-art-label">
            <span>ĐIỂM HẸN CỦA ĐAM MÊ</span>
            <strong>{featured?.venueName || 'Hẹn nhau trên sân.'}</strong>
            <span>
              <MapPin size={14} />
              {featured ? 'Khám phá buổi chơi tại cơ sở' : 'Kết nối qua từng trận đấu'}
            </span>
          </div>
        </div>
      </section>
      <section className="op-discovery" aria-labelledby="op-results-heading" id="open-play-results">
        <div className="op-section-heading">
          <div>
            <span className="op-section-kicker">TÌM HỘI, VÀO TRẬN</span>
            <h2 id="op-results-heading">
              Kèo hay đang chờ bạn<span>.</span>
            </h2>
          </div>
          <span className="op-section-aside">Chọn môn yêu thích. Tìm đúng đồng đội.</span>
        </div>
        <div className="op-filter-panel">
          <div className="op-filter-grid">
            <label className="op-search-field">
              <span>Tìm kèo</span>
              <div>
                <Search size={18} aria-hidden="true" />
                <input
                  placeholder="Tên kèo, cơ sở, khu vực…"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                />
              </div>
            </label>
            <label>
              <span>Môn thể thao</span>
              <NativeSearchableSelect value={sport} onChange={(e) => setSport(e.target.value)}>
                <option value="">Tất cả môn</option>
                {sortSportOptions(catalog, ([id]) => id).map(([id, name]) => (
                  <option key={id} value={id}>
                    {name}
                  </option>
                ))}
              </NativeSearchableSelect>
            </label>
            <label>
              <span>Trình độ</span>
              <NativeSearchableSelect value={level} onChange={(e) => setLevel(e.target.value)}>
                <option value="">Mọi trình độ</option>
                {Object.entries(openPlayLevels).map(([id, name]) => (
                  <option key={id} value={id}>
                    {name}
                  </option>
                ))}
              </NativeSearchableSelect>
            </label>
            <label>
              <span>Ngày chơi</span>
              <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
            </label>
          </div>
          <div className="op-filter-bottom">
            <span className="op-filter-caption">
              <SlidersHorizontal size={14} aria-hidden="true" />
              Lọc theo bạn
            </span>
            <label className={'op-check-chip' + (nearby.enabled ? ' is-selected' : '')}>
              <input
                type="checkbox"
                checked={nearby.enabled}
                onChange={(e) => nearby.toggle(e.target.checked)}
              />
              Gần bạn
            </label>
            <label className={'op-check-chip' + (space ? ' is-selected' : '')}>
              <input type="checkbox" checked={space} onChange={(e) => setSpace(e.target.checked)} />
              Chỉ kèo còn chỗ
            </label>
            {loggedIn && (
              <label className={'op-check-chip' + (mine ? ' is-selected' : '')}>
                <input type="checkbox" checked={mine} onChange={(e) => setMine(e.target.checked)} />
                Kèo của tôi
              </label>
            )}
            {filtered && (
              <button className="op-reset" onClick={reset}>
                <RotateCcw size={13} aria-hidden="true" />
                Xóa bộ lọc
              </button>
            )}
          </div>
        </div>
        {nearby.loading && (
          <p role="status" className="mt-3 text-xs text-muted-foreground">
            Đang xin quyền và lấy vị trí của bạn…
          </p>
        )}
        {nearby.error && (
          <p role="alert" className="mt-3 text-xs text-destructive">
            {nearby.error}
          </p>
        )}
        {nearby.position && (
          <p className="mt-3 text-xs text-muted-foreground">
            Ưu tiên gần nhất theo khoảng cách đường thẳng. Kèo chưa có tọa độ xếp cuối. Vị trí chỉ
            dùng trong phiên trang này.
          </p>
        )}
        <div className="op-results-bar">
          <p>
            {sessions ? (
              <>
                <strong>{visible.length}</strong>{" kèo phù hợp "}
                <span>· {nearby.position ? 'Gần bạn nhất trước' : 'Sắp diễn ra trước'}</span>
              </>
            ) : (
              'Đang tìm những buổi chơi dành cho bạn…'
            )}
          </p>
          <Button variant="ghost" onClick={() => setRevision((n) => n + 1)} className="op-refresh">
            <RotateCcw size={14} aria-hidden="true" />
            Tải lại
          </Button>
        </div>
        {error && (
          <div className="op-empty">
            <SweetNotice>{error}</SweetNotice>
            <Button variant="outline" onClick={() => setRevision((n) => n + 1)}>
              Thử lại
            </Button>
          </div>
        )}
        {!sessions && !error && (
          <div className="op-session-grid" role="status" aria-label="Đang tải kèo">
            {[1, 2, 3].map((n) => (
              <div className="op-skeleton" key={n}>
                <div />
                <span />
                <span />
                <span />
              </div>
            ))}
          </div>
        )}
        {sessions && visible.length === 0 && (
          <div className="op-empty">
            <span className="op-empty-icon">
              <Users size={30} strokeWidth={1.5} />
            </span>
            <h3>{filtered ? 'Chưa tìm thấy kèo hợp gu' : 'Sân đã sẵn sàng. Chờ bạn mở kèo!'}</h3>
            <p>
              {filtered
                ? 'Thử đổi ngày, môn thể thao hoặc mở rộng bộ lọc.'
                : 'Mở kèo từ lịch đặt sân và rủ thêm những người bạn mới.'}
            </p>
            {filtered ? (
              <Button variant="outline" onClick={reset}>
                Xóa bộ lọc
              </Button>
            ) : (
              <Link className={buttonVariants({ className: 'op-join-button' })} to="/my-bookings">
                Xem lịch đặt của tôi
              </Link>
            )}
          </div>
        )}
        <ul className="op-session-grid">
          {visible.map((session) => (
            <li key={session.id}>
              <OpenPlayCard
                distance={
                  nearby.position
                    ? distanceLabel(distanceKm(nearby.position, location(session)))
                    : null
                }
                session={session}
                onChanged={(updated) =>
                  setSessions((current) =>
                    current.map((item) => (item.id === updated.id ? updated : item)),
                  )
                }
              />
            </li>
          ))}
        </ul>
      </section>
      <aside className="op-community-note">
        <span>
          <Users size={21} aria-hidden="true" />
        </span>
        <p>
          <strong>Chung sân. Chung tinh thần.</strong>
          <br />
          Đến đúng giờ, tôn trọng đồng đội và cùng tạo nên một buổi chơi thật vui.
        </p>
        <span className="op-note-mark" aria-hidden="true">
          PLAY TOGETHER ↗
        </span>
      </aside>
    </main>
  );
}
