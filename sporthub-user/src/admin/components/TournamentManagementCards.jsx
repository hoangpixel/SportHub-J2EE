import { hasPermission } from '@/services/authz';
import {
  CalendarDays,
  Clock3,
  MapPin,
  Trophy,
  Eye,
  Pencil,
  ScanEye,
  Ban,
  Users,
  Swords,
  ImagePlus,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
export const dateLabel = (value) =>
  typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
    ? value.split('-').reverse().join('/')
    : 'Chưa cấu hình';
export const dateRange = (a, b) => dateLabel(a) + ' – ' + dateLabel(b);
export function TournamentStatus({ value, names }) {
  const tone =
    value === 'ONGOING'
      ? 'bg-primary/10 text-primary'
      : value === 'CANCELLED'
        ? 'bg-muted text-muted-foreground'
        : value === 'COMPLETED'
          ? 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-300'
          : 'bg-amber-500/10 text-amber-700 dark:text-amber-300';
  return (
    <span className={'inline-flex shrink-0 rounded-full px-2.5 py-1 text-xs font-medium ' + tone}>
      {names[value] || value}
    </span>
  );
}
export default function TournamentManagementCards({
  rows,
  statusNames,
  onOpen,
  locked,
  canManage = hasPermission(['MANAGE_TOURNAMENTS']),
}) {
  return (
    <section
      aria-label="Danh sách giải đấu"
      className="grid grid-cols-1 items-start gap-4 md:grid-cols-2 xl:grid-cols-3"
    >
      {rows.map((t) => (
        <Card
          key={t.id}
          className="min-w-0 overflow-hidden border-border/70 bg-card transition-shadow hover:shadow-md"
        >
          <CardContent className="grid gap-4">
            <div className="flex items-start justify-between gap-3">
              <div className="flex min-w-0 items-start gap-3">
                <span className="flex size-10 shrink-0 items-center justify-center rounded-xl bg-primary/10 text-primary">
                  <Trophy aria-hidden="true" className="size-5" />
                </span>
                <div className="min-w-0">
                  <h2 className="break-words text-base font-semibold leading-snug">{t.name}</h2>
                  <p className="mt-1 text-xs text-muted-foreground">
                    {t.sportName} · {t.ranked ? 'Xếp hạng' : 'Phong trào'}
                  </p>
                </div>
              </div>
              <TournamentStatus value={t.status} names={statusNames} />
            </div>
            <dl className="grid gap-3 text-xs">
              <div className="flex items-start gap-2">
                <CalendarDays
                  aria-hidden="true"
                  className="mt-0.5 size-4 shrink-0 text-muted-foreground"
                />
                <div>
                  <dt className="text-muted-foreground">Đăng ký</dt>
                  <dd className="mt-0.5 font-medium">
                    {dateRange(t.registrationStart, t.registrationEnd)}
                  </dd>
                </div>
              </div>
              <div className="flex items-start gap-2">
                <CalendarDays aria-hidden="true" className="mt-0.5 size-4 shrink-0 text-primary" />
                <div>
                  <dt className="text-muted-foreground">Thi đấu</dt>
                  <dd className="mt-0.5 font-medium">{dateRange(t.startDate, t.endDate)}</dd>
                </div>
              </div>
              <div className="flex min-w-0 items-start gap-2">
                <MapPin
                  aria-hidden="true"
                  className="mt-0.5 size-4 shrink-0 text-muted-foreground"
                />
                <div className="min-w-0">
                  <dt className="text-muted-foreground">Địa điểm</dt>
                  <dd className="mt-0.5 break-words font-medium">
                    {t.location?.venueName || 'Chưa chọn cơ sở'}
                  </dd>
                  <dd className="mt-0.5 break-words text-muted-foreground">
                    {t.location?.defaultCourtName || 'Chưa có sân mặc định'}
                  </dd>
                </div>
              </div>
            </dl>
            <div className="grid grid-cols-2 gap-2 rounded-lg bg-muted/35 p-2.5 text-xs">
              <div>
                <p className="flex items-center gap-1 text-muted-foreground">
                  <Users aria-hidden="true" className="size-3.5" />
                  Đội được duyệt
                </p>
                <p className="mt-1 text-sm font-semibold tabular-nums">
                  {t.approvedTeams ?? '—'}
                  <span className="text-xs font-normal text-muted-foreground">
                    {" / "}{t.maxTeams ?? '—'}
                  </span>
                </p>
              </div>
              <div>
                <p className="flex items-center gap-1 text-muted-foreground">
                  <Clock3 aria-hidden="true" className="size-3.5" />
                  Thời lượng snapshot
                </p>
                <p className="mt-1 text-sm font-semibold tabular-nums">
                  {t.matchDurationMinutes ?? '—'}{' '}
                  <span className="text-xs font-normal text-muted-foreground">phút/trận</span>
                </p>
              </div>
            </div>
            <div className="flex items-center justify-between gap-2 border-t pt-3">
              <span className="text-xs text-muted-foreground">
                {t.registeredTeams ?? '—'} đội đăng ký
              </span>
              <div className="flex gap-1">
                {canManage && (
                  <Button
                    size="icon-sm"
                    variant="ghost"
                    title="Ảnh giải đấu"
                    aria-label={'Ảnh ' + t.name}
                    onClick={() => onOpen('image', t)}
                  >
                    <ImagePlus className="size-4" />
                  </Button>
                )}
                {hasPermission(['VIEW_MATCHES', 'MANAGE_MATCHES']) && (
                  <Button asChild size="icon-sm" variant="ghost" title="Điều hành trận đấu">
                    <a
                      href={'/admin/matches?tournamentId=' + t.id}
                      aria-label={'Điều hành ' + t.name}
                    >
                      <Swords className="size-4" />
                    </a>
                  </Button>
                )}
                <Button
                  size="icon-sm"
                  variant="ghost"
                  title="Xem chi tiết"
                  aria-label={'Xem ' + t.name}
                  onClick={() => onOpen('view', t)}
                >
                  <Eye className="size-4" />
                </Button>
                <Button
                  size="icon-sm"
                  variant="ghost"
                  title={t.editable ? 'Chỉnh sửa' : 'Giải đã có hoạt động hoặc không được phép sửa'}
                  aria-label={'Sửa ' + t.name}
                  disabled={!canManage || !t.editable || locked}
                  onClick={() => onOpen('edit', t)}
                >
                  <Pencil className="size-4" />
                </Button>
                <Button
                  size="icon-sm"
                  variant="ghost"
                  title="Xem trước thể thức"
                  aria-label={'Preview ' + t.name}
                  disabled={!canManage}
                  onClick={() => onOpen('preview', t)}
                >
                  <ScanEye className="size-4" />
                </Button>
                <Button
                  size="icon-sm"
                  variant="ghost"
                  className="text-destructive hover:bg-destructive/10 hover:text-destructive"
                  title={
                    t.editable ? 'Hủy giải đấu' : 'Giải không thể hủy trong trạng thái hiện tại'
                  }
                  aria-label={'Hủy ' + t.name}
                  disabled={!canManage || !t.editable || locked}
                  onClick={() => onOpen('cancel', t)}
                >
                  <Ban className="size-4" />
                </Button>
              </div>
            </div>
          </CardContent>
        </Card>
      ))}
    </section>
  );
}
