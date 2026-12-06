import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import BatchImportExportButton from '@/components/batch/BatchImportExportButton';
import SweetNotice from '@/components/shared/sweet-notice';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Clock, MapPin, Plus, Eye, Pencil, LandPlot } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { PageHeader } from '@/components/shared';
import { hasPermission, hasRole, canManageVenue } from '@/services/authz';
import { getManagementVenues, venueError } from '@/services/venueService';
import { getSports } from '@/services/sportService';
import VenueEditor from '@/admin/components/venue-editor';
import VenueDeleteButton from '@/admin/components/venue-delete-button';
import {
  VenueImage,
  VenueStatus,
  VenuePagination,
  venueAddress,
} from '@/admin/components/venue-ui';
import VenueRating from '@/components/shared/venue-rating';

function VenueCard({ venue, onEdit, onDeleted }) {
  const { allowed } = useOwnerOperations();
  const canEdit = allowed && canManageVenue(venue, 'UPDATE_OWN_VENUE');
  return (
    <article className="venue-card">
      <Link to={`/admin/venues/${venue.id}`} className="venue-card-cover">
        <VenueImage src={venue.imageUrl} name={venue.name} />
        <VenueStatus status={venue.status} />
      </Link>
      <div className="venue-card-body">
        <Link to={`/admin/venues/${venue.id}`} className="venue-card-name">
          {venue.name}
        </Link>
        <p className="venue-card-location">
          <MapPin />
          {venueAddress(venue) || 'Chưa cập nhật địa chỉ'}
        </p>
        <div className="venue-card-meta">
          <span>
            <Clock />
            {venue.openTime?.slice(0, 5) || '—'} – {venue.closeTime?.slice(0, 5) || '—'}
          </span>
          <span>
            <LandPlot className="text-primary" />
            {venue.totalCourts == null ? 'Chưa tải số sân' : `${venue.totalCourts} sân`}
          </span>
        </div>
        <div className="venue-card-review">
          <VenueRating
            averageRating={venue.averageRating}
            reviewCount={venue.reviewCount ?? venue.publicReviewCount}
          />
        </div>
        {!canEdit && (
          <p className="mt-2 text-xs text-muted-foreground">
            {hasPermission('UPDATE_OWN_VENUE')
              ? allowed
                ? 'Bạn không phải chủ cơ sở này.'
                : 'Chưa đủ điều kiện vận hành theo hợp đồng.'
              : 'Tài khoản chưa có quyền chỉnh sửa cơ sở.'}
          </p>
        )}
      </div>
      <footer className="venue-card-footer">
        <Button
          size="sm"
          variant="outline"
          nativeButton={false}
          render={<Link to={`/admin/venues/${venue.id}`} />}
        >
          <Eye size={14} />
          Xem chi tiết
        </Button>
        {canEdit && (
          <button
            className="venue-icon-button"
            onClick={onEdit}
            aria-label={`Sửa cơ sở ${venue.name}`}
            title="Chỉnh sửa cơ sở"
          >
            <Pencil />
          </button>
        )}
        <VenueDeleteButton iconOnly venue={venue} onDeleted={onDeleted} />
      </footer>
    </article>
  );
}

