import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import './tournaments.css';
import TournamentResultsView from '@/components/tournaments/TournamentResultsView';
import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Trophy, Calendar, MapPin, Users, ArrowLeft, ChevronRight, Clock } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { discoverTournaments, discoverTournament } from '@/services/tournamentDiscoveryService';
import { getPublicSports } from '@/services/parity-adapters';
import { getOwnTeams } from '@/services/teamService';
import { getMembers } from '@/services/teamMembershipService';
import { getAuthClaims, hasPermission } from '@/services/authz';
import * as workflow from '@/services/seasonRegistrationV2';
import {
  registrationPreparation,
  registrationTimeLabel,
  userTournamentError,
  reconcileNomination,
  recoverNominationReceipt,
} from '@/services/userTournamentRegistration';
import TeamLogo from '@/components/teams/TeamLogo';
import { tournamentFormatCopy } from '@/services/tournamentFormatCopy';

const labels = {
  UPCOMING: 'Sắp diễn ra',
  ONGOING: 'Đang diễn ra',
  COMPLETED: 'Đã kết thúc',
  CANCELLED: 'Đã hủy',
};
const registrationLabels = {
  PENDING: 'Đang chờ duyệt',
  APPROVED: 'Đã được duyệt',
  REJECTED: 'Đã bị từ chối',
};
const fieldClass = 'h-10 w-full rounded-full border border-border bg-card px-4 text-sm';
const displayDate = (value) =>
  value ? value.slice(0, 10).split('-').reverse().join('/') : 'Chưa cấu hình';
