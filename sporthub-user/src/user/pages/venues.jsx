import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, apiError } from '@/services/bookingService';
import { getSports } from '@/services/sportService';

export default function UserVenuesPage() {
  const [params] = useSearchParams();
  const [keyword, setKeyword] = useState('');
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(0);
  const [result, setResult] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [mode, setMode] = useState(params.get('mode') === 'venue' ? 'venue' : 'court');
  const [sportId, setSportId] = useState(params.get('sportId') || '');
  const [sports, setSports] = useState([]);
  const [city, setCity] = useState(params.get('city') || '');
  const [district, setDistrict] = useState(params.get('district') || '');
  const [sortBy, setSortBy] = useState('name');
  const venueId = params.get('venueId');
  useEffect(() => {
    let active = true;
    getSports('', 0, 100).then(({ data }) => { if (active) setSports(data.content || []); }).catch(() => {});
    return () => { active = false; };
  }, []);
  useEffect(() => {
    let active = true;
    setLoading(true); setError(''); setResult(null);
    const request = mode === 'venue'
      ? bookingApi.venues({ keyword: query, page, size: 9, status: 'ACTIVE', city: city || undefined, district: district || undefined, sortBy, direction: 'asc' })
      : bookingApi.courts({ keyword: query, page, size: 9, status: 'AVAILABLE', sortBy, direction: 'asc', ...(venueId ? { venueId } : {}), ...(sportId ? { sportId } : {}) });
    request
      .then((data) => { if (active) setResult(data); })
      .catch((failure) => { if (active) setError(apiError(failure)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [query, page, venueId, mode, sportId, city, district, sortBy]);
  return <BookingPanel title="Tìm sân cho trận đấu tiếp theo">
    <form className="flex gap-3" onSubmit={(event) => { event.preventDefault(); setPage(0); setQuery(keyword.trim()); }}>
      <Input aria-label="Tên sân" placeholder="Nhập tên sân" value={keyword} onChange={(event) => setKeyword(event.target.value)} />
      <Button type="submit">Tìm kiếm</Button>
    </form>
    <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
      <label className="text-sm">Hiển thị<select aria-label="Hiển thị" className="block w-full rounded-lg border bg-background p-2" value={mode} onChange={(event) => { setMode(event.target.value); setPage(0); }}><option value="court">Sân thể thao</option><option value="venue">Cơ sở sân</option></select></label>
      {mode === 'court' ? <label className="text-sm">Bộ môn<select aria-label="Bộ môn" className="block w-full rounded-lg border bg-background p-2" value={sportId} onChange={(event) => { setSportId(event.target.value); setPage(0); }}><option value="">Tất cả bộ môn</option>{sports.map((sport) => <option key={sport.id} value={sport.id}>{sport.name}</option>)}</select></label> : <>
        <label className="text-sm">Tỉnh / Thành phố<Input aria-label="Tỉnh / Thành phố" value={city} onChange={(event) => { setCity(event.target.value); setPage(0); }} /></label>
        <label className="text-sm">Quận / Huyện<Input aria-label="Quận / Huyện" value={district} onChange={(event) => { setDistrict(event.target.value); setPage(0); }} /></label>
      </>}
      <label className="text-sm">Sắp xếp<select aria-label="Sắp xếp" className="block w-full rounded-lg border bg-background p-2" value={sortBy} onChange={(event) => { setSortBy(event.target.value); setPage(0); }}><option value="name">Tên tăng dần</option><option value="id">ID tăng dần</option></select></label>
    </div>
    <p className="text-sm text-muted-foreground">Danh sách sân từ API. Chọn sân để xem lịch trống và giá theo ngày.</p>
    <BookingError message={error} />
    {loading ? <p role="status">Đang tìm sân...</p> : <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-6">
      {mode === 'court' ? result?.content.map((court) => <BookingCard key={court.id}>
        {court.imageUrl && <img src={court.imageUrl} alt={court.name} className="aspect-video w-full object-cover rounded-xl" />}
        <h2 className="text-lg font-bold">{court.name}</h2>
        <Link to={'/venues/' + court.venueId} className="text-sm text-primary">{court.venueName}</Link>
        <p className="text-sm">{[court.sportName, court.courtType, court.capacity ? court.capacity + ' người' : null].filter(Boolean).join(' · ')}</p>
        <Button asChild className="w-full"><Link to={'/court-booking/' + court.id}>Xem lịch trống</Link></Button>
      </BookingCard>) : result?.content.map((venue) => <BookingCard key={venue.id}>
        {venue.imageUrl && <img src={venue.imageUrl} alt={venue.name} className="aspect-video w-full object-cover rounded-xl" />}
        <h2 className="text-lg font-bold">{venue.name}</h2>
        <p className="text-sm">{[venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(', ')}</p>
        <Button asChild><Link to={'/venues/' + venue.id}>Xem cơ sở và sân</Link></Button>
      </BookingCard>)}
    </div>}
    {!loading && result?.content.length === 0 && <p>Không tìm thấy sân phù hợp.</p>}
    <div className="flex gap-3 items-center"><Button variant="outline" disabled={loading || page === 0} onClick={() => setPage((value) => value - 1)}>Trang trước</Button>
      <span>Trang {page + 1}</span><Button variant="outline" disabled={loading || !result || result.last} onClick={() => setPage((value) => value + 1)}>Trang sau</Button></div>
  </BookingPanel>;
}
