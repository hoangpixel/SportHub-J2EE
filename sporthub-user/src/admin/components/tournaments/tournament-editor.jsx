import { loadSportsForSelection, requireActiveSport } from '@/services/sport-selection';
import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import api from '@/config/axiosClient';
import { tournamentsApi } from '@/services/tournamentService';

const capacities = [3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32];
const fields = [
  ['startDate', 'Ngày khai mạc'],
  ['endDate', 'Ngày kết thúc'],
  ['registrationStart', 'Mở đăng ký'],
  ['registrationEnd', 'Hạn đăng ký'],
];
const inputClass = 'block w-full rounded border bg-background p-2';

function initial(tournament) {
  const dateValues = Object.fromEntries(
    fields.map(([key]) => [key, tournament?.[key]?.slice(0, 10) ?? '']),
  );
  return {
    ...dateValues,
    name: tournament?.name ?? '',
    description: tournament?.description ?? '',
    sportId: tournament?.sportId ?? '',
    venueId: tournament?.venueId ?? '',
    maxTeams: tournament?.maxTeams ?? 8,
    matchDurationMinutes: tournament?.matchDurationMinutes ?? 90,
    entryFee: tournament?.entryFee ?? 0,
    isRanked: tournament?.isRanked ?? true,
    options: {
      fourTeams: 0,
      twelveTeams: 0,
      tieBreaker: 0,
      hasFinal: false,
      hasThirdPlace: false,
      ...tournament?.options,
    },
  };
}

