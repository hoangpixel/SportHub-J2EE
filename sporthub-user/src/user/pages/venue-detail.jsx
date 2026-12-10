import VenueLocation from '@/user/components/venue-location';
import SweetNotice from '@/components/shared/sweet-notice';
import { Link, useParams } from 'react-router-dom';
import { useEffect, useState } from 'react';
import { AlertCircle, Check, ChevronRight, Clock, Phone } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { getVenue, venueError } from '@/services/venueService';
import { courtError, getCourts, getCourtPrices } from '@/services/courtService';
import {
  cleanVenueDescription,
  facilityNamesFromDescription,
} from '@/services/venue-facilities.mjs';
import { SportImage } from '@/components/shared/sport-image';
import { minimumCourtPrice } from '@/user/components/venue-detail-view.mjs';
import CourtReviews from '@/components/shared/court-reviews';
import VenueRating from '@/components/shared/venue-rating';
import { reviewApi } from '@/services/reviewService';
import './venue-detail.css';

function VenueCourtReviews({ venueId }) {
  const [state, setState] = useState({ courts: [], loading: true });
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setState({ courts: [], loading: true });
    async function load() {
      const courts = [];
      let page = 0;
      let result;
      do {
        controller.signal.throwIfAborted();
        result = await reviewApi.courts(
          { venueId, sortBy: 'name', direction: 'asc', size: 100, page: page++ },
          controller.signal,
        );
        courts.push(...result.content);
      } while (page < result.totalPages);
      return courts;
    }
    load()
      .then((courts) => {
        if (!controller.signal.aborted) setState({ courts });
      })
      .catch((error) => {
        if (!controller.signal.aborted) setState({ courts: [], error: courtError(error) });
      });
    return () => controller.abort();
  }, [venueId, revision]);
  return <CourtReviews {...state} onRetry={() => setRevision((value) => value + 1)} />;
}

function VenueCourtPrice({ court }) {
  const [prices, setPrices] = useState(null);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setPrices(null);
    setError('');
    getCourtPrices(court.id, controller.signal)
      .then(({ data }) => {
        if (!controller.signal.aborted) setPrices(data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(courtError(failure));
      });
    return () => controller.abort();
  }, [court.id, revision]);
  if (error)
    return (
      <SweetNotice>
        {error}{' '}
        <button
          type="button"
          className="underline"
          onClick={() => setRevision((value) => value + 1)}
        >
          Thử lại
        </button>
      </SweetNotice>
    );
  if (!prices)
    return (
      <span role="status" className="text-xs text-muted-foreground">
        Đang tải giá...
      </span>
    );
  const minimum = minimumCourtPrice(prices, court);
  if (!minimum && court.peakPricePerHour != null && court.pricePerHour != null) {
    return (
      <span className="text-xs text-muted-foreground">
        <strong className="font-mono text-sm text-foreground">
          {Number(court.pricePerHour).toLocaleString('vi-VN')}đ
        </strong>
        /giờ thường
        <span className="block">
          {Number(court.peakPricePerHour).toLocaleString('vi-VN')}đ/giờ cao điểm
        </span>
      </span>
    );
  }
  if (!minimum) return <span className="text-xs text-muted-foreground">Chưa có bảng giá</span>;
  return (
    <span className="text-xs text-muted-foreground">
      {"Từ "}
      <strong className="font-mono text-sm text-foreground">
        {minimum.min.toLocaleString('vi-VN')}đ
      </strong>
      <span className="block text-[10px]">/{minimum.duration} phút</span>
    </span>
  );
}

