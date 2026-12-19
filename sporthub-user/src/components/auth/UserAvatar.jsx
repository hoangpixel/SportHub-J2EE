import { useState } from 'react';
import { Avatar, AvatarImage, AvatarFallback } from '@/components/ui/avatar';
import { cn } from '@/services/utils';

export default function UserAvatar({ src, name = 'Thành viên', className }) {
  const [loadedSrc, setLoadedSrc] = useState(null);
  const displayName = name?.trim() || 'Thành viên';
  const initials = displayName
    .split(/\s+/u)
    .slice(-2)
    .map((word) => Array.from(word)[0])
    .join('')
    .toLocaleUpperCase('vi-VN');
  return (
    <Avatar
      role="img"
      aria-label={`Ảnh đại diện của ${displayName}`}
      className={cn('overflow-hidden border border-border bg-primary/10 text-primary', className)}
    >
      {src && (
        <AvatarImage
          key={src}
          keepMounted
          src={src}
          alt=""
          referrerPolicy="no-referrer"
          onLoad={() => setLoadedSrc(src)}
          onError={() => setLoadedSrc(null)}
          className={cn('absolute inset-0', loadedSrc !== src && 'invisible')}
        />
      )}
      <AvatarFallback
        aria-hidden="true"
        className="bg-primary/10 text-primary font-bold [font-size:inherit]"
      >
        {initials}
      </AvatarFallback>
    </Avatar>
  );
}
