import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { hasPermission } from '@/services/authz';
import { Link, useSearchParams } from 'react-router-dom';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
} from '@/components/ui/dialog';
import TournamentResultV2Panel from '@/admin/components/TournamentResultV2Panel';
import { PageHeader, StatusBadge } from '@/components/shared';
import { Button, buttonVariants } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Skeleton } from '@/components/ui/skeleton';
import {
  Trophy,
  ArrowLeft,
  ArrowRight,
  CircleAlert,
  Swords,
  CalendarDays,
  ShieldCheck,
  Search,
  SlidersHorizontal,
} from 'lucide-react';
import './matches.css';
const statuses = {
  CREATED: ['Chờ xếp lịch', 'warning'],
  SCHEDULED: ['Chờ thi đấu', 'info'],
  IN_PROGRESS: ['Đang thi đấu', 'success'],
  COMPLETED: ['Đã kết thúc', 'neutral'],
  CANCELLED: ['Đã hủy', 'destructive'],
  PENDING: ['Chờ xếp lịch', 'warning'],
  BYE: ['Miễn đấu', 'neutral'],
};
const matchTime = (value) =>
  value
    ? value.slice(0, 10).split('-').reverse().join('/') + ' · ' + value.slice(11, 16)
    : 'Chưa có lịch thi đấu';
function MatchStatus({ status }) {
  const [label, tone] = statuses[status] || [status || 'Chưa xác định', 'neutral'];
  return <StatusBadge tone={tone}>{label}</StatusBadge>;
}

import { useEffect, useRef, useState, useCallback } from 'react';
import { getStaffMatches, getMatchTournaments } from '@/services/matchService';

export function StaffMatchControl({ match, onOperate, canManage = true }) {
  const [clock, setClock] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setClock(Date.now()), 30000);
    return () => clearInterval(timer);
  }, []);
  const start = match.scheduledStartAt;
  const scheduled = start
    ? Date.parse(/(?:Z|[+-]\d{2}:\d{2})$/.test(start) ? start : start + 'Z')
    : NaN;
  const late = match.status === 'SCHEDULED' && Number.isFinite(scheduled) && scheduled < clock;
  const live = match.status === 'IN_PROGRESS',
    completed = match.status === 'COMPLETED';
  const label =
    !canManage || completed || match.status === 'CANCELLED' ? 'Xem trận đấu' : 'Điều hành trận đấu';
  const date = Number.isFinite(scheduled)
    ? new Intl.DateTimeFormat('vi-VN', {
        timeZone: 'Asia/Ho_Chi_Minh',
        day: '2-digit',
        month: '2-digit',
      }).format(scheduled)
    : 'Chưa xếp lịch';
  const time = Number.isFinite(scheduled)
    ? new Intl.DateTimeFormat('vi-VN', {
        timeZone: 'Asia/Ho_Chi_Minh',
        hour: '2-digit',
        minute: '2-digit',
        hour12: false,
      }).format(scheduled)
    : '';
  return (
    <button
      type="button"
      className={'match-tile' + (live ? ' is-live' : late ? ' is-late' : '')}
      onClick={() => onOperate(match)}
      aria-label={label}
    >
      <span className="match-tile-heading">
        <span>{match.tournamentName || 'Giải đấu'}</span>
        <small>{match.roundName || 'Chưa cập nhật vòng đấu'}</small>
      </span>
      <span className="match-tile-main">
        <span className="match-tile-teams">
          {[0, 1].map((side) => {
            const name = match[side === 0 ? 'team1Name' : 'team2Name'] || 'Chờ xác định đội';
            const winner =
              completed &&
              match.winnerTournamentTeamId != null &&
              match.winnerTournamentTeamId ===
                match[side === 0 ? 'team1TournamentTeamId' : 'team2TournamentTeamId'];
            return (
              <span className={'match-tile-team' + (winner ? ' is-winner' : '')} key={side}>
                <span className="match-tile-initial" aria-hidden="true">
                  {name.trim().slice(0, 1).toLocaleUpperCase('vi-VN')}
                </span>
                <span className="match-tile-name">{name}</span>
                {winner && (
                  <span className="match-tile-winner" aria-label="Đội thắng">
                    ▸
                  </span>
                )}
                <strong className="match-tile-score">
                  {completed ? (match[side === 0 ? 'team1Score' : 'team2Score'] ?? '—') : '—'}
                </strong>
              </span>
            );
          })}
        </span>
        <span className="match-tile-aside">
          <MatchStatus status={match.status} />
          {late && <span className="match-tile-late">Trễ lịch</span>}
          <time>
            {date}
            <small>{time}</small>
          </time>
        </span>
      </span>
      <span className="match-tile-footer">
        {completed
          ? 'Xem kết quả'
          : match.status === 'CANCELLED'
            ? 'Xem thông tin'
            : 'Mở điều hành trận đấu'}
        <Swords size={13} aria-hidden="true" />
      </span>
    </button>
  );
}

