import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { hasPermission, isAuthenticated } from '@/services/authz';
import { tournamentsApi } from '@/services/tournamentService';
import TournamentRegistration from '@/components/shared/tournament-registration';
import TournamentEditor from '@/admin/components/tournaments/tournament-editor';

const statuses = {
  DRAFT: 'Bản nháp',
  UPCOMING: 'Sắp diễn ra',
  REGISTRATION_OPEN: 'Đang nhận đăng ký',
  REGISTRATION_CLOSED: 'Đã đóng đăng ký',
  ONGOING: 'Đang thi đấu',
  PAUSED: 'Tạm dừng',
  COMPLETED: 'Đã kết thúc',
  CANCELLED: 'Đã hủy',
};
const transitions = {
  DRAFT: ['REGISTRATION_OPEN', 'CANCELLED'],
  UPCOMING: ['CANCELLED'],
  REGISTRATION_OPEN: ['REGISTRATION_CLOSED', 'CANCELLED'],
  REGISTRATION_CLOSED: ['ONGOING', 'CANCELLED'],
  ONGOING: ['PAUSED', 'COMPLETED'],
  PAUSED: ['ONGOING'],
};

function formatDate(value) {
  if (!value) return '—';
  const [year, month, day] = value.slice(0, 10).split('-');
  return `${day}/${month}/${year}`;
}

function TournamentDirectory({ base, admin }) {
  const navigate = useNavigate();
  const [items, setItems] = useState(null);
  const [error, setError] = useState('');
  const [search, setSearch] = useState('');
  const [sport, setSport] = useState('');
  const [status, setStatus] = useState('');
  const [creating, setCreating] = useState(false);

  useEffect(() => {
    let active = true;
    tournamentsApi
      .list()
      .then((data) => {
        if (active) setItems(data);
      })
      .catch(() => {
        if (active) setError('Không tải được danh sách giải.');
      });
    return () => {
      active = false;
    };
  }, []);

  const visible = (items ?? []).filter(
    (item) =>
      item.name.toLocaleLowerCase('vi').includes(search.trim().toLocaleLowerCase('vi')) &&
      (!sport || String(item.sportId) === sport) &&
      (!status || item.status === status),
  );
  const sports = new Map((items ?? []).map((item) => [item.sportId, item.sportName]));
  return (
    <>
      <h1 className="text-2xl font-bold">Giải đấu</h1>
      {admin &&
        hasPermission('MANAGE_TOURNAMENTS') &&
        (creating ? (
          <TournamentEditor
            onCancel={() => setCreating(false)}
            onSave={(id) => navigate(`${base}/${id}`)}
          />
        ) : (
          <Button onClick={() => setCreating(true)}>Tạo giải đấu</Button>
        ))}
      {error && <SweetNotice>{error}</SweetNotice>}
      {!items && !error && <p>Đang tải giải đấu…</p>}
      {items && (
        <>
          <div className="flex flex-wrap gap-3">
            <input
              aria-label="Tìm tên giải"
              placeholder="Tìm tên giải"
              className="rounded border bg-background p-2"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
            <NativeSearchableSelect
              aria-label="Môn thể thao"
              className="rounded border bg-background p-2"
              value={sport}
              onChange={(event) => setSport(event.target.value)}
            >
              <option value="">Tất cả môn</option>
              {sortSportOptions(sports, ([id]) => id).map(([id, name]) => (
                <option key={id} value={id}>
                  {name}
                </option>
              ))}
            </NativeSearchableSelect>
            <NativeSearchableSelect
              aria-label="Trạng thái"
              className="rounded border bg-background p-2"
              value={status}
              onChange={(event) => setStatus(event.target.value)}
            >
              <option value="">Tất cả trạng thái</option>
              {Object.entries(statuses).map(([id, name]) => (
                <option key={id} value={id}>
                  {name}
                </option>
              ))}
            </NativeSearchableSelect>
          </div>
          {visible.length === 0 && <p>Không có giải đấu phù hợp.</p>}
          <ul className="grid gap-3 sm:grid-cols-2">
            {visible.map((item) => (
              <li key={item.id} className="rounded-xl border p-4">
                <Link className="font-semibold hover:underline" to={`${base}/${item.id}`}>
                  {item.name}
                </Link>
                <p>
                  {item.sportName} · {statuses[item.status] ?? item.status}
                </p>
                <p>
                  {formatDate(item.startDate)} – {formatDate(item.endDate)}
                </p>
              </li>
            ))}
          </ul>
        </>
      )}
    </>
  );
}

