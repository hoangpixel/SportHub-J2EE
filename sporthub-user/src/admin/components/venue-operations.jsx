import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useCallback, useEffect, useRef, useState } from 'react';
import { Check, Pencil, Search, UserCheck } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { getAuthClaims } from '@/services/authz';
import { showToast } from '@/services/toast';
import {
  findVenuePeople,
  getVenueStaff,
  assignVenueStaff,
  revokeVenueStaff,
  getOperationalCourts,
  setOperationalStatus,
} from '@/services/venueService';
import {
  operationalStatuses,
  filterVenueStaff,
  canChangeOperationalStatus,
  operationsError,
} from './venue-operations-utils.mjs';
import { VenueStatus } from './venue-ui';

function useDebounced(value) {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(value.trim()), 250);
    return () => clearTimeout(timer);
  }, [value]);
  return debounced;
}

function useResource(load) {
  const [revision, setRevision] = useState(0);
  const [resource, setResource] = useState({ data: [], loading: true, error: '' });
  const reload = useCallback(() => setRevision((value) => value + 1), []);
  useEffect(() => {
    const controller = new AbortController();
    setResource({ data: [], loading: true, error: '' });
    load(controller.signal)
      .then(({ data }) => {
        if (!Array.isArray(data)) throw new Error('Invalid API list');
        if (!controller.signal.aborted) setResource({ data, loading: false, error: '' });
      })
      .catch((failure) => {
        if (!controller.signal.aborted)
          setResource({ data: [], loading: false, error: operationsError(failure) });
      });
    return () => controller.abort();
  }, [load, revision]);
  return { ...resource, reload };
}

function useMutation() {
  const active = useRef(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  useEffect(() => () => active.current?.abort(), []);
  const run = async (action, onSuccess, successMessage) => {
    if (active.current) return;
    const controller = new AbortController();
    active.current = controller;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      await action(controller.signal);
      if (!controller.signal.aborted) {
        onSuccess();
        setMessage(successMessage);
      }
    } catch (failure) {
      if (!controller.signal.aborted) setError(operationsError(failure));
    } finally {
      active.current = null;
      if (!controller.signal.aborted) setBusy(false);
    }
  };
  return { busy, error, message, run, clearError: () => setError('') };
}

function RemoteState({ resource, label }) {
  if (resource.loading)
    return (
      <p role="status" className="venue-operations-notice">
        Đang tải {label}...
      </p>
    );
  if (resource.error)
    return (
      <SweetNotice>
        {resource.error}{' '}
        <button type="button" className="underline" onClick={resource.reload}>
          Thử lại
        </button>
      </SweetNotice>
    );
  return null;
}

