import ImagePreview, { ImagePreviewText } from './image-preview';
import UserAvatar from '@/components/auth/UserAvatar';
import { Badge } from '@/components/ui/badge';
import { UserRound } from 'lucide-react';
function CurrentPlayerBadge() {
  return (
    <Badge className="h-5 shrink-0 gap-1 rounded-full border-transparent bg-primary px-1.5 text-[10px] text-primary-foreground">
      <UserRound aria-hidden="true" className="size-3" />
      Bạn
    </Badge>
  );
}
export default function PlayerPreview({ player, current }) {
  const name = player.fullName || player.username || 'Chưa có tên';
  return (
    <ImagePreview
      compact
      label={`Xem người chơi ${name}`}
      title={name}
      className="flex w-full max-w-full min-w-0 items-center justify-center gap-2.5 text-left"
      preview={<UserAvatar src={player.avatarUrl} name={name} className="size-full text-5xl" />}
      details={
        <>
          {player.username && (
            <ImagePreviewText className="text-sm text-muted-foreground">
              @{player.username}
            </ImagePreviewText>
          )}
          {current && <CurrentPlayerBadge />}
        </>
      }
    >
      <UserAvatar
        src={player.avatarUrl}
        name={name}
        className="size-8 shrink-0 text-xs sm:size-10"
      />
      <span
        className={`min-w-0 max-w-fit flex-1 truncate ${current ? 'font-semibold' : 'font-medium'}`}
        title={name}
      >
        {name}
      </span>
      {current && <CurrentPlayerBadge />}
    </ImagePreview>
  );
}
