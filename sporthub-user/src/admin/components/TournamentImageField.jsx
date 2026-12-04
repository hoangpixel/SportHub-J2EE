import { useRef, useState } from 'react';
import { ImagePlus, Upload } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { uploadTournamentImage, imageError } from '@/services/tournamentImageService';
export default function TournamentImageField({ value, onChange, onBusyChange, venueImageUrl }) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    input = useRef(null);
  async function upload(event) {
    const file = event.target.files?.[0];
    if (!file) return;
    setBusy(true);
    onBusyChange?.(true);
    setError('');
    try {
      onChange(await uploadTournamentImage(file));
    } catch (e) {
      setError(imageError(e));
    } finally {
      setBusy(false);
      onBusyChange?.(false);
      event.target.value = '';
    }
  }
  return (
    <fieldset className="grid min-w-0 gap-3 rounded-xl border bg-muted/20 p-4" disabled={busy}>
      <legend className="px-1 text-sm font-semibold">Ảnh giải đấu</legend>
      <label className="grid gap-1.5 text-sm">
        Link ảnh
        <input
          aria-label="Link ảnh giải đấu"
          type="url"
          maxLength={1000}
          placeholder="https://…"
          className="h-10 w-full rounded-lg border bg-background px-3"
          value={value || ''}
          onChange={(e) => {
            onChange(e.target.value);
            setError('');
          }}
        />
      </label>
      <div className="flex flex-wrap items-center gap-2">
        <input
          ref={input}
          className="sr-only"
          type="file"
          aria-label="Tải ảnh giải từ máy"
          accept="image/jpeg,image/png,image/webp"
          onChange={upload}
        />
        <Button
          type="button"
          variant="outline"
          disabled={busy}
          onClick={() => input.current?.click()}
        >
          <Upload className="size-4" />
          {busy ? 'Đang tải ảnh…' : 'Tải ảnh từ máy'}
        </Button>
        {value && (
          <Button type="button" variant="ghost" onClick={() => onChange('')}>
            Dùng ảnh cơ sở
          </Button>
        )}
      </div>
      <p className="text-xs text-muted-foreground">
        JPG, PNG hoặc WEBP · tối đa 5 MB. Để trống để tự dùng ảnh của cơ sở tổ chức.
      </p>
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
      {value || venueImageUrl ? (
        <img
          key={value || venueImageUrl}
          src={value || venueImageUrl}
          alt="Xem trước ảnh giải đấu"
          className="aspect-video max-h-48 w-full rounded-lg border object-cover"
          onError={(e) => {
            e.currentTarget.style.display = 'none';
          }}
        />
      ) : (
        <div className="flex items-center gap-2 rounded-lg border border-dashed p-4 text-sm text-muted-foreground">
          <ImagePlus className="size-5" />
          Ảnh cơ sở sẽ được dùng khi lưu giải.
        </div>
      )}
    </fieldset>
  );
}
