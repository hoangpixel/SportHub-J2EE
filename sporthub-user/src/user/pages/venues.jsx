import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useNearby, distanceKm, distanceLabel } from '@/services/nearby';
import { fetchVenueMapPages } from '@/services/venue-map-api.mjs';
import { Link, useSearchParams } from 'react-router-dom';
import { useEffect, useState } from 'react';
import {
  ArrowRight,
  ChevronDown,
  MapPin,
  Navigation,
  Search,
  SlidersHorizontal,
} from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Button, buttonVariants } from '@/components/ui/button';
import AddressFilters from '@/components/shared/AddressFilters';
import { getVenues, venueError } from '@/services/venueService';
import { VenueAreaMapResource } from '@/user/components/venue-area-map-resource';
import { getSports } from '@/services/sportService';
import { cleanVenueDescription } from '@/services/venue-facilities.mjs';
import VenueRating from '@/components/shared/venue-rating';
import { SportImage } from '@/components/shared/sport-image';

const sportNames = {
  football: 'Bóng đá',
  badminton: 'Cầu lông',
  pickleball: 'Pickleball',
  tennis: 'Tennis',
  basketball: 'Bóng rổ',
};

export default function UserVenuesPage() {
  const [params] = useSearchParams();
  const nearby = useNearby();
  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [city, setCity] = useState(() => params.get('city') || 'all');
  const [district, setDistrict] = useState(() => params.get('district') || 'all');
  const [ward, setWard] = useState(() => params.get('ward') || 'all');
  const [sportId, setSportId] = useState(() =>
    /^\d+$/.test(params.get('sport') || '') ? params.get('sport') : '',
  );
  const [sports, setSports] = useState([]);
  const [sportError, setSportError] = useState('');
  const [sort, setSort] = useState('name:asc');
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [page, setPage] = useState(0);
  const [result, setResult] = useState({ content: [], totalElements: 0, totalPages: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    let active = true;
    setSportError('');
    getSports('', 0, 100)
      .then(({ data }) => {
        if (!active) return;
        const items = data.content ?? data;
        setSports(items);
        const requestedName = sportNames[params.get('sport')];
        if (requestedName) {
          const selected = items.find(
            (sport) => sport.name.toLocaleLowerCase('vi') === requestedName.toLocaleLowerCase('vi'),
          );
          if (selected) {
            setSportId(String(selected.id));
            setPage(0);
          }
        }
      })
      .catch(() => {
        if (active) setSportError('Không tải được bộ lọc môn thể thao.');
      });
    return () => {
      active = false;
    };
  }, [revision]);

  useEffect(() => {
    const timer = setTimeout(() => {
      setKeyword(search.trim());
      setPage(0);
    }, 300);
    return () => clearTimeout(timer);
  }, [search]);

  const queryPage = nearby.position ? 0 : page;
  useEffect(() => {
    const controller = new AbortController();
    const [sortBy, direction] = sort.split(':');
    setLoading(true);
    setError('');
    const filters = {
      keyword,
      city: city === 'all' ? undefined : city,
      district: district === 'all' ? undefined : district,
      ward: ward === 'all' ? undefined : ward,
      sportId: sportId || undefined,
      status: 'ACTIVE',
      page: queryPage,
      size: 12,
      sortBy,
      direction,
    };
    (async () => {
      if (!nearby.position) return (await getVenues(filters, controller.signal)).data;
      const rows = await fetchVenueMapPages(getVenues, filters, controller.signal);
      const enriched = rows.map((row) => ({
        ...row,
        nearbyDistance: distanceKm(nearby.position, row),
      }));
      const ordered = enriched
        .map((row, index) => ({ row, index }))
        .sort(
          (a, b) =>
            (a.row.nearbyDistance ?? Infinity) - (b.row.nearbyDistance ?? Infinity) ||
            a.index - b.index,
        )
        .map((item) => item.row);
      return {
        content: ordered,
        totalElements: ordered.length,
        totalPages: Math.ceil(ordered.length / 12),
      };
    })()
      .then((data) => {
        if (!controller.signal.aborted) setResult(data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(venueError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [keyword, city, district, ward, sportId, sort, queryPage, revision, nearby.position]);

  const changeFilter = (setter) => (value) => {
    setter(value);
    setPage(0);
  };
  const reset = () => {
    nearby.toggle(false);
    setSort('name:asc');
    setSearch('');
    setKeyword('');
    setCity('all');
    setDistrict('all');
    setWard('all');
    setSportId('');
    setPage(0);
  };
  const visibleResult = nearby.position
    ? { ...result, content: result.content.slice(page * 12, (page + 1) * 12) }
    : result;
  return (
    <div className="mx-auto max-w-7xl space-y-5 px-4 py-6 sm:px-6 sm:py-8">
      <div className="flex flex-wrap items-center gap-3 rounded-2xl border bg-card p-3 sm:p-4">
        <div className="relative min-w-0 flex-1 basis-60">
          <Search
            aria-hidden="true"
            size={18}
            className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-muted-foreground"
          />
          <Input
            aria-label="Tìm cơ sở"
            placeholder="Tên hoặc địa chỉ cơ sở…"
            className="h-11 bg-background pl-10"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
          />
        </div>
      </div>
      <div className="grid items-start gap-5 lg:grid-cols-[250px_minmax(0,1fr)]">
        <Card className="min-w-0">
          <CardContent className="space-y-4 px-4">
            <div className="flex items-center justify-between gap-2">
              <h2 className="hidden items-center gap-2 font-bold lg:flex">
                <SlidersHorizontal size={17} className="text-primary" />
                Bộ lọc
              </h2>
              <button
                type="button"
                className="flex min-h-10 items-center gap-2 rounded-lg font-bold lg:hidden"
                aria-expanded={filtersOpen}
                aria-controls="venue-search-filters"
                onClick={() => setFiltersOpen((value) => !value)}
              >
                <SlidersHorizontal size={17} className="text-primary" />
                Bộ lọc
                <ChevronDown
                  size={16}
                  className={filtersOpen ? 'rotate-180' : ''}
                  aria-hidden="true"
                />
              </button>
              <Button variant="ghost" size="sm" onClick={reset}>
                Xóa lọc
              </Button>
            </div>
            <div
              id="venue-search-filters"
              className={filtersOpen ? 'space-y-4' : 'hidden space-y-4 lg:block'}
            >
              <AddressFilters
                controlClassName="h-10 w-full bg-background"
                city={city}
                district={district}
                ward={ward}
                onCityChange={(value) => {
                  setCity(value);
                  setDistrict('all');
                  setWard('all');
                  setPage(0);
                }}
                onDistrictChange={(value) => {
                  setDistrict(value);
                  setWard('all');
                  setPage(0);
                }}
                onWardChange={changeFilter(setWard)}
              />
              <label className="block space-y-1 text-sm">
                <span>Môn thể thao</span>
                <NativeSearchableSelect
                  className="h-10 w-full rounded-md border bg-background px-2"
                  value={sportId}
                  onChange={(event) => changeFilter(setSportId)(event.target.value)}
                >
                  <option value="">Tất cả môn</option>
                  {sortSportOptions(sports).map((sport) => (
                    <option key={sport.id} value={sport.id}>
                      {sport.name}
                    </option>
                  ))}
                </NativeSearchableSelect>
              </label>
              {sportError && (
                <p role="alert" className="text-xs text-destructive">
                  {sportError}
                </p>
              )}
              <label className="block space-y-1 text-sm">
                <span>Sắp xếp</span>
                <NativeSearchableSelect
                  className="h-10 w-full rounded-md border bg-background px-2"
                  disabled={Boolean(nearby.position)}
                  value={sort}
                  onChange={(event) => changeFilter(setSort)(event.target.value)}
                >
                  <option value="name:asc">Tên A–Z</option>
                  <option value="name:desc">Tên Z–A</option>
                  <option value="id:desc">Mới nhất</option>
                </NativeSearchableSelect>
              </label>
              <div className="space-y-3 border-t pt-4">
                <label className="flex items-center gap-2 rounded-xl border bg-muted/40 p-3 text-sm font-medium">
                  <input
                    type="checkbox"
                    className="size-4 accent-primary"
                    checked={nearby.enabled}
                    onChange={(event) => {
                      setPage(0);
                      nearby.toggle(event.target.checked);
                    }}
                  />
                  Gần bạn
                </label>
                {nearby.loading && (
                  <p role="status" className="text-xs text-muted-foreground">
                    Đang xin quyền và lấy vị trí…
                  </p>
                )}
                {nearby.error && (
                  <p role="alert" className="text-xs text-destructive">
                    {nearby.error}
                  </p>
                )}
                {nearby.position && (
                  <p className="text-xs text-muted-foreground">
                    Gần nhất lên đầu theo đường thẳng. Nơi chưa có tọa độ xếp cuối. Vị trí chỉ dùng
                    trong phiên trang này.
                  </p>
                )}
              </div>
            </div>
          </CardContent>
        </Card>
        <section className="min-w-0 space-y-4" aria-label="Kết quả tìm sân" aria-busy={loading}>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h1 className="text-xl font-extrabold">Danh sách cơ sở</h1>
            {!loading && !error && (
              <span className="rounded-full bg-accent px-3 py-1 text-xs font-semibold text-primary">
                {result.totalElements} cơ sở phù hợp
              </span>
            )}
          </div>
          <div className="rounded-2xl border bg-card p-3 sm:p-4">
            <VenueAreaMapResource
              userPosition={nearby.position}
              sportId={sportId}
              revision={revision}
              area={{ city, district, ward }}
            />
          </div>
          {loading ? (
            <p
              role="status"
              className="rounded-2xl border bg-card p-6 text-sm text-muted-foreground"
            >
              Đang tìm cơ sở phù hợp…
            </p>
          ) : error ? (
            <div className="space-y-3 rounded-2xl border bg-card p-5">
              <p role="alert" className="text-sm text-destructive">
                {error}
              </p>
              <Button onClick={() => setRevision((value) => value + 1)}>Thử lại</Button>
            </div>
          ) : !visibleResult.content.length ? (
            <div className="space-y-3 rounded-2xl border border-dashed bg-card p-7 text-center">
              <p className="font-semibold">Chưa tìm thấy cơ sở phù hợp</p>
              <p className="text-sm text-muted-foreground">
                Thử đổi môn, khu vực hoặc từ khóa tìm kiếm.
              </p>
              <Button variant="outline" onClick={reset}>
                Xóa bộ lọc
              </Button>
            </div>
          ) : (
            <>
              <div
                data-venue-result-grid
                className="grid auto-rows-fr gap-4 sm:grid-cols-2 xl:grid-cols-3"
              >
                {visibleResult.content.map((venue) => {
                  const href = '/venues/' + venue.id;
                  const address = [venue.address, venue.ward, venue.district, venue.city]
                    .filter(Boolean)
                    .join(', ');
                  const description = cleanVenueDescription(venue.description);
                  return (
                    <Card
                      key={venue.id}
                      data-venue-result-card
                      className="group h-full min-w-0 gap-0 overflow-hidden rounded-2xl py-0 transition-shadow hover:shadow-md"
                    >
                      <Link
                        to={href}
                        aria-label={'Xem ' + venue.name}
                        className="relative block aspect-[16/10] shrink-0 overflow-hidden bg-muted focus-visible:outline-2 focus-visible:-outline-offset-4 focus-visible:outline-ring"
                      >
                        <SportImage
                          src={venue.imageUrl}
                          alt={venue.name}
                          className="size-full object-cover motion-safe:transition-transform motion-safe:duration-300 motion-safe:group-hover:scale-105"
                        />
                      </Link>
                      <CardContent className="flex min-w-0 flex-1 flex-col gap-2.5 p-4">
                        <h3
                          className="line-clamp-2 text-lg font-extrabold [overflow-wrap:anywhere]"
                          title={venue.name}
                        >
                          <Link to={href} className="hover:text-primary">
                            {venue.name}
                          </Link>
                        </h3>
                        <VenueRating
                          averageRating={venue.averageRating}
                          reviewCount={venue.reviewCount ?? venue.publicReviewCount}
                        />
                        <p className="flex gap-2 text-sm text-muted-foreground">
                          <MapPin className="mt-0.5 size-4 shrink-0 text-primary" />
                          <span className="line-clamp-2 [overflow-wrap:anywhere]">
                            {address || 'Chưa cập nhật địa chỉ'}
                          </span>
                        </p>
                        {nearby.position &&
                          (venue.nearbyDistance == null ? (
                            <p className="text-xs text-muted-foreground">{distanceLabel(null)}</p>
                          ) : (
                            <p className="inline-flex items-center gap-1.5 self-start rounded-full bg-brand-lime px-3 py-1 text-sm font-bold tabular-nums text-brand-forest">
                              <Navigation aria-hidden="true" className="size-4 shrink-0" />
                              {distanceLabel(venue.nearbyDistance)}
                            </p>
                          ))}
                        {description && (
                          <p className="line-clamp-2 text-sm text-muted-foreground [overflow-wrap:anywhere]">
                            {description}
                          </p>
                        )}
                        <div className="mt-auto space-y-3 border-t pt-3">
                          <Link
                            className={buttonVariants({
                              variant: 'outline',
                              className: 'h-10 w-full justify-between px-3',
                            })}
                            to={href}
                          >
                            Xem sân và lịch
                            <ArrowRight size={16} aria-hidden="true" />
                          </Link>
                        </div>
                      </CardContent>
                    </Card>
                  );
                })}
              </div>
              {result.totalPages > 1 && (
                <nav
                  className="flex items-center justify-center gap-3"
                  aria-label="Phân trang kết quả"
                >
                  <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>
                    Trước
                  </Button>
                  <span className="text-sm tabular-nums">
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
            </>
          )}
        </section>
      </div>
    </div>
  );
}
