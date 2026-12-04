import { canAccessAdminPage } from '@/services/admin-page-access';
import { Link } from 'react-router-dom';
import { useEffect, useState } from 'react';
import {
  CheckCircle2,
  CreditCard,
  XCircle,
  CircleCheck,
  ArrowLeft,
  ArrowRight,
  BarChart3,
  CalendarDays,
  ChevronDown,
  Flame,
  Filter,
  Goal,
  MoreHorizontal,
  Play,
  Trophy,
  Zap,
  MapPin,
  Clock,
  Users,
  MessageSquare,
} from 'lucide-react';
import { getDashboard, dashboardDate } from '@/services/dashboardService';
import api from '@/config/axiosClient';
import { getAuthClaims } from '@/services/authz';
import { useAdminSupportInbox } from '@/admin/components/admin-shell';
import { Button } from '@/components/ui/button';
import { Avatar, AvatarFallback, AvatarImage } from '@/components/ui/avatar';
import { useVenueDirectory } from '@/services/use-venue-directory';
import { DirectoryStatus } from '@/components/shared/directory-status';
import { cn } from '@/services/utils';
import { AnalyticsView } from '@/admin/components/dashboard/analytics-view';
import { VenueDashboardMap } from '@/admin/components/venue-dashboard-map';
import './dashboard-layout.css';