const dates = (a, b) => (a && b ? `${displayDate(a)} – ${displayDate(b)}` : 'Chưa có lịch');
function Cover({ large = false, tournament: t }) {
  const fallback = '/images/venue-badminton.png';
  const candidates = [t?.bannerUrl, t?.venueImageUrl, t?.imageUrl, fallback].filter(
    (value, index, list) => value && list.indexOf(value) === index,
  );
  const [failed, setFailed] = useState([]);
  const src = candidates.find((value) => !failed.includes(value)) || fallback;
  return (
    <div
      className={`${large ? 'aspect-video rounded-3xl' : 'aspect-[16/10]'} relative overflow-hidden bg-muted`}
      aria-label={src === fallback ? 'Ảnh minh họa thay thế' : 'Ảnh giải đấu ' + (t?.name || '')}
    >
      <img
        src={src}
        onError={() => setFailed((old) => (old.includes(src) ? old : [...old, src]))}
        alt={src === fallback ? '' : 'Ảnh ' + (t?.name || 'giải đấu')}
        loading={large ? 'eager' : 'lazy'}
        className="size-full object-cover"
      />
      {large ? (
        <div className="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/85 to-transparent px-5 pb-5 pt-14 text-white sm:px-7 sm:pb-7">
          <p className="font-serif text-xl italic sm:text-3xl">Play Move Belong</p>
          <p className="mt-1 font-bold sm:text-xl">Chinh phục đỉnh cao phong trào</p>
        </div>
      ) : src === fallback ? (
        <span className="absolute bottom-3 left-4 rounded-full bg-black/60 px-3 py-1 text-xs text-white">
          Ảnh minh họa
        </span>
      ) : null}
    </div>
  );
}
function Facts({ t }) {
  return (
    <div className="space-y-3 text-sm text-muted-foreground">
      <p className="flex gap-2">
        <Calendar className="size-4 shrink-0" />
        <span>
          {"Thời gian diễn ra: "}
          <strong className="text-foreground">{dates(t.startDate, t.endDate)}</strong>
        </span>
      </p>
      <p className="flex gap-2">
        <Clock className="size-4 shrink-0" />
        <span>
          {"Mở đăng ký: "}
          <strong className="text-foreground">
            {registrationTimeLabel(t.registrationStart) || 'Chưa cấu hình'}
          </strong>
          <br />
          {"Hạn đăng ký: "}
          <strong className="text-foreground">
            {registrationTimeLabel(t.registrationEnd, true) || 'Chưa cấu hình'}
          </strong>
        </span>
      </p>
      <p className="flex gap-2">
        <MapPin className="size-4 shrink-0" />
        <span>
          Địa điểm: <strong className="text-foreground">{t.venueName || 'Chưa có địa điểm'}</strong>
        </span>
      </p>
      <p className="flex gap-2">
        <Users className="size-4 shrink-0" />
        {t.registeredTeams}/{t.maxTeams ?? '—'} đội chính thức
      </p>
      {t.ranked && (t.minRatingPoints != null || t.maxRatingPoints != null) && (
        <p>
          Điểm Rank từng cầu thủ: {t.minRatingPoints ?? 'Không giới hạn dưới'}{" – "}
          {t.maxRatingPoints ?? 'Không giới hạn trên'}
        </p>
      )}
      {t.entryFee != null && (
        <p>
          {"Phí tham gia: "}
          {Number(t.entryFee) === 0
            ? 'Miễn phí'
            : Number(t.entryFee).toLocaleString('vi-VN') + ' đ'}
        </p>
      )}
    </div>
  );
}
export default function UserTournamentsPage() {
  const { id } = useParams();
  return id ? <TournamentDetail key={id} id={id} /> : <TournamentList />;
}
function Frame({ children }) {
  return (
    <div className="user-tournaments bg-background py-8">
      <div className="mx-auto max-w-[1440px] space-y-7 px-4 sm:px-6 lg:px-8">{children}</div>
    </div>
  );
}
function TournamentList() {
  const [draft, setDraft] = useState({ keyword: '', sportId: '', status: '' });
  const [keyword, setKeyword] = useState(''),
    [sportId, setSport] = useState(''),
    [status, setStatus] = useState(''),
    [page, setPage] = useState(0),
    [revision, refresh] = useState(0),
    [sports, setSports] = useState([]),
    [state, setState] = useState({ loading: true });
  const key = [keyword, sportId, status, page, revision].join(':');
  useEffect(() => {
    let alive = true;
    getPublicSports().then(
      (r) => {
        if (alive) setSports(r.data);
      },
      () => {},
    );
    return () => {
      alive = false;
    };
  }, []);
  useEffect(() => {
    let alive = true;
    setState({ key, loading: true });
    discoverTournaments(keyword, page, { sportId, status }).then(
      (data) => {
        if (alive) setState({ key, data });
      },
      (e) => {
        if (alive) setState({ key, error: userTournamentError(e) });
      },
    );
    return () => {
      alive = false;
    };
  }, [key]);
  const current = state.key === key ? state : { loading: true };
  return (
    <Frame>
      <header className="border-b pb-6">
        <p className="mb-2 inline-flex rounded-full border bg-card px-3 py-1 text-[11px] font-bold uppercase tracking-wider text-muted-foreground">
          Giải đấu phong trào
        </p>
        <h1 className="text-2xl font-extrabold tracking-tight sm:text-3xl">
          Sẵn sàng cho thử thách mới?
        </h1>
        <p className="mt-1 text-xs text-muted-foreground">
          Tham gia các giải đấu phong trào, theo dõi nhánh đấu và lịch thi đấu trên sân.
        </p>
      </header>
      <form
        className="grid gap-3 rounded-3xl border bg-card p-3 shadow-xs sm:grid-cols-2 lg:grid-cols-4"
        onSubmit={(e) => {
          e.preventDefault();
          setKeyword(draft.keyword);
          setSport(draft.sportId);
          setStatus(draft.status);
          setPage(0);
        }}
      >
        <Input
          className="h-10 rounded-full"
          aria-label="Tìm giải đấu"
          maxLength={200}
          placeholder="Tên giải đấu…"
          value={draft.keyword}
          onChange={(e) => setDraft((d) => ({ ...d, keyword: e.target.value }))}
        />
        <NativeSearchableSelect
          className={fieldClass}
          aria-label="Môn thể thao"
          value={draft.sportId}
          onChange={(e) => setDraft((d) => ({ ...d, sportId: e.target.value }))}
        >
          <option value="">Tất cả môn</option>
          {sports.map((s) => (
            <option key={s.id} value={s.id}>
              {s.name}
            </option>
          ))}
        </NativeSearchableSelect>
        <NativeSearchableSelect
          className={fieldClass}
          aria-label="Trạng thái giải"
          value={draft.status}
          onChange={(e) => setDraft((d) => ({ ...d, status: e.target.value }))}
        >
          <option value="">Tất cả trạng thái</option>
          {Object.entries(labels).map(([v, label]) => (
            <option key={v} value={v}>
              {label}
            </option>
          ))}
        </NativeSearchableSelect>
        <Button
          type="submit"
          className="h-10 rounded-full bg-foreground font-bold text-background"
          disabled={current.loading}
        >
          Lọc giải đấu
        </Button>
      </form>
      {current.loading ? (
        <p role="status">Đang tải giải đấu…</p>
      ) : current.error ? (
        <div role="alert" className="rounded-2xl border p-4">
          {current.error}
          <Button variant="ghost" onClick={() => refresh((n) => n + 1)}>
            Thử tải lại
          </Button>
        </div>
      ) : (
        <>
          {!current.data.content.length && (
            <p className="rounded-2xl border border-dashed p-8 text-center text-muted-foreground">
              Chưa có giải phù hợp.
            </p>
          )}
          <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
            {current.data.content.map((t) => (
              <Card
                key={t.id}
                className="group overflow-hidden rounded-3xl p-0 pt-4 shadow-xs transition-shadow hover:shadow-md"
              >
                <div className="relative">
                  <Cover tournament={t} />
                  <span className="absolute right-3 top-3 rounded-full border bg-background/90 px-3 py-1 text-xs font-bold">
                    {labels[t.status] || t.status}
                  </span>
                </div>
                <CardContent className="flex flex-1 flex-col gap-3 p-5 sm:p-6">
                  <h2 className="line-clamp-2 text-lg font-bold">{t.name}</h2>
                  <p className="text-xs text-muted-foreground">{t.sportName}</p>
                  <div className="space-y-2 text-sm text-muted-foreground">
                    <p className="flex gap-2">
                      <Calendar className="size-4 shrink-0" />
                      {dates(t.startDate, t.endDate)}
                    </p>
                    <p className="flex gap-2">
                      <MapPin className="size-4 shrink-0" />
                      {t.venueName || 'Chưa chọn địa điểm'}
                    </p>
                    <p className="flex gap-2">
                      <Users className="size-4 shrink-0" />
                      {t.registeredTeams}/{t.maxTeams ?? '—'} đội chính thức
                    </p>
                  </div>
                  {t.entryFee != null && (
                    <p className="font-mono text-sm font-bold">
                      {Number(t.entryFee) === 0
                        ? 'Miễn phí'
                        : Number(t.entryFee).toLocaleString('vi-VN') + ' đ'}
                    </p>
                  )}
                  <Link
                    className="mt-auto flex min-h-9 items-center justify-center rounded-full bg-foreground px-3 text-center text-sm font-bold text-background"
                    aria-label={'Xem chi tiết ' + t.name}
                    to={'/tournaments/' + t.id}
                  >
                    Xem chi tiết & Nhánh đấu →
                  </Link>
                </CardContent>
              </Card>
            ))}
          </div>
          {current.data.totalElements > 20 && (
            <nav
              aria-label="Phân trang giải đấu"
              className="flex flex-wrap items-center justify-center gap-3"
            >
              <Button variant="outline" disabled={page === 0} onClick={() => setPage((n) => n - 1)}>
                Trước
              </Button>
              <span>
                {page + 1}/{current.data.totalPages} · {current.data.totalElements} giải
              </span>
              <Button
                variant="outline"
                disabled={page + 1 >= current.data.totalPages}
                onClick={() => setPage((n) => n + 1)}
              >
                Sau
              </Button>
            </nav>
          )}
        </>
      )}
    </Frame>
  );
}
function TournamentDetail({ id }) {
  const [state, setState] = useState({ loading: true }),
    [revision, refresh] = useState(0),
    [tab, setTab] = useState('about'),
    [register, setRegister] = useState(false),
    [cap, setCap] = useState(null);
  useEffect(() => {
    let alive = true;
    setState({ loading: true });
    discoverTournament(id).then(
      (data) => {
        if (alive) setState({ data });
      },
      (e) => {
        if (alive) setState({ error: userTournamentError(e) });
      },
    );
    return () => {
      alive = false;
    };
  }, [id, revision]);
  useEffect(() => {
    let alive = true;
    workflow.capabilities().then(
      (c) => {
        if (alive) setCap(c);
      },
      (e) => {
        if (alive) setCap({ available: false, error: userTournamentError(e) });
      },
    );
    return () => {
      alive = false;
    };
  }, []);
  const t = state.data,
    permitted = hasPermission('REGISTER_TOURNAMENT');
  return (
    <Frame>
      <nav
        aria-label="Đường dẫn"
        className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground"
      >
        <Link to="/tournaments" className="hover:text-foreground">
          Giải đấu
        </Link>
        <ChevronRight className="size-4" />
        {t && <span className="font-medium text-foreground">{t.name}</span>}
      </nav>
      {state.loading ? (
        <p role="status">Đang tải chi tiết giải…</p>
      ) : state.error ? (
        <div role="alert">
          {state.error}
          <Button onClick={() => refresh((n) => n + 1)}>Thử tải lại</Button>
        </div>
      ) : (
        <>
          <header className="flex flex-wrap items-center justify-between gap-4">
            <div>
              <h1 className="text-3xl font-extrabold tracking-tight sm:text-4xl">{t.name}</h1>
              <div className="mt-2 flex flex-wrap gap-2 text-sm">
                <span className="inline-flex items-center gap-1.5 rounded-full border bg-muted/60 px-3 py-1">
                  <Trophy className="size-4" />
                  {t.sportName}
                </span>
                <span className={'tournament-status tournament-status-' + t.status.toLowerCase()}>
                  {labels[t.status] || t.status}
                </span>
              </div>
            </div>
            <div className="flex flex-wrap gap-2">
              <Button
                variant="outline"
                className="h-11 rounded-full px-5 font-bold"
                onClick={() => {
                  setRegister(false);
                  setTab(tab === 'fixtures' ? 'about' : 'fixtures');
                }}
              >
                {tab === 'fixtures'
                  ? 'Chi tiết giải'
                  : t.status === 'COMPLETED'
                    ? 'Xem kết quả'
                    : 'Xem lịch thi đấu'}
              </Button>
              <Button
                className="h-11 rounded-full bg-foreground px-5 font-bold text-background"
                disabled={!cap?.available || !permitted}
                onClick={() => setRegister((v) => !v)}
              >
                {register
                  ? 'Xem thông tin giải'
                  : t.status === 'UPCOMING' &&
                      t.registrationStart &&
                      t.registrationEnd &&
                      new Date().toISOString().slice(0, 10) >= t.registrationStart &&
                      new Date().toISOString().slice(0, 10) <= t.registrationEnd
                    ? 'Đăng ký đội'
                    : 'Xem đăng ký của đội'}
              </Button>
            </div>
          </header>
          {!cap?.available && (
            <p role="status">
              {cap?.error || 'Đăng ký chưa khả dụng khi máy chủ chưa xác nhận sẵn sàng.'}
            </p>
          )}
          {!permitted && (
            <p role="status">Bạn cần đăng nhập và có quyền đăng ký giải cho đội mình sở hữu.</p>
          )}
          {register ? (
            <RegistrationForm
              tournament={t}
              available={cap?.available === true && permitted}
              onChanged={() => refresh((n) => n + 1)}
            />
          ) : tab === 'fixtures' ? (
            <section className="min-w-0 space-y-5">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h2 className="text-2xl font-extrabold">Vòng đấu, lịch & kết quả</h2>
                <Button variant="outline" className="rounded-full" onClick={() => setTab('about')}>
                  <ArrowLeft className="size-4" />
                  Chi tiết giải
                </Button>
              </div>
              <TournamentResultsView tournament={t} />
            </section>
          ) : (
            <div className="grid items-start gap-7 lg:grid-cols-3">
              <div className="min-w-0 space-y-6 lg:col-span-2">
                <Cover large tournament={t} />
                <div
                  role="tablist"
                  aria-label="Thông tin giải"
                  className="flex flex-wrap gap-6 border-b text-sm font-bold"
                >
                  <button
                    role="tab"
                    aria-selected={tab === 'about'}
                    className="border-b-2 border-foreground pb-3"
                    onClick={() => setTab('about')}
                  >
                    Giới thiệu giải đấu
                  </button>
                  <button
                    role="tab"
                    aria-selected={tab === 'fixtures'}
                    className="pb-3 text-muted-foreground"
                    onClick={() => setTab('fixtures')}
                  >
                    Vòng đấu, lịch & kết quả
                  </button>
                </div>
                <p className="whitespace-pre-wrap text-sm leading-relaxed text-muted-foreground">
                  {t.description || 'Ban tổ chức chưa cung cấp mô tả.'}
                </p>
                <dl className="grid gap-4 rounded-2xl border bg-muted/40 p-4 text-sm sm:grid-cols-3">
                  <div>
                    <dt className="font-semibold">Thể thức</dt>
                    <dd>{tournamentFormatCopy(t).configured}</dd>
                    <dd className="mt-1 text-xs text-muted-foreground">
                      {tournamentFormatCopy(t).current}
                    </dd>
                  </div>
                  <div>
                    <dt className="font-semibold">Địa điểm</dt>
                    <dd>{t.venueName || 'Chưa có địa điểm'}</dd>
                  </div>
                  <div>
                    <dt className="font-semibold">Phân loại</dt>
                    <dd>{t.ranked ? 'Xếp hạng' : 'Phong trào'}</dd>
                  </div>
                </dl>
              </div>
              <aside className="space-y-6 rounded-3xl border bg-card p-6 shadow-xs">
                <p className={'tournament-status tournament-status-' + t.status.toLowerCase()}>
                  {labels[t.status] || t.status}
                </p>
                <div className="text-center">
                  <p className="text-sm text-muted-foreground">Đội chính thức</p>
                  <p className="font-mono text-2xl font-extrabold">
                    {t.registeredTeams} / {t.maxTeams ?? '—'} đội
                  </p>
                </div>
                <div className="border-t pt-5">
                  <Facts t={t} />
                </div>
                <p className="text-xs text-muted-foreground">
                  Danh sách chờ duyệt không đồng nghĩa đội chính thức. Điều kiện đăng ký do máy chủ
                  kiểm tra.
                </p>
              </aside>
            </div>
          )}
        </>
      )}
    </Frame>
  );
}

