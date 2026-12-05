import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { hasPermission } from '@/services/authz';
import { useSearchParams } from 'react-router-dom';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
} from '@/components/ui/dialog';
import TournamentResultV2Panel from '@/admin/components/TournamentResultV2Panel';
import { PageHeader, StatusBadge } from '@/components/shared';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import {
  Trophy,
  Swords,
  Clock3,
  Users,
  Play,
  CheckCircle2,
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
  const [items, setItems] = useState([]),
    [page, setPage] = useState(0),
    [last, setLast] = useState(true);
  const [error, setError] = useState(''),
    [loading, setLoading] = useState(true);
  const [searchParams, setSearchParams] = useSearchParams();
  const routeTournament = searchParams.get('tournamentId') || '';
  const [filters, setFilters] = useState({
    tournamentId: /^[1-9][0-9]*$/.test(routeTournament) ? routeTournament : '',
    status: '',
    day: '',
    keyword: '',
  });
  const [selected, setSelected] = useState(null),
    [operationBusy, setOperationBusy] = useState(false);
  useEffect(() => {
    setFilters((f) => ({
      ...f,
      tournamentId: /^[1-9][0-9]*$/.test(routeTournament) ? routeTournament : '',
    }));
    setPage(0);
  }, [routeTournament]);
  const [keyword, setKeyword] = useState(''),
    [tournaments, setTournaments] = useState([]),
    [tournamentError, setTournamentError] = useState('');
  const requests = useRef(0);
  const load = useCallback(async () => {
    if (!canRead) {
      setItems([]);
      setLoading(false);
      return;
    }
    const request = ++requests.current;
    setLoading(true);
    setError('');
    try {
      const { tournamentId, ...rest } = filters;
      const { data } = await getStaffMatches(
        page,
        tournamentId || undefined,
        Object.fromEntries(Object.entries(rest).filter(([, value]) => value !== '')),
      );
      if (request === requests.current) {
        setItems(data.content);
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
  }, [page, filters, canRead]);
  useEffect(() => {
    load();
    return () => {
      requests.current++;
    };
  }, [load]);
  useEffect(() => {
    if (!canRead) return;
    const request = new AbortController();
    getMatchTournaments(request.signal)
      .then(({ data }) => {
        if (!request.signal.aborted) setTournaments(data);
      })
      .catch(() => {
        if (!request.signal.aborted) setTournamentError('Không tải được danh sách giải đấu.');
      });
    return () => request.abort();
  }, [canRead]);
  useEffect(() => {
    const timer = setTimeout(() => {
      setFilters((f) => (f.keyword === keyword ? f : { ...f, keyword }));
      setPage(0);
    }, 350);
    return () => clearTimeout(timer);
  }, [keyword]);
  function changeFilter(name, value) {
    if (name === 'tournamentId') {
      setSearchParams(value ? { tournamentId: value } : {});
    }
    setFilters((f) => ({ ...f, [name]: value }));
    setPage(0);
  }
  function clearFilters() {
    setSearchParams({});
    setKeyword('');
    setFilters({ tournamentId: '', status: '', day: '', keyword: '' });
    setPage(0);
  }
  const filtered = Object.values(filters).some(Boolean);
  const liveCount = items.filter((m) => m.status === 'IN_PROGRESS').length;
  if (!canRead) return <p role="alert">Bạn chưa có quyền xem trận đấu.</p>;
  return (
    <main className="venue-module matches-page">
      <PageHeader
        headingAs="h1"
        title="Điều hành trận đấu"
        description="Theo dõi các cặp đấu, bắt đầu trận và xác nhận kết quả thi đấu."
      />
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
            <span>Giải đấu</span>
            <NativeSearchableSelect
              value={filters.tournamentId}
              onChange={(e) => changeFilter('tournamentId', e.target.value)}
            >
              <option value="">Tất cả giải đấu</option>
              {tournaments.map((t) => (
                <option key={t.id} value={t.id}>
                  {t.name}
                </option>
              ))}
            </NativeSearchableSelect>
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
        {tournamentError && (
          <p role="alert" className="match-error">
            {tournamentError}
          </p>
        )}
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
    </main>
  );
}
