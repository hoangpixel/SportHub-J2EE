import SweetNotice from '@/components/shared/sweet-notice';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { hasRole } from '@/services/authz';
import api from '@/config/axiosClient';

export default function BookingsPage() {
  const [venues, setVenues] = useState([]);
  const [venue, setVenue] = useState('');
  const [page, setPage] = useState(1);
  const [rows, setRows] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    const request = new AbortController();
    const endpoint = hasRole(['ROLE_ADMIN']) ? '/venues' : hasRole(['ROLE_OWNER']) ? '/owner/venues' : '/staff/venues';
    api.get(endpoint, { params: { size: 100 }, signal: request.signal }).then(({ data }) => {
      if (request.signal.aborted) return;
      const available = data.content ?? data;
      setVenues(available);
      setVenue(available.length ? String(available[0].id) : '');
    }).catch(() => { if (!request.signal.aborted) setError('Không tải được danh sách cơ sở.'); });
    return () => request.abort();
  }, []);

  useEffect(() => {
    if (!venue) return;
    const request = new AbortController();
    api.get('/operations/venues/' + venue + '/booking-details', { params: { page }, signal: request.signal })
      .then(({ data }) => { if (!request.signal.aborted) setRows(data); })
      .catch((failure) => {
        if (!request.signal.aborted) setError(failure.response?.data?.message || 'Không tải được lượt đặt sân.');
      });
    return () => request.abort();
  }, [venue, page]);

  function changePage(next) {
    setError(''); setRows(null); setPage(next);
  }

  return <main className="space-y-4">
    <h1 className="text-2xl font-bold">Đặt sân theo cơ sở</h1>
    <label>Cơ sở <select className="rounded border bg-background p-2" value={venue} onChange={(event) => {
      changePage(1); setVenue(event.target.value);
    }}>
      {!venue && <option value="">Chưa có cơ sở</option>}
      {venues.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
    </select></label>
    {error && <SweetNotice>{error}</SweetNotice>}
    {!rows && venue && !error && <p>Đang tải lượt đặt sân…</p>}
    {rows?.length === 0 && <p>Chưa có lượt đặt sân trên trang này.</p>}
    {rows?.length > 0 && <div className="overflow-x-auto"><table className="w-full text-left text-sm">
      <thead><tr className="border-b">
        {['Ngày', 'Sân', 'Khung giờ', 'Khách đặt', 'Trạng thái'].map((label) => <th key={label} scope="col" className="p-2">{label}</th>)}
      </tr></thead>
      <tbody>{rows.map((row) => <tr key={row.id} className="border-b">
        <td className="p-2">{row.booking_date}</td><td className="p-2">{row.court_name}</td>
        <td className="p-2">{row.start_time} – {row.end_time}</td>
        <td className="p-2">{row.customer_name} · #{row.customer_id}</td><td className="p-2">{row.status}</td>
      </tr>)}</tbody>
    </table></div>}
    {rows && (page > 1 || rows.length === 50) && <div className="flex items-center gap-2">
      <Button variant="outline" disabled={page === 1} onClick={() => changePage(page - 1)}>Trang trước</Button>
      <span>Trang {page}</span>
      <Button variant="outline" disabled={rows.length < 50} onClick={() => changePage(page + 1)}>Trang sau</Button>
    </div>}
  </main>;
}
