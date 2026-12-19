import { useState } from 'react';
import { ImageOff } from 'lucide-react';
import { resolveSportImage } from '@/services/sport-image.mjs';

export function SportImage({ src, alt, className }) {
  const source = resolveSportImage(src);
  const [failedSource, setFailedSource] = useState(null);

  if (!source || failedSource === source) {
    return (
      <div
        role="img"
        aria-label={alt + ': Ch\u01b0a c\u00f3 \u1ea3nh'}
        className="absolute inset-0 flex flex-col items-center justify-center gap-2 bg-muted text-muted-foreground"
      >
        <ImageOff className="size-10" aria-hidden="true" />
        <span className="text-xs">{'Ch\u01b0a c\u00f3 \u1ea3nh'}</span>
      </div>
    );
  }

  return (
    <img src={source} alt={alt} className={className} onError={() => setFailedSource(source)} />
  );
}
