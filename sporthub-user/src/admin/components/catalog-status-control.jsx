import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import SweetNotice from '@/components/shared/sweet-notice';
import { useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { setCourtStatus, courtError } from '@/services/courtService';
import { setVenueStatus } from '@/services/venueService';

export default function CatalogStatusControl({ kind, id, status, onChanged }) {
  const { allowed } = useOwnerOperations();
  const [selected, setSelected] = useState(status);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const submitting = useRef(false);
  const options =
    kind === 'venue'
      ? [
          ['ACTIVE', 'Hoạt động'],
          ['INACTIVE', 'Ngừng hoạt động'],
        ]
      : [
          ['AVAILABLE', 'Hoạt động'],
          ['MAINTENANCE', 'Bảo trì'],
          ['INACTIVE', 'Ngừng hoạt động'],
        ];
  const save = async () => {
    if (!allowed || submitting.current || selected === status) return;
    submitting.current = true;
    setSaving(true);
    setError('');
    try {
      const { data } = await (kind === 'venue' ? setVenueStatus : setCourtStatus)(id, selected);
      onChanged(data);
    } catch (failure) {
      setError(courtError(failure));
    } finally {
      submitting.current = false;
      setSaving(false);
    }
  };
  return (
    <div className="space-y-1">
      <div className="flex flex-wrap items-center gap-2">
        <NativeSearchableSelect
          aria-label={kind === 'venue' ? 'Trạng thái cơ sở' : 'Trạng thái sân'}
          className="h-8 rounded-md border bg-background px-2 text-xs"
          value={selected}
          disabled={saving || !allowed}
          onChange={(event) => setSelected(event.target.value)}
        >
          {!options.some(([value]) => value === selected) && (
            <option value={selected}>{selected}</option>
          )}
          {options.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </NativeSearchableSelect>
        <Button
          type="button"
          size="sm"
          variant="outline"
          disabled={!allowed || saving || selected === status}
          onClick={save}
        >
          {saving ? 'Đang lưu...' : 'Đổi trạng thái'}
        </Button>
      </div>
      {error && <SweetNotice>{error}</SweetNotice>}
    </div>
  );
}
