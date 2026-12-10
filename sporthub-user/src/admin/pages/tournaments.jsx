import { inactiveSportError, inactiveSportMessage, loadSportsForSelection, requireActiveSport } from '@/services/sport-selection';
import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { hasPermission } from '@/services/authz';
import TournamentImageField from '@/admin/components/TournamentImageField';
import {
  getTournamentImage,
  saveTournamentImage,
  validImageUrl,
  imageError,
} from '@/services/tournamentImageService';
import { cloneElement, useId, useEffect, useRef, useState } from 'react';
import { Plus } from 'lucide-react';
import { Button } from '@/components/ui/button';
import TournamentManagementCards from '@/admin/components/TournamentManagementCards';
import TournamentManagementDetail from '@/admin/components/TournamentManagementDetail';
import TournamentLocationFields from '@/admin/components/TournamentLocationFields';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import { PageHeader } from '@/components/shared';
import { getSports } from '@/services/sportService';
import * as api from '@/services/tournamentManagementService';
import TournamentFormatOptions from '@/admin/components/TournamentFormatOptions';
import {
  supportedCounts as counts,
  defaultOptions,
  formatOptions,
} from '@/services/tournamentFormats';
const empty = () => ({
  name: '',
  description: '',
  sportId: '',
  registrationStart: '',
  registrationEnd: '',
  startDate: '',
  endDate: '',
  maxTeams: 8,
  bracketType: 'SINGLE_ELIMINATION',
  options: {
    ...defaultOptions,
  },
  ranked: false,
  minPlayersPerTeam: '',
  maxPlayersPerTeam: '',
  minRatingPoints: '',
  maxRatingPoints: '',
  location: { venueId: null, defaultCourtId: null },
  breakDurationMinutes: 5,
});
const styles = 'w-full rounded-lg border bg-background px-3 py-2';
const statusNames = {
  UPCOMING: 'Sắp diễn ra',
  ONGOING: 'Đang diễn ra',
  COMPLETED: 'Hoàn tất',
  CANCELLED: 'Đã hủy',
};
function Field({ name, error, children }) {
  const id = useId();
  return (
    <label className="grid gap-1 text-sm">
      <span>{name}</span>
      {cloneElement(children, {
        'aria-label': name,
        'aria-invalid': !!error,
        'aria-describedby': error ? id : undefined,
      })}
      {error && (
        <span id={id} className="text-destructive">
          {error}
        </span>
      )}
    </label>
  );
}
function payload(form) {
  return {
    ...form,
    sportId: Number(form.sportId),
    maxTeams: Number(form.maxTeams),
    breakDurationMinutes: Number(form.breakDurationMinutes),
    minPlayersPerTeam: form.minPlayersPerTeam === '' ? null : Number(form.minPlayersPerTeam),
    maxPlayersPerTeam: form.maxPlayersPerTeam === '' ? null : Number(form.maxPlayersPerTeam),
    minRatingPoints:
      !form.ranked || form.minRatingPoints === '' ? null : Number(form.minRatingPoints),
    maxRatingPoints:
      !form.ranked || form.maxRatingPoints === '' ? null : Number(form.maxRatingPoints),
  };
}
function errors(form, sport) {
  const e = {};
  if (!form.name.trim() || form.name.length > 200) e.name = 'Nhập tên giải (tối đa 200 ký tự).';
  if (!sport) e.sportId = 'Chọn môn thể thao.';
  if (
    !Number.isInteger(sport?.defaultMatchDurationMinutes) ||
    sport.defaultMatchDurationMinutes <= 0
  )
    e.duration = 'Môn chưa có thời lượng hợp lệ. Cần cấu hình môn trước.';
  for (const k of ['registrationStart', 'registrationEnd', 'startDate', 'endDate'])
    if (!form[k]) e[k] = 'Chọn ngày.';
  if (form.registrationStart > form.registrationEnd)
    e.registrationEnd = 'Không trước ngày mở đăng ký.';
  if (form.registrationEnd > form.startDate) e.startDate = 'Không trước ngày kết thúc đăng ký.';
  if (form.startDate > form.endDate) e.endDate = 'Không trước ngày bắt đầu giải.';
  if (!counts.includes(Number(form.maxTeams))) e.maxTeams = 'Số đội chưa được hỗ trợ.';
  const minimum = form.minPlayersPerTeam === '' ? 1 : Number(form.minPlayersPerTeam),
    maximum = form.maxPlayersPerTeam === '' ? 100 : Number(form.maxPlayersPerTeam);
  if (!Number.isInteger(minimum) || minimum < 1 || minimum > 100)
    e.minPlayersPerTeam = 'Số tối thiểu phải là số nguyên từ 1 đến 100.';
  if (!Number.isInteger(maximum) || maximum < 1 || maximum > 100)
    e.maxPlayersPerTeam = 'Số tối đa phải là số nguyên từ 1 đến 100.';
  else if (maximum < minimum)
    e.maxPlayersPerTeam = 'Số tối đa phải lớn hơn hoặc bằng số tối thiểu.';
  if (form.ranked) {
    const minimum = form.minRatingPoints === '' ? null : Number(form.minRatingPoints);
    const maximum = form.maxRatingPoints === '' ? null : Number(form.maxRatingPoints);
    if (minimum !== null && (!Number.isSafeInteger(minimum) || minimum < 0 || minimum > 2147483647))
      e.minRatingPoints = 'Điểm tối thiểu phải là số nguyên từ 0 đến 2147483647.';
    if (maximum !== null && (!Number.isSafeInteger(maximum) || maximum < 0 || maximum > 2147483647))
      e.maxRatingPoints = 'Điểm tối đa phải là số nguyên từ 0 đến 2147483647.';
    else if (minimum !== null && maximum !== null && minimum > maximum)
      e.maxRatingPoints = 'Điểm tối đa phải lớn hơn hoặc bằng điểm tối thiểu.';
  }
  return e;
}
export default function TournamentsPage() {
  const canManage = hasPermission(['MANAGE_TOURNAMENTS']);
  const [imageUrl, setImageUrl] = useState(''),
    [imageVersion, setImageVersion] = useState(0),
    [venueImage, setVenueImage] = useState(null),
    [imageBusy, setImageBusy] = useState(false);
  const [filters, setFilters] = useState({
    keyword: '',
    sportId: '',
    status: '',
    page: 0,
  });
  const [listing, setListing] = useState(null),
    [loadError, setLoadError] = useState(''),
    [loading, setLoading] = useState(false),
    [refresh, setRefresh] = useState(0);
  const [keyword, setKeyword] = useState('');
  const [sports, setSports] = useState([]),
    [sportsError, setSportsError] = useState('');
  const [detailCommandBusy, setDetailCommandBusy] = useState(false);
  const [modal, setModal] = useState(null),
    [row, setRow] = useState(null),
    [form, setForm] = useState(empty),
    [validation, setValidation] = useState({});
  const [reason, setReason] = useState(''),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState('');
  const [locationBlocked, setLocationBlocked] = useState(false);
  const [previewReturn, setPreviewReturn] = useState(null);
  const [preview, setPreview] = useState(null),
    [sampleCount, setSampleCount] = useState(3),
    [command, setCommand] = useState(null);

  const [unknown, setUnknown] = useState(false),
    [reconciled, setReconciled] = useState(false);
  const epoch = useRef(0),
    requestSequence = useRef(0),
    activeModal = useRef(0),
    modalRequest = useRef(null);
  useEffect(() => () => modalRequest.current?.abort(), []);
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    (async () => {
      await Promise.resolve();
      if (signal.aborted) return;
      try {
        const all = [];
        for (let page = 0; page < 100; page++) {
          const response = await getSports('', page, 50, signal),
            data = response.data;
          if (!Array.isArray(data?.content) || !Number.isSafeInteger(data.totalPages))
            throw Error();
          all.push(...data.content);
          if (page + 1 >= data.totalPages) break;
          if (page === 99) throw Error();
        }
        if (!signal.aborted) setSports(all.filter((s) => Number.isSafeInteger(s.id) && s.id > 0));
      } catch {
        if (!signal.aborted) setSportsError('Không tải được danh sách môn thể thao.');
      }
    })();
    return () => controller.abort();
  }, []);
  useEffect(() => {
    if (keyword === filters.keyword) return;
    const timer = setTimeout(() => setFilters((current) => ({ ...current, keyword, page: 0 })), 250);
    return () => clearTimeout(timer);
  }, [keyword, filters.keyword]);
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    const sequence = ++requestSequence.current,
      startEpoch = epoch.current;
    setLoading(true);
    setLoadError('');
    Promise.resolve().then(() => {
      if (signal.aborted) return;
      return api.listTournaments({
        ...filters,
        sportId: filters.sportId || undefined,
        status: filters.status || undefined,
        size: 5,
      }, signal);
    })
      .then((data) => {
        if (!signal.aborted && sequence === requestSequence.current && startEpoch === epoch.current) {
          setListing(data);
          if (startEpoch > 0) setReconciled(true);
        }
      })
      .catch((e) => {
        if (!signal.aborted) setLoadError(api.tournamentError(e));
      })
      .finally(() => {
        if (!signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [filters, refresh]);
  const [creationSports, setCreationSports] = useState([]);
  const existingSport = row && {
    id: row.sportId,
    name: row.sportName,
    defaultMatchDurationMinutes: row.matchDurationMinutes,
  };
  const editSports = existingSport && !sports.some((sport) => sport.id === existingSport.id)
    ? [...sports, existingSport]
    : sports;
  const formSports = modal === 'create' || previewReturn === 'create' ? creationSports : editSports;
  const selectedSport = formSports.find((sport) => sport.id === Number(form.sportId));
  function change(key, value) {
    setForm((f) => ({
      ...f,
      [key]: value,
      location:
        key === 'sportId'
          ? { ...(f.location || {}), defaultCourtId: null }
          : key === 'location'
            ? value
            : f.location,
      options:
        key === 'maxTeams'
          ? formatOptions(f.options, Number(value))
          : key === 'options'
            ? formatOptions(value, Number(f.maxTeams))
            : f.options,
    }));
    setValidation({});
    setPreview(null);
  }
  function option(key, value) {
    change('options', {
      ...form.options,
      [key]: value,
    });
  }
  function close() {
    if (busy || imageBusy || detailCommandBusy) return;
    activeModal.current++;
    modalRequest.current?.abort();
    setModal(null);
    setError('');
  }
  async function open(kind, item) {
    if (busy || imageBusy || (['create', 'edit', 'cancel', 'image'].includes(kind) && !canManage))
      return;
    const ticket = ++activeModal.current;
    modalRequest.current?.abort();
    const controller = new AbortController();
    modalRequest.current = controller;
    setError('');
    setValidation({});
    setPreviewReturn(null);
    setPreview(null);
    setReason('');
    setCommand(crypto.randomUUID());
    setSampleCount(3);
    if (kind === 'create') {
      setRow(null);
      setImageUrl('');
      setImageVersion(0);
      setVenueImage(null);
      setForm(empty());
      setModal(kind);
      setCreationSports([]);
      try {
        const items = await loadSportsForSelection(controller.signal);
        if (ticket === activeModal.current) setCreationSports(items);
      } catch {
        if (ticket === activeModal.current && !controller.signal.aborted)
          setError('Không tải được môn đang hoạt động. Hãy mở lại form.');
      }
      return;
    }
    setModal(kind === 'view' ? 'view-loading' : 'loading');
    try {
      const actual = await api.getTournament(item.id, controller.signal);
      if (ticket !== activeModal.current) return;
      setRow(actual);
      if (kind === 'image') {
        const image = await getTournamentImage(actual.id);
        if (ticket !== activeModal.current) return;
        setImageUrl(image.bannerUrl || '');
        setImageVersion(image.version);
        setVenueImage(image.venueImageUrl);
        setModal('image');
        return;
      }
      setForm({
        ...empty(),
        ...actual,
        options: formatOptions(actual.options, actual.maxTeams),
        location: actual.location || { venueId: null, defaultCourtId: null },
        minPlayersPerTeam: actual.minPlayersPerTeam ?? '',
        maxPlayersPerTeam: actual.maxPlayersPerTeam ?? '',
        minRatingPoints: actual.minRatingPoints ?? '',
        maxRatingPoints: actual.maxRatingPoints ?? '',
      });
      if ((kind === 'edit' || kind === 'cancel') && !actual.editable) {
        setNotice('Giải hiện không còn được sửa/hủy. Chi tiết đã được tải lại.');
        setModal('view');
      } else setModal(kind);
    } catch (e) {
      if (ticket === activeModal.current) {
        setError(api.tournamentError(e));
        setModal(kind === 'view' ? 'view-failure' : 'failure');
      }
    }
  }
  async function save(event) {
    event.preventDefault();
    if (busy || imageBusy || unknown || !canManage) return;
    if (modal === 'image') {
      if (!validImageUrl(imageUrl)) {
        setError('Nhập link ảnh http hoặc https hợp lệ.');
        return;
      }
      setBusy(true);
      setError('');
      try {
        const image = await saveTournamentImage(row.id, imageUrl, imageVersion);
        setImageVersion(image.version);
        setModal(null);
        setNotice('Đã cập nhật ảnh giải đấu.');
      } catch (error) {
        setError(imageError(error));
      } finally {
        setBusy(false);
      }
      return;
    }
    if (locationBlocked) return;
    if (modal === 'create' && !validImageUrl(imageUrl)) {
      setError('Nhập link ảnh http hoặc https hợp lệ.');
      return;
    }
    const e =
      modal === 'cancel'
        ? !reason.trim()
          ? {
              reason: 'Nhập lý do hủy.',
            }
          : {}
        : errors(form, selectedSport);
    setValidation(e);
    if (Object.keys(e).length) return;
    setBusy(true);
    setError('');
    try {
      if (modal === 'create') {
        try {
          await requireActiveSport(Number(form.sportId));
        } catch (failure) {
          if (inactiveSportError(failure)) {
            setCreationSports((items) => items.filter((sport) => String(sport.id) !== String(form.sportId)));
            setForm((current) => ({ ...current, sportId: '' }));
            setValidation({ sportId: inactiveSportMessage });
            return;
          }
          setError('Không xác minh được trạng thái môn thể thao. Hãy thử lại.');
          return;
        }
        const created = await api.createTournament(payload(form), command);
        if (imageUrl.trim()) {
          setRow(created);
          setModal('image');
          setImageVersion(0);
          try {
            const image = await saveTournamentImage(created.id, imageUrl, 0);
            setImageVersion(image.version);
          } catch (error) {
            setError('Giải đã được tạo. ' + imageError(error));
            setRefresh((n) => n + 1);
            return;
          }
        }
      } else if (modal === 'edit')
        await api.updateTournament(row.id, payload(form), row.version, command);
      else await api.cancelTournament(row.id, reason, row.version, command);
      setModal(null);
      setNotice('Máy chủ đã xác nhận thay đổi. Danh sách đang được tải lại.');
      setRefresh((n) => n + 1);
    } catch (e) {
      setError(api.tournamentError(e, true));
      if (api.uncertainTournamentWrite(e)) {
        epoch.current++;
        setUnknown(true);
        setReconciled(false);
        setNotice(
          'Kết quả ghi chưa rõ. Tải lại và kiểm tra cả các trang khác; một trang không chứng minh không có giải trùng.',
        );
      }
    } finally {
      setBusy(false);
    }
  }
  async function runPreview() {
    const e = errors(form, selectedSport);
    for (const key of [
      'name',
      'registrationStart',
      'registrationEnd',
      'minPlayersPerTeam',
      'maxPlayersPerTeam',
    ])
      delete e[key];
    if (!form.startDate) e.startDate = 'Chọn ngày.';
    setValidation(e);
    if (Object.keys(e).length) return;
    setBusy(true);
    setError('');
    try {
      setPreview(
        await api.previewTournament(
          payload(form),
          Array.from(
            {
              length: Number(sampleCount),
            },
            (_, i) => ({
              id: i + 1,
              seed: i,
              drawLot: i,
            }),
          ),
        ),
      );
    } catch (e) {
      setError(api.tournamentError(e));
    } finally {
      setBusy(false);
    }
  }
  const title = {
    image: 'Ảnh giải đấu',
    create: 'Tạo giải đấu',
    edit: 'Sửa giải đấu',
    view: 'Chi tiết giải đấu',
    'view-loading': 'Đang tải chi tiết',
    'view-failure': 'Không tải được chi tiết',
    cancel: 'Hủy giải đấu',
    preview: 'Xem trước thể thức',
    loading: 'Đang tải chi tiết',
    failure: 'Không tải được chi tiết',
  }[modal];
  const managementDialog = ['view', 'view-loading', 'view-failure'].includes(modal);
  return (
    <>
      <PageHeader title="Giải đấu" description="Quản lý thông tin, địa điểm và thể thức giải đấu.">
        {canManage && (
          <Button onClick={() => open('create')} disabled={unknown}>
            <Plus className="size-4" />
            Tạo giải đấu
          </Button>
        )}
      </PageHeader>
      {notice && (
        <p role="status" className="mb-3 text-sm">
          {notice}
        </p>
      )}
      {unknown && (
        <div className="mb-4 grid gap-2 rounded-lg border p-3">
          <p>
            Kết quả chưa rõ; không tự gửi lại. Đối chiếu tên, thông tin giải và các trang trước khi
            tạo lệnh mới.
          </p>
          <Button
            variant="outline"
            onClick={() => {
              setReconciled(false);
              setRefresh((n) => n + 1);
            }}
          >
            Tải lại để đối chiếu
          </Button>
          <Button
            disabled={!reconciled || loading || !!loadError}
            onClick={() => {
              setUnknown(false);
              setReconciled(false);
              setNotice('Bạn đã xác nhận đối chiếu. Không tự gửi lại lệnh cũ.');
              close();
            }}
          >
            Tôi đã kiểm tra kết quả
          </Button>
        </div>
      )}
      <section
        className="mb-4 grid gap-3 rounded-xl border border-border/60 bg-card p-4 sm:grid-cols-3"
        aria-label="Bộ lọc giải đấu"
      >
        <Field name="Tìm giải">
          <input
            className={styles}
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
          />
        </Field>
        <Field name="Lọc môn">
          <NativeSearchableSelect
            className={styles}
            value={filters.sportId}
            onChange={(e) =>
              setFilters((f) => ({
                ...f,
                sportId: e.target.value,
                page: 0,
              }))
            }
          >
            <option value="">Tất cả môn</option>
            {sortSportOptions(sports).map((s) => (
              <option key={s.id} value={s.id}>
                {s.name}
              </option>
            ))}
          </NativeSearchableSelect>
        </Field>
        <Field name="Trạng thái">
          <NativeSearchableSelect
            className={styles}
            value={filters.status}
            onChange={(e) =>
              setFilters((f) => ({
                ...f,
                status: e.target.value,
                page: 0,
              }))
            }
          >
            <option value="">Tất cả trạng thái</option>
            {Object.entries(statusNames).map(([key, label]) => (
              <option key={key} value={key}>
                {label}
              </option>
            ))}
          </NativeSearchableSelect>
        </Field>
      </section>
      {sportsError && <p role="alert">{sportsError}</p>}
      {loadError && <p role="alert">{loadError}</p>}
      {loading && <p role="status">Đang tải giải đấu…</p>}

      {!loading && listing?.content.length === 0 && <p>Chưa có giải đấu phù hợp.</p>}
      <TournamentManagementCards
        canManage={canManage}
        rows={listing?.content || []}
        statusNames={statusNames}
        onOpen={open}
        locked={unknown}
      />
      {listing?.totalElements > 5 && (
        <nav
          className="mt-4 flex items-center justify-center gap-3"
          aria-label="Phân trang giải đấu"
        >
          <Button
            disabled={loading || filters.page === 0}
            onClick={() =>
              setFilters((f) => ({
                ...f,
                page: f.page - 1,
              }))
            }
          >
            Trước
          </Button>
          <span>
            {filters.page + 1}/{listing.totalPages} · {listing.totalElements} giải
          </span>
          <Button
            disabled={loading || filters.page + 1 >= listing.totalPages}
            onClick={() =>
              setFilters((f) => ({
                ...f,
                page: f.page + 1,
              }))
            }
          >
            Sau
          </Button>
        </nav>
      )}
      <Dialog
        open={!!modal}
        onOpenChange={(open) => {
          if (!open) close();
        }}
      >
        <DialogContent
          className={
            managementDialog
              ? 'tmd-dialog flex h-[94dvh] max-h-[94dvh] w-[96vw] max-w-[96vw] flex-col gap-0 overflow-hidden p-0 sm:w-[95vw] sm:max-w-[1440px] data-[nested-dialog-open]:opacity-0'
              : 'max-h-[90dvh] overflow-y-auto sm:max-w-3xl'
          }
          showCloseButton={!managementDialog && !busy && !imageBusy && !detailCommandBusy}
        >
          <header
            className={
              managementDialog ? 'tmd-dialog-header shrink-0 border-b p-5 pr-14 sm:p-6' : 'contents'
            }
          >
            <DialogTitle className="break-words">
              {modal === 'view' && row ? row.name : title || 'Giải đấu'}
            </DialogTitle>
            {modal === 'view' && row && (
              <p className="mt-2 text-sm text-muted-foreground">
                {row.sportName} · {statusNames[row.status] || row.status}
              </p>
            )}
            {managementDialog && (
              <Button
                variant="ghost"
                aria-label="Đóng cửa sổ giải đấu"
                className="absolute right-3 top-3"
                disabled={busy || imageBusy || detailCommandBusy}
                onClick={close}
              >
                ×
              </Button>
            )}
            <DialogDescription>
              {managementDialog
                ? 'Theo dõi thông tin, đội tham dự, nhánh đấu và kết quả giải.'
                : modal === 'preview'
                  ? 'Preview giả định từ đội mẫu, không phải đội được duyệt và không lưu fixtures.'
                  : 'Thao tác tại đây giữ nguyên trang và bộ lọc. Máy chủ kiểm tra quyền và vòng đời.'}
            </DialogDescription>
          </header>
          <div
            className={
              managementDialog
                ? 'tmd-dialog-body min-h-0 min-w-0 flex-1 overflow-x-hidden overflow-y-auto px-3 pb-3 sm:px-5 sm:pb-5'
                : 'contents'
            }
          >
            {error && (
              <p role="alert" className="text-destructive">
                {error}
              </p>
            )}
            {modal === 'image' && (
              <form onSubmit={save} className="grid gap-4">
                <p className="text-sm font-semibold">{row?.name}</p>
                <TournamentImageField
                  value={imageUrl}
                  onChange={setImageUrl}
                  onBusyChange={setImageBusy}
                  venueImageUrl={venueImage}
                />
                <Button disabled={busy || imageBusy} type="submit">
                  {busy ? 'Đang lưu…' : 'Lưu ảnh giải'}
                </Button>
              </form>
            )}
            {(modal === 'create' || modal === 'edit') && (
              <form onSubmit={save} className="grid gap-4">
                <div className="grid gap-3 sm:grid-cols-2">
                  <Field name="Tên giải" error={validation.name}>
                    <input
                      required
                      maxLength={200}
                      className={styles}
                      value={form.name}
                      onChange={(e) => change('name', e.target.value)}
                    />
                  </Field>
                  <Field name="Môn thể thao" error={validation.sportId}>
                    <NativeSearchableSelect
                      required
                      className={styles}
                      disabled={modal === 'edit'}
                      value={form.sportId}
                      onChange={(e) => change('sportId', e.target.value)}
                    >
                      <option value="">Chọn môn</option>
                      {sortSportOptions(formSports).map((s) => (
                        <option key={s.id} value={s.id}>
                          {s.name}
                        </option>
                      ))}
                    </NativeSearchableSelect>
                  </Field>
                  <Field name="Mở đăng ký" error={validation.registrationStart}>
                    <input
                      required
                      type="date"
                      className={styles}
                      value={form.registrationStart}
                      onChange={(e) => change('registrationStart', e.target.value)}
                    />
                  </Field>
                  <Field name="Đóng đăng ký" error={validation.registrationEnd}>
                    <input
                      required
                      type="date"
                      className={styles}
                      value={form.registrationEnd}
                      onChange={(e) => change('registrationEnd', e.target.value)}
                    />
                  </Field>
                  <Field name="Bắt đầu giải" error={validation.startDate}>
                    <input
                      required
                      type="date"
                      className={styles}
                      value={form.startDate}
                      onChange={(e) => change('startDate', e.target.value)}
                    />
                  </Field>
                  <Field name="Kết thúc giải" error={validation.endDate}>
                    <input
                      required
                      type="date"
                      className={styles}
                      value={form.endDate}
                      onChange={(e) => change('endDate', e.target.value)}
                    />
                  </Field>
                  <Field name="Số đội tối đa" error={validation.maxTeams}>
                    <NativeSearchableSelect
                      className={styles}
                      value={form.maxTeams}
                      onChange={(e) => change('maxTeams', Number(e.target.value))}
                    >
                      {counts.map((n) => (
                        <option key={n}>{n}</option>
                      ))}
                    </NativeSearchableSelect>
                  </Field>
                  <Field
                    name="Số vận động viên tối thiểu mỗi đội"
                    error={validation.minPlayersPerTeam}
                  >
                    <input
                      type="number"
                      min={1}
                      max={100}
                      step={1}
                      placeholder="Mặc định 1"
                      className={styles}
                      value={form.minPlayersPerTeam}
                      onChange={(e) => change('minPlayersPerTeam', e.target.value)}
                    />
                  </Field>
                  <Field
                    name="Số vận động viên tối đa mỗi đội"
                    error={validation.maxPlayersPerTeam}
                  >
                    <input
                      type="number"
                      min={1}
                      max={100}
                      step={1}
                      placeholder="Mặc định 100"
                      className={styles}
                      value={form.maxPlayersPerTeam}
                      onChange={(e) => change('maxPlayersPerTeam', e.target.value)}
                    />
                  </Field>
                  <Field name="Nghỉ giữa trận (phút)">
                    <input
                      type="number"
                      required
                      min={0}
                      max={1440}
                      className={styles}
                      value={form.breakDurationMinutes}
                      onChange={(e) => change('breakDurationMinutes', e.target.value)}
                    />
                  </Field>
                </div>
                {modal === 'create' && (
                  <TournamentImageField
                    value={imageUrl}
                    onChange={setImageUrl}
                    onBusyChange={setImageBusy}
                  />
                )}
                <TournamentLocationFields
                  value={form.location}
                  sportId={form.sportId}
                  sportName={selectedSport?.name}
                  onChange={(value) => change('location', value)}
                  onBlockedChange={setLocationBlocked}
                />
                <Field name="Mô tả">
                  <textarea
                    maxLength={10000}
                    className={styles}
                    value={form.description || ''}
                    onChange={(e) => change('description', e.target.value)}
                  />
                </Field>
                <p role="status">
                  Thời lượng từ môn: {selectedSport?.defaultMatchDurationMinutes ?? 'Chưa cấu hình'}{" phút/trận. "}
                  {modal === 'edit'
                    ? 'Snapshot giải: ' +
                      row.matchDurationMinutes +
                      ' phút, giữ nguyên khi sửa metadata.'
                    : 'Khi tạo sẽ snapshot giá trị hiện tại.'}
                </p>
                {validation.duration && <p role="alert">{validation.duration}</p>}
                <label className="flex items-center gap-2">
                  <input
                    type="checkbox"
                    checked={form.ranked}
                    onChange={(e) => change('ranked', e.target.checked)}
                  />
                  Giải xếp hạng (không tự bật Season/Rank runtime)
                </label>
                {form.ranked && (
                  <div className="grid gap-3 sm:grid-cols-2">
                    <Field name="Điểm Rank tối thiểu" error={validation.minRatingPoints}>
                      <input
                        type="number"
                        min={0}
                        max={2147483647}
                        step={1}
                        placeholder="Không giới hạn"
                        className={styles}
                        value={form.minRatingPoints}
                        onChange={(event) => change('minRatingPoints', event.target.value)}
                      />
                    </Field>
                    <Field name="Điểm Rank tối đa" error={validation.maxRatingPoints}>
                      <input
                        type="number"
                        min={0}
                        max={2147483647}
                        step={1}
                        placeholder="Không giới hạn"
                        className={styles}
                        value={form.maxRatingPoints}
                        onChange={(event) => change('maxRatingPoints', event.target.value)}
                      />
                    </Field>
                  </div>
                )}
                <TournamentFormatOptions
                  options={form.options}
                  option={option}
                  maxTeams={form.maxTeams}
                />
                <Button
                  type="button"
                  variant="outline"
                  disabled={busy}
                  onClick={() => {
                    setPreviewReturn(modal);
                    setPreview(null);
                    setError('');
                    setModal('preview');
                  }}
                >
                  Xem trước thể thức
                </Button>
                <Button type="submit" disabled={busy || imageBusy || unknown || locationBlocked}>
                  {busy ? 'Đang lưu…' : 'Lưu giải đấu'}
                </Button>
              </form>
            )}
            {modal === 'view' && row && (
              <TournamentManagementDetail
                key={row.id}
                row={row}
                statusNames={statusNames}
                onBusyChange={setDetailCommandBusy}
                onMutation={() => setRefresh((n) => n + 1)}
              />
            )}
            {modal === 'cancel' && (
              <form onSubmit={save} className="grid gap-3">
                <p>
                  Hủy {row?.name}. Không xóa lịch sử. Giải đã có đăng ký/vòng/trận sẽ bị từ chối;
                  không tự hoàn tiền hay rút đội.
                </p>
                <Field name="Lý do hủy" error={validation.reason}>
                  <textarea
                    required
                    maxLength={500}
                    className={styles}
                    value={reason}
                    onChange={(e) => setReason(e.target.value)}
                  />
                </Field>
                <Button variant="destructive" type="submit" disabled={busy || unknown}>
                  Xác nhận hủy
                </Button>
              </form>
            )}
            {modal === 'preview' && (
              <div className="grid gap-3">
                <p>
                  Đội mẫu giả định; số đội thực tế quyết định thể thức, capacity chỉ là giới hạn.
                  Không sử dụng roster/Rank giả.
                </p>
                <Field name="Số đội mẫu">
                  <NativeSearchableSelect
                    className={styles}
                    value={sampleCount}
                    onChange={(e) => {
                      setSampleCount(Number(e.target.value));
                      setPreview(null);
                    }}
                  >
                    {counts
                      .filter((n) => n <= form.maxTeams)
                      .map((n) => (
                        <option key={n}>{n}</option>
                      ))}
                  </NativeSearchableSelect>
                </Field>
                <TournamentFormatOptions
                  options={form.options}
                  option={option}
                  maxTeams={form.maxTeams}
                  actualCount={sampleCount}
                />
                <p>
                  Môn: {selectedSport?.name || row?.sportName}{" · "}
                  {selectedSport?.defaultMatchDurationMinutes ?? 'Chưa có'} phút/trận hiện tại;
                  snapshot giải: {row?.matchDurationMinutes ?? '—'}.
                </p>
                {Object.values(validation).map((v, i) => (
                  <p role="alert" key={i}>
                    {v}
                  </p>
                ))}
                <Button onClick={runPreview} disabled={busy}>
                  Tính preview
                </Button>
                {preview && (
                  <div className="grid gap-3" aria-label="Kết quả preview">
                    <p className="font-semibold">
                      {preview.actualTeamCount}/{preview.capacity} đội mẫu · {preview.totalMatches}{" trận ("}{preview.groupMatches} vòng bảng + {preview.knockoutMatches} loại trực
                      tiếp)
                    </p>
                    <p>
                      Thời lượng dùng: {preview.matchDurationMinutes}{" phút/trận. Ước tính tuần tự: "}
                      {preview.sequentialMinutes} phút, gồm thời lượng từ môn và nghỉ. Chưa kiểm tra
                      sân, giờ hoạt động hoặc time slots; không phải lịch chính thức.
                    </p>
                    {preview.warnings.includes('SEQUENTIAL_ESTIMATE_EXCEEDS_DATE_WINDOW') && (
                      <p role="alert">Ước tính vượt cửa sổ ngày thi đấu.</p>
                    )}
                    {preview.plan.groups.map((g) => (
                      <section className="rounded-lg border p-3" key={g.name}>
                        <h4 className="font-semibold">{g.name}</h4>
                        <p>Đội mẫu: {g.teams.map((t) => t.id).join(', ')}</p>
                        <ul className="grid gap-1 text-sm sm:grid-cols-2">
                          {g.matches.map((m) => (
                            <li key={m.id}>
                              Vòng {m.round}: đội {m.homeTeamId} – {m.awayTeamId}
                            </li>
                          ))}
                        </ul>
                      </section>
                    ))}
                    {preview.qualificationExample.length > 0 && (
                      <div>
                        <h4 className="font-semibold">Nhánh loại trực tiếp</h4>
                        <p className="text-xs">
                          Đội đi tiếp minh họa bằng tỷ số hòa và draw lots cố định, không phải kết
                          quả thi đấu.
                        </p>
                        <ul>
                          {preview.qualificationExample.map((n) => (
                            <li key={n.id}>
                              Trận {n.id} · vòng {n.round}
                              {n.thirdPlace ? ' · hạng ba' : ''}: {n.home.kind} {n.home.reference}{" – "}
                              {n.away.kind} {n.away.reference}
                            </li>
                          ))}
                        </ul>
                      </div>
                    )}
                  </div>
                )}
              </div>
            )}
            {modal === 'preview' && previewReturn && (
              <Button
                variant="outline"
                disabled={busy}
                onClick={() => {
                  setModal(previewReturn);
                  setError('');
                  setValidation({});
                }}
              >
                Quay lại biểu mẫu
              </Button>
            )}
          </div>
          <footer
            className={
              managementDialog
                ? 'flex shrink-0 flex-wrap justify-end gap-2 border-t bg-background p-4 sm:px-6'
                : 'contents'
            }
          >
            <Button
              variant="outline"
              onClick={close}
              disabled={busy || imageBusy || detailCommandBusy}
            >
              Đóng
            </Button>
          </footer>
        </DialogContent>
      </Dialog>
    </>
  );
}
