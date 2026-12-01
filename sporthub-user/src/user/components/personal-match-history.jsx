import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Badge } from '@/components/ui/badge';
import { RankBadge } from '@/components/shared/rank-emblem';
import { EloValue } from '@/components/shared/rank-tier';
import { personalHistory, historyError, recordedTime } from '@/services/rank-history-contract';

const results = { WIN: 'Thắng', LOSS: 'Thua', DRAW: 'Hòa' };
const recordedDelta = match => match.ranked === false ? 'Không tính Elo' : match.ranked === true && Number.isInteger(match.ratingChange) ? `${match.ratingChange > 0 ? '+' : ''}${match.ratingChange} (bản ghi)` : 'Chưa xác minh';
export default function PersonalMatchHistory() {
  const [page, setPage] = useState(0), [result, setResult] = useState(''), [revision, setRevision] = useState(0);
  const key = `${page}:${result}:${revision}`;
  const [state, setState] = useState({ key: null, data: null, error: null });
  useEffect(() => {
    let active = true;
    personalHistory(page, result).then(data => { if (active) setState({ key, data, error: null }); },
      error => { if (active) setState({ key, data: null, error }); });
    return () => { active = false; };
  }, [page, result, revision]);
  const current = state.key === key;
  const data = current ? state.data : null;
  const error = current ? state.error : null;
  return <section className="space-y-5" aria-label="Bản ghi trận đấu cá nhân">
    <header className="flex flex-wrap items-end justify-between gap-4">
      <label className="space-y-2 text-sm font-medium">Kết quả
        <select aria-label="Lọc kết quả" value={result} onChange={e => { setResult(e.target.value); setPage(0); }} className="ml-3 h-11 rounded-lg border bg-background px-3">
          <option value="">Tất cả</option>{Object.entries(results).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select></label>
      <Button variant="outline" onClick={() => setRevision(n => n + 1)}>Tải lại lịch sử</Button>
    </header>
    <p className="rounded-lg bg-muted p-3 text-xs leading-relaxed">Lịch sử từ dữ liệu đã lưu. Elo trước/sau và thay đổi là giá trị bản ghi, chưa phải chứng nhận đối soát. Trận phong trào không tính Elo.</p>
    {!current && <p role="status" className="py-8">Đang tải lịch sử…</p>}
    {error && <p role="alert" className="rounded-xl border border-destructive/40 p-4">{historyError(error)}</p>}
    {data && <>
      <p role="status" className="text-sm text-muted-foreground">{data.totalElements} bản ghi trận đấu</p>
      {!data.content.length && <p className="rounded-xl border border-dashed p-6">Chưa có bản ghi phù hợp bộ lọc.</p>}
      <div className="grid gap-4 lg:hidden">{data.content.map(match => <article key={match.matchId} aria-label={`Trận #${match.matchId}`} className="min-w-0 space-y-4 rounded-xl border bg-card p-5">
        <header className="flex flex-wrap justify-between gap-2"><h2 className="font-semibold break-words">{match.tournamentName || `Trận #${match.matchId}`}</h2>
          <Badge variant="outline">{results[match.result] || 'Chưa xác định kết quả'}</Badge></header>
        <p className="text-sm text-muted-foreground">{match.sportName || 'Chưa rõ môn'} · {match.roundName || 'Chưa rõ vòng'}</p>
        <p className="break-words text-sm">Đối thủ: {match.opponentName || 'Chưa xác định'} · Tỷ số: {match.score || '—'}</p>
        {typeof match.ranked === 'boolean' && <p className="text-sm">{match.ranked ? 'Xếp hạng' : 'Phong trào'} · Mùa #{match.seasonId ?? '—'} · {match.homePlayers || '—'} / {match.awayPlayers || '—'}</p>}
        <dl className="grid grid-cols-2 gap-4 rounded-lg bg-muted/30 p-3">
          <div><dt className="text-xs text-muted-foreground">Elo trước (bản ghi)</dt><dd><EloValue value={match.ratingBefore} tier={match.rankTierBefore} /></dd></div>
          <div><dt className="text-xs text-muted-foreground">Elo sau (bản ghi)</dt><dd><EloValue value={match.ratingAfter} tier={match.rankTierAfter} /></dd></div>
        </dl>
        <p className="text-xs text-muted-foreground">{typeof match.ranked === 'boolean' ? `Thay đổi Elo: ${recordedDelta(match)}` : 'Thay đổi Elo: chưa có evidence xác minh từ API Java.'}</p>
        <RankBadge tier={match.rankTierAfter} />
        <p className="text-xs text-muted-foreground break-words">Thời điểm bản ghi: {recordedTime(match.playedAt)}</p>
      </article>)}</div>
      <div className="hidden overflow-x-auto rounded-xl border lg:block"><table className="w-full min-w-[1080px] text-left text-sm"><caption className="sr-only">Bản ghi trận đấu cá nhân từ API Java</caption><thead className="bg-muted/40"><tr>{['Trận / vòng','Thời gian','Đối thủ (bản ghi)','Kết quả','Tỷ số','Elo trước','Thay đổi Elo','Elo sau / Bậc'].map(label=><th scope="col" key={label} className="px-3 py-4 font-semibold">{label}</th>)}</tr></thead><tbody className="divide-y">{data.content.map(match=><tr key={match.matchId} className="hover:bg-muted/30"><td className="px-3 py-4"><p className="font-semibold">{match.tournamentName||'Chưa có tên giải'}</p><p className="mt-1 text-xs text-muted-foreground">{match.roundName||'Chưa rõ vòng'}</p>{typeof match.ranked === "boolean" && <p className="mt-1 text-xs">{match.ranked ? "Xếp hạng" : "Phong trào"} · Mùa #{match.seasonId ?? "—"} · {match.homePlayers || "—"} / {match.awayPlayers || "—"}</p>}</td><td className="px-3 py-4 whitespace-nowrap tabular-nums">{recordedTime(match.playedAt)}</td><td className="px-3 py-4">{match.opponentName||'Chưa xác định'}</td><td className="px-3 py-4"><Badge variant="outline">{results[match.result]||'Chưa xác định kết quả'}</Badge></td><td className="px-3 py-4">{match.score||'—'}</td><td className="px-3 py-4"><EloValue value={match.ratingBefore} tier={match.rankTierBefore}/></td><td className="px-3 py-4 text-muted-foreground">{recordedDelta(match)}</td><td className="px-3 py-4"><EloValue value={match.ratingAfter} tier={match.rankTierAfter}/><RankBadge tier={match.rankTierAfter}/></td></tr>)}</tbody></table></div>
      <nav aria-label="Phân trang lịch sử trận đấu" className="flex flex-wrap items-center justify-between gap-3">
        <span className="text-sm">Trang {page + 1} / {Math.max(1, data.totalPages)}</span>
        <div className="flex gap-2"><Button variant="outline" disabled={page === 0} onClick={() => setPage(n => n - 1)}>Trước</Button>
          <Button variant="outline" disabled={page + 1 >= data.totalPages} onClick={() => setPage(n => n + 1)}>Sau</Button></div>
      </nav>
    </>}
  </section>;
}
