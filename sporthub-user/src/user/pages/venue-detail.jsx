import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, apiError } from '@/services/bookingService';

export default function UserVenueDetailPage() {
  const { id } = useParams();
  const [venue, setVenue] = useState(null);
  const [courts, setCourts] = useState([]);
  const [error, setError] = useState('');
  useEffect(() => {
    let active = true;
    setVenue(null); setCourts([]); setError('');
    Promise.all([bookingApi.venue(id), bookingApi.courts({ venueId: id, status: 'AVAILABLE', size: 9 })])
      .then(([detail, result]) => { if (active) { setVenue(detail); setCourts(result.content); } })
      .catch((failure) => { if (active) setError(apiError(failure)); });
    return () => { active = false; };
  }, [id]);
  return <BookingPanel title={venue?.name || 'Chi tiết cơ sở'}>
    <Link to="/venues" className="text-primary">← Tìm sân</Link><BookingError message={error} />
    {!venue && !error && <p role="status">Đang tải cơ sở...</p>}
    {venue && <BookingCard>
      {venue.imageUrl && <img src={venue.imageUrl} alt={venue.name} className="w-full max-h-80 object-cover rounded-xl" />}
      <p>{venue.description}</p><p>{[venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(', ')}</p>
      <p>Điện thoại: {venue.phone || 'Chưa cập nhật'}</p><p>Giờ mở cửa: {venue.openTime} – {venue.closeTime}</p>
    </BookingCard>}
    <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-6">{courts.map((court) => <BookingCard key={court.id}>
      <h2 className="font-bold">{court.name}</h2><p>{court.sportName}{court.capacity ? ' · ' + court.capacity + ' người' : ''}</p>
      <Button asChild><Link to={'/court-booking/' + court.id}>Xem lịch trống</Link></Button>
    </BookingCard>)}</div>
    {venue && <Link to={'/venues?venueId=' + venue.id} className="text-primary">Xem tất cả sân của cơ sở</Link>}
  </BookingPanel>;
}