export default function MatchesPage() {
  const canRead = hasPermission(['VIEW_MATCHES', 'MANAGE_MATCHES']),
    canManage = hasPermission(['MANAGE_MATCHES']);
  const [searchParams] = useSearchParams();
  const routeTournament = searchParams.get('tournamentId');
  const tournamentId = /^[1-9][0-9]*$/.test(routeTournament ?? '') ? routeTournament : null;
  const [catalog, setCatalog] = useState({ items: [], loading: true, error: '' });
  const [catalogRevision, setCatalogRevision] = useState(0);
  const [query, setQuery] = useState('');
  useEffect(() => {
    if (!canRead) return;
    const request = new AbortController();
    setCatalog({ items: [], loading: true, error: '' });
    getMatchTournaments(request.signal)
      .then(({ data }) => {
        if (!request.signal.aborted) setCatalog({ items: data, loading: false, error: '' });
      })
      .catch(() => {
        if (!request.signal.aborted)
          setCatalog({ items: [], loading: false, error: 'Không tải được danh sách giải đấu.' });
      });
    return () => request.abort();
  }, [canRead, catalogRevision]);
  if (!canRead) return <p role="alert">Bạn chưa có quyền xem trận đấu.</p>;

  function tournamentLink(id) {
    const next = new URLSearchParams(searchParams);
    if (id == null) next.delete('tournamentId');
    else next.set('tournamentId', String(id));
    return { search: next.toString() };
  }

  const selectedTournament = catalog.items.find((item) => String(item.id) === tournamentId);
  const searchName = (value) => value.trim().toLocaleLowerCase('vi-VN')
    .normalize('NFD').replace(/\p{M}/gu, '').replaceAll('đ', 'd');
  const normalizedQuery = searchName(query);
  const visibleTournaments = catalog.items
    .filter((item) => searchName(item.name).includes(normalizedQuery))
    .sort((a, b) => Number(b.id) - Number(a.id));
  const tournamentAction = canManage ? 'Điều hành trận đấu' : 'Xem trận đấu';

  return (
    <main className="venue-module matches-page">
      <PageHeader
        headingAs="h1"
        title="Điều hành trận đấu"
        description={tournamentId
          ? 'Theo dõi các cặp đấu và kết quả của giải.'
          : 'Chọn giải đấu để mở danh sách trận và lịch thi đấu.'}
      />
      {tournamentId ? (
        <TournamentMatches
          key={tournamentId}
          tournamentId={tournamentId}
          tournament={selectedTournament}
          backLink={tournamentLink(null)}
          canManage={canManage}
        />
      ) : (
        <section className="grid min-w-0 gap-4" aria-labelledby="match-tournament-heading">
          <div className="flex flex-col gap-4 rounded-2xl border border-border bg-card p-4 shadow-sm sm:flex-row sm:items-center sm:justify-between sm:px-5">
            <h2 id="match-tournament-heading" className="flex items-center gap-3 text-base font-semibold">
              <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-success/10 text-success-ink">
                <Trophy size={18} aria-hidden="true" />
              </span>
              Danh sách giải đấu
            </h2>
            <label className="match-tournament-search relative block w-full sm:max-w-xs">
              <span className="sr-only">Tìm giải theo tên</span>
              <Search size={16} aria-hidden="true" className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-muted-foreground" />
              <Input
                className="h-10 w-full"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="Tìm giải theo tên…"
              />
            </label>
          </div>
          {routeTournament !== null && <p className="match-error" role="alert">Mã giải trên đường dẫn không hợp lệ.</p>}
          {catalog.loading ? (
            <div role="status">
              <span className="sr-only">Đang tải danh sách giải đấu…</span>
              <div aria-hidden="true" className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
                {['block', 'hidden sm:block', 'hidden lg:block'].map((visibility) => (
                  <div
                    key={visibility}
                    className={`rounded-2xl border border-border bg-card p-4 shadow-sm ${visibility}`}
                  >
                    <div className="mb-5 flex items-center gap-3">
                      <Skeleton className="size-11 shrink-0 rounded-xl motion-reduce:animate-none" />
                      <Skeleton className="h-4 w-2/3 motion-reduce:animate-none" />
                    </div>
                    <Skeleton className="h-9 w-full rounded-lg motion-reduce:animate-none" />
                  </div>
                ))}
              </div>
            </div>
          ) : catalog.error ? (
            <div className="grid justify-items-center gap-3 rounded-2xl border border-border bg-card p-6 text-center shadow-sm">
              <span className="grid size-11 place-items-center rounded-xl bg-destructive/10 text-destructive">
                <CircleAlert size={21} aria-hidden="true" />
              </span>
              <p className="font-semibold" role="alert">{catalog.error}</p>
              <Button variant="outline" onClick={() => setCatalogRevision((n) => n + 1)}>Thử lại</Button>
            </div>
          ) : visibleTournaments.length ? (
            <ul className="grid min-w-0 gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {visibleTournaments.map((item) => (
                <li key={item.id} className="relative flex min-w-0 flex-col gap-4 rounded-2xl border border-border bg-card p-4 shadow-sm transition-[border-color,box-shadow] hover:border-success/45 hover:shadow-md focus-within:border-success/45 motion-reduce:transition-none">
                  <div className="flex min-w-0 items-start gap-3">
                    <span className="grid size-11 shrink-0 place-items-center rounded-xl border border-success/15 bg-success/10 text-success-ink">
                      <Trophy size={20} aria-hidden="true" />
                    </span>
                    <div className="min-w-0 self-center">
                      <h3 className="text-base font-semibold leading-snug [overflow-wrap:anywhere]">{item.name}</h3>
                      {(item.sportName || item.status) && (
                        <div className="mt-1 flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
                          {item.sportName && <span>{item.sportName}</span>}
                          {item.status && <StatusBadge tone="neutral">{tournamentStatuses[item.status] || item.status}</StatusBadge>}
                        </div>
                      )}
                    </div>
                  </div>
                  <Link
                    to={tournamentLink(item.id)}
                    aria-label={`${tournamentAction} — ${item.name}`}
                    className={buttonVariants({
                      size: 'lg',
                      className: 'mt-auto w-full justify-between px-3 after:absolute after:inset-0 after:rounded-2xl focus-visible:after:ring-2 focus-visible:after:ring-ring',
                    })}
                  >
                    {tournamentAction}
                    <ArrowRight aria-hidden="true" />
                  </Link>
                </li>
              ))}
            </ul>
          ) : (
            <div className="grid justify-items-center gap-3 rounded-2xl border border-dashed border-border bg-card p-6 text-center">
              <span className="grid size-11 place-items-center rounded-xl bg-muted text-muted-foreground">
                {catalog.items.length ? <Search size={21} aria-hidden="true" /> : <Trophy size={21} aria-hidden="true" />}
              </span>
              <h3 className="font-semibold">{catalog.items.length ? 'Không tìm thấy giải phù hợp' : 'Chưa có giải đấu'}</h3>
              {catalog.items.length > 0 && (
                <Button variant="outline" onClick={() => setQuery('')}>Xóa tìm kiếm</Button>
              )}
            </div>
          )}
        </section>
      )}
    </main>
  );
}

