import { Link, useSearchParams } from 'react-router-dom';
import { useEffect, useState } from 'react';
import { MapPin } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Button } from '@/components/ui/button';
import AddressFilters from '@/components/shared/AddressFilters';
import { getVenues, venueError } from '@/services/venueService';
import { VenueAreaMapResource } from '@/user/components/venue-area-map-resource';
import { getSports } from '@/services/sportService';
import { getCourtCatalog } from '@/services/courtService';
import { cleanVenueDescription } from '@/services/venue-facilities.mjs';
import { SportImage } from '@/components/shared/sport-image';

const sportNames = { football: 'Bóng đá', badminton: 'Cầu lông', pickleball: 'Pickleball', tennis: 'Tennis', basketball: 'Bóng rổ' };

export default function UserVenuesPage() {
  const [params] = useSearchParams();
  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [city, setCity] = useState(() => params.get('city') || 'all');
  const [district, setDistrict] = useState(() => params.get('district') || 'all');
  const [ward, setWard] = useState(() => params.get('ward') || 'all');
  const [sportId, setSportId] = useState(() => /^\d+$/.test(params.get('sport') || '') ? params.get('sport') : '');
  const [sports, setSports] = useState([]);
  const [sportError, setSportError] = useState('');
  const [sort, setSort] = useState('name:asc');
  const [viewMode, setViewMode] = useState('venue');
  const emptyCourtFilters = { courtType: '', minCapacity: '', date: '', startTime: '', endTime: '', minPrice: '', maxPrice: '' };
  const [courtFilters, setCourtFilters] = useState(emptyCourtFilters);
  const [appliedCourtFilters, setAppliedCourtFilters] = useState(emptyCourtFilters);
  const [filterError, setFilterError] = useState('');
  const [page, setPage] = useState(0);
  const [result, setResult] = useState({ content: [], totalElements: 0, totalPages: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    let active = true;
    setSportError('');
    getSports('', 0, 100).then(({ data }) => {
      if (!active) return;
      const items = data.content ?? data;
      setSports(items);
      const requestedName = sportNames[params.get('sport')];
      if (requestedName) {
        const selected = items.find((sport) => sport.name.toLocaleLowerCase('vi') === requestedName.toLocaleLowerCase('vi'));
        if (selected) { setSportId(String(selected.id)); setPage(0); }
      }
    })
      .catch(() => { if (active) setSportError('Không tải được bộ lọc môn thể thao.'); });
    return () => { active = false; };
  }, [revision]);

  useEffect(() => {
    const timer = setTimeout(() => { setKeyword(search.trim()); setPage(0); }, 300);
    return () => clearTimeout(timer);
  }, [search]);

  useEffect(() => {
    const controller = new AbortController();
    const [sortBy, direction] = sort.split(':');
    setLoading(true);
    setError('');
    const extraFilters = Object.fromEntries(Object.entries(appliedCourtFilters).map(([key, value]) => [key, value === '' ? undefined : value]));
    const load = viewMode === 'court' ? getCourtCatalog : getVenues;
    load({ ...(viewMode === 'court' ? extraFilters : {}), keyword, city: city === 'all' ? undefined : city, district: district === 'all' ? undefined : district,
      ward: ward === 'all' ? undefined : ward, sportId: sportId || undefined, status: 'ACTIVE', page, size: 12, sortBy, direction }, controller.signal)
      .then(({ data }) => { if (!controller.signal.aborted) setResult(data); })
      .catch((failure) => { if (!controller.signal.aborted) setError(venueError(failure)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [keyword, city, district, ward, sportId, sort, page, revision, viewMode, appliedCourtFilters]);

  const changeFilter = (setter) => (value) => { setter(value); setPage(0); };
  const reset = () => { setSearch(''); setKeyword(''); setCity('all'); setDistrict('all'); setWard('all'); setSportId(''); setCourtFilters(emptyCourtFilters); setAppliedCourtFilters(emptyCourtFilters); setFilterError(''); setPage(0); };
  const applyCourtFilters = (event) => {
    event.preventDefault();
    if ((Boolean(courtFilters.startTime) !== Boolean(courtFilters.endTime))
      || (courtFilters.startTime && (!courtFilters.date || courtFilters.startTime >= courtFilters.endTime))
      || (courtFilters.minPrice !== '' && courtFilters.maxPrice !== '' && Number(courtFilters.minPrice) > Number(courtFilters.maxPrice))) {
      setFilterError('Chọn ngày và đủ giờ bắt đầu/kết thúc hợp lệ; giá từ không được lớn hơn giá đến.'); return;
    }
    setFilterError(''); setAppliedCourtFilters({ ...courtFilters }); setPage(0);
  };

  return <div className="mx-auto max-w-7xl space-y-6 px-4 py-8 sm:px-6">
    <header className="space-y-2 border-b pb-6"><p className="text-xs font-bold uppercase tracking-wider text-muted-foreground">Khám phá cơ sở thể thao</p><h1 className="text-3xl font-extrabold tracking-tight">Tìm nơi cho trận đấu tiếp theo.</h1></header>
    <div className="flex gap-2" role="group" aria-label="Chế độ tìm kiếm">
      <Button variant={viewMode === 'venue' ? 'default' : 'outline'} aria-pressed={viewMode === 'venue'} onClick={() => { setViewMode('venue'); setSort('name:asc'); setPage(0); }}>Cơ sở</Button>
      <Button variant={viewMode === 'court' ? 'default' : 'outline'} aria-pressed={viewMode === 'court'} onClick={() => { setViewMode('court'); setPage(0); }}>Sân thể thao</Button>
    </div>
    <div className="grid items-start gap-6 lg:grid-cols-[260px_1fr]">
      <Card><CardContent className="space-y-4 p-5">
        <div className="flex items-center justify-between"><h2 className="font-semibold">Bộ lọc</h2><Button variant="ghost" size="sm" onClick={reset}>Xóa lọc</Button></div>
        <Input aria-label="Tìm cơ sở" placeholder="Tên hoặc địa chỉ cơ sở..." value={search} onChange={(event) => setSearch(event.target.value)} />
        <AddressFilters city={city} district={district} ward={ward}
          onCityChange={(value) => { setCity(value); setDistrict('all'); setWard('all'); setPage(0); }}
          onDistrictChange={(value) => { setDistrict(value); setWard('all'); setPage(0); }} onWardChange={changeFilter(setWard)} />
        <label className="block space-y-1 text-sm"><span>Môn thể thao</span><select className="h-10 w-full rounded-md border bg-background px-2" value={sportId} onChange={(event) => changeFilter(setSportId)(event.target.value)}>
          <option value="">Tất cả môn</option>{sports.map((sport) => <option key={sport.id} value={sport.id}>{sport.name}</option>)}
        </select></label>
        {sportError && <p role="alert" className="text-sm text-destructive">{sportError}</p>}
        <label className="block space-y-1 text-sm"><span>Sắp xếp</span><select className="h-10 w-full rounded-md border bg-background px-2" value={sort} onChange={(event) => changeFilter(setSort)(event.target.value)}>
          <option value="name:asc">Tên A–Z</option><option value="name:desc">Tên Z–A</option><option value="id:desc">Mới nhất</option>
          {viewMode === 'court' && <><option value="price:asc">Giá tăng dần</option><option value="price:desc">Giá giảm dần</option></>}
        </select></label>
        {viewMode === 'court' && <form onSubmit={applyCourtFilters} className="space-y-3 border-t pt-4">
          <h3 className="text-sm font-semibold">Thông tin sân và lịch–giá</h3>
          <label className="block text-sm">Loại sân<Input value={courtFilters.courtType} onChange={(event) => setCourtFilters({ ...courtFilters, courtType: event.target.value })} placeholder="Trong nhà, sân 5 người..." /></label>
          <label className="block text-sm">Sức chứa tối thiểu<Input type="number" min="1" value={courtFilters.minCapacity} onChange={(event) => setCourtFilters({ ...courtFilters, minCapacity: event.target.value })} /></label>
          <label className="block text-sm">Ngày áp dụng<Input type="date" value={courtFilters.date} onChange={(event) => setCourtFilters({ ...courtFilters, date: event.target.value, ...(event.target.value ? {} : { startTime: '', endTime: '' }) })} /></label>
          <div className="grid grid-cols-2 gap-2"><label className="text-sm">Từ giờ<Input type="time" disabled={!courtFilters.date} value={courtFilters.startTime} onChange={(event) => setCourtFilters({ ...courtFilters, startTime: event.target.value })} /></label>
            <label className="text-sm">Đến giờ<Input type="time" disabled={!courtFilters.date} value={courtFilters.endTime} onChange={(event) => setCourtFilters({ ...courtFilters, endTime: event.target.value })} /></label></div>
          <label className="block text-sm">Giá từ (VND)<Input type="number" min="0" step="0.01" value={courtFilters.minPrice} onChange={(event) => setCourtFilters({ ...courtFilters, minPrice: event.target.value })} /></label>
          <label className="block text-sm">Giá đến (VND)<Input type="number" min="0" step="0.01" value={courtFilters.maxPrice} onChange={(event) => setCourtFilters({ ...courtFilters, maxPrice: event.target.value })} /></label>
          {filterError && <p role="alert" className="text-sm text-destructive">{filterError}</p>}
          <Button type="submit" variant="outline">Áp dụng bộ lọc sân</Button>
          <p className="text-xs text-muted-foreground">Giá theo từng khung giờ, không phải giá theo giờ đồng nhất. Không chọn ngày sẽ dùng giá hôm nay; bộ lọc không kiểm tra Booking/Match.</p>
        </form>}
      </CardContent></Card>
      <section className="min-w-0 space-y-4" aria-label="Danh sách cơ sở">
        <VenueAreaMapResource sportId={sportId} revision={revision} area={{ city, district, ward }} />
        {loading ? <p role="status">Đang tải cơ sở...</p> : error ? <div role="alert" className="space-y-3"><p className="text-destructive">{error}</p><Button onClick={() => setRevision((value) => value + 1)}>Thử lại</Button></div> : <>
          <p className="text-sm text-muted-foreground">{result.totalElements} {viewMode === 'court' ? 'sân' : 'cơ sở'} phù hợp</p>
          <div data-venue-result-grid className="grid auto-rows-fr gap-5 sm:grid-cols-2 xl:grid-cols-3">{result.content.map((venue) => <Card key={venue.id} data-venue-result-card className="group h-full min-w-0 gap-0 overflow-hidden rounded-2xl py-0">
            <Link to={viewMode === 'court' ? `/court-booking/${venue.id}` : `/venues/${venue.id}`} className="relative block aspect-[16/10] shrink-0 overflow-hidden bg-muted"><SportImage src={venue.imageUrl} alt={venue.name} className="size-full object-cover transition-transform duration-300 group-hover:scale-105" /></Link>
            <CardContent className="flex min-w-0 flex-1 flex-col gap-3 p-4"><h2 className="truncate font-bold" title={venue.name}><Link to={viewMode === 'court' ? `/court-booking/${venue.id}` : `/venues/${venue.id}`}>{venue.name}</Link></h2>
              {viewMode === 'court' && <><p className="text-sm">{venue.venueName} · {venue.sportName}</p><p className="text-sm text-muted-foreground">{venue.courtType || 'Chưa có loại sân'}{venue.capacity ? ` · ${venue.capacity} người` : ''}</p>
                <p className="font-semibold">{venue.minPrice == null ? 'Chưa có giá áp dụng' : `Từ ${Number(venue.minPrice).toLocaleString('vi-VN')} đ/khung giờ`}</p></>}
              <p className="flex min-h-10 gap-2 text-sm text-muted-foreground"><MapPin className="mt-0.5 size-4 shrink-0" /><span className="line-clamp-2 min-w-0 break-words">{[venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(', ') || 'Chưa cập nhật địa chỉ'}</span></p>
              <p className="line-clamp-2 min-h-10 break-words text-sm text-muted-foreground">{cleanVenueDescription(venue.description) || 'Chưa có mô tả.'}</p><div className="mt-auto pt-1"><Link className="inline-flex items-center rounded-full border px-4 py-2 text-sm font-medium hover:bg-muted" to={viewMode === 'court' ? `/court-booking/${venue.id}` : `/venues/${venue.id}`}>Xem sân và lịch</Link></div>
            </CardContent>
          </Card>)}</div>
          {!result.content.length && <p>Không có kết quả phù hợp. Hãy thử thay đổi bộ lọc.</p>}
          {result.totalPages > 1 && <div className="flex items-center justify-center gap-3">
            <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>Trước</Button><span>{page + 1}/{result.totalPages}</span>
            <Button variant="outline" disabled={page + 1 >= result.totalPages} onClick={() => setPage(page + 1)}>Sau</Button>
          </div>}
        </>}
      </section>
    </div>
  </div>;
}
