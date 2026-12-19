import { formatVietnamTimestamp } from '@/services/vietnam-time';
import AvatarPreview from '@/components/shared/avatar-preview';
import PrivateTextPreview from '@/components/shared/private-text-preview';
import { Badge } from '@/components/ui/badge';

export default function TeamInvitationRow({ invitation: m, children }) {
  return (
    <article className="col-span-full grid min-w-0 grid-cols-[auto_minmax(0,1fr)] items-center gap-3 rounded-xl border bg-card p-3 sm:grid-cols-[auto_minmax(0,1fr)_auto] sm:gap-4 sm:p-4">
      <AvatarPreview
        src={m.avatarUrl}
        name={m.displayName}
        username={m.username}
        className="size-11 shrink-0"
      />
      <div className="min-w-0 space-y-1.5">
        <div className="[&_button]:text-sm [&_button]:font-semibold [&_button]:text-foreground">
          <PrivateTextPreview value={m.displayName} label="Người được mời" />
        </div>
        <p className="truncate text-sm">
          Đội <span>{m.teamName}</span> · {m.sportName}
        </p>
        <Badge variant="outline" className="bg-primary/10 text-primary">
          Đang chờ phản hồi
        </Badge>
      </div>
      {m.invitedByName && (
        <p className="col-start-2 text-xs text-muted-foreground">
          Người mời: {m.invitedByName}
          {m.invitedAt && (
            <>
              {" · "}<time dateTime={m.invitedAt}>{formatVietnamTimestamp(m.invitedAt)}</time>
            </>
          )}
        </p>
      )}
      <div className="col-start-2 flex flex-wrap justify-end gap-2 sm:col-start-3 sm:row-start-1">
        {children}
      </div>
    </article>
  );
}
