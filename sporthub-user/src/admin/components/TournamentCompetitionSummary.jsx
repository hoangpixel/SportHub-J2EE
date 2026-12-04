import { CheckCircle2, Clock3, Radio, CalendarClock, Ban } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { fixtures, readCompetition, errorMessage } from '@/services/tournamentResultV2Service';
const state = {
  CREATED: 'Chờ xếp lịch',
  SCHEDULED: 'Chờ thi đấu',
  IN_PROGRESS: 'Đang thi đấu',
  COMPLETED: 'Hoàn tất',
  CANCELLED: 'Đã hủy',
};
const statusIcons = {
  CREATED: CalendarClock,
  SCHEDULED: Clock3,
  IN_PROGRESS: Radio,
  COMPLETED: CheckCircle2,
  CANCELLED: Ban,
};
function MatchState({ value }) {
  const Icon = statusIcons[value] || Clock3;
  return (
    <span className={'tmd-match-state tmd-match-state-' + String(value).toLowerCase()}>
      <Icon size={14} aria-hidden="true" />
      {state[value] || value}
    </span>
  );
}
export default function TournamentCompetitionSummary({ tournamentId }) {
  const [data, setData] = useState(null),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(''),
    [revision, setRevision] = useState(0),
    [names, setNames] = useState({});
  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError('');
    setData(null);
    (async () => {
      try {
        const page = await fixtures(tournamentId, 0);
        const entries = [...page.content];
        for (let n = 1; n < page.totalPages; n++) {
          const more = await fixtures(tournamentId, n);
          entries.push(...more.content);
        }
        const mapped = {};
        for (const m of entries) {
          if (m.team1TournamentTeamId && m.team1Name) mapped[m.team1TournamentTeamId] = m.team1Name;
          if (m.team2TournamentTeamId && m.team2Name) mapped[m.team2TournamentTeamId] = m.team2Name;
        }
        if (alive) setNames(mapped);
        const result = page.content.length
          ? await readCompetition(tournamentId, page.content[0].id)
          : { groups: [], matches: [] };
        if (alive) setData(result);
      } catch (e) {
        if (alive) setError(errorMessage(e));
      } finally {
        if (alive) setLoading(false);
      }
    })();
    return () => {
      alive = false;
    };
  }, [tournamentId, revision]);
  return (
    <section
      className="tmd-competition-results grid min-w-0 gap-4 rounded-xl border p-4"
      aria-label="Kết quả và bảng xếp hạng"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">Kết quả và bảng xếp hạng</h3>
        <Button variant="outline" disabled={loading} onClick={() => setRevision((n) => n + 1)}>
          Cập nhật kết quả
        </Button>
      </div>
      <p className="text-sm text-muted-foreground">
        Dữ liệu kết quả đã lưu. Điều hành và nhập tỷ số tại trang Quản lý trận đấu.
      </p>
      {loading && <p role="status">Đang tải kết quả…</p>}
      {error && (
        <p role="alert" className="text-destructive">
          {error}
        </p>
      )}
      {data?.groups.map((g) => (
        <div key={g.number} className="tmd-results-group overflow-x-auto">
          <h4 className="mb-2 font-semibold">{g.name}</h4>
          <table className="venue-table">
            <thead>
              <tr>
                <th>Đội tham dự</th>
                <th>Đã đấu</th>
                <th>Thắng</th>
                <th>Hòa</th>
                <th>Thua</th>
                <th>Hiệu số</th>
                <th>Điểm</th>
              </tr>
            </thead>
            <tbody>
              {g.rows.map((row) => (
                <tr key={row.entryId}>
                  <td>{names[row.entryId] || 'Chưa cập nhật tên đội'}</td>
                  {['played', 'wins', 'draws', 'losses', 'goalDifference', 'points'].map((k) => (
                    <td key={k}>{row[k]}</td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
      {data?.matches.length > 0 && (
        <div className="overflow-x-auto">
          <table className="venue-table">
            <thead>
              <tr>
                <th>Cặp đấu</th>
                <th>Vòng đấu</th>
                <th>Tỷ số</th>
                <th>Trạng thái</th>
              </tr>
            </thead>
            <tbody>
              {data.matches.map((m) => (
                <tr key={m.matchId}>
                  <td>
                    {names[m.homeEntryId] || 'Chờ đội'} – {names[m.awayEntryId] || 'Chờ đội'}
                  </td>
                  <td>{m.group != null ? 'Vòng bảng' : 'Loại trực tiếp'}</td>
                  <td className="tmd-result-score">
                    {m.homeScore ?? '—'} : {m.awayScore ?? '—'}
                  </td>
                  <td>
                    <MatchState value={m.matchStatus} />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && !data.matches.length && (
        <p>Chưa có trận đấu. Sinh nhánh tại tab Thể thức & lịch đấu khi giải đủ điều kiện.</p>
      )}
    </section>
  );
}