export default function TournamentEditor({ tournament, onSave, onCancel }) {
  const [form, setForm] = useState(() => initial(tournament));
  const [catalog, setCatalog] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    const config = { params: { size: 100 }, signal: controller.signal };
    Promise.all([loadSportsForSelection(controller.signal), api.get('/venues', config)])
      .then(([sports, venues]) => {
        setCatalog({ sports: tournament && !sports.some((sport) => sport.id === tournament.sportId)
          ? [...sports, { id: tournament.sportId, name: tournament.sportName }]
          : sports, venues: venues.data.content });
      })
      .catch(() => {
        if (!controller.signal.aborted) setError('Không tải được danh sách môn hoặc cơ sở.');
      });
    return () => controller.abort();
  }, [tournament]);

  const sports = catalog?.sports ?? [];
  const formSports = sports;

  const change = (key, value) => setForm((current) => ({ ...current, [key]: value }));
  const option = (key, value) =>
    setForm((current) => ({ ...current, options: { ...current.options, [key]: value } }));

  async function submit(event) {
    event.preventDefault();
    setBusy(true);
    setError('');
    let id = tournament?.id;
    try {
      const request = {
        ...form,
        sportId: Number(form.sportId),
        venueId: form.venueId ? Number(form.venueId) : null,
      };
      if (!id || request.sportId !== tournament.sportId) await requireActiveSport(request.sportId);
      if (id) await tournamentsApi.update(id, request);
      else id = (await tournamentsApi.create(request)).id;
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không lưu được giải đấu.');
      return;
    } finally {
      setBusy(false);
    }
    onSave(id);
  }

  return (
    <CrudFormDialog
      title="Lưu thông tin giải đấu"
      defaultOpen
      busy={busy}
      error={error}
      onDismiss={onCancel}
      className="space-y-4 rounded-xl border p-4"
      onSubmit={submit}
    >
      <h2 className="font-semibold">{tournament ? 'Sửa giải đấu' : 'Tạo giải đấu'}</h2>
      {error && <SweetNotice>{error}</SweetNotice>}
      <fieldset disabled={busy} className="grid gap-3 sm:grid-cols-2">
        <label>
          Tên giải
          <input
            className={inputClass}
            value={form.name}
            required
            maxLength={200}
            onChange={(event) => change('name', event.target.value)}
          />
        </label>
        <label>
          Môn thể thao
          <NativeSearchableSelect
            className={inputClass}
            value={form.sportId}
            disabled={Boolean(tournament)}
            required
            onChange={(event) => change('sportId', event.target.value)}
          >
            <option value="">Chọn môn</option>
            {sortSportOptions(formSports).map((sport) => (
              <option key={sport.id} value={sport.id}>
                {sport.name}
              </option>
            ))}
          </NativeSearchableSelect>
        </label>
        <label>
          Cơ sở
          <NativeSearchableSelect
            className={inputClass}
            value={form.venueId}
            onChange={(event) => change('venueId', event.target.value)}
          >
            <option value="">Chưa chọn</option>
            {catalog?.venues.map((venue) => (
              <option key={venue.id} value={venue.id}>
                {venue.name}
              </option>
            ))}
          </NativeSearchableSelect>
        </label>
        <label>
          Số đội tối đa
          <NativeSearchableSelect
            className={inputClass}
            value={form.maxTeams}
            onChange={(event) => change('maxTeams', Number(event.target.value))}
          >
            {capacities.map((value) => (
              <option key={value}>{value}</option>
            ))}
          </NativeSearchableSelect>
        </label>
        {fields.map(([key, label]) => (
          <label key={key}>
            {label}
            <input
              type="date"
              className={inputClass}
              value={form[key]}
              required
              onChange={(event) => change(key, event.target.value)}
            />
          </label>
        ))}
        <label>
          Thời lượng trận (phút)
          <input
            className={inputClass}
            type="number"
            min={1}
            max={1440}
            required
            value={form.matchDurationMinutes}
            onChange={(event) =>
              change(
                'matchDurationMinutes',
                event.target.value === '' ? '' : Number(event.target.value),
              )
            }
          />
        </label>
        <label>
          Lệ phí
          <input
            className={inputClass}
            type="number"
            min={0}
            max={9999999999.99}
            step="0.01"
            required
            value={form.entryFee}
            onChange={(event) =>
              change('entryFee', event.target.value === '' ? '' : Number(event.target.value))
            }
          />
        </label>
        <label>
          Thể thức 4 đội
          <NativeSearchableSelect
            className={inputClass}
            value={form.options.fourTeams}
            onChange={(event) => option('fourTeams', Number(event.target.value))}
          >
            <option value={0}>Vòng tròn</option>
            <option value={1}>Loại trực tiếp</option>
          </NativeSearchableSelect>
        </label>
        <label>
          Thể thức 12 đội
          <NativeSearchableSelect
            className={inputClass}
            value={form.options.twelveTeams}
            onChange={(event) => option('twelveTeams', Number(event.target.value))}
          >
            <option value={0}>3 bảng</option>
            <option value={1}>4 bảng</option>
          </NativeSearchableSelect>
        </label>
        <label>
          Tiêu chí ưu tiên khi bằng điểm
          <NativeSearchableSelect
            className={inputClass}
            value={form.options.tieBreaker}
            onChange={(event) => option('tieBreaker', Number(event.target.value))}
          >
            <option value={0}>Đối đầu</option>
            <option value={1}>Hiệu số</option>
          </NativeSearchableSelect>
        </label>
        <div className="flex flex-col gap-2">
          <label>
            <input
              type="checkbox"
              checked={form.isRanked}
              onChange={(event) => change('isRanked', event.target.checked)}
            />{" Tính điểm xếp hạng"}
          </label>
          <label>
            <input
              type="checkbox"
              checked={form.options.hasFinal}
              onChange={(event) => option('hasFinal', event.target.checked)}
            />{" Chung kết cho thể thức 3 hoặc 5 đội"}
          </label>
          <label>
            <input
              type="checkbox"
              checked={form.options.hasThirdPlace}
              onChange={(event) => option('hasThirdPlace', event.target.checked)}
            />{" Tranh hạng ba cho thể thức 5 đội"}
          </label>
        </div>
        <label className="sm:col-span-2">
          Mô tả
          <textarea
            className={inputClass}
            value={form.description}
            maxLength={10000}
            onChange={(event) => change('description', event.target.value)}
          />
        </label>
      </fieldset>
      <div className="flex gap-2">
        <Button type="submit" disabled={busy || !catalog}>
          Lưu giải
        </Button>
        <Button type="button" variant="outline" disabled={busy} onClick={onCancel}>
          Đóng
        </Button>
      </div>
    </CrudFormDialog>
  );
}
