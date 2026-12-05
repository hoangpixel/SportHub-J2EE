import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import './match-operator.css';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { getAuthClaims, hasPermission } from '@/services/authz';
import * as api from '@/services/tournamentResultV2Service';
import TournamentMatchLifecyclePanel from './TournamentMatchLifecyclePanel';

const inputClass = 'w-full rounded-lg border bg-background p-2 text-sm';
function integer(text, fair = false) {
  if (!(fair ? /^(0|-[1-9][0-9]*)$/ : /^(0|[1-9][0-9]*)$/).test(text)) return null;
  const n = Number(text);
  return Number.isInteger(n) && n >= (fair ? -2147483648 : 0) && n <= (fair ? 0 : 2147483647)
    ? n
    : null;
}
export default function TournamentResultV2Panel({
  tournamentId,
  initialMatchId = null,
  matchMetadata = null,
  onBusyChange,
}) {
  const claims = getAuthClaims(),
    allowed = claims.isAuthenticated && hasPermission(['MANAGE_MATCHES']);
  const [page, setPage] = useState(0),
    [listing, setListing] = useState(null),
    [matchId, setMatchId] = useState(initialMatchId == null ? '' : String(initialMatchId)),
    [view, setView] = useState(null),
    [rosters, setRosters] = useState(null),
    [players, setPlayers] = useState([[], []]),
    [playerNames, setPlayerNames] = useState({}),
    [competitionNames, setCompetitionNames] = useState({});
  const [home, setHome] = useState(''),
    [away, setAway] = useState(''),
    [fairHome, setFairHome] = useState(''),
    [fairAway, setFairAway] = useState(''),
    [confirmed, setConfirmed] = useState(false);
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [pending, setPending] = useState(false),
    [full, setFull] = useState(null),
    [standingsError, setStandingsError] = useState(''),
    [standingsBusy, setStandingsBusy] = useState(false);
  const alive = useRef(true),
    ticket = useRef(0),
    listTicket = useRef(0),
    fullTicket = useRef(0),
    lock = useRef(false);
  const key =
    'sporthub.result.v2.' +
    String(claims.userId ?? claims.username) +
    '.' +
    tournamentId +
    '.' +
    matchId;
  const metadata =
    matchMetadata && String(matchMetadata.id) === matchId
      ? {
          ...matchMetadata,
          id: String(matchMetadata.id),
          team1TournamentTeamId:
            matchMetadata.team1TournamentTeamId == null
              ? null
              : String(matchMetadata.team1TournamentTeamId),
          team2TournamentTeamId:
            matchMetadata.team2TournamentTeamId == null
              ? null
              : String(matchMetadata.team2TournamentTeamId),
        }
      : listing?.content.find((m) => m.id === matchId);
  useEffect(() => {
    onBusyChange?.(busy);
  }, [busy, onBusyChange]);
  function intent() {
    try {
      const raw = sessionStorage.getItem(key);
      if (!raw) return null;
      const value = JSON.parse(raw);
      return value &&
        ['attest', 'result'].includes(value.kind) &&
        typeof value.commandId === 'string' &&
        typeof value.version === 'string'
        ? value
        : { blocked: true };
    } catch {
      return { blocked: true };
    }
  }
  async function loadList() {
    const n = ++listTicket.current;
    setListing(null);
    try {
      const data = await api.fixtures(tournamentId, page);
      if (alive.current && n === listTicket.current) setListing(data);
    } catch (e) {
      if (alive.current && n === listTicket.current) setError(api.operatorError(e, 'read'));
    }
  }
  async function refresh() {
    if (!matchId || !allowed) return;
    const n = ++ticket.current;
    fullTicket.current++;
    setBusy(true);
    setView(null);
    setRosters(null);
    setPlayerNames({});
    setFull(null);
    setError('');
    setNotice('');
    let phase = 'read';
    try {
      const data = await api.readMatch(tournamentId, matchId);
      if (!alive.current || n !== ticket.current) return;
      setView(data);
      const old = intent();
      const reconciled =
        old &&
        !old.blocked &&
        (old.kind === 'attest'
          ? data.attestationCommandId === old.commandId
          : data.status === 'COMPLETED' &&
            data.lastCommandId === old.commandId &&
            data.version === (BigInt(old.version) + 1n).toString());
      if (reconciled) {
        sessionStorage.removeItem(key);
        setPending(false);
        setNotice(
          old.kind === 'attest'
            ? 'Đã xác minh xác nhận tinh thần thể thao đã lưu. Kết quả là thao tác riêng.'
            : 'Đã xác minh trận đã hoàn tất. Lượt đọc này không trả tỷ số hoặc bảng điểm.',
        );
      } else setPending(!!old);
      if (data.status === 'IN_PROGRESS' && data.homeEntryId && data.awayEntryId) {
        phase = 'roster';
        const [a, b, homeNames, awayNames] = await Promise.all([
          api.frozenPlayers(data.homeEntryId),
          api.frozenPlayers(data.awayEntryId),
          api.frozenPlayerDetails(data.homeEntryId),
          api.frozenPlayerDetails(data.awayEntryId),
        ]);
        if (!alive.current || n !== ticket.current) return;
        if (a.some((id) => b.includes(id))) throw Error('OVERLAPPING_FROZEN_ROSTERS');
        const names = Object.fromEntries(
          [...homeNames, ...awayNames].map((p) => [p.userId, p.fullName]),
        );
        if (
          a.some((id) => !homeNames.some((p) => p.userId === id)) ||
          b.some((id) => !awayNames.some((p) => p.userId === id))
        )
          throw Error('ROSTER_NAMES_CHANGED');
        setPlayerNames(names);
        setRosters([a, b]);
        setPlayers((old) =>
          old.map((ids, side) => ids.filter((id) => (side === 0 ? a : b).includes(id))),
        );
      }
    } catch (e) {
      if (alive.current && n === ticket.current) {
        setError(api.operatorError(e, phase));
        setRosters(null);
        setPending(!!intent());

        if (phase === 'roster') {
          try {
            const latest = await api.readMatch(tournamentId, matchId);
            if (alive.current && n === ticket.current && latest.status !== 'IN_PROGRESS') {
              setView(latest);
              setError('');
              setNotice('Trạng thái trận đã thay đổi. Đã tải lại thông tin mới nhất.');
            }
          } catch {

          }
        }
      }
    } finally {
      if (alive.current && n === ticket.current) setBusy(false);
    }
  }
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      ticket.current++;
      listTicket.current++;
      fullTicket.current++;
    };
  }, []);
  useEffect(() => {
    if (allowed && !initialMatchId) loadList();
  }, [tournamentId, page, allowed, initialMatchId]);
  useEffect(() => {
    setPlayers([[], []]);
    setHome('');
    setAway('');
    setFairHome('');
    setFairAway('');
    setConfirmed(false);
    setView(null);
    setRosters(null);
    setPending(!!intent());
    if (matchId && allowed) refresh();
    return () => {
      ticket.current++;
    };
  }, [matchId, tournamentId, allowed, key]);
  function choose(id) {
    if (busy || lock.current) return;
    setMatchId(id);
  }
  function toggle(side, id) {
    setPlayers((old) =>
      old.map((list, i) =>
        i !== side ? list : list.includes(id) ? list.filter((x) => x !== id) : [...list, id],
      ),
    );
  }
  let selectionValid = false;
  try {
    if (rosters) {
      api.selectedPlayers(players[0], players[1], ...rosters);
      selectionValid = true;
    }
  } catch {

  }
  const eligible =
    allowed &&
    view?.status === 'IN_PROGRESS' &&
    view.homeEntryId &&
    view.awayEntryId &&
    rosters &&
    !pending &&
    !busy;
  const fairValid =
    integer(fairHome, true) !== null && integer(fairAway, true) !== null && confirmed;
  const scoreValid =
    integer(home) !== null &&
    integer(away) !== null &&
    (view?.stage === 'GROUP' || (home !== away && Number(home) !== Number(away)));
  async function submit(kind, event) {
    event.preventDefault();
    if (
      lock.current ||
      !eligible ||
      (kind === 'attest' && (!fairValid || view.attestationCommandId)) ||
      (kind === 'result' && (!view.attestationCommandId || !selectionValid || !scoreValid))
    )
      return;
    lock.current = true;
    ticket.current++;
    fullTicket.current++;
    setBusy(true);
    setError('');
    setNotice('');
    setFull(null);
    let returned = false;
    try {
      const commandId = crypto.randomUUID();
      if (commandId === view.attestationCommandId) throw Error('DISTINCT_RESULT_COMMAND_REQUIRED');
      const command = { commandId, expectedVersion: view.version };
      sessionStorage.setItem(key, JSON.stringify({ kind, commandId, version: view.version }));
      setPending(true);
      if (kind === 'attest')
        await api.attest(tournamentId, matchId, {
          ...command,
          homeFairPlay: integer(fairHome, true),
          awayFairPlay: integer(fairAway, true),
        });
      else
        await api.record(
          tournamentId,
          matchId,
          {
            ...command,
            homeScore: integer(home),
            awayScore: integer(away),
            team1Players: players[0],
            team2Players: players[1],
          },
          view,
          ...rosters,
        );
      returned = true;
      if (alive.current) await refresh();
    } catch (e) {
      if (alive.current) {
        setError(api.operatorError(e, kind));
        if (!returned && !api.unknownOutcome(e)) {
          try {
            sessionStorage.removeItem(key);
            setPending(false);
          } catch {
            setPending(true);
          }
          setView(null);
          setRosters(null);
        } else setPending(true);
      }
    } finally {
      lock.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function fullRead() {
    const n = ++fullTicket.current;
    setFull(null);
    setStandingsError('');
    setStandingsBusy(true);
    try {
      const data = await api.readCompetition(tournamentId, matchId);
      const first = await api.fixtures(tournamentId, 0);
      const all = [...first.content];
      for (let page = 1; page < first.totalPages; page++) {
        const next = await api.fixtures(tournamentId, page);
        all.push(...next.content);
      }
      const names = {};
      for (const match of all) {
        if (match.team1TournamentTeamId && match.team1Name)
          names[match.team1TournamentTeamId] = match.team1Name;
        if (match.team2TournamentTeamId && match.team2Name)
          names[match.team2TournamentTeamId] = match.team2Name;
      }
      if (alive.current && n === fullTicket.current) {
        setFull(data);
        setCompetitionNames(names);
      }
    } catch (e) {
      if (alive.current && n === fullTicket.current)
        setStandingsError(api.operatorError(e, 'standings'));
    } finally {
      if (alive.current && n === fullTicket.current) setStandingsBusy(false);
    }
  }
  const completedResult = full?.matches.find(
    (m) => m.matchId === matchId && m.matchStatus === 'COMPLETED',
  );
  const listedResult =
    metadata?.status === 'COMPLETED' &&
    Number.isInteger(metadata.team1Score) &&
    Number.isInteger(metadata.team2Score)
      ? metadata
      : null;
  const savedHome = completedResult?.homeScore ?? listedResult?.team1Score;
  const savedAway = completedResult?.awayScore ?? listedResult?.team2Score;
  useEffect(() => {
    if (allowed && view?.status === 'COMPLETED' && !listedResult) fullRead();
  }, [allowed, view?.status, view?.version, matchId, tournamentId]);
  function teamName(side) {
    const entry = side === 0 ? view?.homeEntryId : view?.awayEntryId;
    const listed = side === 0 ? metadata?.team1TournamentTeamId : metadata?.team2TournamentTeamId;
    return entry && listed === entry
      ? (side === 0 ? metadata.team1Name : metadata.team2Name) || 'Chưa cập nhật tên đội'
      : entry
        ? 'Chưa cập nhật tên đội'
        : 'Chờ xác định đội';
  }
  return (
    <section
      aria-label="Kết quả trận đấu"
      className="match-operator grid min-w-0 gap-4 rounded-xl border p-4"
    >
      <h3 className="font-semibold">Kết quả trận đấu</h3>
      <p className="text-sm text-muted-foreground">
        Chọn cầu thủ, xác nhận tinh thần thể thao và ghi nhận tỷ số khi trận đang diễn ra.
      </p>
      {!allowed && <p role="status">Bạn cần đăng nhập và có quyền quản lý trận đấu.</p>}
      {busy && !view && (
        <p role="status" className="match-operator-loading">
          Đang tải thông tin trận đấu…
        </p>
      )}
      {error && (
        <div className="match-operator-error" role="alert">
          <strong>Chưa thể hoàn tất thao tác</strong>
          <p>{error}</p>
          <small>Không tự gửi lại lệnh. Dùng nút tải lại để kiểm tra dữ liệu hiện tại.</small>
        </div>
      )}
      {notice && <p role="status">{notice}</p>}
      {pending && (
        <div role="status" className="rounded-lg border p-3 text-sm">
          Kết quả chưa rõ. Không gửi lại; tải lại trận gốc để đối chiếu. Thao tác vẫn khóa đến khi
          máy chủ xác nhận lệnh gốc.
        </div>
      )}
      {!initialMatchId && (
        <div className="flex flex-wrap items-end gap-2">
          <label className="grid min-w-0 flex-1 gap-1 text-sm">
            Trận đấu đã lưu
            <NativeSearchableSelect
              aria-label="Trận đấu đã lưu"
              className={inputClass}
              disabled={!allowed || busy}
              value={matchId}
              onChange={(e) => choose(e.target.value)}
            >
              <option value="">Chọn trận đấu</option>
              {listing?.content.map((m) => (
                <option key={m.id} value={m.id}>
                  {m.team1Name || 'Chưa xác định'} / {m.team2Name || 'Chưa xác định'}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
          <Button variant="outline" disabled={!allowed || busy || !matchId} onClick={refresh}>
            Tải lại trận đấu
          </Button>
          <Button variant="outline" disabled={!allowed || busy} onClick={loadList}>
            Tải lại danh sách trận
          </Button>
        </div>
      )}
      {initialMatchId && (
        <Button variant="outline" disabled={!allowed || busy} onClick={refresh}>
          Tải lại trận đấu
        </Button>
      )}
      {listing?.totalElements > 20 && (
        <nav aria-label="Phân trang trận đấu" className="flex gap-2">
          <Button
            variant="outline"
            disabled={busy || page === 0}
            onClick={() => {
              setMatchId('');
              setPage((p) => p - 1);
            }}
          >
            Trước
          </Button>
          <span>
            {page + 1} / {listing.totalPages}
          </span>
          <Button
            variant="outline"
            disabled={busy || page + 1 >= listing.totalPages}
            onClick={() => {
              setMatchId('');
              setPage((p) => p + 1);
            }}
          >
            Sau
          </Button>
        </nav>
      )}
      {view && (
        <>
          <div className="match-operator-summary">
            <p className="font-semibold">
              {metadata?.tournamentName || 'Giải đấu'}{" · "}
              {view.stage === 'GROUP' ? 'Vòng bảng' : 'Loại trực tiếp'}{" · "}
              {{
                CREATED: 'Đã tạo',
                SCHEDULED: 'Đã lên lịch',
                IN_PROGRESS: 'Đang thi đấu',
                COMPLETED: 'Hoàn tất',
                CANCELLED: 'Đã hủy',
              }[view.status] || 'Chưa xác định'}
            </p>
            <div className="match-summary-versus" aria-label="Hai đội đối đầu">
              <div className="match-summary-team match-summary-home">
                <span>Đội 1</span>
                <strong>{teamName(0)}</strong>
              </div>
              <span className="match-summary-vs" aria-label="đối đầu">
                VS
              </span>
              <div className="match-summary-team match-summary-away">
                <span>Đội 2</span>
                <strong>{teamName(1)}</strong>
              </div>
            </div>
            {metadata?.roundName && (
              <span className="match-summary-round">
                {metadata.roundName.replace(/^Round\s+(\d+)/i, 'Vòng $1')}
              </span>
            )}
            {view.attestationCommandId && <p>Đã xác nhận tinh thần thể thao cho trận đấu.</p>}
          </div>
          {['CREATED', 'SCHEDULED'].includes(view.status) && (
            <TournamentMatchLifecyclePanel
              key={tournamentId + '.' + matchId}
              view={view}
              metadata={metadata}
              canSchedule={claims.isAuthenticated && hasPermission(['MANAGE_TOURNAMENTS'])}
              userId={String(claims.userId ?? claims.username)}
              onBusy={setBusy}
              onFailure={setError}
              onNotice={setNotice}
              onChanged={async () => {
                await refresh();
                if (!initialMatchId) await loadList();
              }}
            />
          )}
          {!rosters && view.status === 'IN_PROGRESS' && (
            <p role="status">
              Chưa xác minh được đội hình đã đóng băng. Không thể chọn người chơi hoặc lưu kết quả.
            </p>
          )}
          {view.status === 'COMPLETED' && (
            <section
              className="rounded-xl border bg-muted/20 p-5 text-center"
              aria-label="Kết quả đã lưu"
            >
              <h4 className="font-semibold">Trận đấu đã kết thúc</h4>
              <p className="mt-3 text-sm">
                {teamName(0)} – {teamName(1)}
              </p>
              <p className="my-3 text-3xl font-extrabold tabular-nums">
                {savedHome ?? '—'} : {savedAway ?? '—'}
              </p>
              <p className="text-sm text-muted-foreground">
                {savedHome == null
                  ? 'Đang chờ dữ liệu tỷ số đã lưu. Có thể tải lại bảng xếp hạng bên dưới.'
                  : 'Kết quả đã được lưu. Không thể chọn lại cầu thủ hoặc nhập tỷ số cho trận hoàn tất.'}
              </p>
            </section>
          )}
          {view.status === 'CANCELLED' && (
            <p role="status" className="rounded-xl border p-4">
              Trận đấu đã hủy hoặc dừng theo giải. Không thể xếp lịch, bắt đầu hay ghi kết quả.
            </p>
          )}
          {view.status === 'IN_PROGRESS' && (
            <>
              <section className="match-operator-players">
                <h4>
                  <span>01</span>Chọn cầu thủ thi đấu
                </h4>
                <p>Chỉ chọn những cầu thủ thực tế có mặt trên sân.</p>
                <div className="grid gap-3 sm:grid-cols-2">
                  {[0, 1].map((side) => (
                    <fieldset
                      key={side}
                      className="min-w-0 rounded-lg border p-3"
                      disabled={!eligible}
                    >
                      <legend className="px-1 text-sm font-semibold">
                        {side === 0 ? 'Đội 1' : 'Đội 2'} người chơi thực tế · {teamName(side)}
                      </legend>
                      {rosters?.[side].map((id) => (
                        <label
                          key={id}
                          className={
                            'match-operator-player' +
                            (players[side].includes(id) ? ' is-selected' : '')
                          }
                        >
                          <input
                            type="checkbox"
                            checked={players[side].includes(id)}
                            onChange={() => toggle(side, id)}
                          />
                          {playerNames[id] || 'Chưa tải được tên cầu thủ'}
                        </label>
                      ))}
                      {!rosters && (
                        <p className="text-sm text-muted-foreground">
                          {busy
                            ? 'Đang tải đội hình…'
                            : 'Chưa tải được đội hình đã chốt. Kiểm tra thông báo lỗi và tải lại trận đấu.'}
                        </p>
                      )}
                    </fieldset>
                  ))}
                </div>
              </section>
              <form
                onSubmit={(e) => submit('attest', e)}
                className="match-operator-step match-operator-fair grid gap-3 rounded-lg border p-3"
              >
                <h4>
                  <span>02</span>Xác nhận tinh thần thể thao
                </h4>
                <p className="match-operator-step-hint">
                  Nhập tổng điểm tinh thần thể thao của từng đội. Nhập 0 nếu không có điểm trừ.
                </p>
                <div className="grid gap-3 sm:grid-cols-2">
                  {[
                    [fairHome, setFairHome, 'Tinh thần thể thao đội 1'],
                    [fairAway, setFairAway, 'Tinh thần thể thao đội 2'],
                  ].map(([value, set, label]) => (
                    <label key={label} className="text-sm">
                      {label}
                      <input
                        aria-label={label}
                        required
                        type="number"
                        max="0"
                        min="-2147483648"
                        step="1"
                        className={inputClass}
                        disabled={!eligible || !!view.attestationCommandId}
                        value={value}
                        onChange={(e) => set(e.target.value)}
                      />
                    </label>
                  ))}
                </div>
                <label className="flex items-start gap-2 text-sm">
                  <input
                    type="checkbox"
                    checked={confirmed}
                    disabled={!eligible || !!view.attestationCommandId}
                    onChange={(e) => setConfirmed(e.target.checked)}
                  />
                  Tôi xác nhận cả hai tổng cuối cùng, bao gồm giá trị 0 được nhập có chủ đích.
                </label>
                <p className="match-operator-help">
                  {view.attestationCommandId
                    ? 'Đã xác nhận. Tiếp tục nhập tỷ số ở bước 03.'
                    : 'Nhập cả hai giá trị và đánh dấu xác nhận để mở nút lưu.'}
                </p>
                <Button
                  type="submit"
                  disabled={!eligible || !fairValid || !!view.attestationCommandId}
                >
                  Xác nhận tinh thần thể thao
                </Button>
              </form>
              <form
                onSubmit={(e) => submit('result', e)}
                className="match-operator-step match-operator-score grid gap-3 rounded-lg border p-3"
              >
                <h4>
                  <span>03</span>Ghi nhận kết quả trận đấu
                </h4>
                <div className="grid gap-3 sm:grid-cols-2">
                  {[
                    [home, setHome, 'Điểm đội 1'],
                    [away, setAway, 'Điểm đội 2'],
                  ].map(([value, set, label]) => (
                    <label key={label} className="text-sm">
                      {label}
                      <input
                        aria-label={label}
                        required
                        type="number"
                        min="0"
                        max="2147483647"
                        step="1"
                        className={inputClass}
                        value={value}
                        disabled={!eligible}
                        onChange={(e) => set(e.target.value)}
                      />
                    </label>
                  ))}
                </div>
                <p className="text-sm text-muted-foreground">
                  Vòng bảng được phép hòa. Trận loại trực tiếp cần xác định đội thắng.
                </p>
                <p className="match-operator-help">
                  {!view.attestationCommandId
                    ? 'Hoàn tất bước 02 trước khi lưu kết quả.'
                    : !selectionValid
                      ? 'Chọn ít nhất một cầu thủ thực tế của mỗi đội ở bước 01.'
                      : !scoreValid
                        ? view.stage === 'KNOCKOUT' &&
                          home !== '' &&
                          away !== '' &&
                          Number(home) === Number(away)
                          ? 'Trận loại trực tiếp không được hòa.'
                          : 'Nhập điểm hợp lệ cho cả hai đội.'
                        : 'Đã đủ thông tin để lưu kết quả.'}
                </p>
                <Button
                  type="submit"
                  disabled={
                    !eligible || !view.attestationCommandId || !selectionValid || !scoreValid
                  }
                >
                  Lưu kết quả trận đấu
                </Button>
              </form>
            </>
          )}
        </>
      )}
      {full?.matches
        .filter((m) => m.matchId === matchId)
        .map((m) => (
          <p key={m.matchId} role="status">
            {teamName(0)} – {teamName(1)}: {m.matchStatus} · {m.homeScore ?? '—'}{" – "}
            {m.awayScore ?? '—'}
            {m.winnerEntryId
              ? ' · Đội thắng: ' +
                (m.winnerEntryId === view?.homeEntryId ? teamName(0) : teamName(1))
              : ''}
          </p>
        ))}
      <div className="grid gap-2">
        <Button
          variant="outline"
          disabled={!allowed || busy || standingsBusy || !matchId}
          onClick={fullRead}
        >
          {standingsBusy ? 'Đang tải bảng xếp hạng…' : 'Tải lại bảng xếp hạng'}
        </Button>
        {standingsError && (
          <p role="alert" className="match-operator-error">
            {standingsError}
          </p>
        )}
        <p className="text-xs text-muted-foreground">
          Lượt đọc trận tối thiểu không có tỷ số hoặc bảng điểm. Dữ liệu kết quả đầy đủ có thể chưa
          khả dụng; dữ liệu đang nhập không được coi là kết quả đã lưu.
        </p>
        {full?.groups.map((g) => (
          <div key={g.number} className="overflow-hidden rounded-xl border bg-card shadow-sm">
            <div className="border-b bg-muted/40 px-4 py-3">
              <h4 className="font-semibold">{g.name}</h4>
            </div>
            <div className="overflow-x-auto">
            <table className="w-full min-w-[520px] text-sm">
              <thead className="bg-muted/60 text-xs uppercase tracking-wide text-muted-foreground">
                <tr className="border-b">
                  <th className="px-4 py-3 text-left">Đội chính thức</th>
                  <th className="px-3 py-3 text-center">Đã đấu</th>
                  <th className="px-3 py-3 text-center">Điểm</th>
                  <th className="px-3 py-3 text-center">Bàn thắng</th>
                  <th className="px-3 py-3 text-center">Bàn thua</th>
                </tr>
              </thead>
              <tbody>
                {g.rows.map((r, index) => (
                  <tr key={r.entryId} className={`border-b last:border-0 ${index === 0 ? 'bg-primary/5' : ''}`}>
                    <td className="max-w-64 truncate px-4 py-3 text-left font-medium" title={competitionNames[r.entryId]}>
                      {competitionNames[r.entryId] ||
                        (r.entryId === view?.homeEntryId
                          ? teamName(0)
                          : r.entryId === view?.awayEntryId
                            ? teamName(1)
                            : 'Chưa cập nhật tên đội')}
                    </td>
                    <td className="px-3 py-3 text-center tabular-nums">{r.played}</td>
                    <td className="px-3 py-3 text-center text-base font-bold tabular-nums">{r.points}</td>
                    <td className="px-3 py-3 text-center tabular-nums">{r.goalsFor}</td>
                    <td className="px-3 py-3 text-center tabular-nums">{r.goalsAgainst}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            </div>
          </div>
        ))}
      </div>
    </section>
  );
}
