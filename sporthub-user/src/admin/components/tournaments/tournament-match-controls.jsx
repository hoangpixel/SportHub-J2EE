import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import api from '@/config/axiosClient';
import { tournamentsApi } from '@/services/tournamentService';

const inputClass = 'rounded border bg-background p-2';
const cardTypes = [['yellow', 'Vàng'], ['indirectRed', 'Đỏ gián tiếp'], ['directRed', 'Đỏ trực tiếp']];

function ScheduleForm({ game, tournament, submit, busy }) {
  const [courts, setCourts] = useState([]);
  const [courtId, setCourtId] = useState(game.courtId ?? '');
  const [start, setStart] = useState(game.scheduledStartAt?.slice(0, 16) ?? '');
  const [error, setError] = useState('');
  useEffect(() => {
    const request = new AbortController();
    api.get('/courts', { params: { sportId: tournament.sportId, status: 'AVAILABLE', size: 100 }, signal: request.signal })
      .then(({ data }) => { if (!request.signal.aborted) setCourts(data.content); })
      .catch(() => { if (!request.signal.aborted) setError('Không tải được danh sách sân.'); });
    return () => request.abort();
  }, [tournament.sportId]);

  return <CrudFormDialog title="Xếp sân và giờ" defaultOpen busy={busy} error={error} className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
    event.preventDefault();
    if (!courtId || !start) return;
    const end = new Date(new Date(start + 'Z').getTime() + tournament.matchDurationMinutes * 60000)
      .toISOString().slice(0, 19);
    submit(() => tournamentsApi.schedule(game.id, { courtId: Number(courtId), scheduledStartAt: start, scheduledEndAt: end }));
  }}>
    {error && <SweetNotice>{error}</SweetNotice>}
    <label>Sân <select className={inputClass} value={courtId} required onChange={(event) => setCourtId(event.target.value)}>
      <option value="">Chọn sân</option>
      {courts.map((court) => <option key={court.id} value={court.id}>{court.name}</option>)}
    </select></label>
    <label>Bắt đầu (giờ Việt Nam) <input type="datetime-local" className={inputClass} required value={start}
      onChange={(event) => setStart(event.target.value)} /></label>
    <Button type="submit" disabled={busy || !courtId || !start}>Lưu lịch</Button>
  </CrudFormDialog>;
}

function ResultForm({ game, group, submit, busy, starting = false }) {
  const [rosters, setRosters] = useState(null);
  const [locked, setLocked] = useState(false);
  const [chosen, setChosen] = useState([[], []]);
  const [score, setScore] = useState(['', '']);
  const [penalties, setPenalties] = useState(['', '']);
  const [cards, setCards] = useState([{}, {}]);
  const [error, setError] = useState('');
  const needsPenalties = !group && score[0] !== '' && score[1] !== '' && Number(score[0]) === Number(score[1]);
  useEffect(() => {
    let active = true;
    tournamentsApi.startRoster(game.id)
      .then((data) => {
        if (!active) return;
        const selected = new Set(data.selectedUserIds);
        const byTeam = [game.team1Id, game.team2Id].map((teamId) => data.players
          .filter((player) => player.tournamentTeamId === teamId && (player.eligible || selected.has(player.userId)))
          .map((player) => player.userId));
        setRosters(byTeam);
        setLocked(selected.size > 0);
        setChosen(byTeam.map((ids) => ids.filter((id) => selected.has(id))));
      })
      .catch(() => { if (active) setError('Không tải được đội hình đã chốt.'); });
    return () => { active = false; };
  }, [game.id, game.team1Id, game.team2Id]);

  function save(event) {
    event.preventDefault();
    if (starting) {
      submit(() => tournamentsApi.start(game.id, chosen.flat()));
      return;
    }
    submit(() => tournamentsApi.result(game.id, {
      team1Score: Number(score[0]), team2Score: Number(score[1]),
      ...(!locked && { team1PlayerIds: chosen[0], team2PlayerIds: chosen[1] }),
      ...(needsPenalties && { penaltiesHome: Number(penalties[0]), penaltiesAway: Number(penalties[1]) }),
      ...(group && { homeCards: cards[0], awayCards: cards[1] }),
    }, locked));
  }

  return <CrudFormDialog title={starting ? "Chọn đội hình bắt đầu" : "Ghi kết quả trận"} defaultOpen busy={busy} error={error} className="space-y-3" onSubmit={save}>
    {error && <SweetNotice>{error}</SweetNotice>}
    <div className="grid gap-3 sm:grid-cols-2">
      {[game.team1Name, game.team2Name].map((name, index) => <fieldset key={index} className="space-y-2 rounded border p-2">
        <legend>{name}</legend>
        {!starting && <label className="block">Tỷ số <input type="number" min={0} required value={score[index]} className={inputClass}
          onChange={(event) => setScore((current) => current.map((value, side) => side === index ? event.target.value : value))} /></label>}
        {!starting && needsPenalties && <label className="block">Luân lưu <input type="number" min={0} required value={penalties[index]}
          className={inputClass} onChange={(event) => setPenalties((current) => current.map((value, side) => side === index ? event.target.value : value))} /></label>}
        {!starting && group && cardTypes.map(([key, label]) => <label className="block" key={key}>Thẻ {label.toLowerCase()} <input
          type="number" min={0} value={cards[index][key] ?? ''} className={inputClass}
          onChange={(event) => setCards((current) => current.map((value, side) => side === index
            ? { ...value, [key]: Number(event.target.value) } : value))} /></label>)}
        <p>Thành viên thi đấu</p>
        {rosters?.[index].map((id) => <label className="block" key={id}>
          <input type="checkbox" className="mr-2" disabled={locked || busy} checked={chosen[index].includes(id)}
            onChange={(event) => setChosen((current) => current.map((ids, side) => side !== index
              ? ids : event.target.checked ? [...ids, id] : ids.filter((value) => value !== id)))} />
          Thành viên #{id}
        </label>)}
      </fieldset>)}
    </div>
    <Button type="submit" disabled={busy || chosen.some((ids) => ids.length === 0)}>{starting ? 'Bắt đầu trận' : 'Ghi kết quả'}</Button>
  </CrudFormDialog>;
}