export default function VenuesPage() {
  const { allowed } = useOwnerOperations();
  const [result, setResult] = useState({ content: [], totalElements: 0, totalPages: 0 });
  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [status, setStatus] = useState('all');
  const [sportId, setSportId] = useState('all');
  const [sports, setSports] = useState([]);
  const [sportError, setSportError] = useState('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const [editor, setEditor] = useState(null);

  useEffect(() => {
    const timer = setTimeout(() => {
      setKeyword(search.trim());
      setPage(0);
    }, 300);
    return () => clearTimeout(timer);
  }, [search]);

  useEffect(() => {
    let active = true;
    setSportError('');
    getSports('', 0, 100)
      .then(({ data }) => {
        if (active) setSports(data.content ?? data);
      })
      .catch(() => {
        if (active) setSportError('Không tải được bộ lọc môn thể thao.');
      });
    return () => {
      active = false;
    };
  }, [revision]);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getManagementVenues(
      {
        keyword,
        status: status === 'all' ? undefined : status,
        sportId: sportId === 'all' ? undefined : sportId,
        page,
        size: 12,
      },
      controller.signal,
    )
      .then(({ data }) => {
        if (!controller.signal.aborted) setResult(data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(venueError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [keyword, status, sportId, page, revision]);

  const refresh = () => setRevision((value) => value + 1);
  return (
    <div className="venue-module">
      <PageHeader
        title="Quản lý cơ sở thể thao"
        description="Danh sách các chi nhánh, cơ sở thể thao và cụm sân trực thuộc hệ thống."
      >
        {hasRole(['ADMIN', 'OWNER', 'STAFF']) && hasPermission('VIEW_VENUES') && (
          <BatchImportExportButton
            resource="VENUE"
            filters={{
              keyword,
              status: status === 'all' ? '' : status,
              sportId: sportId === 'all' ? '' : sportId,
            }}
            onImportComplete={refresh}
          />
        )}
        {hasPermission('CREATE_VENUE') && (
          <Button disabled={!allowed} onClick={() => setEditor({ venue: null })}>
            <Plus size={16} />
            Thêm cơ sở
          </Button>
        )}
      </PageHeader>
      <div className="venue-filterbar">
        <Input
          aria-label="Tìm cơ sở"
          placeholder="Tìm kiếm theo tên cơ sở, địa chỉ..."
          value={search}
          onChange={(event) => setSearch(event.target.value)}
        />
        <NativeSearchableSelect
          aria-label="Lọc môn thể thao"
          value={sportId}
          onChange={(event) => {
            setSportId(event.target.value);
            setPage(0);
          }}
        >
          <option value="all">Tất cả môn</option>
          {sortSportOptions(sports).map((sport) => (
            <option key={sport.id} value={sport.id}>
              {sport.name}
            </option>
          ))}
        </NativeSearchableSelect>
        <NativeSearchableSelect
          aria-label="Lọc trạng thái"
          value={status}
          onChange={(event) => {
            setStatus(event.target.value);
            setPage(0);
          }}
        >
          <option value="all">Tất cả trạng thái</option>
          <option value="ACTIVE">Hoạt động</option>
          <option value="INACTIVE">Tạm ngưng</option>
          <option value="PENDING">Chờ duyệt</option>
        </NativeSearchableSelect>
        <span className="venue-filter-count">
          {loading ? (
            'Đang tải...'
          ) : error ? (
            'Không tải được dữ liệu'
          ) : (
            <>
              Hiển thị <strong>{result.content.length}</strong> / {result.totalElements} cơ sở
            </>
          )}
        </span>
      </div>
      {sportError && (
        <SweetNotice>
          {sportError}{' '}
          <button className="underline" onClick={refresh}>
            Thử lại
          </button>
        </SweetNotice>
      )}
      {loading ? (
        <p className="venue-empty" role="status">
          Đang tải dữ liệu từ máy chủ...
        </p>
      ) : error ? (
        <SweetNotice>
          {error}{' '}
          <button onClick={refresh} className="underline">
            Thử lại
          </button>
        </SweetNotice>
      ) : (
        <>
          {!result.content.length && (
            <p className="venue-empty">Không tìm thấy cơ sở nào phù hợp.</p>
          )}
          <section className="venue-card-grid" aria-label="Danh sách cơ sở">
            {result.content.map((venue) => (
              <VenueCard
                key={venue.id}
                venue={venue}
                onEdit={() => setEditor({ venue })}
                onDeleted={() => {
                  if (result.content.length === 1 && page > 0) setPage(page - 1);
                  refresh();
                }}
              />
            ))}
          </section>
          <VenuePagination
            page={page}
            totalPages={result.totalPages}
            loading={loading}
            onChange={setPage}
          />
        </>
      )}
      {editor && (
        <VenueEditor
          venue={editor.venue}
          onClose={() => setEditor(null)}
          onSaved={() => {
            setEditor(null);
            refresh();
          }}
        />
      )}
    </div>
  );
}
