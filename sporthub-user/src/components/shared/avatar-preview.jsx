import UserAvatar from '@/components/auth/UserAvatar';
import ImagePreview, { ImagePreviewText } from './image-preview';
export default function AvatarPreview({ src, name, username, className, pixels }) {
  const compact = pixels === undefined;
  return (
    <ImagePreview
      pixels={pixels}
      compact={compact}
      label={`Xem ảnh ${name}`}
      title={name}
      details={
        username && compact ? (
          <ImagePreviewText className="text-sm text-muted-foreground">@{username}</ImagePreviewText>
        ) : username ? (
          <p className="max-w-72 break-all text-sm text-muted-foreground">@{username}</p>
        ) : null
      }
      preview={<UserAvatar src={src} name={name} className="size-full text-5xl" />}
    >
      <UserAvatar src={src} name={name} className={className} />
    </ImagePreview>
  );
}
