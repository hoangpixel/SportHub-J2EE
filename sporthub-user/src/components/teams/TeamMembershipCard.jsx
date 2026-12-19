import { Link } from 'react-router-dom';
import { Card, CardContent } from '@/components/ui/card';
import { buttonVariants } from '@/components/ui/button';
import TeamLogo from './TeamLogo';

export default function TeamMembershipCard({ team, pending = false, children }) {
  return (
    <Card className="min-w-0 rounded-2xl transition-shadow hover:shadow-md">
      <CardContent className="flex h-full flex-col items-center gap-4 p-5 text-center sm:p-6">
        <TeamLogo team={team} />
        <div className="min-w-0 w-full">
          <h3 className="break-words font-bold">{team.name}</h3>
          <p className="mt-1 text-xs text-muted-foreground">
            {team.sportName}{" · "}
            {team.status === 'ACTIVE'
              ? 'Hoạt động'
              : team.status === 'INACTIVE'
                ? 'Vô hiệu hóa'
                : team.status}
          </p>
        </div>
        <p
          className={
            pending
              ? 'rounded-full bg-amber-500/10 px-3 py-1 text-xs font-medium text-amber-700 dark:text-amber-300'
              : 'text-sm'
          }
        >
          {pending ? 'Đang chờ phản hồi' : 'Bạn là thành viên'}
        </p>
        {team.description && (
          <p className="line-clamp-2 text-sm text-muted-foreground">{team.description}</p>
        )}
        <div className="mt-auto flex w-full flex-wrap justify-center gap-2">
          {pending ? (
            children
          ) : (
            <Link
              className={buttonVariants({ variant: 'outline', className: 'w-full' })}
              aria-label={'Xem đội ' + team.name}
              to={'/my-teams?team=' + team.id}
            >
              Xem đội →
            </Link>
          )}
        </div>
      </CardContent>
    </Card>
  );
}
