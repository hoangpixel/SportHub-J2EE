import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import api from '@/config/axiosClient';
import { hasPermission } from '@/services/authz';

const field = 'rounded border bg-background p-2';
const empty = { search: '', status: '', sportId: '' };

function TeamDetails({ team, onUpdate, onClose }) {
  const [members, setMembers] = useState([]);
  const [invites, setInvites] = useState([]);
  const [name, setName] = useState(team.name);
  const [description, setDescription] = useState(team.description ?? '');
  const [email, setEmail] = useState('');
  const [logo, setLogo] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const endpoint = '/teams/' + team.id;
  const manager = hasPermission('MANAGE_TEAMS');
  const editable = manager || team.owner;

  useEffect(() => {
    if (!editable) return;
    const request = new AbortController();
    const config = { signal: request.signal };
    Promise.all([api.get(endpoint + '/members', config), api.get(endpoint + '/invitations', config)])
      .then(([roster, pending]) => {
        if (!request.signal.aborted) {
          setMembers(roster.data);
          setInvites(pending.data);
        }
      }).catch(() => { if (!request.signal.aborted) setError('Không tải được thành viên hoặc lời mời.'); });
    return () => request.abort();
  }, [editable, endpoint, revision]);

  async function save(action, refresh = false) {
    setBusy(true);
    setError('');
    try {
      const { data } = await action();
      if (data?.id === team.id) onUpdate(data);
      if (refresh) setRevision((value) => value + 1);
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không lưu được thay đổi.');
    } finally {
      setBusy(false);
    }
  }

  return <section className="space-y-4 rounded-xl border p-4">
    <div className="flex flex-wrap items-center gap-3">
      {team.logoUrl && <img className="size-12 rounded object-cover" src={team.logoUrl} alt="" />}
      <h2 className="text-lg font-semibold">{team.name}</h2>
      <Button variant="outline" disabled={busy} onClick={onClose}>Đóng</Button>
    </div>
    <p>{team.sportName} · {team.memberCount} thành viên · {team.status === 'ACTIVE' ? 'Hoạt động' : 'Ngừng hoạt động'}</p>
    {error && <SweetNotice>{error}</SweetNotice>}
    {editable && <>
      <CrudFormDialog title="Sửa thông tin đội" busy={busy} error={error} className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
        event.preventDefault();
        save(() => api.put(endpoint, { name, description }));
      }}>
        <label>Tên đội <input className={field} required maxLength={150} value={name} onChange={(event) => setName(event.target.value)} /></label>
        <label>Mô tả <input className={field} maxLength={10000} value={description} onChange={(event) => setDescription(event.target.value)} /></label>
        <Button type="submit" disabled={busy}>Lưu thông tin</Button>
      </CrudFormDialog>
      <CrudFormDialog title="Tải logo đội" busy={busy} error={error} className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
        event.preventDefault();
        const data = new FormData();
        data.append('file', logo);
        save(() => api.put(endpoint + '/logo', data, { headers: { 'Content-Type': undefined } }));
      }}>
        <label>Logo <input type="file" accept="image/jpeg,image/png,image/webp" onChange={(event) => setLogo(event.target.files[0])} /></label>
        <Button type="submit" disabled={busy || !logo}>Tải logo</Button>
      </CrudFormDialog>
      <h3 className="font-semibold">Thành viên</h3>
      <ul className="space-y-2">{members.map((member) => <li key={member.userId} className="flex items-center gap-2">
        {member.name} · {member.teamRole === 'CAPTAIN' ? 'Đội trưởng' : 'Thành viên'}
        {member.teamRole !== 'CAPTAIN' && <Button variant="outline" size="sm" disabled={busy}
          onClick={() => save(async () => {
            await api.delete(endpoint + '/members/' + member.userId);
            return api.get(endpoint);
          }, true)}>Xóa thành viên</Button>}
      </li>)}</ul>
      <h3 className="font-semibold">Lời mời đang chờ</h3>
      {invites.length === 0 && <p>Chưa có lời mời đang chờ.</p>}
      <ul className="space-y-2">{invites.map((invite) => <li key={invite.id} className="flex items-center gap-2">
        {invite.name}
        <Button variant="outline" size="sm" disabled={busy} onClick={() =>
          save(() => api.delete('/team-invitations/' + invite.id), true)}>Thu hồi</Button>
      </li>)}</ul>
      {team.status === 'ACTIVE' && <CrudFormDialog title="Mời thành viên" busy={busy} error={error} className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
        event.preventDefault();
        save(async () => {
          const response = await api.post(endpoint + '/invitations', { email });
          setEmail('');
          return response;
        }, true);
      }}>
        <label>Email thành viên <input className={field} required type="email" value={email} onChange={(event) => setEmail(event.target.value)} /></label>
        <Button type="submit" disabled={busy}>Gửi lời mời</Button>
      </CrudFormDialog>}
    </>}
    {manager && <Button variant="outline" disabled={busy} onClick={() => save(() =>
      api.patch(endpoint + '/status', { status: team.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE' }))}>
      {team.status === 'ACTIVE' ? 'Ngừng hoạt động' : 'Kích hoạt'}
    </Button>}
  </section>;
}

export default function TeamsPage() {
  const [form, setForm] = useState(empty);
  const [filter, setFilter] = useState(empty);
  const [sports, setSports] = useState([]);
  const [page, setPage] = useState(1);
  const [data, setData] = useState(null);
  const [team, setTeam] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    const request = new AbortController();
    api.get('/sports', { params: { size: 100 }, signal: request.signal })
      .then(({ data }) => { if (!request.signal.aborted) setSports(data.content); })
      .catch(() => { if (!request.signal.aborted) setError('Không tải được danh sách môn.'); });
    return () => request.abort();
  }, []);

  useEffect(() => {
    const request = new AbortController();
    const params = { ...Object.fromEntries(Object.entries(filter).filter(([, value]) => value !== '')), page };
    api.get('/teams', { params, signal: request.signal })
      .then(({ data }) => { if (!request.signal.aborted) setData(data); })
      .catch(() => { if (!request.signal.aborted) setError('Không tải được danh sách đội.'); });
    return () => request.abort();
  }, [filter, page]);

  return <div className="space-y-4">
    <h1 className="text-2xl font-bold">Đội thể thao</h1>
    {error && <SweetNotice>{error}</SweetNotice>}
    <form className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
      event.preventDefault();
      setPage(1);
      setTeam(null);
      setError('');
      setFilter({ ...form });
    }}>
      <label>Tên đội <input className={field} maxLength={150} value={form.search} onChange={(event) => setForm({ ...form, search: event.target.value })} /></label>
      <label>Môn <select className={field} value={form.sportId} onChange={(event) => setForm({ ...form, sportId: event.target.value })}>
        <option value="">Tất cả</option>
        {sports.map((sport) => <option key={sport.id} value={sport.id}>{sport.name}</option>)}
      </select></label>
      <label>Trạng thái <select className={field} value={form.status} onChange={(event) => setForm({ ...form, status: event.target.value })}>
        <option value="">Tất cả</option><option value="ACTIVE">Hoạt động</option><option value="INACTIVE">Ngừng hoạt động</option>
      </select></label>
      <Button type="submit">Tìm đội</Button>
    </form>
    {data?.items.length === 0 && <p>Không có đội phù hợp.</p>}
    <ul className="grid gap-3 sm:grid-cols-2">
      {data?.items.map((item) => <li className="rounded-xl border p-3" key={item.id}>
        <button className="font-semibold hover:underline" type="button" onClick={() => setTeam(item)}>{item.name}</button>
        <p>{item.sportName} · {item.memberCount} thành viên</p>
      </li>)}
    </ul>
    {data?.total > data?.size && <div className="flex items-center gap-3">
      <Button variant="outline" disabled={page <= 1} onClick={() => setPage(page - 1)}>Trang trước</Button>
      <span>Trang {page}</span>
      <Button variant="outline" disabled={page * data.size >= data.total} onClick={() => setPage(page + 1)}>Trang sau</Button>
    </div>}
    {team && <TeamDetails key={team.id} team={team} onClose={() => setTeam(null)} onUpdate={(updated) => {
      setTeam(updated);
      if (filter.status && filter.status !== updated.status) setFilter({ ...filter });
      else setData((current) => ({ ...current, items: current.items.map((item) => item.id === updated.id ? updated : item) }));
    }} />}
  </div>;
}
