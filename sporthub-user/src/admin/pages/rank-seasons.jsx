import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import api from '@/config/axiosClient';

const transitions = {
  UPCOMING: ['activate', 'Kích hoạt'],
  ACTIVE: ['close', 'Bắt đầu đóng mùa'],
  CLOSING: ['finalize', 'Chốt kết quả'],
};
const labels = { UPCOMING: 'Sắp diễn ra', ACTIVE: 'Đang diễn ra', CLOSING: 'Đang chốt', CLOSED: 'Đã chốt', VOIDED: 'Đã hủy' };
const blank = { name: '', seasonNumber: '', startAt: '', endAt: '' };
const format = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' });

export default function RankSeasonsPage() {
  const [sports, setSports] = useState([]);
  const [sport, setSport] = useState('');
  const [data, setData] = useState(null);
  const [page, setPage] = useState(1);
  const [form, setForm] = useState(blank);
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [adoptLegacyRank, setAdoptLegacyRank] = useState(false);
  const [voidId, setVoidId] = useState(null);
  const [voidReason, setVoidReason] = useState('');
  const [readiness, setReadiness] = useState(null);

  useEffect(() => {
    const request = new AbortController();
    api.get('/sports', { params: { size: 100 }, signal: request.signal }).then(({ data }) => {
      setSports(data.content);
      if (data.content.length) setSport(String(data.content[0].id));
    }).catch(() => {
      if (!request.signal.aborted) setError('Không tải được danh sách môn.');
    });
    return () => request.abort();
  }, []);

  useEffect(() => {
    if (!sport) return;
    const request = new AbortController();
    api.get('/season-rankings/sports/' + sport + '/seasons', { params: { page }, signal: request.signal })
      .then(({ data }) => { if (!request.signal.aborted) setData(data); })
      .catch(() => { if (!request.signal.aborted) setError('Không tải được danh sách mùa.'); });
    return () => request.abort();
  }, [sport, page, revision]);

  async function mutate(action, message) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
      setReadiness(null);
      setRevision((value) => value + 1);
      setNotice(message);
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không thực hiện được thao tác.');
    } finally {
      setBusy(false);
    }
  }

  function create(event) {
    event.preventDefault();
    mutate(async () => {
      await api.post('/rank-seasons', {
        sportId: Number(sport), seasonNumber: Number(form.seasonNumber), name: form.name,
        startAt: new Date(form.startAt + '+07:00').toISOString(),
        endAt: new Date(form.endAt + '+07:00').toISOString(),
      });
      setPage(1);
      setForm(blank);
    }, 'Đã tạo mùa xếp hạng.');
  }

  return <div className="space-y-5">
    <h1 className="text-2xl font-bold">Quản lý mùa xếp hạng</h1>
    {error && <SweetNotice>{error}</SweetNotice>}
    {notice && <SweetNotice icon="success">{notice}</SweetNotice>}
    <label>Môn thể thao <select className="ml-2 rounded border bg-background p-2" value={sport} disabled={busy}
      onChange={(event) => { setSport(event.target.value); setData(null); setPage(1); setError(''); setNotice(''); setAdoptLegacyRank(false); }}>
      {!sport && <option value="">Chọn môn</option>}
      {sports.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
    </select></label>
    <CrudFormDialog title="Tạo mùa xếp hạng" busy={busy} error={error} className="space-y-3 rounded-xl border p-4" onSubmit={create}>
      <h2 className="font-semibold">Tạo mùa</h2>
      <div className="grid gap-3 sm:grid-cols-2">
        <label>Tên mùa <input required maxLength={150} className="block w-full rounded border bg-background p-2"
          value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} /></label>
        <label>Số thứ tự mùa <input required type="number" min={1} className="block w-full rounded border bg-background p-2"
          value={form.seasonNumber} onChange={(event) => setForm({ ...form, seasonNumber: event.target.value })} /></label>
        <label>Bắt đầu (giờ Việt Nam) <input required type="datetime-local" className="block w-full rounded border bg-background p-2"
          value={form.startAt} onChange={(event) => setForm({ ...form, startAt: event.target.value })} /></label>
        <label>Kết thúc (giờ Việt Nam) <input required type="datetime-local" className="block w-full rounded border bg-background p-2"
          value={form.endAt} onChange={(event) => setForm({ ...form, endAt: event.target.value })} /></label>
      </div>
      <Button type="submit" disabled={busy || !sport}>Tạo mùa</Button>
    </CrudFormDialog>
    {sport && !data && !error && <p>Đang tải mùa xếp hạng…</p>}
    {data?.items.length === 0 && <p>Môn này chưa có mùa xếp hạng.</p>}
    {data?.items.some((season) => season.status === 'UPCOMING') && <label className="flex items-center gap-2">
      <input type="checkbox" checked={adoptLegacyRank} disabled={busy}
        onChange={(event) => setAdoptLegacyRank(event.target.checked)} />
      Dùng điểm rank hiện có làm mốc khi kích hoạt mùa đầu tiên
    </label>}
    <ul className="space-y-2">
      {data?.items.map((season) => {
        const transition = transitions[season.status];
        const canVoid = ['UPCOMING', 'CLOSING'].includes(season.status) && Date.now() >= Date.parse(season.endAt);
        return <li key={season.id} className="flex flex-wrap items-center justify-between gap-2 rounded-xl border p-4">
          <div>
            <h2 className="font-semibold">{season.name} · {labels[season.status] ?? season.status}</h2>
            <p>{format.format(new Date(season.startAt))} – {format.format(new Date(season.endAt))}</p>
          </div>
          {transition && <Button disabled={busy} variant="outline" onClick={() => mutate(
            async () => {
              await api.post('/rank-seasons/' + season.id + '/' + transition[0],
                transition[0] === 'activate' ? { adoptLegacyRank } : undefined);
              setAdoptLegacyRank(false);
            }, 'Đã cập nhật trạng thái mùa.'
          )}>{transition[1]}</Button>}
          {season.status === 'CLOSING' && <Button variant="outline" disabled={busy} onClick={async () => {
            setBusy(true);
            setError('');
            setReadiness(null);
            try {
              const { data } = await api.get('/rank-seasons/' + season.id + '/readiness');
              setReadiness(data);
            } catch (failure) {
              setError(failure.response?.data?.message || 'Không kiểm tra được điều kiện chốt mùa.');
            } finally {
              setBusy(false);
            }
          }}>Kiểm tra điều kiện chốt</Button>}
          {readiness?.seasonId === season.id && <div className="w-full" role="status">
            {readiness.ready ? <p>Có thể chốt mùa. Đã kiểm tra {readiness.resultSequence} kết quả.</p>
              : <ul className="list-disc pl-5">{readiness.blockers.map((reason) => <li key={reason}>{reason}</li>)}</ul>}
          </div>}
          {canVoid && voidId !== season.id && <Button variant="outline" disabled={busy} onClick={() => {
            setVoidId(season.id); setVoidReason('');
          }}>Hủy mùa</Button>}
          {canVoid && voidId === season.id && <CrudFormDialog title="Hủy mùa xếp hạng" defaultOpen busy={busy} error={error} onDismiss={() => setVoidId(null)} className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
            event.preventDefault();
            mutate(async () => {
              await api.post('/rank-seasons/' + season.id + '/void', { reason: voidReason.trim() });
              setVoidId(null);
            }, 'Đã hủy mùa.');
          }}>
            <label>Lý do hủy <input required maxLength={500} className="rounded border bg-background p-2"
              value={voidReason} onChange={(event) => setVoidReason(event.target.value)} /></label>
            <Button variant="destructive" type="submit" disabled={busy || !voidReason.trim()}>Xác nhận hủy</Button>
            <Button variant="outline" type="button" disabled={busy} onClick={() => setVoidId(null)}>Giữ lại</Button>
          </CrudFormDialog>}
        </li>;
      })}
    </ul>
    {data?.total > data?.size && <div className="flex items-center gap-3">
      <Button variant="outline" disabled={busy || page === 1} onClick={() => setPage(page - 1)}>Trang trước</Button>
      <span>Trang {page}</span>
      <Button variant="outline" disabled={busy || page * data.size >= data.total} onClick={() => setPage(page + 1)}>Trang sau</Button>
    </div>}
  </div>;
}
