import { sortSportOptions } from '@/services/sport-options';
import BatchImportExportButton from '@/components/batch/BatchImportExportButton';
import { getSports } from '@/services/sportService';
import SearchableSelect from '@/components/shared/searchable-select';
import { Input } from '@/components/ui/input';
import { Search, SlidersHorizontal } from 'lucide-react';
import SweetNotice from '@/components/shared/sweet-notice';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, CalendarDays, Clock, MapPin, Pencil, Plus } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { getAuthClaims } from '@/services/authz';
import { canAccessAdminPage } from '@/services/admin-page-access';
import {
  VenueStaffManager,
  CourtOperations,
  CourtStatusEditor,
} from '@/admin/components/venue-operations';
import VenueCheckIn from '@/admin/components/venue-check-in';
import {
  getManagementVenue as getVenue,
  getManagementVenueCourts as getVenueCourts,
  updateVenueFacilities,
  venueError,
} from '@/services/venueService';
import { getCourtPrices, getCourts } from '@/services/courtService';
import VenueEditor from '@/admin/components/venue-editor';
import CourtEditor from '@/admin/components/court-editor';
import CourtDeleteButton from '@/admin/components/court-delete-button';
import { CourtConfigurationDialog } from '@/admin/components/schedule/court-configuration-dialog';
import { CourtPriceSummary } from '@/admin/components/schedule/court-price-summary';
import {
  VenueImage,
  VenueStatus,
  VenuePagination,
  venueAddress,
  venueMoney,
} from '@/admin/components/venue-ui';
import {
  cleanVenueDescription,
  facilityNamesFromDescription,
} from '@/services/venue-facilities.mjs';
import VenueRating from '@/components/shared/venue-rating';
import VenueReviews from '@/admin/components/venue-reviews';

const weekdays = ['Thứ 2', 'Thứ 3', 'Thứ 4', 'Thứ 5', 'Thứ 6', 'Thứ 7', 'Chủ nhật'];
const defaultFacilities = [
  'Bãi đỗ xe',
  'Phòng thay đồ',
  'Căng tin',
  'Wifi',
  'Đèn chiếu sáng',
  'Cho thuê dụng cụ',
];