export default function TournamentMatchControls({ game, round, tournament, onChange }) {
  const [mode, setMode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [forfeitingTeam, setForfeitingTeam] = useState('');
  const [reason, setReason] = useState('');
  const schedulable = ['CREATED', 'SCHEDULED'].includes(game.status);
  const walkover = game.status === 'SCHEDULED' && tournament.status === 'ONGOING';
  const forfeit = game.status === 'IN_PROGRESS' && ['ONGOING', 'PAUSED'].includes(tournament.status);
  async function submit(action) {
    setBusy(true);
    setError('');
    try {
      await action();
      await onChange();
      setMode('');
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không lưu được thay đổi của trận.');
    } finally {
      setBusy(false);
    }
  }
  return <div className="space-y-2 pt-2">
    {error && <SweetNotice>{error}</SweetNotice>}
    <div className="flex flex-wrap gap-2">
      {schedulable && <Button variant="outline" size="sm" disabled={busy}
        onClick={() => setMode(mode === 'schedule' ? '' : 'schedule')}>Xếp sân và giờ</Button>}
      {tournament.status === 'ONGOING' && game.status === 'SCHEDULED' && game.courtId && game.scheduledStartAt && game.team1Id && game.team2Id &&
        <Button size="sm" disabled={busy} onClick={() => setMode(mode === 'start' ? '' : 'start')}>Chọn đội hình bắt đầu</Button>}
      {game.status === 'IN_PROGRESS' && <Button variant="outline" size="sm" disabled={busy}
        onClick={() => setMode(mode === 'result' ? '' : 'result')}>Nhập tỷ số</Button>}
      {(walkover || forfeit) && game.team1Id && game.team2Id && <Button variant="outline" size="sm" disabled={busy}
        onClick={() => setMode(mode === 'forfeit' ? '' : 'forfeit')}>{walkover ? 'Bỏ cuộc trước trận' : 'Bỏ cuộc trong trận'}</Button>}
    </div>
    {mode === 'schedule' && schedulable && <ScheduleForm game={game} tournament={tournament} submit={submit} busy={busy} />}
    {mode === 'start' && game.status === 'SCHEDULED' && <ResultForm key="start" starting game={game}
      group={Boolean(round.groupName)} submit={submit} busy={busy} />}
    {mode === 'result' && game.status === 'IN_PROGRESS' && <ResultForm game={game} group={Boolean(round.groupName)}
      submit={submit} busy={busy} />}
    {mode === 'forfeit' && (walkover || forfeit) && <CrudFormDialog title="Ghi nhận bỏ cuộc" defaultOpen busy={busy} error={error} onDismiss={() => setMode("")} className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
      event.preventDefault();
      submit(() => tournamentsApi.result(game.id, {
        kind: walkover ? 'WALKOVER' : 'FORFEIT', forfeitingTeamId: Number(forfeitingTeam), reason: reason.trim(),
      }, true));
    }}>
      <label>Đội bỏ cuộc <select className={inputClass} required value={forfeitingTeam}
        onChange={(event) => setForfeitingTeam(event.target.value)}>
        <option value="">Chọn đội</option>
        <option value={game.team1Id}>{game.team1Name}</option>
        <option value={game.team2Id}>{game.team2Name}</option>
      </select></label>
      <label>Lý do <input className={inputClass} required maxLength={500} value={reason}
        onChange={(event) => setReason(event.target.value)} /></label>
      <Button type="submit" disabled={busy || !forfeitingTeam || !reason.trim()}>Ghi nhận bỏ cuộc</Button>
    </CrudFormDialog>}
  </div>;
}
