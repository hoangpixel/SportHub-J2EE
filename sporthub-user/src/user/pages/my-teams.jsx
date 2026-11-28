import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import api from '@/config/axiosClient';
import { hasPermission } from '@/services/authz';

const blankTeam = { name: '', description: '', sportId: '' };
const get = (path) => api.get(path).then(({ data }) => data);

export default function UserMyTeamsPage() {
  const [teams, setTeams] = useState([]);
  const [invitations, setInvitations] = useState([]);
  const [sports, setSports] = useState([]);
  const [selectedId, setSelectedId] = useState(null);
  const [members, setMembers] = useState([]);
  const [form, setForm] = useState(blankTeam);
  const [editing, setEditing] = useState(false);
  const [email, setEmail] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const selected = teams.find((team) => team.id === selectedId);

  useEffect(() => {
    let active = true;
    Promise.all([get('/teams/my'), get('/team-invitations/my'), get('/sports?size=100')])
      .then(([mine, received, catalog]) => {
        if (!active) return;
        setTeams(mine);
        setInvitations(received);
        setSports(catalog.content);
      }).catch(() => {
        if (active) setError('Không tải được danh sách đội.');
      });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    let active = true;
    if (selectedId) {
      get('/teams/' + selectedId + '/members').then((data) => {
        if (active) setMembers(data);
      }).catch(() => {
        if (active) setError('Không tải được thành viên.');
      });
    }
    return () => { active = false; };
  }, [selectedId]);

  async function execute(action) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không thể thực hiện thao tác.');
    } finally {
      setBusy(false);
    }
  }

  function save(event) {
    event.preventDefault();
    execute(async () => {
      const { data } = editing
        ? await api.put('/teams/' + selectedId, { name: form.name, description: form.description })
        : await api.post('/teams', { ...form, sportId: Number(form.sportId) });
      setTeams((current) => [...current.filter((team) => team.id !== data.id), data]);
      setSelectedId(data.id);
      setEditing(false);
      setForm(blankTeam);
    });
  }

  return <main className="mx-auto max-w-5xl space-y-5 px-4 py-8">
    <h1 className="text-2xl font-bold">Đội của tôi</h1>
    {error && <SweetNotice>{error}</SweetNotice>}
    {notice && <SweetNotice icon="success">{notice}</SweetNotice>}
    {invitations.length > 0 && <section className="space-y-2 rounded-xl border p-4">
      <h2 className="font-semibold">Lời mời vào đội</h2>
      {invitations.map((invite) => <div key={invite.id} className="flex flex-wrap items-center gap-2">
        <span>{invite.teamName}</span>
        {[['accept', 'Chấp nhận'], ['decline', 'Từ chối']].map(([action, label]) =>
          <Button key={action} disabled={busy} variant="outline" onClick={() => execute(async () => {
            await api.post('/team-invitations/' + invite.id + '/' + action);
            setInvitations((current) => current.filter((item) => item.id !== invite.id));
            if (action === 'accept') setTeams(await get('/teams/my'));
          })}>{label}</Button>)}
      </div>)}
    </section>}
    <ul className="grid gap-2 sm:grid-cols-2">
      {teams.map((team) => <li key={team.id} className="rounded-xl border p-3">
        <button type="button" className="font-semibold hover:underline" disabled={busy} onClick={() => {
          if (team.id !== selectedId) setMembers([]);
          setEditing(false); setForm(blankTeam); setSelectedId(team.id);
        }}>{team.name}</button>
        <p>{team.sportName}</p>
      </li>)}
    </ul>
    {selected && <section className="space-y-3 rounded-xl border p-4">
      <h2 className="text-lg font-semibold">{selected.name}</h2>
      {selected.description && <p>{selected.description}</p>}
      <h3 className="font-medium">Thành viên</h3>
      <ul className="space-y-2">{members.map((member) => <li key={member.userId} className="flex flex-wrap items-center gap-2">
        <span>{member.name} · {member.teamRole === 'CAPTAIN' ? 'Đội trưởng' : 'Thành viên'}</span>
        {selected.owner && member.teamRole !== 'CAPTAIN' && <Button variant="outline" size="sm" disabled={busy}
          onClick={() => execute(async () => {
            await api.delete('/teams/' + selectedId + '/members/' + member.userId);
            setMembers((current) => current.filter((item) => item.userId !== member.userId));
          })}>Xóa thành viên</Button>}
      </li>)}</ul>
      {selected.owner && <>
        <CrudFormDialog title="Mời thành viên" busy={busy} error={error} className="flex flex-wrap items-center gap-2" onSubmit={(event) => {
          event.preventDefault();
          execute(async () => {
            await api.post('/teams/' + selectedId + '/invitations', { email });
            setEmail('');
            setNotice('Đã gửi lời mời.');
          });
        }}>
          <label>Email thành viên <input className="rounded border bg-background p-2" required type="email"
            value={email} onChange={(event) => setEmail(event.target.value)} /></label>
          <Button type="submit" disabled={busy}>Mời vào đội</Button>
        </CrudFormDialog>
        <Button variant="outline" disabled={busy} onClick={() => {
          setEditing(true);
          setForm({ name: selected.name, description: selected.description ?? '', sportId: selected.sportId });
        }}>Sửa thông tin</Button>
      </>}
      <Link className="block underline" to="/tournaments">Xem giải có thể đăng ký</Link>
    </section>}
    {(editing || hasPermission('CREATE_TEAM')) && <CrudFormDialog title={editing ? "Sửa đội" : "Tạo đội"} busy={busy} error={error} openKey={editing ? selectedId : null} onSubmit={save} className="space-y-3 rounded-xl border p-4">
      <h2 className="font-semibold">{editing ? 'Sửa đội' : 'Tạo đội'}</h2>
      <label className="block">Tên đội <input required maxLength={150} className="rounded border bg-background p-2"
        value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} /></label>
      {!editing && <label className="block">Môn thể thao <select required className="rounded border bg-background p-2"
        value={form.sportId} onChange={(event) => setForm({ ...form, sportId: event.target.value })}>
        <option value="">Chọn môn</option>
        {sports.map((sport) => <option key={sport.id} value={sport.id}>{sport.name}</option>)}
      </select></label>}
      <label className="block">Mô tả <textarea className="block w-full rounded border bg-background p-2"
        value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} /></label>
      <Button type="submit" disabled={busy}>{editing ? 'Lưu thay đổi' : 'Tạo đội'}</Button>
      {editing && <Button type="button" variant="outline" disabled={busy} onClick={() => {
        setEditing(false); setForm(blankTeam);
      }}>Hủy sửa</Button>}
    </CrudFormDialog>}
  </main>;
}
