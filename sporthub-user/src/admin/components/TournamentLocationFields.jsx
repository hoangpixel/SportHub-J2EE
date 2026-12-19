import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useId, useState } from 'react';
import {
  getTournamentVenues,
  getTournamentCourts,
  getLocationCapabilities,
} from '@/services/tournamentLocationService';
const control = 'w-full rounded-lg border border-input bg-background px-3 py-2 text-sm';
export default function TournamentLocationFields({
  value,
  onChange,
  sportId,
  sportName,
  onBlockedChange,
}) {
  const selection = value || { venueId: null, defaultCourtId: null };
  const courtHelpId = useId();
  const [venues, setVenues] = useState([]),
    [capabilities, setCapabilities] = useState(null),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(''),
    [revision, setRevision] = useState(0);
  const [courts, setCourts] = useState({ scope: '', rows: [], loading: false, error: '' });
  const scope = String(selection.venueId || '') + ':' + String(sportId || '');
  const venueRequired = capabilities?.venueRequired === true;
  const venueAvailable =
    !loading && !error && venues.some((venue) => venue.id === selection.venueId);
  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError('');
    Promise.all([getTournamentVenues(), getLocationCapabilities()])
      .then(([rows, caps]) => {
        if (alive) {
          setVenues(rows);
          setCapabilities(caps);
        }
      })
      .catch(() => {
        if (alive) setError('Không tải được cơ sở/quyền lưu địa điểm. Thử tải lại.');
      })
      .finally(() => {
        if (alive) setLoading(false);
      });
    return () => {
      alive = false;
    };
  }, [revision]);
  useEffect(() => {
    let alive = true;
    if (!venueAvailable || !sportId) {
      setCourts({ scope, rows: [], loading: false, error: '' });
      return;
    }
    setCourts({ scope, rows: [], loading: true, error: '' });
    getTournamentCourts(selection.venueId, Number(sportId))
      .then((rows) => {
        if (alive) setCourts({ scope, rows, loading: false, error: '' });
      })
      .catch(() => {
        if (alive)
          setCourts({ scope, rows: [], loading: false, error: 'Không tải được sân. Thử tải lại.' });
      });
    return () => {
      alive = false;
    };
  }, [selection.venueId, sportId, revision, venueAvailable]);
  const courtReady = courts.scope === scope && !courts.loading && !courts.error;
  const courtOptions = courtReady ? courts.rows : [];
  const savedCourtUnavailable = Boolean(
    selection.defaultCourtId &&
      courtReady &&
      !courtOptions.some((court) => court.id === Number(selection.defaultCourtId)),
  );
  const courtBlocked =
    !!selection.defaultCourtId &&
    (!capabilities?.defaultCourtSupported || !courtReady || savedCourtUnavailable);
  const canSelectCourt =
    venueAvailable &&
    !!sportId &&
    courtReady &&
    (courtOptions.length > 0 || !!selection.defaultCourtId);
  let courtPlaceholder = 'Chưa chọn sân mặc định';
  let courtHelp = '';
  if (!sportId) {
    courtPlaceholder = 'Chọn môn thể thao trước';
    courtHelp = 'Danh sách sân được lọc theo môn thể thao của giải.';
  } else if (!venueAvailable) {
    courtPlaceholder = 'Chọn cơ sở tổ chức trước';
  } else if (courts.error) {
    courtPlaceholder = 'Không tải được danh sách sân';
  } else if (!courtReady) {
    courtPlaceholder = 'Đang tải sân…';
  } else if (courtOptions.length === 0) {
    courtPlaceholder = selection.defaultCourtId ? 'Bỏ chọn sân mặc định' : 'Không có sân phù hợp';
    courtHelp = sportName
      ? `Cơ sở này chưa có sân đang hoạt động cho môn ${sportName}.`
      : 'Cơ sở này chưa có sân đang hoạt động cho môn đã chọn.';
  }
  const blocked =
    loading ||
    !!error ||
    courtBlocked ||
    ((venueRequired || !!selection.venueId) && !venueAvailable);
  useEffect(() => {
    onBlockedChange(blocked);
    return () => onBlockedChange(false);
  }, [blocked, onBlockedChange]);
  return (
    <fieldset className="grid gap-3 rounded-xl border border-border/60 p-3 sm:grid-cols-2">
      <legend className="px-1 text-sm font-semibold">Địa điểm tổ chức</legend>
      <label className="grid gap-1.5 text-sm">
        Cơ sở tổ chức
        <NativeSearchableSelect
          aria-label="Cơ sở tổ chức"
          className={control}
          required={venueRequired}
          disabled={loading || !!error}
          value={selection.venueId ?? ''}
          onChange={(e) =>
            onChange({
              venueId: e.target.value ? Number(e.target.value) : null,
              defaultCourtId: null,
            })
          }
        >
          <option value="">Chưa chọn cơ sở</option>
          {selection.venueId && !venueAvailable && (
            <option value={selection.venueId} disabled>
              Cơ sở đã lưu không có trong danh sách khả dụng
            </option>
          )}
          {venues.map((v) => (
            <option key={v.id} value={v.id}>
              {v.name}
            </option>
          ))}
        </NativeSearchableSelect>
      </label>
      <label className="grid gap-1.5 text-sm">
        Sân thi đấu mặc định
        <NativeSearchableSelect
          aria-label="Sân thi đấu mặc định"
          aria-describedby={courtHelp ? courtHelpId : undefined}
          className={
            control +
            ' disabled:cursor-not-allowed disabled:bg-muted/60 disabled:text-muted-foreground'
          }
          disabled={!canSelectCourt}
          value={selection.defaultCourtId ?? ''}
          onChange={(e) =>
            onChange({
              ...selection,
              defaultCourtId: e.target.value ? Number(e.target.value) : null,
            })
          }
        >
          <option value="">{courtPlaceholder}</option>
          {selection.defaultCourtId &&
            !courtOptions.some((court) => court.id === Number(selection.defaultCourtId)) && (
              <option value={selection.defaultCourtId} disabled>
                {savedCourtUnavailable ? 'Sân đã lưu không còn khả dụng' : 'Sân đã lưu'}
              </option>
            )}
          {courtOptions.map((court) => (
            <option key={court.id} value={court.id}>
              {court.name}
            </option>
          ))}
        </NativeSearchableSelect>
        {courtHelp && (
          <span id={courtHelpId} className="text-xs text-muted-foreground">
            {courtHelp}
          </span>
        )}
      </label>
      {loading && (
        <p role="status" className="text-xs text-muted-foreground sm:col-span-2">
          Đang tải cơ sở…
        </p>
      )}
      {error && (
        <p role="alert" className="text-sm text-destructive sm:col-span-2">
          {error}
        </p>
      )}
      {!loading && !error && venues.length === 0 && (
        <p className="text-xs text-muted-foreground sm:col-span-2">
          Chưa có cơ sở hoạt động trong phạm vi tổ chức của tài khoản.
        </p>
      )}
      {courts.loading && (
        <p role="status" className="text-xs text-muted-foreground sm:col-span-2">
          Đang tải sân theo cơ sở và môn…
        </p>
      )}
      {courts.error && (
        <p role="alert" className="text-sm text-destructive sm:col-span-2">
          {courts.error}
        </p>
      )}
      {!loading && capabilities && !capabilities.defaultCourtSupported && (
        <p
          role={courtBlocked ? 'alert' : undefined}
          className="text-xs leading-relaxed text-muted-foreground sm:col-span-2"
        >
          {"V1–V6 lưu được cơ sở. Sân mặc định cần V7 được duyệt và triển khai; danh sách sân là dữ liệu API thật. "}
          {courtBlocked
            ? 'Bỏ chọn sân để lưu thông tin hiện được hỗ trợ.'
            : 'Chọn sân lúc này chỉ để xem lựa chọn, chưa thể lưu.'}
        </p>
      )}
      {(error || courts.error) && (
        <button
          type="button"
          className="justify-self-start text-sm text-primary underline"
          onClick={() => setRevision((n) => n + 1)}
        >
          Tải lại địa điểm
        </button>
      )}
      <p className="text-xs text-muted-foreground sm:col-span-2">
        Địa điểm mặc định không đặt chỗ hoặc chứng nhận sân trống. Mỗi trận sẽ cần lịch/sân riêng và
        kiểm tra khả dụng.
      </p>
      {!loading && capabilities?.defaultCourtSupported && (
        <p className="text-xs text-muted-foreground sm:col-span-2">
          Cơ sở và sân mặc định được lưu cùng thông tin giải sau khi máy chủ xác nhận.
        </p>
      )}
    </fieldset>
  );
}