export default function DashboardPage() {
  const [tab, setTab] = useState('Tất cả');
  const [selectedWorkspaceTab, setWorkspaceTab] = useState('bookings');
  const [range, setRange] = useState('7d'),
    [data, setData] = useState(null),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(''),
    [revision, setRevision] = useState(0);
  const [messages, setMessages] = useState(null),
    [messageError, setMessageError] = useState('');
  const claims = getAuthClaims({ mergeStoredUser: false });
  const { canAccessSupport: supportAllowed, openSupportCount } = useAdminSupportInbox();
  const bookingsAllowed =
    canAccessAdminPage('/admin/bookings', claims) && data?.canViewBookings !== false;
  const matchesAllowed =
    canAccessAdminPage('/admin/matches', claims) && data?.canViewMatches !== false;
  const tournamentsAllowed =
    canAccessAdminPage('/admin/tournaments', claims) && data?.canViewTournaments !== false;
  const venuesAllowed = canAccessAdminPage('/admin/venues', claims);
  const courtsAllowed = canAccessAdminPage('/admin/schedule', claims);
  const teamsAllowed = canAccessAdminPage('/admin/teams', claims);
  const workspaceTabs = [
    ['bookings', 'Đặt sân', Zap, bookingsAllowed],
    ['live', 'Trực tiếp', Play, matchesAllowed],
    ['messages', 'Tin nhắn', MessageSquare, supportAllowed],
    ['analytics', 'Thống kê', BarChart3, bookingsAllowed],
    ['tournaments', 'Giải đấu', Trophy, tournamentsAllowed],
    ['venues', 'Cơ sở', Goal, venuesAllowed],
  ].filter(([, , , visible]) => visible);
  const workspaceTab = workspaceTabs.some(([id]) => id === selectedWorkspaceTab)
    ? selectedWorkspaceTab
    : workspaceTabs[0]?.[0];
  const liveMode = workspaceTab === 'live';
  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError('');
    setData(null);
    getDashboard(range, request.signal)
      .then((d) => {
        if (!request.signal.aborted) setData(d);
      })
      .catch((e) => {
        if (!request.signal.aborted)
          setError(e.response?.data?.message || 'Không tải được dữ liệu tổng quan.');
      })
      .finally(() => {
        if (!request.signal.aborted) setLoading(false);
      });
    return () => request.abort();
  }, [range, revision]);
  useEffect(() => {
    if (!supportAllowed) return;
    const request = new AbortController();
    api
      .get('/staff/support/conversations', { params: { page: 0, size: 6 }, signal: request.signal })
      .then(({ data }) => {
        if (!request.signal.aborted) setMessages(data);
      })
      .catch((e) => {
        if (!request.signal.aborted)
          setMessageError(e.response?.data?.message || 'Không tải được hội thoại.');
      });
    return () => request.abort();
  }, [supportAllowed, revision]);
  const venueResource = useVenueDirectory(true, venuesAllowed);
  const venues = venueResource.data;
  const featured = venues.filter((venue) => venue.status === 'ACTIVE').slice(0, 3);
  const ongoingTournaments = data?.tournaments || [];
  const teams = data?.teams || [];
  const liveMatches = (data?.matches || []).filter((m) => m.status === 'IN_PROGRESS');
  const filteredBookings = (data?.bookings || []).filter((b) =>
    tab === 'Đã xác nhận'
      ? ['CONFIRMED', 'PAID', 'COMPLETED'].includes(b.status)
      : tab === 'Chờ thanh toán'
        ? b.status === 'PENDING'
        : true,
  );

  return (
    <main className="sports-page dashboard-page motion-page">
      <section className="league-hero motion-reveal motion-reveal-hero">
        <div className="hero-copy motion-reveal motion-delay-1">
          <div className="league-ball">
            <Trophy className="size-12" strokeWidth={1.6} />
            <span className="league-plus">+</span>
          </div>
          <div className="admin-accent-title">
            <span className="subpage-heading-mark" aria-hidden="true" />
            <div>
              <p className="eyebrow">SPORTHUB ADMIN</p>
              <h1>Quản lý Sân &amp; Giải đấu</h1>
            </div>
          </div>
        </div>
        <div className="hero-match-grid motion-reveal motion-delay-2">
          {matchesAllowed &&
            (loading ? (
              <article className="match-card dashboard-empty-match p-4" role="status">
                Đang tải trận đấu…
              </article>
            ) : error ? (
              <article className="match-card dashboard-empty-match p-4">
                <p role="alert">{error}</p>
                <Button variant="outline" size="sm" onClick={() => setRevision((n) => n + 1)}>
                  Thử lại
                </Button>
              </article>
            ) : liveMatches.length ? (
              liveMatches.slice(0, 2).map((match) => <LiveMatchCard key={match.id} match={match} />)
            ) : (
              <article className="match-card dashboard-empty-match p-4">
                <div className="match-meta">TRẬN ĐẤU</div>
                <p className="text-sm">Hiện chưa có trận đang thi đấu.</p>
              </article>
            ))}
          {venuesAllowed && (
            <>
              <DirectoryStatus
                resource={venueResource}
                emptyMessage="Chưa có cơ sở được phân công."
              />
              {featured.slice(0, 2).map((venue) => (
                <HeroVenueCard key={venue.id} venue={venue} />
              ))}
            </>
          )}
        </div>
      </section>

      {workspaceTab && (
        <section className="sports-workspace motion-reveal motion-reveal-workspace">
          <div className="workspace-main">
            {workspaceTabs.length > 0 && (
              <div className="workspace-tabs">
                {workspaceTabs.map(([id, label, Icon]) => (
                  <button
                    key={id}
                    type="button"
                    className={cn(
                      'workspace-tab cursor-pointer',
                      id === 'live' && 'workspace-tab-live',
                      workspaceTab === id &&
                        (id === 'live' ? 'workspace-tab-live-active' : 'workspace-tab-active'),
                    )}
                    aria-pressed={workspaceTab === id}
                    onClick={() => setWorkspaceTab(id)}
                  >
                    <span className={id === 'live' ? 'live-button-icon' : 'relative'}>
                      <Icon className="size-4" aria-hidden="true" />
                      {id === 'messages' && openSupportCount > 0 && (
                        <span title="Số hội thoại hỗ trợ đang mở" className="notification-dot">
                          {openSupportCount > 99 ? '99+' : openSupportCount}
                        </span>
                      )}
                    </span>
                    {label}
                    {id === 'live' && <span className="live-button-dot" aria-hidden="true" />}
                  </button>
                ))}
              </div>
            )}


            {workspaceTab === 'analytics' && (
              <div className="p-4 sm:p-6">
                <AnalyticsView
                  data={data}
                  range={range}
                  onRangeChange={setRange}
                  loading={loading}
                  error={error}
                />
              </div>
            )}


            {(workspaceTab === 'bookings' || liveMode) && (
              <div className="games-panel">
                <div className="panel-heading">
                  <div>
                    <h2>
                      {liveMode ? (
                        <>
                          Trận <span>đang thi đấu</span>
                        </>
                      ) : (
                        <>
                          Lịch đặt <span>sân hôm nay</span>
                        </>
                      )}
                    </h2>
                    {!liveMode && (
                      <div className="game-filter-tabs">
                        {['Tất cả', 'Đã xác nhận', 'Chờ thanh toán'].map((item) => (
                          <button
                            key={item}
                            onClick={() => setTab(item)}
                            className={cn(tab === item && 'game-filter-active')}
                          >
                            {item}
                          </button>
                        ))}
                      </div>
                    )}
                  </div>
                  <div className="heading-actions">
                    <span className="date-button">
                      <CalendarDays className="size-4" />
                      {dashboardDate(data?.today)}
                    </span>
                    {!liveMode && (
                      <Link to="/admin/bookings" className="filter-button">
                        <Filter className="size-4" /> LỌC
                      </Link>
                    )}
                  </div>
                </div>
                {!liveMode && (
                  <div className="league-row dashboard-list-head" aria-hidden="true">
                    <span>Giờ chơi</span>
                    <span>Sân / Khách đặt</span>
                    <span>Môn / Số khung giờ</span>
                    <span>Trạng thái</span>
                    <span />
                  </div>
                )}
                <div className="games-list">
                  {loading ? (
                    <p className="p-5 text-sm text-muted-foreground" role="status">
                      Đang tải dữ liệu tổng quan…
                    </p>
                  ) : error ? (
                    <p className="p-5 text-sm text-destructive" role="alert">
                      {error}
                    </p>
                  ) : liveMode ? (
                    liveMatches.length ? (
                      liveMatches.map((m) => (
                        <Link
                          key={m.id}
                          to={'/admin/matches?tournamentId=' + m.tournamentId}
                          className="game-row dashboard-live-row"
                        >
                          <div className="game-time">
                            <strong>Đang đấu</strong>
                          </div>
                          <div className="game-teams">
                            <small>{m.tournamentName}</small>
                            <strong>
                              {m.homeName || 'Chờ đội'} – {m.awayName || 'Chờ đội'}
                            </strong>
                            <span>{m.courtName || 'Chưa xếp sân'}</span>
                          </div>
                          <span className="odd-pill odd-active">Đang thi đấu</span>
                        </Link>
                      ))
                    ) : (
                      <p className="p-5 text-sm text-muted-foreground">
                        Hiện chưa có trận đang thi đấu.
                      </p>
                    )
                  ) : !data?.canViewBookings ? (
                    <p className="p-5 text-sm text-muted-foreground">
                      Bạn chưa có quyền xem lịch đặt sân.
                    </p>
                  ) : filteredBookings.length ? (
                    filteredBookings.map((row) => (
                      <BookingRow
                        key={`${row.bookingId}.${row.courtId}.${row.day}`}
                        row={row}
                        pending={row.status === 'PENDING'}
                      />
                    ))
                  ) : (
                    <p className="p-5 text-sm text-muted-foreground">
                      Không có lượt đặt phù hợp hôm nay.
                    </p>
                  )}
                </div>
              </div>
            )}


            {workspaceTab === 'tournaments' && (
              <div className="p-4 sm:p-6 flex flex-col gap-4">
                <div className="flex items-center justify-between">
                  <div>
                    <h2 className="text-lg font-bold">Giải đấu đang diễn ra &amp; Mở đăng ký</h2>
                    <p className="text-xs text-muted-foreground">
                      Theo dõi tiến độ tổ chức và số đội đăng ký
                    </p>
                  </div>
                  <Link
                    to="/admin/tournaments"
                    className="text-xs font-semibold text-primary hover:underline"
                  >
                    Xem tất cả giải đấu →
                  </Link>
                </div>
                <div className="grid gap-3 sm:grid-cols-2">
                  {!loading && !ongoingTournaments.length && (
                    <p className="text-sm text-muted-foreground">
                      {data?.canViewTournaments
                        ? 'Chưa có giải đang hoặc sắp diễn ra.'
                        : 'Bạn chưa có quyền quản lý giải đấu.'}
                    </p>
                  )}
                  {ongoingTournaments.map((t) => (
                    <div key={t.id} className="flex flex-col gap-2 rounded-xl border bg-card p-4">
                      <div className="flex items-start justify-between gap-2">
                        <h3 className="font-semibold text-sm leading-tight">{t.name}</h3>
                        <span
                          className={cn(
                            'rounded px-2 py-0.5 text-[11px] font-bold',
                            t.status === 'ONGOING'
                              ? 'bg-primary text-primary-foreground'
                              : 'bg-accent text-accent-foreground',
                          )}
                        >
                          {t.status === 'ONGOING' ? 'Đang diễn ra' : 'Sắp diễn ra'}
                        </span>
                      </div>
                      <div className="flex items-center justify-between text-xs text-muted-foreground mt-2">
                        <span>
                          {"Đội tham gia: "}
                          <b>
                            {t.approvedTeams}/{t.maxTeams ?? '—'}
                          </b>
                        </span>
                        <span>
                          {dashboardDate(t.startDate)} – {dashboardDate(t.endDate)}
                        </span>
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}


            {workspaceTab === 'venues' && (
              <div className="p-4 sm:p-6 flex flex-col gap-4">
                <div className="flex items-center justify-between">
                  <div>
                    <h2 className="text-lg font-bold">Danh sách cơ sở thể thao</h2>
                    <p className="text-xs text-muted-foreground">
                      Tình trạng hoạt động và số lượng sân
                    </p>
                  </div>
                  <Link
                    to="/admin/venues"
                    className="text-xs font-semibold text-primary hover:underline"
                  >
                    Quản lý cơ sở →
                  </Link>
                </div>
                <VenueDashboardMap />
              </div>
            )}


            {workspaceTab === 'messages' && (
              <div className="p-4 sm:p-6 flex flex-col gap-4">
                <div className="flex items-center justify-between">
                  <div>
                    <h2 className="text-lg font-bold">Tin nhắn &amp; Phản hồi gần nhất</h2>
                    <p className="text-xs text-muted-foreground">
                      Tin nhắn từ khách đặt sân và đối tác
                    </p>
                  </div>
                  <Link
                    to="/admin/messages"
                    className="text-xs font-semibold text-primary hover:underline"
                  >
                    Mở hộp thư →
                  </Link>
                </div>
                <div className="flex flex-col divide-y rounded-xl border bg-card">
                  {!supportAllowed ? (
                    <p className="p-4 text-sm text-muted-foreground">
                      Bạn chưa có quyền xem hộp thư hỗ trợ.
                    </p>
                  ) : messageError ? (
                    <p className="p-4 text-sm text-destructive" role="alert">
                      {messageError}
                    </p>
                  ) : !messages ? (
                    <p className="p-4 text-sm" role="status">
                      Đang tải hội thoại…
                    </p>
                  ) : !messages.content.length ? (
                    <p className="p-4 text-sm text-muted-foreground">
                      Chưa có hội thoại trong phạm vi hỗ trợ.
                    </p>
                  ) : (
                    messages.content.map((c) => (
                      <Link
                        to="/admin/messages"
                        key={c.id}
                        className="p-3.5 flex items-start gap-3"
                      >
                        <div className="size-8 rounded-full bg-primary/10 flex items-center justify-center font-bold text-xs text-primary">
                          {(c.customer?.fullName || c.customer?.username || 'Khách').slice(0, 2)}
                        </div>
                        <div className="flex flex-col gap-1">
                          <div className="flex items-center gap-2">
                            <span className="text-xs font-semibold">
                              {c.customer?.fullName || c.customer?.username || 'Khách hàng'}
                            </span>
                            <span className="text-[10px] text-muted-foreground">
                              {c.lastMessageAt?.slice(0, 16).replace('T', ' ') ||
                                'Chưa có tin nhắn'}
                            </span>
                          </div>
                          <p className="text-xs text-muted-foreground">{c.subject}</p>
                        </div>
                      </Link>
                    ))
                  )}
                </div>
              </div>
            )}

            {venuesAllowed && (
              <div className="gallery-strip">
                <span>
                  <Flame className="size-4 text-primary" /> CƠ SỞ NỔI BẬT
                </span>
                {featured.map((venue) => (
                  <Link
                    key={venue.id}
                    to={`/admin/venues/${venue.id}`}
                    className="dashboard-gallery-venue"
                    title={venue.name}
                  >
                    {venue.imageUrl ? (
                      <img src={venue.imageUrl} alt={venue.name} />
                    ) : (
                      <span>{venue.name}</span>
                    )}
                  </Link>
                ))}
                <ArrowRight className="ml-auto size-4" />
              </div>
            )}
          </div>

          {tournamentsAllowed && (
            <aside className="standings-panel">
              <div className="standings-title">
                <div>
                  <small>ĐỘI ĐÃ ĐƯỢC DUYỆT</small>
                  <h2>
                    Đội <span>thi đấu</span>
                  </h2>
                </div>
              </div>
              <div className="club-grid">
                {!loading && !teams.length && (
                  <p className="p-3 text-xs text-muted-foreground">
                    {data?.canViewTournaments
                      ? 'Chưa có đội được duyệt.'
                      : 'Bạn chưa có quyền xem dữ liệu giải.'}
                  </p>
                )}
                {teams.slice(0, 9).map((team) => (
                  <div key={team.id} className="club-item">
                    <div className="club-avatar">{team.name.slice(0, 2)}</div>
                    <span title={team.name}>{team.name}</span>
                  </div>
                ))}
              </div>
              {teamsAllowed && (
                <Link to="/admin/teams" className="view-all">
                  Xem danh sách đội <ArrowRight className="size-4" />
                </Link>
              )}
            </aside>
          )}
        </section>
      )}

      {(bookingsAllowed || venuesAllowed || courtsAllowed) && (
        <section className="mini-stats motion-reveal motion-delay-3">
          {bookingsAllowed && (
            <div>
              <strong>{loading || error ? '—' : (data?.todayBookings ?? '—')}</strong>
              <span>lượt đặt hôm nay</span>
            </div>
          )}
          {venuesAllowed && (
            <div>
              <strong>{loading || error ? '—' : (data?.activeVenues ?? '—')}</strong>
              <span>cơ sở hoạt động</span>
            </div>
          )}
          {courtsAllowed && (
            <div>
              <strong>{loading || error ? '—' : (data?.courtCount ?? '—')}</strong>
              <span>sân trong phạm vi</span>
            </div>
          )}
          {venuesAllowed && (
            <div>
              <strong>{loading || error ? '—' : (data?.venueCount ?? '—')}</strong>
              <span>cơ sở thể thao</span>
            </div>
          )}
        </section>
      )}
    </main>
  );
}

function HeroVenueCard({ venue }) {
  const [imageFailed, setImageFailed] = useState(false);
  const address = [venue.address, venue.district, venue.city].filter(Boolean).join(', ');
  const hours =
    venue.openTime && venue.closeTime
      ? `${venue.openTime.slice(0, 5)}–${venue.closeTime.slice(0, 5)}`
      : null;
  return (
    <Link
      to={`/admin/venues/${venue.id}`}
      className="match-card dashboard-venue-card"
      aria-label={'Xem cơ sở ' + venue.name}
    >
      <div className="dashboard-venue-media">
        {venue.imageUrl && !imageFailed ? (
          <img
            src={venue.imageUrl}
            alt={venue.name}
            loading="lazy"
            onError={() => setImageFailed(true)}
          />
        ) : (
          <div className="dashboard-venue-image-fallback">
            <Goal size={38} strokeWidth={1.4} />
            <span>Cơ sở thể thao</span>
          </div>
        )}
        <span className="dashboard-venue-shade" aria-hidden="true" />
        <span className="dashboard-venue-active">
          <span aria-hidden="true" />
          Hoạt động
        </span>
        <span className="dashboard-venue-category">
          <Goal size={13} aria-hidden="true" />
          Cơ sở thể thao
        </span>
      </div>
      <div className="dashboard-venue-content">
        <h2 title={venue.name}>{venue.name}</h2>
        <p className="dashboard-venue-address" title={address}>
          <MapPin size={14} aria-hidden="true" />
          <span>{address || 'Chưa cập nhật địa chỉ'}</span>
        </p>
        <div className="dashboard-venue-footer">
          {hours ? (
            <span>
              <Clock size={13} aria-hidden="true" />
              {hours}
            </span>
          ) : (
            <span>Thông tin cơ sở</span>
          )}
          <strong>Xem chi tiết</strong>
        </div>
      </div>
    </Link>
  );
}

function LiveMatchCard({ match }) {
  const at = match.scheduledStartAt
    ? new Date(match.scheduledStartAt + 'Z').toLocaleTimeString('vi-VN', {
        timeZone: 'Asia/Ho_Chi_Minh',
        hour: '2-digit',
        minute: '2-digit',
      })
    : 'Đang thi đấu';
  return (
    <Link to={'/admin/matches?tournamentId=' + match.tournamentId} className="match-card">
      <div className="match-scoreline">
        <span className="score-live">{at}</span>
        <div className="team-badges">
          {[match.homeLogoUrl, match.awayLogoUrl].map((logoUrl, side) => (
            <Avatar key={side} className="size-9 bg-card">
              <AvatarImage
                key={logoUrl}
                src={logoUrl || undefined}
                alt=""
                referrerPolicy="no-referrer"
                className="object-contain"
              />
              <AvatarFallback>
                <Users size={17} aria-hidden="true" />
              </AvatarFallback>
            </Avatar>
          ))}
        </div>
      </div>
      <div className="match-meta">
        <span className="live-label">LIVE</span>
        <span>{match.tournamentName}</span>
      </div>
      <div className="match-teams">
        <span>{match.homeName || 'Chờ xác định đội'}</span>
        <b>{match.homeScore ?? '—'}</b>
        <span>{match.awayName || 'Chờ xác định đội'}</span>
        <b>{match.awayScore ?? '—'}</b>
      </div>
    </Link>
  );
}
function BookingRow({ row, pending }) {
  const status = {
    PENDING: 'Chờ thanh toán',
    CONFIRMED: 'Đã xác nhận',
    PAID: 'Đã thanh toán',
    COMPLETED: 'Hoàn tất',
    CANCELLED: 'Đã hủy',
    EXPIRED: 'Hết hiệu lực',
  };
  const Icon =
    {
      PENDING: Clock,
      CONFIRMED: CheckCircle2,
      PAID: CreditCard,
      COMPLETED: CircleCheck,
      CANCELLED: XCircle,
      EXPIRED: Clock,
    }[row.status] || Clock;
  const tone =
    {
      PENDING: 'pending',
      CONFIRMED: 'confirmed',
      PAID: 'paid',
      COMPLETED: 'completed',
      CANCELLED: 'cancelled',
      EXPIRED: 'expired',
    }[row.status] || 'expired';
  return (
    <Link
      to={`/admin/bookings?venueId=${row.venueId}&bookingId=${row.bookingId}`}
      className="game-row motion-reveal-row"
    >
      <div className="game-time">
        <strong>
          {row.ranges?.map((r) => r.start.slice(0, 5) + '–' + r.end.slice(0, 5)).join(', ') || '—'}
        </strong>
        <small>{dashboardDate(row.day)}</small>
      </div>
      <div className="game-teams">
        <small>{row.venueName}</small>
        <strong>{row.courtName}</strong>
        <span>
          {row.customerName} · {row.bookingCode}
        </span>
      </div>
      <div className="game-score">
        <strong className={pending ? 'live-text' : ''}>{row.sportName}</strong>
        <span>{row.slotCount} khung giờ</span>
      </div>
      <span className={'odd-pill dashboard-booking-status dashboard-status-' + tone}>
        <Icon size={14} aria-hidden="true" />
        <span>{status[row.status] || row.status}</span>
      </span>
      <BarChart3 className="size-4 text-primary" />
    </Link>
  );
}
