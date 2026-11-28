import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { hasPermission, isAuthenticated } from '@/services/authz';
import { displayOpenPlayTime, openPlayApi, openPlayLevels } from '@/services/open-play';

const empty = { bookingCode: '', title: '', description: '', capacity: 4, level: 'ANY', joinDeadline: '' };
const input = 'block w-full rounded border bg-background p-2';

export default function UserOpenPlayPage() {
  const [sessions, setSessions] = useState(null);
  const [form, setForm] = useState(empty);
  const [publishing, setPublishing] = useState(false);
  const [search, setSearch] = useState('');
  const [sport, setSport] = useState('');
  const [level, setLevel] = useState('');
  const [date, setDate] = useState('');
  const [mine, setMine] = useState(false);
  const [space, setSpace] = useState(false);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const loggedIn = isAuthenticated();

  useEffect(() => {
    const request = new AbortController();
    openPlayApi.list(request.signal).then(setSessions).catch(() => {
      if (!request.signal.aborted) setError('Không tải được danh sách Open Play.');
    });
    return () => request.abort();
  }, []);

  async function mutate(action, message) {
    setBusy(true); setError(''); setNotice('');
    try {
      const session = await action();
      setSessions((current) => [session, ...(current ?? []).filter((item) => item.id !== session.id)]
        .sort((a, b) => a.startAt.localeCompare(b.startAt) || a.id - b.id));
      setNotice(message);
      return true;
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không thể thực hiện thao tác.');
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function publish(event) {
    event.preventDefault();
    if (await mutate(() => openPlayApi.publish({ ...form, capacity: Number(form.capacity),
      joinDeadline: form.joinDeadline || null }), 'Đã mở kèo.')) {
      setPublishing(false);
      setForm(empty);
    }
  }

  const catalog = new Map((sessions ?? []).map((session) => [session.sportId, session.sportName]));
  const visible = (sessions ?? []).filter((session) => {
    const canJoin = session.participants < session.capacity && Date.parse(session.joinDeadline + '+07:00') > Date.now();
    return (!sport || String(session.sportId) === sport) && (!level || session.level === level)
      && (!date || session.startAt.startsWith(date)) && (!mine || session.joined || session.hostViewer)
      && (!space || canJoin)
      && [session.title, session.venueName, session.address, session.host].join(' ')
        .toLocaleLowerCase('vi').includes(search.trim().toLocaleLowerCase('vi'));
  });
  const change = (key, value) => setForm((current) => ({ ...current, [key]: value }));
  return <main className="mx-auto max-w-6xl space-y-5 px-4 py-8">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h1 className="text-2xl font-bold">Open Play</h1>
      {hasPermission('CREATE_BOOKING') && <Button variant="outline" onClick={() => setPublishing(!publishing)}>
        {publishing ? 'Đóng biểu mẫu' : 'Mở kèo từ lượt đặt sân'}
      </Button>}
    </div>
    {error && <SweetNotice>{error}</SweetNotice>}
    {notice && <SweetNotice icon="success">{notice}</SweetNotice>}
    {publishing && <CrudFormDialog title="Mở kèo Open Play" defaultOpen busy={busy} error={error} onDismiss={() => setPublishing(false)} className="space-y-3 rounded-xl border p-4" onSubmit={publish}>
      <h2 className="font-semibold">Mở kèo</h2>
      <div className="grid gap-3 sm:grid-cols-2">
        <label>Mã đặt sân<input className={input} required maxLength={40} value={form.bookingCode}
          onChange={(event) => change('bookingCode', event.target.value)} /></label>
        <label>Tên kèo<input className={input} required maxLength={150} value={form.title}
          onChange={(event) => change('title', event.target.value)} /></label>
        <label>Số người tối đa (gồm chủ kèo)<input className={input} required type="number" min={2} max={100} value={form.capacity}
          onChange={(event) => change('capacity', event.target.value)} /></label>
        <label>Trình độ<select className={input} value={form.level} onChange={(event) => change('level', event.target.value)}>
          {Object.entries(openPlayLevels).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
        </select></label>
        <label>Hạn tham gia (giờ Việt Nam)<input className={input} type="datetime-local" value={form.joinDeadline}
          onChange={(event) => change('joinDeadline', event.target.value)} /></label>
        <label>Mô tả<textarea className={input} maxLength={500} value={form.description}
          onChange={(event) => change('description', event.target.value)} /></label>
      </div>
      <Button type="submit" disabled={busy}>Đăng kèo</Button>
    </CrudFormDialog>}
    <div className="grid gap-3 sm:grid-cols-4">
      <label>Tìm kèo<input className={input} value={search} onChange={(event) => setSearch(event.target.value)} /></label>
      <label>Môn<select className={input} value={sport} onChange={(event) => setSport(event.target.value)}>
        <option value="">Tất cả</option>
        {[...catalog].map(([id, name]) => <option key={id} value={id}>{name}</option>)}
      </select></label>
      <label>Trình độ<select className={input} value={level} onChange={(event) => setLevel(event.target.value)}>
        <option value="">Tất cả</option>
        {Object.entries(openPlayLevels).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
      </select></label>
      <label>Ngày chơi<input className={input} type="date" value={date} onChange={(event) => setDate(event.target.value)} /></label>
    </div>
    <div className="flex flex-wrap gap-4">
      <label><input type="checkbox" checked={space} onChange={(event) => setSpace(event.target.checked)} /> Chỉ kèo còn chỗ</label>
      {loggedIn && <label><input type="checkbox" checked={mine} onChange={(event) => setMine(event.target.checked)} /> Kèo của tôi</label>}
    </div>
    {!sessions && !error && <p>Đang tải kèo…</p>}
    {sessions && visible.length === 0 && <p>Không có kèo phù hợp.</p>}
    <ul className="grid gap-4 sm:grid-cols-2">
      {visible.map((session) => {
        const expired = Date.parse(session.joinDeadline + '+07:00') <= Date.now();
        return <li className="space-y-2 rounded-xl border p-4" key={session.id}>
          <h2 className="font-semibold">{session.title}</h2>
          <p>{session.sportName} · {openPlayLevels[session.level]}</p>
          <p>{session.venueName} · {session.courtName} · {session.address}</p>
          <p>{displayOpenPlayTime(session)}</p>
          <p>{session.participants}/{session.capacity} người · Chủ kèo {session.host}</p>
          {session.description && <p>{session.description}</p>}
          {session.hostViewer ? <p>Bạn là chủ kèo</p> : loggedIn
            ? <Button disabled={busy || (!session.joined && (expired || session.participants >= session.capacity))}
              variant={session.joined ? 'outline' : 'default'} onClick={() => mutate(
                () => session.joined ? openPlayApi.leave(session.id) : openPlayApi.join(session.id),
                session.joined ? 'Đã rời kèo.' : 'Đã tham gia kèo.'
              )}>{session.joined ? 'Rời kèo' : expired ? 'Hết hạn' : session.participants >= session.capacity ? 'Đã đủ người' : 'Tham gia'}</Button>
            : <Link className="underline" to="/login">Đăng nhập để tham gia</Link>}
        </li>;
      })}
    </ul>
  </main>;
}
