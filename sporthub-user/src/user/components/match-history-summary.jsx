import { personalStanding } from '@/services/profile-season';
import { Swords, Trophy, CircleX, Minus, Activity } from 'lucide-react';
export function MatchHistorySummary({ entry }) {
  const s = personalStanding(entry);
  return (
    <section aria-label="Tổng hợp thành tích mùa" className="space-y-4">
      {s && (
        <>
          <div>
            <h2 className="text-lg font-semibold">Phong độ trong mùa</h2>
            <p className="mt-1 text-sm text-muted-foreground">
              Tổng hợp theo mùa đã chọn, không thay đổi theo bộ lọc kết quả từng trận.
            </p>
          </div>
          <dl className="grid grid-cols-2 gap-3 lg:grid-cols-5">
            {[
              ['Số trận', s.rankedMatches, Swords],
              ['Thắng', s.wins, Trophy],
              ['Thua', s.losses, CircleX],
              ['Hòa', s.draws, Minus],
              ['Elo mùa', s.ratingPoints, Activity],
            ].map(([label, value, Icon]) => (
              <div key={label} className="min-w-0 rounded-xl border bg-card p-4">
                <dt className="flex items-center gap-2 text-sm text-muted-foreground">
                  <Icon
                    className={`size-4 shrink-0 ${label === 'Thắng' ? 'text-primary' : ''}`}
                    aria-hidden="true"
                  />
                  {label}
                </dt>
                <dd
                  className={`mt-3 break-words font-bold tracking-tight tabular-nums ${value == null ? 'text-sm text-muted-foreground' : 'text-3xl text-foreground'}`}
                >
                  {value ?? 'Chưa xác định'}
                </dd>
              </div>
            ))}
          </dl>
          <p className="text-xs text-muted-foreground">
            {entry.season.status === 'CLOSED'
              ? 'Elo cuối mùa lấy từ snapshot bất biến.'
              : 'Thống kê tạm thời chỉ tính trong mùa.'}
          </p>
        </>
      )}
    </section>
  );
}