export default function UserVenueDetailPage() {
  const { id } = useParams();
  const [venue, setVenue] = useState(null);
  const [result, setResult] = useState({ content: [], totalPages: 0 });
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    setPage(0);
  }, [id]);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    Promise.all([
      getVenue(id, controller.signal),
      getCourts(
        { venueId: id, status: 'AVAILABLE', activeSportOnly: true, page, size: 12, sortBy: 'name', direction: 'asc' },
        controller.signal,
      ),
    ])
      .then(([venueResult, courtResult]) => {
        if (!controller.signal.aborted) {
          setVenue(venueResult.data);
          setResult(courtResult.data);
        }
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(venueError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [id, page, revision]);

  if (loading)
    return (
      <div role="status" className="py-20 text-center">
        <span className="mb-4 inline-block size-8 animate-spin rounded-full border-2 border-foreground border-t-transparent" />
        <p className="text-sm text-muted-foreground">Đang tải dữ liệu cơ sở thể thao...</p>
      </div>
    );
  if (error || !venue)
    return (
      <SweetNotice>
        <AlertCircle className="mx-auto size-10 text-muted-foreground" />
        <h1 className="text-xl font-bold">{error || 'Không tìm thấy cơ sở'}</h1>
        <div className="flex flex-wrap justify-center gap-3">
          <Button variant="outline" onClick={() => setRevision((value) => value + 1)}>
            Thử lại
          </Button>
          <Link className="rounded-lg border px-4 py-2 text-sm" to="/venues">
            Quay lại danh sách cơ sở
          </Link>
        </div>
      </SweetNotice>
    );
  const description = cleanVenueDescription(venue.description);
  const facilities = facilityNamesFromDescription(venue.description);

  return (
    <div className="user-venue-detail">
      <nav
        className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground"
        aria-label="Đường dẫn"
      >
        <Link to="/" className="hover:text-foreground">
          Khám phá
        </Link>
        <ChevronRight size={12} />
        <Link to="/venues" className="hover:text-foreground">
          Danh sách cơ sở
        </Link>
        <ChevronRight size={12} />
        <span className="font-semibold text-foreground">{venue.name}</span>
      </nav>
      <header className="space-y-1.5">
        <h1 className="text-3xl font-extrabold tracking-tight text-foreground">{venue.name}</h1>
        <VenueRating
          averageRating={venue.averageRating}
          reviewCount={venue.reviewCount ?? venue.publicReviewCount}
        />
        <p className="max-w-2xl whitespace-pre-line break-words text-xs text-muted-foreground">
          {description || 'Chưa có mô tả cơ sở.'}
        </p>
      </header>
      <div className="user-venue-gallery">
        <div className="user-venue-image">
          <SportImage src={venue.imageUrl} alt={venue.name} className="size-full object-cover" />
          <span className="user-venue-tagline">PLAY MOVE BELONG</span>
        </div>
        <aside className="user-venue-sidebar" aria-label="Thông tin và tiện ích cơ sở">
          <Card className="user-venue-card">
            <CardContent className="user-venue-info">
              <VenueLocation key={venue.id} venue={venue} />
              <div>
                <h2 className="user-venue-label">Giờ mở cửa</h2>
                <p>
                  <Clock size={16} />
                  {venue.openTime && venue.closeTime
                    ? venue.openTime.slice(0, 5) + ' – ' + venue.closeTime.slice(0, 5)
                    : 'Chưa cập nhật'}
                </p>
              </div>
              <div>
                <h2 className="user-venue-label">Điện thoại</h2>
                <p className="font-mono">
                  <Phone size={16} />
                  {venue.phone ? (
                    <a href={'tel:' + venue.phone} className="font-semibold hover:underline">
                      {venue.phone}
                    </a>
                  ) : (
                    'Chưa cập nhật'
                  )}
                </p>
              </div>
            </CardContent>
          </Card>
          <Card className="user-venue-card">
            <CardContent className="user-venue-facilities space-y-2">
              <h2 className="user-venue-label">Tiện ích cơ sở</h2>
              <div className="flex flex-wrap gap-1.5">
                {facilities.length ? (
                  facilities.map((name, index) => (
                    <span key={index} className="user-venue-facility">
                      <Check size={12} />
                      {name}
                    </span>
                  ))
                ) : (
                  <p className="text-[11px] italic text-muted-foreground">
                    Chưa có tiện ích nào được bật cho cơ sở này.
                  </p>
                )}
              </div>
            </CardContent>
          </Card>
        </aside>
      </div>
      <section className="user-venue-courts" aria-labelledby="venue-courts-title">
        <div className="flex items-center justify-between gap-3">
          <h2 id="venue-courts-title" className="text-xl font-bold tracking-tight">
            Các sân tại cơ sở
          </h2>
          <span className="font-mono text-xs text-muted-foreground">
            {result.totalElements ?? result.content.length} sân có sẵn
          </span>
        </div>
        {!result.content.length ? (
          <p className="rounded-2xl border border-dashed p-8 text-center text-sm text-muted-foreground">
            Cơ sở này hiện chưa có sân nào khả dụng. Vui lòng quay lại sau!
          </p>
        ) : (
          <div className="user-venue-court-grid">
            {result.content.map((court) => (
              <Card key={court.id} className="user-venue-card user-venue-court-card">
                <div className="user-venue-court-image">
                  <SportImage
                    src={court.imageUrl || venue.imageUrl}
                    alt={court.name}
                    className="size-full object-cover"
                  />
                </div>
                <CardContent className="user-venue-court-body">
                  <div>
                    <h3 className="truncate text-base font-bold">{court.name}</h3>
                    <p className="mt-1 flex flex-wrap gap-x-2 gap-y-1 text-xs text-muted-foreground">
                      <span>{court.sportName || 'Thể thao'}</span>
                      <span>• {court.courtType || 'Chưa có loại sân'}</span>
                      <span>
                        • {court.capacity ? court.capacity + ' người' : 'Chưa cập nhật sức chứa'}
                      </span>
                    </p>
                  </div>
                  <div className="user-venue-court-actions">
                    <VenueCourtPrice court={court} />
                    <Link className="user-venue-court-link" to={'/court-booking/' + court.id}>
                      Xem lịch trống
                    </Link>
                  </div>
                </CardContent>
              </Card>
            ))}
          </div>
        )}
        {result.totalPages > 1 && (
          <nav aria-label="Phân trang sân" className="flex items-center justify-center gap-3">
            <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>
              Trước
            </Button>
            <span>
              {page + 1}/{result.totalPages}
            </span>
            <Button
              variant="outline"
              disabled={page + 1 >= result.totalPages}
              onClick={() => setPage(page + 1)}
            >
              Sau
            </Button>
          </nav>
        )}
      </section>
      <VenueCourtReviews key={id} venueId={id} />
    </div>
  );
}
