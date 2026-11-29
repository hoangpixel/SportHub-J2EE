import { useEffect, useRef, useState } from 'react';
import { getStaffMatches, getMatchRoster, startMatch, recordMatchResult } from '@/services/matchService';

export function StaffMatchControl({ match, onSaved }) {
  const [scores, setScores] = useState(['', '']), [players, setPlayers] = useState([[], []]);
  const [rosters, setRosters] = useState([[], []]), [error, setError] = useState('');
  const [busy, setBusy] = useState(false), [rosterReady, setRosterReady] = useState(false);
  const saving = useRef(false);
  useEffect(() => {
    let active = true;
    if (match.status === 'IN_PROGRESS') {
      setRosterReady(false);
      Promise.all([getMatchRoster(match.team1TournamentTeamId), getMatchRoster(match.team2TournamentTeamId)])
        .then(result => { if (active) { setRosters(result.map(r => r.data)); setRosterReady(true); } })
        .catch(e => { if (active) setError(e.response?.data?.message || 'Không thể tải roster.'); });
    }
    return () => { active = false; };
  }, [match.id, match.status, match.team1TournamentTeamId, match.team2TournamentTeamId]);
  async function save(e) {
    e.preventDefault(); if (saving.current) return;
    saving.current = true; setBusy(true); setError('');
    try {
      if (match.status === 'SCHEDULED') await startMatch(match.id);
      else await recordMatchResult(match.id, { team1Score: Number(scores[0]), team2Score: Number(scores[1]), team1PlayerIds: players[0], team2PlayerIds: players[1] });
      await onSaved();
      window.dispatchEvent(new Event('match-result-updated'));
    } catch (e) { setError(e.response?.data?.message || 'Không thể cập nhật trận đấu.'); }
    finally { setBusy(false); saving.current = false; }
  }
  return <form onSubmit={save} className="border rounded-xl p-5 space-y-3">
    <h2 className="font-bold">#{match.id} · {match.team1Name || 'Chờ đội'} — {match.team2Name || 'Chờ đội'}</h2>
    <p>{match.tournamentName} · {match.roundName} · {match.status}</p>
    {error && <p role="alert">{error}</p>}
    {match.status === 'IN_PROGRESS' && <>
      <p>Chọn những người thực sự thi đấu và xác nhận tỷ số cuối trận.</p>
      {[0, 1].map(side => <fieldset key={side} className="border p-3"><legend>Đội {side + 1}</legend>
        <label>Tỷ số đội {side + 1}<input aria-label={`Tỷ số đội ${side + 1}`} type="number" min="0" step="1" required value={scores[side]} disabled={busy} onChange={e => setScores(prev => prev.map((s, i) => i === side ? e.target.value : s))} className="border rounded p-2 ml-2 w-24" /></label>
        <div>{rosters[side].map(id => <label key={id} className="mr-4"><input type="checkbox" disabled={busy} checked={players[side].includes(id)} onChange={e => setPlayers(prev => prev.map((p, i) => i !== side ? p : e.target.checked ? [...p, id] : p.filter(v => v !== id)))} /> Người chơi #{id}</label>)}</div>
      </fieldset>)}
    </>}
    {['SCHEDULED', 'IN_PROGRESS'].includes(match.status) && <button className="rounded bg-primary text-primary-foreground px-4 py-2 disabled:opacity-50" disabled={busy || (match.status === 'IN_PROGRESS' && (!rosterReady || players.some(p => !p.length)))}>{busy ? 'Đang lưu...' : match.status === 'SCHEDULED' ? 'Bắt đầu trận' : 'Xác nhận kết quả'}</button>}
    {match.status === 'COMPLETED' && <p>Kết quả: {match.team1Score} - {match.team2Score} · Đội thắng #{match.winnerTournamentTeamId}</p>}
  </form>;
}

export default function MatchesPage() {
  const [items, setItems] = useState([]), [page, setPage] = useState(0), [last, setLast] = useState(true);
  const [error, setError] = useState(''), [loading, setLoading] = useState(true);
  async function load() {
    setLoading(true); setError('');
    try { const { data } = await getStaffMatches(page); setItems(data.content); setLast(data.last); }
    catch (e) { setError(e.response?.data?.message || 'Không thể tải trận đấu.'); }
    finally { setLoading(false); }
  }
  useEffect(() => { load(); }, [page]);
  return <div className="p-6 space-y-5"><h1 className="text-2xl font-bold">Điều hành trận đấu</h1>
    {error && <p role="alert">{error}</p>}{loading ? <p>Đang tải...</p> : items.map(m => <StaffMatchControl key={m.id} match={m} onSaved={load} />)}
    {!loading && !error && !items.length && <p>Chưa có trận đấu.</p>}
    <div className="flex gap-4"><button disabled={!page || loading} onClick={() => setPage(p => p - 1)}>Trước</button><span>Trang {page + 1}</span><button disabled={last || loading} onClick={() => setPage(p => p + 1)}>Sau</button></div>
  </div>;
}
