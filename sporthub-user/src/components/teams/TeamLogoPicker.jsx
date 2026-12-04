import { useEffect, useState, useRef } from 'react';
import { ImagePlus } from 'lucide-react';
import { Button } from '@/components/ui/button';
import TeamLogo from './TeamLogo';
import { validateTeamLogo } from '@/services/teamLogoService';
export default function TeamLogoPicker({ file, currentUrl, name, onChange, disabled }) {
  const [preview, setPreview] = useState(null),
    [error, setError] = useState('');
  const input = useRef(null);
  useEffect(() => {
    if (!file) {
      setPreview(null);
      return;
    }
    const url = URL.createObjectURL(file);
    setPreview(url);
    return () => URL.revokeObjectURL(url);
  }, [file]);
  return (
    <div className="flex flex-col items-center gap-3 py-2 text-center">
      <button
        type="button"
        aria-label="Chọn logo đội"
        disabled={disabled}
        onClick={() => input.current?.click()}
        className="flex size-24 shrink-0 items-center justify-center overflow-hidden rounded-2xl border border-dashed border-primary/40 bg-primary/5 text-primary focus-visible:outline-2 focus-visible:outline-ring disabled:opacity-50 [&_img]:size-24 [&_img]:object-cover [&_div]:size-24"
      >
        {preview || currentUrl ? (
          <TeamLogo
            preview={false}
            team={{ name: name || 'Đội', logoUrl: preview || currentUrl }}
          />
        ) : (
          <ImagePlus className="size-9" aria-hidden="true" />
        )}
      </button>
      <input
        ref={input}
        aria-label="Chọn ảnh"
        className="hidden"
        type="file"
        accept="image/png,image/jpeg,image/webp"
        disabled={disabled}
        onChange={(e) => {
          const f = e.target.files?.[0];
          e.target.value = '';
          if (f)
            try {
              validateTeamLogo(f);
              setError('');
              onChange(f);
            } catch (e) {
              setError(e.message);
            }
        }}
      />
      <Button
        type="button"
        variant="ghost"
        disabled={disabled}
        onClick={() => input.current?.click()}
      >
        {file || currentUrl ? 'Thay logo đội' : 'Tải logo đội lên'}
      </Button>
      <p className="text-xs text-muted-foreground">JPG, PNG, WEBP · tối đa 5MB</p>
      {file && (
        <Button
          type="button"
          variant="outline"
          disabled={disabled}
          onClick={() => {
            setError('');
            onChange(null);
          }}
        >
          Bỏ ảnh vừa chọn
        </Button>
      )}
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
    </div>
  );
}