function PeoplePicker({ venueId, selected, onSelect, disabled }) {
  const [keyword, setKeyword] = useState('');
  const debounced = useDebounced(keyword);
  const load = useCallback(
    (signal) => findVenuePeople('STAFF', debounced, signal, venueId),
    [debounced, venueId],
  );
  const people = useResource(load);
  return (
    <div className="venue-people-picker">
      <label className="grid min-w-0 gap-2 text-sm font-medium">
        Tìm nhân viên
        <span className="relative block">
          <Search
            aria-hidden="true"
            className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground"
          />
          <Input
            className="h-11 w-full rounded-xl bg-background pl-10 text-sm font-normal"
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
            placeholder="Nhập tên hiển thị hoặc tên đăng nhập..."
            disabled={disabled}
          />
        </span>
      </label>
      <RemoteState resource={people} label="tài khoản nhân viên" />
      {!people.loading && !people.error && people.data.length > 0 && (
        <fieldset disabled={disabled} className="min-w-0 space-y-2">
          <legend className="mb-2 text-sm font-medium">
            {"Chọn nhân viên "}
            <span className="ml-1 text-xs font-normal text-muted-foreground">
              ({people.data.length})
            </span>
          </legend>
          <div className="max-h-64 space-y-2 overflow-y-auto p-1">
            {people.data.map((person) => {
              const checked = String(selected?.id) === String(person.id);
              const name = person.fullName || person.username;
              return (
                <label
                  key={person.id}
                  className={`relative flex cursor-pointer items-center gap-3 rounded-xl border p-3 transition-colors focus-within:ring-2 focus-within:ring-ring focus-within:ring-offset-2 ${checked ? 'border-primary bg-primary/5' : 'border-border bg-background hover:border-primary/40 hover:bg-accent'} ${disabled ? 'pointer-events-none opacity-50' : ''}`}
                >
                  <input
                    type="radio"
                    name="assignedStaff"
                    value={person.id}
                    checked={checked}
                    onChange={() => onSelect(person)}
                    className="sr-only"
                  />
                  <span
                    aria-hidden="true"
                    className={`flex size-10 shrink-0 items-center justify-center rounded-full text-sm font-semibold ${checked ? 'bg-primary text-primary-foreground' : 'bg-muted text-muted-foreground'}`}
                  >
                    {name.trim().slice(0, 1).toUpperCase()}
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-sm font-semibold">{name}</span>
                    <span className="block truncate text-xs text-muted-foreground">
                      @{person.username} · ID: {person.id}
                    </span>
                  </span>
                  <span
                    aria-hidden="true"
                    className={`flex size-5 shrink-0 items-center justify-center rounded-full border ${checked ? 'border-primary bg-primary text-primary-foreground' : 'border-input'}`}
                  >
                    {checked && <Check className="size-3.5" />}
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>
      )}
      {!people.loading && !people.error && !people.data.length && (
        <p className="venue-operations-notice" role="status">
          Không có nhân viên đang có hợp đồng hiệu lực với chủ cơ sở này.
        </p>
      )}
      {selected && (
        <div className="flex items-center justify-between gap-3 rounded-xl border border-primary/20 bg-primary/5 px-3 py-2 text-sm">
          <span className="min-w-0 truncate">
            Đã chọn: <strong>{selected.fullName || selected.username}</strong>
          </span>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={disabled}
            onClick={() => onSelect(null)}
          >
            Bỏ chọn
          </Button>
        </div>
      )}
    </div>
  );
}

export function VenueStaffManager({ venueId, canManage, venueActive }) {
  if (!canManage)
    return (
      <div className="venue-detail-panel venue-operations-panel">
        <p role="status">
          Bạn chưa được cấp quyền quản lý phân công nhân viên tại cơ sở này. Nếu cần hỗ trợ, hãy
          liên hệ chủ cơ sở hoặc quản trị viên.
        </p>
      </div>
    );
  return <StaffAssignments key={venueId} venueId={venueId} venueActive={venueActive} />;
}

function StaffAssignments({ venueId, venueActive }) {
  const { allowed } = useOwnerOperations();
  const load = useCallback((signal) => getVenueStaff(venueId, signal), [venueId]);
  const staff = useResource(load);
  const mutation = useMutation();
  const [selected, setSelected] = useState(null);
  const [keyword, setKeyword] = useState('');
  const [status, setStatus] = useState('');
  const visible = filterVenueStaff(staff.data, keyword, status);
  const update = (userId, revoke = false) =>
    mutation.run(
      (signal) => (revoke ? revokeVenueStaff : assignVenueStaff)(venueId, userId, signal),
      () => {
        setSelected(null);
        staff.reload();
        if (!revoke) showToast('Phân công nhân viên thành công');
      },
      revoke ? 'Đã thu hồi phân công nhân viên.' : 'Đã phân công nhân viên.',
    );

  return (
    <div className="venue-detail-panel venue-operations-panel">
      <div className="venue-section-heading">
        <div>
          <h2>
            <UserCheck size={17} />
            Phân công nhân viên vận hành cơ sở (Staff)
          </h2>
          <p>
            Chủ sân phân công nhân viên phụ trách đổi trạng thái sân và tiếp đón khách tại cơ sở.
          </p>
        </div>
      </div>
      <CrudFormDialog
        title="Phân công nhân viên"
        disabled={!allowed}
        busy={mutation.busy}
        error={mutation.error}
        onSubmit={(event) => {
          event.preventDefault();
          if (allowed && selected && venueActive) update(selected.id);
        }}
      >
        <fieldset
          disabled={!allowed || mutation.busy || !venueActive}
          className="venue-staff-assignment-form"
        >
          <PeoplePicker
            venueId={venueId}
            selected={selected}
            onSelect={setSelected}
            disabled={!allowed || mutation.busy || !venueActive}
          />
          <Button type="submit" disabled={!allowed || !selected || mutation.busy || !venueActive}>
            <UserCheck size={15} />
            {mutation.busy ? 'Đang lưu...' : 'Phân công nhân viên'}
          </Button>
        </fieldset>
      </CrudFormDialog>
      {!venueActive && (
        <p role="status" className="venue-operations-notice">
          Cơ sở đã ngừng hoạt động, không thể phân công mới. Bạn vẫn có thể thu hồi phân công hiện
          có.
        </p>
      )}
      {mutation.error && <SweetNotice>{mutation.error}</SweetNotice>}
      {mutation.message && (
        <p role="status" className="venue-operations-success">
          {mutation.message}
        </p>
      )}
      <div className="venue-operations-filters">
        <label>
          Tìm nhân viên đã phân công
          <input
            placeholder="Tìm theo tên, username..."
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
          />
        </label>
        <label>
          Trạng thái phân công
          <NativeSearchableSelect value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="">Tất cả</option>
            <option value="true">Đang phụ trách</option>
            <option value="false">Đã thu hồi</option>
          </NativeSearchableSelect>
        </label>
      </div>
      <RemoteState resource={staff} label="nhân viên đã phân công" />
      {!staff.loading && !staff.error && (
        <div className="venue-staff-list">
          {visible.map((person) => (
            <div key={person.userId} className="venue-staff-row">
              <div>
                <strong>
                  {person.fullName || person.username} (@{person.username})
                </strong>
                <p>
                  {!person.isActive
                    ? 'Đã thu hồi quyền'
                    : person.canOperate
                      ? 'Đang có quyền vận hành cơ sở'
                      : 'Chưa có quyền vận hành. Kiểm tra hợp đồng và kỳ phí nền tảng.'}
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                {!person.canOperate && (
                  <Button
                    type="button"
                    size="sm"
                    disabled={!allowed || mutation.busy || !venueActive}
                    onClick={() => update(person.userId, false)}
                  >
                    Phân công theo hợp đồng hiện tại
                  </Button>
                )}
                {person.isActive && (
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    disabled={!allowed || mutation.busy}
                    onClick={() => update(person.userId, true)}
                  >
                    Thu hồi quyền
                  </Button>
                )}
              </div>
            </div>
          ))}
        </div>
      )}
      {!staff.loading && !staff.error && !visible.length && (
        <p role="status" className="venue-operations-empty">
          {staff.data.length
            ? 'Không có nhân viên phù hợp bộ lọc.'
            : 'Cơ sở này hiện chưa có nhân viên nào được phân công.'}
        </p>
      )}
    </div>
  );
}

export function CourtOperations({ venueId, venueName, canView }) {
  if (!canView)
    return (
      <div className="venue-detail-panel venue-operations-panel">
        <p role="status">Bạn chưa có quyền VIEW_COURTS hoặc vai trò quản lý/vận hành sân.</p>
      </div>
    );
  return <OperationalCourts key={venueId} venueId={venueId} venueName={venueName} />;
}

function OperationalCourts({ venueId, venueName }) {
  const [keyword, setKeyword] = useState('');
  const [status, setStatus] = useState('');
  const debounced = useDebounced(keyword);
  const load = useCallback(
    (signal) =>
      getOperationalCourts({ venueId, keyword: debounced, ...(status ? { status } : {}) }, signal),
    [venueId, debounced, status],
  );
  const courts = useResource(load);
  return (
    <div className="venue-detail-panel venue-operations-panel">
      <div className="venue-section-heading">
        <div>
          <h2>Vận hành sân</h2>
          <p>
            Xem trạng thái cấu hình sân tại {venueName}. Có thể chỉnh sửa trạng thái trong tab Sân.
          </p>
        </div>
      </div>
      <div className="venue-operations-filters">
        <label>
          Tìm sân
          <input
            placeholder="Tên sân..."
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
          />
        </label>
        <label>
          Trạng thái sân
          <NativeSearchableSelect value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="">Tất cả</option>
            {operationalStatuses.map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
            <option value="INACTIVE">Ngừng hoạt động</option>
          </NativeSearchableSelect>
        </label>
      </div>
      <RemoteState resource={courts} label="dữ liệu vận hành sân" />
      {!courts.loading && !courts.error && (
        <div className="venue-operations-grid">
          {courts.data.map((court) => (
            <article key={court.id} className="venue-operation-card">
              <div className="venue-operation-title">
                <h3>{court.name}</h3>
                <VenueStatus status={court.status} />
              </div>
            </article>
          ))}
        </div>
      )}
      {!courts.loading && !courts.error && !courts.data.length && (
        <p role="status" className="venue-operations-empty">
          Không tìm thấy sân phù hợp trong phạm vi được quản lý hoặc phân công.
        </p>
      )}
    </div>
  );
}

export function CourtStatusEditor({ court, venueActive, onSaved }) {
  const { allowed } = useOwnerOperations();
  const [open, setOpen] = useState(false);
  const [status, setStatus] = useState(court.status);
  const mutation = useMutation();
  const permitted =
    venueActive &&
    allowed &&
    getAuthClaims({ mergeStoredUser: false }).permissions.includes('OPERATE_COURTS');
  if (
    !canChangeOperationalStatus({ status: court.status, configuredStatus: court.status }, permitted)
  )
    return null;

  function changeOpen(nextOpen) {
    if (mutation.busy) return;
    if (nextOpen) {
      setStatus(court.status);
      mutation.clearError();
    }
    setOpen(nextOpen);
  }

  function saveStatus(event) {
    event.preventDefault();
    if (status === court.status) return;
    mutation.run(
      (signal) => setOperationalStatus(court.id, status, signal),
      () => {
        setOpen(false);
        showToast('Đã cập nhật trạng thái sân.');
        onSaved();
      },
    );
  }

  return (
    <Dialog open={open} onOpenChange={changeOpen}>
      <DialogTrigger
        render={<Button variant="outline" className="venue-icon-button" />}
        aria-label={`Sửa sân ${court.name}`}
      >
        <Pencil />
      </DialogTrigger>
      <DialogContent className="venue-dialog venue-status-dialog" showCloseButton={!mutation.busy}>
        <DialogHeader>
          <DialogTitle>Chỉnh sửa trạng thái sân</DialogTitle>
          <DialogDescription>{court.name}</DialogDescription>
        </DialogHeader>
        <form className="venue-editor-form" onSubmit={saveStatus} aria-busy={mutation.busy}>
          <div className="venue-dialog-scroll space-y-3">
            <label className="venue-field">
              <span>Trạng thái</span>
              <NativeSearchableSelect
                value={status}
                onChange={(event) => setStatus(event.target.value)}
                disabled={mutation.busy}
              >
                {operationalStatuses.map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </NativeSearchableSelect>
            </label>
            {status !== 'AVAILABLE' && (
              <p className="venue-field-help">Sân sẽ tạm dừng nhận booking mới.</p>
            )}
            {mutation.error && <SweetNotice>{mutation.error}</SweetNotice>}
          </div>
          <footer className="venue-editor-footer">
            <DialogClose
              render={<Button type="button" variant="outline" size="lg" />}
              disabled={mutation.busy}
            >
              Hủy
            </DialogClose>
            <Button type="submit" size="lg" disabled={mutation.busy || status === court.status}>
              {mutation.busy ? 'Đang lưu...' : 'Lưu thay đổi'}
            </Button>
          </footer>
        </form>
      </DialogContent>
    </Dialog>
  );
}