function RegistrationForm({ tournament: t, available, onChanged }) {
  const [teams, setTeams] = useState(null),
    [teamId, setTeam] = useState(''),
    [selection, setSelection] = useState(null),
    [chosen, setChosen] = useState([]),
    [agreed, setAgreed] = useState(false),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false),
    [notice, setNotice] = useState('');
  const owner = String(getAuthClaims().userId || ''),
    storageKey = 'tournament-registration:pending:' + owner + ':' + t.id;
  const [uncertain, setUncertain] = useState(() => {
    try {
      const raw = sessionStorage.getItem(storageKey);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return { blocked: true };
    }
  });
  const ticket = useRef(0),
    lock = useRef(false);
  useEffect(() => {
    let alive = true;
    const result = [];
    (async () => {
      try {
        for (let p = 0; p < 100; p++) {
          const page = await getOwnTeams(p);
          result.push(...page.content);
          if (p + 1 >= page.totalPages) break;
          if (p === 99) throw Error('OWN_TEAM_LIMIT');
        }
        if (alive)
          setTeams(
            result.filter(
              (team) =>
                String(team.ownerUserId) === owner &&
                String(team.sportId) === t.sportId &&
                team.status === 'ACTIVE',
            ),
          );
      } catch (e) {
        if (alive) {
          setTeams([]);
          setError(userTournamentError(e));
        }
      }
    })();
    return () => {
      alive = false;
      ticket.current++;
    };
  }, [t.id, owner]);
  async function readTeam(value) {
    const current = ++ticket.current;
    setTeam(value);
    setSelection(null);
    setChosen([]);
    setAgreed(false);
    setError('');
    setNotice('');
    if (!value) return;
    try {
      const registration = await workflow.ownRegistration(t.id, value);
      const all = [];
      let actor;
      for (let p = 0; p < 100; p++) {
        const data = await getMembers(Number(value), p);
        if (
          String(data.actorUserId) !== owner ||
          data.actorUserId !== data.ownerUserId ||
          !data.teamActive
        )
          throw { response: { status: 403 } };
        actor = data.actorUserId;
        all.push(...data.members.content);
        if (p + 1 >= data.members.totalPages) break;
        if (p === 99) throw Error('MEMBER_LIMIT');
      }
      let prep = null,
        blocked = '';
      try {
        prep = await registrationPreparation(t.id, value);
      } catch (e) {
        blocked = userTournamentError(e, t);
      }
      if (current !== ticket.current) return;
      if (
        prep &&
        prep.players.some(
          (p) =>
            !all.some(
              (m) =>
                String(m.userId) === p.userId &&
                String(m.membershipId) === p.membershipId &&
                String(m.invitationGeneration) === p.generation &&
                m.status === 'ACTIVE',
            ),
        )
      )
        throw Error('MEMBERSHIP_CHANGED');
      setSelection({ registration, members: all, prep, blocked, actor });
    } catch (e) {
      if (current === ticket.current) {
        setSelection({ blocked: userTournamentError(e, t) });
      }
    }
  }

  useEffect(() => {
    if (uncertain?.teamId && !teamId && teams?.some((team) => String(team.id) === uncertain.teamId))
      readTeam(uncertain.teamId);
  }, [teams, uncertain?.teamId]);
  const entry = selection?.registration?.content[0],
    prep = selection?.prep;
  const eligible = (selection?.members || []).filter((m) =>
    prep?.players.some(
      (p) =>
        p.userId === String(m.userId) &&
        p.membershipId === String(m.membershipId) &&
        p.generation === String(m.invitationGeneration),
    ),
  );
  const enough = prep && chosen.length >= prep.minimum && chosen.length <= prep.maximum;
  const editing = entry?.status === 'PENDING';
  const canSubmit =
    available &&
    hasPermission('REGISTER_TOURNAMENT') &&
    !!teamId &&
    !!prep &&
    enough &&
    agreed &&
    !busy &&
    !uncertain &&
    (!entry || editing);
  function remember(value) {
    try {
      if (value) sessionStorage.setItem(storageKey, JSON.stringify(value));
      else sessionStorage.removeItem(storageKey);
      setUncertain(value);
    } catch (e) {
      setUncertain(value || { blocked: true });
      throw e;
    }
  }
  function confirmed(data, intent) {
    const row = reconcileNomination(t.id, intent, data);
    remember(null);
    setTeam(data.teamId);
    setSelection((previous) => ({ ...previous, registration: data }));
    setAgreed(false);
    setNotice(
      row.status === 'PENDING'
        ? intent.operation === 'AMEND'
          ? 'Đã cập nhật đề cử thành công!'
          : 'Đã gửi đăng ký thành công!'
        : row.status === 'APPROVED'
          ? 'Đội của bạn đã được duyệt tham gia giải!'
          : 'Đăng ký hiện đã bị từ chối. Xem trạng thái máy chủ bên dưới.',
    );
  }
  async function submit(e) {
    e.preventDefault();
    if (lock.current || !canSubmit) return;
    lock.current = true;
    ticket.current++;
    setBusy(true);
    setError('');
    setNotice('');
    let sent = false,
      accepted = false;
    try {
      const current = await registrationPreparation(t.id, teamId);
      if (
        current.seasonId !== prep.seasonId ||
        current.minimum !== prep.minimum ||
        current.maximum !== prep.maximum ||
        chosen.some(
          (id) =>
            !current.players.some(
              (p) =>
                p.userId === id &&
                prep.players.some(
                  (old) =>
                    old.userId === id &&
                    old.membershipId === p.membershipId &&
                    old.generation === p.generation,
                ),
            ),
        )
      )
        throw { response: { status: 409 } };
      const commandId = crypto.randomUUID(),
        intent = {
          teamId,
          commandId,
          players: [...chosen].sort(),
          version: entry?.version || '0',
          operation: editing ? 'AMEND' : 'SUBMIT',
          registrationId: entry?.id || null,
        };
      remember(intent);
      sent = true;
      const receipt = editing
        ? await workflow.amendNomination(t.id, entry, { commandId, memberUserIds: chosen })
        : await workflow.submitNomination(t.id, { commandId, teamId, memberUserIds: chosen });
      accepted = true;
      const acceptedIntent = {
        ...intent,
        receipt: workflow.nominationReceipt(receipt, t.id, intent),
      };
      remember(acceptedIntent);
      const readback = await workflow.ownRegistration(t.id, teamId);
      setSelection((previous) => ({ ...previous, registration: readback }));
      confirmed(readback, acceptedIntent);
    } catch (e) {
      if (!accepted && (!sent || !workflow.workflowUnknown(e))) remember(null);
      setError(userTournamentError(e, t));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function reconcile() {
    if (lock.current || !uncertain?.teamId) return;
    lock.current = true;
    ticket.current++;
    setBusy(true);
    setError('');
    try {
      const recovered = await recoverNominationReceipt(t.id, uncertain);
      remember(recovered);
      const data = await workflow.ownRegistration(t.id, recovered.teamId);

      setTeam(data.teamId);
      setSelection((previous) => ({ ...previous, registration: data }));
      confirmed(data, recovered);
    } catch {
      setError(
        'Chưa có đủ bằng chứng xác nhận lệnh gốc. Không gửi lại; hãy liên hệ ban tổ chức để đối chiếu mã lệnh.',
      );
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <div className="grid items-start gap-8 lg:grid-cols-12">
      <section className="space-y-5 lg:col-span-8">
        <Card className="rounded-2xl">
          <CardContent className="space-y-5 p-6">
            <h2 className="text-lg font-bold">Chọn đội của bạn</h2>
            <p className="text-xs text-muted-foreground">
              Chỉ đội ACTIVE bạn sở hữu, cùng môn {t.sportName}. Chủ đội không tự động là người
              chơi.
            </p>
            {teams === null ? (
              <p role="status">Đang tải đội sở hữu…</p>
            ) : !teams.length ? (
              <p>
                {"Không có đội ACTIVE sở hữu cùng môn. "}
                <Link to="/my-teams" className="text-primary underline">
                  Quản lý đội của tôi
                </Link>
              </p>
            ) : (
              teams.map((team) => (
                <label
                  key={team.id}
                  className={`flex cursor-pointer items-center gap-3 rounded-2xl border p-4 ${teamId === String(team.id) ? 'border-foreground bg-muted/60 shadow-xs' : 'border-border hover:bg-muted/40'}`}
                >
                  <input
                    type="radio"
                    name="team"
                    disabled={busy || !!uncertain}
                    checked={teamId === String(team.id)}
                    onChange={() => readTeam(String(team.id))}
                  />
                  <TeamLogo team={team} />
                  <span className="text-sm font-bold">{team.name}</span>
                </label>
              ))
            )}
            {teamId && !selection && <p role="status">Đang xác minh đội và người chơi…</p>}
            {selection?.blocked && <p role="alert">{selection.blocked}</p>}
            {entry && (
              <div role="status" className="rounded-xl border bg-muted/40 p-4">
                <p className="font-semibold">
                  {registrationLabels[entry.status]} · Phiên bản {entry.version}{" · Lần đề cử "}
                  {entry.nominationVersion}
                </p>
                <p className="text-sm">Người đã đề cử: {entry.nominatedUserIds.join(', ')}</p>
                {entry.status === 'APPROVED' && (
                  <p>
                    Đội của bạn đã được duyệt tham gia giải! Đội hình đã được ban tổ chức duyệt.
                    Không sửa đề cử.
                  </p>
                )}
                {entry.status === 'REJECTED' && (
                  <p>
                    Đăng ký đã bị từ chối. {entry.reason || ''} Chưa có thao tác gửi lại theo
                    contract hiện tại.
                  </p>
                )}
              </div>
            )}
            {prep && (
              <div className="border-t pt-4 space-y-3">
                <h3 className="text-xs font-bold uppercase tracking-wider">
                  Chọn người chơi thực tế
                </h3>
                <p>
                  Yêu cầu {prep.minimum}–{prep.maximum} người; đã chọn {chosen.length}.
                </p>
                {eligible.length < prep.minimum && (
                  <p role="status">
                    Đội chỉ có {eligible.length}{" người đủ bằng chứng Membership; cần ít nhất "}
                    {prep.minimum}. Cần ít nhất {prep.minimum} vận động viên. Mời người chơi và chờ
                    họ tự chấp nhận.
                  </p>
                )}
                <p className="text-xs text-muted-foreground">
                  Tối đa {prep.maximum} vận động viên. Khi đủ số lượng, bỏ chọn một người trước khi
                  chọn người khác.
                </p>
                <div className="grid gap-3 sm:grid-cols-2">
                  {eligible.map((m) => (
                    <label
                      key={m.membershipId}
                      className="flex items-center gap-3 rounded-xl border bg-muted/60 p-3 text-sm"
                    >
                      <input
                        type="checkbox"
                        disabled={
                          busy ||
                          !!uncertain ||
                          (entry && entry.status !== 'PENDING') ||
                          (!chosen.includes(String(m.userId)) && chosen.length >= prep.maximum)
                        }
                        checked={chosen.includes(String(m.userId))}
                        onChange={(e) =>
                          setChosen((ids) =>
                            e.target.checked
                              ? [...ids, String(m.userId)]
                              : ids.filter((id) => id !== String(m.userId)),
                          )
                        }
                      />
                      <span>
                        {m.displayName} (@{m.username}) · ACTIVE
                      </span>
                    </label>
                  ))}
                </div>
                {(selection.members || []).some((m) => m.status === 'INVITED') && (
                  <p className="text-xs text-muted-foreground">
                    {"Lời mời đang chờ phản hồi không được chọn làm người chơi: "}
                    {selection.members
                      .filter((m) => m.status === 'INVITED')
                      .map((m) => m.displayName)
                      .join(', ')}
                    .
                  </p>
                )}
                <p className="text-xs text-muted-foreground">
                  {"Máy chủ đã kiểm tra consent, generation và audit tại thời điểm đọc và sẽ kiểm tra lại khi gửi/duyệt. "}
                  {t.ranked
                    ? 'Giải xếp hạng cần Rank/enrollment hiện có khi duyệt.'
                    : 'Giải phong trào không tự tạo Rank/enrollment.'}
                </p>
              </div>
            )}
            {error && <p role="alert">{error}</p>}
            {notice && (
              <div
                role="status"
                className="space-y-1 rounded-xl border border-primary/30 bg-primary/5 p-4"
              >
                <p className="font-semibold">{notice}</p>
                {entry?.status === 'PENDING' && (
                  <p>
                    Đội {teams?.find((team) => String(team.id) === teamId)?.name || '#' + teamId} đã
                    gửi đăng ký tham gia giải. Hồ sơ đang chờ Ban tổ chức xét duyệt.
                  </p>
                )}
              </div>
            )}
            {uncertain && (
              <div role="alert" className="space-y-3 rounded-xl border border-amber-500 p-4">
                <p>
                  Chưa xác minh được kết quả gửi đăng ký. Vui lòng đối chiếu với máy chủ. Không gửi
                  lại đăng ký.
                </p>
                <Button variant="outline" disabled={busy || !uncertain.teamId} onClick={reconcile}>
                  Đối chiếu đăng ký
                </Button>
              </div>
            )}
            <form onSubmit={submit} className="space-y-4 border-t pt-4">
              <label className="flex items-start gap-2 text-xs">
                <input
                  type="checkbox"
                  checked={agreed}
                  disabled={busy || !!uncertain}
                  onChange={(e) => setAgreed(e.target.checked)}
                />
                Tôi xác nhận đội và những người chơi đã chọn; đã đọc thông tin giải do ban tổ chức
                cung cấp.
              </label>
              <p className="text-xs text-muted-foreground">
                Gửi đề cử chỉ tạo đăng ký chờ duyệt; ban tổ chức quyết định duyệt. Không có thanh
                toán tự động.
              </p>
              <Button
                className="w-full rounded-full bg-foreground text-background"
                type="submit"
                disabled={!canSubmit}
              >
                {busy ? 'Đang chờ máy chủ…' : editing ? 'Lưu đề cử mới' : 'Xác nhận đăng ký đội'}
              </Button>
            </form>
            {teamId && (
              <Button variant="outline" disabled={busy} onClick={() => readTeam(teamId)}>
                Tải lại trạng thái và người chơi
              </Button>
            )}
          </CardContent>
        </Card>
      </section>
      <aside className="lg:col-span-4">
        <Card className="rounded-2xl">
          <CardContent className="space-y-4 p-6">
            <h2 className="font-bold">{t.name}</h2>
            <Facts t={t} />
          </CardContent>
        </Card>
      </aside>
    </div>
  );
}
