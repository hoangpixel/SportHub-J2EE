import { Button } from '@/components/ui/button';
import { Eye } from 'lucide-react';
import { SeasonPager, SeasonStatus } from '@/components/shared/season-ui';
import { EloValue } from '@/components/shared/rank-tier';
import { RankBadge } from '@/components/shared/rank-emblem';
import { personalStanding, seasonWinRate } from '@/services/profile-season';
import { HistoryText } from './match-history-table';
export function SeasonHistoryTable({
  entries,
  page,
  onPage,
  onDetail,
  serverPage = false,
  total = entries.length,
}) {
  const size = 10;
  const visible = serverPage ? entries : entries.slice((page - 1) * size, page * size);
  const position = (s) =>
    Number.isSafeInteger(s?.position) && s.position > 0 ? `#${s.position}` : 'Chưa xếp hạng';
  const elo = (s) => (s ? <EloValue value={s.ratingPoints} tier={s.rankTier} /> : '—');
  const tier = (s) => (s ? <RankBadge tier={s.rankTier} size="md" /> : '—');
  const action = (entry) => (
    <Button
      variant="outline"
      className="h-auto min-h-9 max-w-full whitespace-normal"
      aria-label={`Xem chi tiết ${entry.season.name}`}
      onClick={() => onDetail(entry)}
    >
      <Eye className="size-4" aria-hidden="true" />
      Chi tiết
    </Button>
  );
  return (
    <>
      {!entries.length ? (
        <p role="status" className="rounded-xl border p-5 text-muted-foreground">
          Chưa có thành tích mùa giải phù hợp. Bạn vẫn có thể chọn mùa để kiểm tra chi tiết.
        </p>
      ) : (
        <>
          <div className="grid gap-4 sm:grid-cols-2 xl:hidden">
            {visible.map((entry) => {
              const s = personalStanding(entry),
                season = entry.season;
              return (
                <article
                  key={season.id}
                  className="min-w-0 space-y-4 rounded-2xl border bg-card p-5"
                  aria-label={`Thành tích ${season.name}`}
                >
                  <div className="space-y-2">
                    <p className="text-xs font-medium text-muted-foreground">
                      {season.sportName || `Môn #${season.sportId}`}{" · Mùa "}
                      {season.seasonNumber ?? '—'}
                    </p>
                    <h2 className="break-words text-base font-semibold [overflow-wrap:anywhere]">
                      {season.name}
                    </h2>
                    <SeasonStatus status={season.status} />
                    <p className="text-xs text-muted-foreground">
                      {season.status === 'CLOSED'
                        ? 'Thành tích cuối mùa'
                        : season.status === 'VOIDED'
                          ? 'Mùa đã hủy'
                          : 'Tạm thời trong mùa'}
                    </p>
                  </div>
                  <dl className="grid grid-cols-2 gap-3 rounded-xl bg-muted/30 p-4">
                    <div>
                      <dt className="text-xs text-muted-foreground">Xếp hạng cá nhân</dt>
                      <dd className="mt-1 text-3xl font-bold tracking-tight tabular-nums">
                        {position(s)}
                      </dd>
                    </div>
                    <div>
                      <dt className="text-xs text-muted-foreground">Elo mùa</dt>
                      <dd className="mt-1 text-3xl font-bold tracking-tight tabular-nums">
                        {elo(s)}
                      </dd>
                    </div>
                  </dl>
                  {tier(s)}
                  <p className="text-sm tabular-nums">
                    {s?.rankedMatches ?? '—'} trận · {s?.wins ?? '—'} thắng · {s?.losses ?? '—'}{" thua · "}{s?.draws ?? '—'} hòa
                  </p>
                  <p className="text-xs text-muted-foreground">Tỷ lệ thắng: {seasonWinRate(s)}</p>
                  {action(entry)}
                </article>
              );
            })}
          </div>
          <div className="hidden rounded-xl border xl:block">
            <table className="account-history-table w-full table-fixed text-center text-sm">
              <caption className="sr-only">Thành tích cá nhân theo mùa</caption>
              <colgroup>
                {[28, 13, 20, 23, 16].map((width, i) => (
                  <col key={i} style={{ width: `${width}%` }} />
                ))}
              </colgroup>
              <thead className="bg-muted/40">
                <tr>
                  {[
                    'Mùa / Môn thể thao',
                    'Xếp hạng',
                    'Elo / Tier',
                    'Trận / Thành tích',
                    'Thao tác',
                  ].map((label) => (
                    <th scope="col" key={label} className="p-3 font-semibold">
                      {label}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {visible.map((entry) => {
                  const s = personalStanding(entry),
                    season = entry.season;
                  return (
                    <tr key={season.id} className="border-t hover:bg-muted/30">
                      <td className="space-y-2 p-3">
                        <HistoryText
                          value={`${season.sportName || `Môn #${season.sportId}`} · Mùa ${season.seasonNumber ?? '—'}`}
                          label="Môn thể thao"
                          centered
                        />
                        <HistoryText value={season.name} label="Tên mùa giải" centered emphasis />
                        <SeasonStatus status={season.status} />
                        <p className="text-xs text-muted-foreground">
                          {season.status === 'CLOSED'
                            ? 'Thành tích cuối mùa'
                            : season.status === 'VOIDED'
                              ? 'Mùa đã hủy'
                              : 'Tạm thời trong mùa'}
                        </p>
                      </td>
                      <td className="p-3 text-2xl font-bold tracking-tight tabular-nums">
                        {position(s)}
                      </td>
                      <td className="space-y-2 p-3">
                        <p className="text-2xl font-bold tracking-tight tabular-nums">{elo(s)}</p>
                        {tier(s)}
                      </td>
                      <td className="space-y-2 p-3 tabular-nums">
                        <p className="text-base font-semibold">{s?.rankedMatches ?? '—'} trận</p>
                        <p className="text-xs leading-relaxed">
                          {s?.wins ?? '—'} thắng · {s?.losses ?? '—'} thua · {s?.draws ?? '—'} hòa
                        </p>
                        <p className="text-xs text-muted-foreground">Thắng {seasonWinRate(s)}</p>
                      </td>
                      <td className="p-3">{action(entry)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </>
      )}
      <SeasonPager
        total={total}
        page={page}
        size={size}
        onPage={onPage}
        label="Phân trang lịch sử mùa giải"
        noun="mùa có thành tích"
      />
    </>
  );
}