export default function VenueDetailPage() {
  const { allowed } = useOwnerOperations();
  const { id } = useParams();
  const [venue, setVenue] = useState(null);
  const [courts, setCourts] = useState({ content: [], totalElements: 0, totalPages: 0 });
  const [pricesByCourt, setPricesByCourt] = useState({});
  const [page, setPage] = useState(0);
  const [courtFilters, setCourtFilters] = useState({ keyword: '', sportId: '', status: '' });
  const [filterSports, setFilterSports] = useState([]);
  const [sportsError, setSportsError] = useState('');
  const updateCourtFilter = (key, value) => {
    setPage(0);
    setCourtFilters((current) => ({ ...current, [key]: value }));
  };
  const [selectedTab, setTab] = useState('courts');
  const [attendanceDeniedFor, setAttendanceDeniedFor] = useState(null);
  const hideAttendance = useCallback(() => setAttendanceDeniedFor(id), [id]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [courtError, setCourtError] = useState('');
  const [courtsLoading, setCourtsLoading] = useState(true);
  const [revision, setRevision] = useState(0);
  const [courtRevision, setCourtRevision] = useState(0);
  const [editing, setEditing] = useState(false);
  const [courtEditor, setCourtEditor] = useState(null);
  const [configuration, setConfiguration] = useState(null);
  const [facilityInput, setFacilityInput] = useState('');
  const [facilitySaving, setFacilitySaving] = useState(false);
  const [facilityError, setFacilityError] = useState('');
  const facilityRequest = useRef(null);
  const claims = getAuthClaims({ mergeStoredUser: false });
  const { roles, username, permissions } = claims;
  const isAdmin = roles.includes('ROLE_ADMIN');
  const isOwner = roles.includes('ROLE_OWNER');
  const ownsVenue = Boolean(venue && isOwner && venue.ownerUsername === username);
  const canManageStaff = permissions.includes('UPDATE_OWN_VENUE') && (isAdmin || ownsVenue);
  const canViewCourts = canAccessAdminPage('/admin/schedule', claims);
  const canCheckIn =
    attendanceDeniedFor !== id &&
    venue?.status === 'ACTIVE' &&
    allowed &&
    permissions.includes('OPERATE_COURTS') &&
    (isAdmin || ownsVenue || (!isOwner && roles.includes('ROLE_STAFF')));
  const canViewReviews = canAccessAdminPage('/admin/reviews', claims);
  const canEdit = allowed && permissions.includes('UPDATE_OWN_VENUE') && (isAdmin || ownsVenue);
  const canEditFacilities =
    canEdit ||
    (!isAdmin &&
      !isOwner &&
      roles.includes('ROLE_STAFF') &&
      permissions.includes('VIEW_VENUES') &&
      permissions.includes('OPERATE_COURTS'));
  const canManage = permissions.includes('MANAGE_OWN_COURTS') && (isAdmin || ownsVenue);
  const usePublicCourts = isOwner && !isAdmin && !canManage;
  const facilities = facilityNamesFromDescription(venue?.description);
  const tabs = [
    [
      'courts',
      `Sân${courtsLoading || courtError ? '' : ` (${courts.totalElements})`}`,
      canViewCourts,
    ],
    ['prices', 'Bảng giá', canViewCourts],
    ['staff', 'Nhân viên phụ trách', canManageStaff],
    [
      'operations',
      canCheckIn ? 'Vận hành sân & Check-in' : 'Vận hành sân',
      canViewCourts || canCheckIn,
    ],
    ['facilities', `Tiện ích (${facilities.length})`, true],
    ['reviews', 'Đánh giá', canViewReviews],
  ].filter(([, , visible]) => visible);
  const tab = tabs.some(([value]) => value === selectedTab)
    ? selectedTab
    : canViewCourts
      ? 'courts'
      : 'facilities';
  const venueLoaded = String(venue?.id) === id && !loading && !error;

  useEffect(() => {
    if (!canViewCourts) return;
    const controller = new AbortController();
    (async () => {
      let all = [],
        index = 0;
      while (true) {
        const { data } = await getSports('', index, 100, controller.signal);
        all.push(...(data.content ?? data));
        if (!data.totalPages || ++index >= data.totalPages) break;
      }
      if (!controller.signal.aborted) setFilterSports(all);
    })().catch(() => {
      if (!controller.signal.aborted) setSportsError('Không tải được danh sách môn thể thao.');
    });
    return () => controller.abort();
  }, [canViewCourts]);

  useEffect(() => {
    setPage(0);
    setCourtFilters({ keyword: '', sportId: '', status: '' });
    setTab('courts');
    setEditing(false);
    setCourtEditor(null);
    setConfiguration(null);
  }, [id]);
  useEffect(() => {
    setFacilityInput('');
    setFacilitySaving(false);
    setFacilityError('');
    return () => {
      facilityRequest.current?.abort();
      facilityRequest.current = null;
    };
  }, [id]);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getVenue(id, controller.signal)
      .then(({ data }) => {
        if (!controller.signal.aborted) setVenue(data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(venueError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [id, revision]);

  useEffect(() => {
    if (!venueLoaded || !canViewCourts || !['courts', 'prices'].includes(tab)) return;
    const controller = new AbortController();
    setCourtsLoading(true);
    setCourtError('');
    setPricesByCourt({});
    const filters =
      tab === 'courts'
        ? {
            keyword: courtFilters.keyword.trim() || undefined,
            sportId: courtFilters.sportId || undefined,
            status: courtFilters.status || undefined,
          }
        : {};
    const request = usePublicCourts
      ? getCourts({ venueId: id, page, size: 10, ...filters }, controller.signal)
      : getVenueCourts(id, page, controller.signal, filters);
    request
      .then(async ({ data }) => {
        if (controller.signal.aborted) return;
        setCourts(data);
        setCourtsLoading(false);
        const pairs = await Promise.all(
          data.content.map(async (court) => {
            try {
              const response = await getCourtPrices(court.id, controller.signal);
              return [court.id, Array.isArray(response.data) ? response.data : []];
            } catch (failure) {
              if (controller.signal.aborted) return [court.id, null];
              return [court.id, { error: venueError(failure) }];
            }
          }),
        );
        if (!controller.signal.aborted) setPricesByCourt(Object.fromEntries(pairs));
      })
      .catch((failure) => {
        if (!controller.signal.aborted) {
          setCourtError(venueError(failure));
          setCourtsLoading(false);
        }
      });
    return () => controller.abort();
  }, [
    id,
    page,
    revision,
    courtRevision,
    courtFilters,
    tab,
    venueLoaded,
    canViewCourts,
    usePublicCourts,
  ]);

  const refresh = () => setRevision((value) => value + 1);
  const saveFacilities = async (nextFacilities) => {
    if (!canEditFacilities || !venueLoaded || facilityRequest.current) return;
    const request = new AbortController();
    facilityRequest.current = request;
    setFacilitySaving(true);
    setFacilityError('');
    try {
      const { data } = await updateVenueFacilities(venue.id, nextFacilities, request.signal);
      if (!request.signal.aborted) {
        setVenue(data);
        setFacilityInput('');
      }
    } catch (failure) {
      if (!request.signal.aborted) setFacilityError(venueError(failure));
    } finally {
      if (facilityRequest.current === request) {
        facilityRequest.current = null;
        setFacilitySaving(false);
      }
    }
  };
  const addFacility = () => {
    const name = facilityInput.trim();
    if (!name || facilities.some((item) => item.toLocaleLowerCase() === name.toLocaleLowerCase()))
      return;
    saveFacilities([...facilities, name]);
  };
  const back = (
    <Link to="/admin/venues" className="venue-back">
      <ArrowLeft size={16} />
      Quay lại danh sách
    </Link>
  );
  if (loading)
    return (
      <div className="venue-module venue-detail-page">
        {back}
        <p className="venue-empty" role="status">
          Đang tải cơ sở...
        </p>
      </div>
    );
  if (error || !venue)
    return (
      <div className="venue-module venue-detail-page">
        {back}
        <SweetNotice>{error || 'Không tìm thấy cơ sở.'}</SweetNotice>
        <Button onClick={refresh}>Thử lại</Button>
      </div>
    );

  const facilityOptions = [...new Set([...defaultFacilities, ...facilities])];
  const toggleFacility = (name) =>
    saveFacilities(
      facilities.includes(name)
        ? facilities.filter((item) => item !== name)
        : [...facilities, name],
    );
  const toggleAllFacilities = (enabled) => saveFacilities(enabled ? facilityOptions : []);

  return (
    <div className="venue-module venue-detail-page">
      {back}
      <section className="venue-detail-hero" aria-label="Thông tin cơ sở">
        <div className="venue-detail-image">
          <VenueImage src={venue.imageUrl} name={venue.name} />
        </div>
        <div className="venue-detail-gutter" aria-hidden="true" />
        <div className="venue-detail-info">
          <div className="venue-detail-summary-heading">
            <div className="venue-detail-title admin-accent-title">
              <span className="subpage-heading-mark" aria-hidden="true" />
              <h1>{venue.name}</h1>
              <VenueStatus status={venue.status} />
            </div>
            <p className="venue-card-location mt-2">
              <MapPin />
              {venueAddress(venue)}
            </p>
          </div>
          <dl>
            <div>
              <dt>Giờ hoạt động</dt>
              <dd>
                <Clock size={14} className="mr-1 inline" />
                {venue.openTime?.slice(0, 5) || '—'} – {venue.closeTime?.slice(0, 5) || '—'}
              </dd>
            </div>
            <div>
              <dt>Đánh giá</dt>
              <dd>
                <VenueRating
                  averageRating={venue.averageRating}
                  reviewCount={venue.reviewCount ?? venue.publicReviewCount}
                />
              </dd>
            </div>
            <div>
              <dt>Chủ sở hữu</dt>
              <dd>{venue.ownerUsername || 'Chưa cập nhật'}</dd>
            </div>
            <div>
              <dt>Liên hệ</dt>
              <dd>{venue.phone || 'Chưa cập nhật'}</dd>
            </div>
          </dl>
          {cleanVenueDescription(venue.description) && (
            <p className="venue-detail-description">{cleanVenueDescription(venue.description)}</p>
          )}
          <div className="venue-detail-actions">
            {canEdit && (
              <Button onClick={() => setEditing(true)}>
                <Pencil size={15} />
                Chỉnh sửa cơ sở
              </Button>
            )}
            {canViewCourts && (
              <Button
                variant="outline"
                nativeButton={false}
                render={<Link to={`/admin/schedule?venueId=${venue.id}`} />}
              >
                <CalendarDays size={15} />
                Xem lịch sân
              </Button>
            )}
          </div>
        </div>
      </section>
      <div
        className="venue-tabs venue-detail-tab-list"
        role="tablist"
        aria-label="Thông tin sân thuộc cơ sở"
      >
        {tabs.map(([value, label]) => (
          <button
            key={value}
            id={`venue-tab-${value}`}
            role="tab"
            aria-controls={`venue-panel-${value}`}
            aria-selected={tab === value}
            onClick={() => {
              setPage(0);
              setTab(value);
            }}
          >
            {label}
          </button>
        ))}
      </div>
      <section id={`venue-panel-${tab}`} role="tabpanel" aria-labelledby={`venue-tab-${tab}`}>
        {tab === 'courts' && (
          <>
            <div className="venue-section-heading">
              <div>
                <h2>Danh sách sân thuộc cơ sở</h2>
                {canManage && (
                  <p>
                    Bấm biểu tượng Lịch để cài đặt giờ mở/đóng cửa và bảng giá từng thứ trong tuần.
                  </p>
                )}
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <BatchImportExportButton
                  resource="COURT"
                  filters={{ ...courtFilters, venueId: id }}
                  onImportComplete={() => setCourtRevision((value) => value + 1)}
                />
                {allowed && canManage && (
                  <Button onClick={() => setCourtEditor({ court: null })}>
                    <Plus size={16} />
                    Thêm sân mới
                  </Button>
                )}
              </div>
            </div>
            <div className="venue-court-filters" aria-label="Bộ lọc sân thuộc cơ sở">
              <div className="venue-court-filter-title">
                <SlidersHorizontal size={15} aria-hidden="true" />
                Tìm sân trong cơ sở
              </div>
              <div className="venue-court-filter-grid">
                <div className="min-w-0 space-y-2">
                  <label
                    htmlFor="venue-court-search"
                    className="block text-xs font-semibold text-muted-foreground"
                  >
                    Tên sân
                  </label>
                  <div className="venue-court-search-field">
                    <Search className="venue-court-search-icon" aria-hidden="true" />
                    <Input
                      id="venue-court-search"
                      className="h-11 w-full pl-10"
                      placeholder="Nhập tên sân…"
                      maxLength={150}
                      value={courtFilters.keyword}
                      onChange={(event) => updateCourtFilter('keyword', event.target.value)}
                    />
                  </div>
                </div>
                <div className="min-w-0 space-y-2">
                  <span
                    className="block text-xs font-semibold text-muted-foreground"
                    aria-hidden="true"
                  >
                    Môn thể thao
                  </span>
                  <SearchableSelect
                    compact
                    hideLabel
                    label="Lọc môn thể thao của sân"
                    value={courtFilters.sportId}
                    onChange={(value) => updateCourtFilter('sportId', value)}
                    options={[
                      { value: '', label: 'Tất cả môn thể thao' },
                      ...sortSportOptions(filterSports).map((sport) => ({ value: sport.id, label: sport.name })),
                    ]}
                  />
                </div>
                <div className="min-w-0 space-y-2">
                  <span
                    className="block text-xs font-semibold text-muted-foreground"
                    aria-hidden="true"
                  >
                    Trạng thái
                  </span>
                  <SearchableSelect
                    compact
                    hideLabel
                    label="Lọc trạng thái sân"
                    value={courtFilters.status}
                    onChange={(value) => updateCourtFilter('status', value)}
                    options={[
                      { value: '', label: 'Tất cả trạng thái' },
                      { value: 'AVAILABLE', label: 'Hoạt động' },
                      { value: 'MAINTENANCE', label: 'Bảo trì' },
                      { value: 'UNAVAILABLE', label: 'Tạm ngưng hoạt động' },
                      { value: 'INACTIVE', label: 'Tạm ngưng' },
                    ]}
                  />
                </div>
              </div>
              <div className="venue-court-filter-summary">
                <span>
                  {courtsLoading ? 'Đang tìm sân…' : `${courts.totalElements} sân phù hợp`}
                </span>
                {Object.values(courtFilters).some(Boolean) && (
                  <button
                    type="button"
                    onClick={() => {
                      setPage(0);
                      setCourtFilters({ keyword: '', sportId: '', status: '' });
                    }}
                  >
                    Xóa bộ lọc
                  </button>
                )}
              </div>
              {sportsError && (
                <p className="text-xs text-destructive" role="alert">
                  {sportsError}
                </p>
              )}
            </div>
            {courtsLoading ? (
              <p className="venue-empty" role="status">
                Đang tải sân...
              </p>
            ) : courtError ? (
              <SweetNotice>
                {courtError}{' '}
                <button onClick={refresh} className="underline">
                  Thử lại
                </button>
              </SweetNotice>
            ) : !courts.content.length ? (
              <p className="venue-empty">
                {Object.values(courtFilters).some(Boolean)
                  ? 'Không có sân phù hợp. Hãy thay đổi hoặc xóa bộ lọc.'
                  : 'Cơ sở chưa có sân.'}
              </p>
            ) : (
              <div className="venue-table-wrap">
                <table className="venue-table">
                  <thead>
                    <tr>
                      <th>Tên sân</th>
                      <th>Môn</th>
                      <th className="text-right">Giá thường / 30 phút</th>
                      <th className="text-right">Giá cao điểm / 30 phút</th>
                      <th>Trạng thái</th>
                      <th className="text-right">Thao tác</th>
                    </tr>
                  </thead>
                  <tbody>
                    {courts.content.map((court) => (
                      <tr key={court.id}>
                        <td>
                          <div className="venue-court-name">
                            <div className="venue-court-thumb">
                              <VenueImage
                                src={court.imageUrl || venue.imageUrl}
                                name={court.name}
                              />
                            </div>
                            <div>
                              {court.name}
                              <p className="text-[10px] text-muted-foreground">
                                {[
                                  court.courtType,
                                  court.capacity ? `${court.capacity} người` : null,
                                ]
                                  .filter(Boolean)
                                  .join(' · ')}
                              </p>
                            </div>
                          </div>
                        </td>
                        <td>{court.sportName}</td>
                        <td className="text-right font-mono text-xs">
                          <CourtPriceSummary
                            prices={pricesByCourt[court.id]}
                            court={court}
                            kind="normal"
                          />
                        </td>
                        <td className="text-right font-mono text-xs">
                          <CourtPriceSummary
                            prices={pricesByCourt[court.id]}
                            court={court}
                            kind="peak"
                          />
                          <small className="block text-muted-foreground">
                            {court.peakStartTime?.slice(0, 5) || '17:00'}–
                            {court.peakEndTime?.slice(0, 5) || '21:00'}
                          </small>
                        </td>
                        <td>
                          <VenueStatus status={court.status} />
                        </td>
                        <td>
                          <div className="venue-court-actions">
                            {canManage && (
                              <button
                                className="venue-icon-button text-primary"
                                title="Cấu hình lịch và bảng giá"
                                aria-label={`Cấu hình lịch ${court.name}`}
                                onClick={() => setConfiguration(court)}
                              >
                                <CalendarDays />
                              </button>
                            )}
                            {allowed && canManage ? (
                              <button
                                className="venue-icon-button"
                                title="Sửa sân"
                                aria-label={`Sửa sân ${court.name}`}
                                onClick={() => setCourtEditor({ court })}
                              >
                                <Pencil />
                              </button>
                            ) : (
                              <CourtStatusEditor
                                court={court}
                                venueActive={venue.status === 'ACTIVE'}
                                onSaved={() => {
                                  if (
                                    courtFilters.status &&
                                    courts.content.length === 1 &&
                                    page > 0
                                  )
                                    setPage(page - 1);
                                  setCourtRevision((value) => value + 1);
                                }}
                              />
                            )}
                            <CourtDeleteButton
                              iconOnly
                              venue={venue}
                              court={court}
                              onDeleted={() => {
                                if (courts.content.length === 1 && page > 0) setPage(page - 1);
                                refresh();
                              }}
                            />
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            <div className="mt-4">
              <VenuePagination
                page={page}
                totalPages={courts.totalPages}
                loading={courtsLoading}
                onChange={setPage}
              />
            </div>
          </>
        )}
        {tab === 'prices' && (
          <>
            <div className="venue-section-heading">
              <div>
                <h2>Bảng giá theo khung giờ</h2>
                <p>Cấu hình khung giờ và bảng giá áp dụng cho từng sân.</p>
              </div>
              <Button
                variant="outline"
                nativeButton={false}
                render={<Link to={`/admin/schedule?venueId=${venue.id}`} />}
              >
                <Clock size={14} />
                Quản lý khung giờ
              </Button>
            </div>
            {courtsLoading ? (
              <p className="venue-empty" role="status">
                Đang tải danh sách sân...
              </p>
            ) : courtError ? (
              <SweetNotice>
                {courtError}{' '}
                <button onClick={refresh} className="underline">
                  Thử lại
                </button>
              </SweetNotice>
            ) : !courts.content.length ? (
              <p className="venue-empty">Cơ sở chưa có sân.</p>
            ) : (
              <div className="venue-table-wrap">
                <table className="venue-table">
                  <thead>
                    <tr>
                      <th>Sân</th>
                      <th>Khung giờ</th>
                      <th>Ngày áp dụng</th>
                      <th>Hiệu lực</th>
                      <th className="text-right">Giá</th>
                      <th>Trạng thái</th>
                      <th>Thao tác</th>
                    </tr>
                  </thead>
                  <tbody>
                    {courts.content.flatMap((court) => {
                      const list = pricesByCourt[court.id];
                      if (list?.error)
                        return [
                          <tr key={`${court.id}-price-error`}>
                            <td>{court.name}</td>
                            <td colSpan="6">
                              <SweetNotice>{list.error}</SweetNotice>
                            </td>
                          </tr>,
                        ];
                      if (!list)
                        return [
                          <tr key={`${court.id}-price-loading`}>
                            <td>{court.name}</td>
                            <td colSpan="6">Đang tải giá...</td>
                          </tr>,
                        ];
                      if (!list.length)
                        return [
                          <tr key={`${court.id}-price-empty`}>
                            <td>{court.name}</td>
                            <td colSpan="6" className="text-muted-foreground">
                              Chưa có giá được cấu hình.
                            </td>
                          </tr>,
                        ];
                      return list.map((price) => (
                        <tr key={`${court.id}-${price.id}`}>
                          <td>{court.name}</td>
                          <td>
                            {price.slotStartTime?.slice(0, 5) || '—'}–
                            {price.slotEndTime?.slice(0, 5) || '—'}
                          </td>
                          <td>
                            {price.dayOfWeek == null
                              ? 'Mọi ngày'
                              : weekdays[price.dayOfWeek - 1] || `Thứ ${price.dayOfWeek}`}
                          </td>
                          <td>
                            {price.effectiveFrom || 'Không giới hạn'}{" – "}
                            {price.effectiveTo || 'Không giới hạn'}
                          </td>
                          <td className="text-right font-mono">{venueMoney(price.price)}</td>
                          <td>
                            <VenueStatus status={price.status} />
                          </td>
                          <td>
                            {canManage && (
                              <button
                                className="venue-icon-button text-primary"
                                title="Cấu hình lịch và bảng giá"
                                aria-label={`Cấu hình giá ${court.name}`}
                                onClick={() => setConfiguration(court)}
                              >
                                <CalendarDays />
                              </button>
                            )}
                          </td>
                        </tr>
                      ));
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </>
        )}
        {tab === 'staff' && (
          <VenueStaffManager
            venueId={venue.id}
            canManage={canManageStaff}
            venueActive={venue.status === 'ACTIVE'}
          />
        )}
        {tab === 'operations' && (
          <div className="space-y-4">
            {canCheckIn && (
              <VenueCheckIn key={venue.id} venueId={venue.id} onAccessRevoked={hideAttendance} />
            )}
            {canViewCourts && (
              <CourtOperations venueId={venue.id} venueName={venue.name} canView={canViewCourts} />
            )}
          </div>
        )}
        {tab === 'facilities' && (
          <div className="venue-table-wrap venue-detail-panel venue-facility-panel">
            <div className="venue-section-heading">
              <div>
                <h2>
                  Tiện ích cơ sở ({facilities.length}/{facilityOptions.length} đang bật)
                </h2>
                <p>Bật hoặc tắt các tiện ích có sẵn tại cơ sở.</p>
              </div>
              {canEditFacilities && (
                <div className="venue-facility-bulk-actions">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    disabled={facilitySaving}
                    onClick={() => toggleAllFacilities(true)}
                  >
                    Bật tất cả
                  </Button>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    disabled={facilitySaving}
                    onClick={() => toggleAllFacilities(false)}
                  >
                    Tắt tất cả
                  </Button>
                </div>
              )}
            </div>
            {facilityError && <SweetNotice>{facilityError}</SweetNotice>}
            <div className="venue-facility-options" aria-label="Danh mục tiện ích">
              {facilityOptions.map((name) => {
                const enabled = facilities.includes(name);
                return (
                  <button
                    key={name}
                    type="button"
                    className={`venue-facility-option${enabled ? ' is-enabled' : ''}`}
                    aria-pressed={enabled}
                    disabled={!canEditFacilities || facilitySaving}
                    onClick={() => toggleFacility(name)}
                  >
                    <span className="venue-facility-indicator" aria-hidden="true">
                      {enabled ? '✓' : ''}
                    </span>
                    <span>{name}</span>
                    <span className="venue-facility-state">
                      {enabled ? 'Đang bật' : 'Đang tắt'}
                    </span>
                  </button>
                );
              })}
            </div>
            {canEditFacilities && (
              <div className="mt-4">
                <CrudFormDialog
                  title="Thêm tiện ích"
                  busy={facilitySaving}
                  error={facilityError}
                  className="venue-facility-form"
                  onSubmit={(event) => {
                    event.preventDefault();
                    addFacility();
                  }}
                >
                  <input
                    aria-label="Tên tiện ích khác"
                    maxLength={100}
                    value={facilityInput}
                    disabled={facilitySaving}
                    onChange={(event) => setFacilityInput(event.target.value)}
                    placeholder="Thêm tiện ích khác"
                  />
                  <Button type="submit" disabled={facilitySaving || !facilityInput.trim()}>
                    {facilitySaving ? 'Đang lưu...' : 'Thêm tiện ích'}
                  </Button>
                </CrudFormDialog>
              </div>
            )}
          </div>
        )}
        {tab === 'reviews' && (
          <VenueReviews key={venue.id} venueId={venue.id} scope={isAdmin ? 'admin' : 'owner'} />
        )}
      </section>
      {editing && canEdit && (
        <VenueEditor
          venue={venue}
          onClose={() => setEditing(false)}
          onSaved={(saved) => {
            setVenue(saved);
            setEditing(false);
          }}
        />
      )}
      {courtEditor && canViewCourts && allowed && canManage && (
        <CourtEditor
          venueId={venue.id}
          court={courtEditor.court}
          onClose={() => setCourtEditor(null)}
          onSaved={() => {
            setCourtEditor(null);
            refresh();
          }}
        />
      )}
      {configuration && canViewCourts && canManage && (
        <CourtConfigurationDialog
          court={configuration}
          onClose={() => {
            setConfiguration(null);
            refresh();
          }}
          onSaved={() => setCourtRevision((value) => value + 1)}
        />
      )}
    </div>
  );
}