const tournamentStatuses = {
  UPCOMING: 'Sắp diễn ra',
  REGISTRATION_OPEN: 'Đang mở đăng ký',
  ONGOING: 'Đang diễn ra',
  COMPLETED: 'Đã kết thúc',
  CANCELLED: 'Đã hủy',
};

function TournamentMatches({ tournamentId, tournament, backLink, canManage }) {
  const [items, setItems] = useState([]),
    [page, setPage] = useState(0),
    [last, setLast] = useState(true);
  const [error, setError] = useState(''),
    [loading, setLoading] = useState(true);
  const [filters, setFilters] = useState({
    status: '',
    day: '',
    keyword: '',
  });
  const [selected, setSelected] = useState(null),
    [operationBusy, setOperationBusy] = useState(false);
  const [keyword, setKeyword] = useState('');
  const requests = useRef(0);
  const load = useCallback(async () => {
    const request = ++requests.current;
    setLoading(true);
    setError('');
    try {
      const { data } = await getStaffMatches(
        page,
        tournamentId,
        Object.fromEntries(Object.entries(filters).filter(([, value]) => value !== '')),
      );
      if (request === requests.current) {
        setItems(data.content.filter((match) => String(match.tournamentId) === tournamentId));
        setLast(data.last);
      }
    } catch (e) {
      if (request === requests.current) {
        setItems([]);
        setError(e.response?.data?.message || 'Không thể tải trận đấu.');
      }
    } finally {
      if (request === requests.current) setLoading(false);
    }
  }, [page, filters, tournamentId]);
  useEffect(() => {
    load();
    return () => {
      requests.current++;
    };
  }, [load]);
  useEffect(() => {
    if (keyword === filters.keyword) return;
    const timer = setTimeout(() => {
      setFilters((f) => (f.keyword === keyword ? f : { ...f, keyword }));
      setPage(0);
    }, 350);
    return () => clearTimeout(timer);
  }, [keyword, filters.keyword]);
  function changeFilter(name, value) {
    setFilters((f) => ({ ...f, [name]: value }));
    setPage(0);
  }
  function clearFilters() {
    setKeyword('');
    setFilters({ status: '', day: '', keyword: '' });
    setPage(0);
  }
  const filtered = Object.values(filters).some(Boolean);
  const liveCount = items.filter((m) => m.status === 'IN_PROGRESS').length;
  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="min-w-0 break-words text-xl font-semibold">
          {tournament?.name || items[0]?.tournamentName || `Giải đấu #${tournamentId}`}
        </h2>
        <Link to={backLink} className="inline-flex items-center gap-2 rounded-lg border bg-card px-3 py-2 text-sm font-medium hover:bg-muted focus-visible:outline-2 focus-visible:outline-ring">
          <ArrowLeft size={16} aria-hidden="true" /> Quay lại danh sách giải
        </Link>
      </div>
      <div className="matches-overview">
        <span className="matches-overview-icon">
          <Swords size={23} aria-hidden="true" />
        </span>
        <div>
          <strong>Quản lý trận đấu</strong>
          <p>Đang thi đấu trước · Trận chờ hôm nay được ưu tiên</p>
        </div>
        <span className="matches-overview-note">
          <ShieldCheck size={15} aria-hidden="true" />
          Điều hành theo quyền được cấp
        </span>
      </div>
      <section className="matches-filters" aria-label="Bộ lọc trận đấu">
        <div className="matches-filter-heading">
          <h2>
            <SlidersHorizontal size={16} aria-hidden="true" />
            Bộ lọc trận đấu
          </h2>
          <Button variant="ghost" size="sm" onClick={clearFilters}>
            Xóa bộ lọc
          </Button>
        </div>
        <div className="matches-filter-grid">
          <label className="matches-search">
            <span>Tên đội</span>
            <div>
              <Search size={16} aria-hidden="true" />
              <Input
                value={keyword}
                maxLength={150}
                placeholder="Tìm tên đội thi đấu…"
                onChange={(e) => setKeyword(e.target.value)}
              />
            </div>
          </label>
          <label>
            <span>Trạng thái</span>
            <NativeSearchableSelect value={filters.status} onChange={(e) => changeFilter('status', e.target.value)}>
              <option value="">Tất cả trạng thái</option>
              {['CREATED', 'SCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'].map((status) => (
                <option key={status} value={status}>
                  {statuses[status][0]}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
          <label>
            <span>Ngày thi đấu</span>
            <Input
              type="date"
              value={filters.day}
              onChange={(e) => changeFilter('day', e.target.value)}
            />
          </label>
        </div>
      </section>
      <section className="matches-list-section" aria-label="Danh sách trận đấu" aria-busy={loading}>
        <div className="matches-list-heading">
          <div>
            <CalendarDays size={18} aria-hidden="true" />
            <h2>Danh sách trận đấu</h2>
          </div>
          {!loading && !error && (
            <span>
              {items.length} trận trên trang
              {liveCount > 0 ? ' · ' + liveCount + ' đang thi đấu' : ''}
            </span>
          )}
        </div>
        {error ? (
          <div className="matches-empty">
            <Swords size={30} aria-hidden="true" />
            <p role="alert" className="match-error">
              {error}
            </p>
            <Button variant="outline" onClick={load}>
              Thử lại
            </Button>
          </div>
        ) : loading ? (
          <div className="matches-empty" role="status">
            <span className="matches-loading-dot" />
            Đang tải trận đấu…
          </div>
        ) : items.length ? (
          <div className="matches-list">
            {items.map((m) => (
              <StaffMatchControl
                key={m.id}
                match={m}
                onOperate={setSelected}
                canManage={canManage}
              />
            ))}
          </div>
        ) : (
          <div className="matches-empty">
            <span className="matches-empty-icon">
              <Swords size={28} aria-hidden="true" />
            </span>
            <h3>{filtered ? 'Không có trận đấu phù hợp' : 'Chưa có trận đấu'}</h3>
            <p>
              {filtered
                ? 'Thử đổi điều kiện hoặc xóa bộ lọc.'
                : 'Các trận đấu được xếp lịch sẽ xuất hiện tại đây.'}
            </p>
          </div>
        )}
      </section>
      {selected && (
        <Dialog
          open
          onOpenChange={(open) => {
            if (!open && !operationBusy) {
              setSelected(null);
              load();
            }
          }}
        >
          <DialogContent className="match-operations-dialog" showCloseButton={false}>
            <DialogHeader>
              <DialogTitle className="match-versus-title">
                <span className="match-versus-kicker">
                  <Swords size={15} aria-hidden="true" />
                  Cặp đấu
                </span>
                <span className="match-versus-grid">
                  <span className="match-versus-side match-versus-home">
                    <span className="match-versus-label">Đội 1</span>
                    <span className="match-versus-name">
                      {selected.team1Name || 'Chờ xác định đội'}
                    </span>
                  </span>
                  <span className="match-versus-separator" aria-label="đối đầu">
                    VS
                  </span>
                  <span className="match-versus-side match-versus-away">
                    <span className="match-versus-label">Đội 2</span>
                    <span className="match-versus-name">
                      {selected.team2Name || 'Chờ xác định đội'}
                    </span>
                  </span>
                </span>
              </DialogTitle>
              <DialogDescription>
                {selected.tournamentName} · Chọn sân, bắt đầu trận và ghi kết quả
              </DialogDescription>
            </DialogHeader>
            <div className="match-operations-body">
              {canManage ? (
                <TournamentResultV2Panel
                  key={selected.tournamentId + '.' + selected.id}
                  tournamentId={selected.tournamentId}
                  initialMatchId={selected.id}
                  matchMetadata={selected}
                  onBusyChange={setOperationBusy}
                />
              ) : (
                <section className="grid gap-3 p-4" aria-label="Thông tin trận đấu">
                  <MatchStatus status={selected.status} />
                  <p>{selected.roundName || 'Chưa cập nhật vòng đấu'}</p>
                  <p>{matchTime(selected.scheduledStartAt)}</p>
                  <p className="text-2xl font-bold">
                    {selected.team1Score ?? '—'} : {selected.team2Score ?? '—'}
                  </p>
                  <p className="text-sm text-muted-foreground">
                    Bạn có quyền xem. Cần quyền điều hành trận đấu để xếp lịch, chọn cầu thủ hoặc
                    ghi kết quả.
                  </p>
                </section>
              )}
            </div>
            <div className="match-operations-footer">
              <Button
                variant="outline"
                disabled={operationBusy}
                onClick={() => {
                  setSelected(null);
                  load();
                }}
              >
                Đóng điều hành trận đấu
              </Button>
            </div>
          </DialogContent>
        </Dialog>
      )}
      <nav className="matches-pagination" aria-label="Phân trang trận đấu">
        <Button
          variant="outline"
          size="sm"
          disabled={!page || loading}
          onClick={() => setPage((p) => p - 1)}
        >
          Trước
        </Button>
        <span>
          Trang <strong>{page + 1}</strong>
        </span>
        <Button
          variant="outline"
          size="sm"
          disabled={last || loading}
          onClick={() => setPage((p) => p + 1)}
        >
          Sau
        </Button>
      </nav>
    </>
  );
}