function TournamentDetails({ id, base, admin }) {
  const navigate = useNavigate();
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [editing, setEditing] = useState(false);
  const [nextStatus, setNextStatus] = useState('');
  const [reason, setReason] = useState('');
  const [deleting, setDeleting] = useState(false);
  const manager = admin && hasPermission('MANAGE_TOURNAMENTS');
  useEffect(() => {
    let active = true;
    Promise.all([tournamentsApi.get(id), tournamentsApi.bracket(id), tournamentsApi.standings(id)])
      .then(([tournament, rounds, standings]) => {
        if (active) setData({ tournament, rounds, standings });
      })
      .catch((failure) => {
        if (active) setError(failure.response?.data?.message || 'Không tải được giải đấu.');
      });
    return () => {
      active = false;
    };
  }, [id]);

  async function reload() {
    const [tournament, rounds, standings] = await Promise.all([
      tournamentsApi.get(id),
      tournamentsApi.bracket(id),
      tournamentsApi.standings(id),
    ]);
    setData({ tournament, rounds, standings });
  }

  async function mutate(action, message) {
    setBusy(true);
    setError('');
    try {
      await action();
    } catch (failure) {
      setError(failure.response?.data?.message || message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <Link className="hover:underline" to={base}>
        ← Danh sách giải đấu
      </Link>
      {error && <SweetNotice>{error}</SweetNotice>}
      {!data && !error && <p>Đang tải giải đấu…</p>}
      {data && (
        <>
          <h1 className="text-2xl font-bold">{data.tournament.name}</h1>
          <p>
            {data.tournament.sportName}{" · "}
            {statuses[data.tournament.status] ?? data.tournament.status}
          </p>
          <p>
            {formatDate(data.tournament.startDate)} – {formatDate(data.tournament.endDate)}
          </p>
          {data.tournament.description && <p>{data.tournament.description}</p>}
          {data.tournament.cancellationReason && (
            <p>Lý do hủy · {data.tournament.cancellationReason}</p>
          )}
          {manager &&
            data.tournament.status === 'DRAFT' &&
            (editing ? (
              <TournamentEditor
                tournament={data.tournament}
                onCancel={() => setEditing(false)}
                onSave={() => {
                  setEditing(false);
                  mutate(reload, 'Không tải được giải đấu sau khi lưu.');
                }}
              />
            ) : (
              <Button variant="outline" disabled={busy} onClick={() => setEditing(true)}>
                Sửa giải đấu
              </Button>
            ))}
          {manager && transitions[data.tournament.status] && (
            <CrudFormDialog
              title="Đổi trạng thái giải"
              busy={busy}
              error={error}
              className="flex flex-wrap items-end gap-3"
              onSubmit={(event) => {
                event.preventDefault();
                mutate(async () => {
                  await tournamentsApi.status(
                    id,
                    nextStatus,
                    nextStatus === 'CANCELLED' ? reason : null,
                  );
                  await reload();
                  setNextStatus('');
                  setReason('');
                }, 'Không đổi được trạng thái giải.');
              }}
            >
              <label>
                {"Trạng thái mới "}
                <NativeSearchableSelect
                  required
                  className="rounded border bg-background p-2"
                  value={nextStatus}
                  onChange={(event) => setNextStatus(event.target.value)}
                >
                  <option value="">Chọn trạng thái</option>
                  {transitions[data.tournament.status].map((status) => (
                    <option key={status} value={status}>
                      {statuses[status]}
                    </option>
                  ))}
                </NativeSearchableSelect>
              </label>
              {nextStatus === 'CANCELLED' && (
                <label>
                  {"Lý do hủy "}
                  <input
                    required
                    maxLength={500}
                    className="rounded border bg-background p-2"
                    value={reason}
                    onChange={(event) => setReason(event.target.value)}
                  />
                </label>
              )}
              <Button type="submit" disabled={busy || !nextStatus}>
                Đổi trạng thái
              </Button>
            </CrudFormDialog>
          )}
          {admin &&
            hasPermission('DELETE_TOURNAMENTS') &&
            ['DRAFT', 'UPCOMING', 'REGISTRATION_OPEN', 'REGISTRATION_CLOSED', 'CANCELLED'].includes(
              data.tournament.status,
            ) &&
            (deleting ? (
              <div className="flex flex-wrap items-center gap-2">
                <span>Xóa giải {data.tournament.name}?</span>
                <Button
                  variant="destructive"
                  disabled={busy}
                  onClick={() =>
                    mutate(async () => {
                      await tournamentsApi.remove(id);
                      navigate(base);
                    }, 'Không xóa được giải đấu.')
                  }
                >
                  Xác nhận xóa
                </Button>
                <Button variant="outline" disabled={busy} onClick={() => setDeleting(false)}>
                  Giữ lại
                </Button>
              </div>
            ) : (
              <Button variant="outline" disabled={busy} onClick={() => setDeleting(true)}>
                Xóa giải
              </Button>
            ))}
          {manager || (!admin && hasPermission('REGISTER_TOURNAMENT')) ? (
            <TournamentRegistration tournament={data.tournament} manager={manager} />
          ) : (
            !admin &&
            !isAuthenticated() &&
            data.tournament.status === 'REGISTRATION_OPEN' && (
              <Link className="underline" to="/login">
                Đăng nhập để đăng ký đội
              </Link>
            )
          )}
          <section className="space-y-3">
            <h2 className="text-lg font-semibold">Lịch thi đấu</h2>
            {manager &&
              data.tournament.status === 'REGISTRATION_CLOSED' &&
              data.rounds.length === 0 && (
                <Button
                  disabled={busy}
                  onClick={() =>
                    mutate(async () => {
                      await tournamentsApi.generate(id);
                      await reload();
                    }, 'Không thể sinh lịch thi đấu.')
                  }
                >
                  Sinh lịch thi đấu
                </Button>
              )}
            {data.rounds.length === 0 && <p>Chưa có lịch thi đấu.</p>}
            {data.rounds.map((round) => (
              <article key={round.id} className="rounded-xl border p-4">
                <h3 className="font-semibold">{round.name}</h3>
                <ul className="divide-y">
                  {round.matches.map((game) => (
                    <li className="py-2" key={game.id}>
                      {game.team1Name ?? 'Chờ xác định'}{' '}
                      {game.team1Score != null &&
                      game.team2Score != null &&
                      game.status === 'COMPLETED'
                        ? `${game.team1Score} – ${game.team2Score}`
                        : '–'}{' '}
                      {game.team2Name ?? 'Chờ xác định'}
                      {['FORFEIT', 'WALKOVER'].includes(game.resultKind) && (
                        <p className="text-sm text-muted-foreground">
                          {game.winnerTeamName}{" thắng do đối thủ bỏ cuộc "}
                          {game.resultKind === 'WALKOVER' ? 'trước trận' : 'trong trận'}{" · "}
                          {game.reason}
                        </p>
                      )}
                      {game.competitiveScore?.penaltiesHome != null && (
                        <span>
                          {" · Luân lưu "}{game.competitiveScore.penaltiesHome}{" – "}
                          {game.competitiveScore.penaltiesAway}
                        </span>
                      )}
                      {game.scheduledStartAt && (
                        <p className="text-sm text-muted-foreground">
                          {game.courtName} · {formatDate(game.scheduledStartAt)}{' '}
                          {game.scheduledStartAt.slice(11, 16)}
                        </p>
                      )}
                    </li>
                  ))}
                </ul>
              </article>
            ))}
          </section>
          {data.standings.length > 0 && (
            <section className="space-y-2">
              <h2 className="text-lg font-semibold">Bảng xếp hạng</h2>
              <ul className="divide-y rounded-xl border px-4">
                {data.standings.map((row) => (
                  <li key={row.teamId} className="py-2">
                    {row.group} · {row.rank}. {row.teamName} · {row.points} điểm
                  </li>
                ))}
              </ul>
            </section>
          )}
        </>
      )}
    </>
  );
}

export default function TournamentPage({ admin = false }) {
  const { id } = useParams();
  const base = admin ? '/admin/tournaments' : '/tournaments';
  return (
    <div className={`space-y-4 ${admin ? '' : 'mx-auto max-w-5xl px-4 py-8'}`}>
      {id ? (
        <TournamentDetails key={id} id={id} base={base} admin={admin} />
      ) : (
        <TournamentDirectory base={base} admin={admin} />
      )}
    </div>
  );
}
