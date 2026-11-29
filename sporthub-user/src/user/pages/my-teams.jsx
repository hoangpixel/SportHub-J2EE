import { useEffect, useMemo, useState } from 'react';
import { Plus, Shield, Trash2, UserPlus, Users } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { teamApi, teamApiError } from '@/services/teamService';
import { getSports } from '@/services/sportService';

const emptyForm = { name: '', sportId: '', description: '', logoUrl: '' };

export default function UserMyTeamsPage() {
  const [teams, setTeams] = useState([]);
  const [sports, setSports] = useState([]);
  const [selectedTeamId, setSelectedTeamId] = useState(null);
  const [view, setView] = useState('list');
  const [form, setForm] = useState(emptyForm);
  const [memberIdentifier, setMemberIdentifier] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  const selectedTeam = useMemo(
    () => teams.find((team) => team.id === selectedTeamId) || null,
    [teams, selectedTeamId],
  );

  const loadTeams = async (keepSelection = true) => {
    setLoading(true);
    setError('');
    try {
      const result = await teamApi.mine();
      setTeams(result || []);
      if (!keepSelection || !result?.some((team) => team.id === selectedTeamId)) {
        setSelectedTeamId(result?.[0]?.id || null);
      }
    } catch (failure) {
      setError(teamApiError(failure));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadTeams(false);
    getSports('', 0, 100)
      .then(({ data }) => setSports(data.content || []))
      .catch(() => setSports([]));
  }, []);

  const openCreate = () => {
    setForm({ ...emptyForm, sportId: sports[0]?.id?.toString() || '' });
    setView('create');
    setError('');
    setNotice('');
  };

  const openEdit = () => {
    if (!selectedTeam) return;
    setForm({
      name: selectedTeam.name || '',
      sportId: selectedTeam.sportId?.toString() || '',
      description: selectedTeam.description || '',
      logoUrl: selectedTeam.logoUrl || '',
    });
    setView('edit');
    setError('');
    setNotice('');
  };

  const handleCreate = async (event) => {
    event.preventDefault();
    setSaving(true);
    setError('');
    try {
      const created = await teamApi.create({ ...form, sportId: Number(form.sportId) });
      setTeams((current) => [...current, created]);
      setSelectedTeamId(created.id);
      setView('detail');
      setNotice('Đã tạo đội và thêm bạn làm đội trưởng.');
    } catch (failure) {
      setError(teamApiError(failure));
    } finally {
      setSaving(false);
    }
  };

  const handleUpdate = async (event) => {
    event.preventDefault();
    if (!selectedTeam) return;
    setSaving(true);
    setError('');
    try {
      const updated = await teamApi.update(selectedTeam.id, {
        name: form.name,
        description: form.description,
        logoUrl: form.logoUrl,
      });
      setTeams((current) => current.map((team) => (team.id === updated.id ? updated : team)));
      setView('detail');
      setNotice('Đã cập nhật thông tin đội.');
    } catch (failure) {
      setError(teamApiError(failure));
    } finally {
      setSaving(false);
    }
  };

  const handleAddMember = async (event) => {
    event.preventDefault();
    if (!selectedTeam || !memberIdentifier.trim()) return;
    setSaving(true);
    setError('');
    try {
      const updated = await teamApi.addMember(selectedTeam.id, memberIdentifier.trim());
      setTeams((current) => current.map((team) => (team.id === updated.id ? updated : team)));
      setMemberIdentifier('');
      setNotice('Đã thêm thành viên.');
    } catch (failure) {
      setError(teamApiError(failure));
    } finally {
      setSaving(false);
    }
  };

  const handleRemoveMember = async (userId) => {
    if (!selectedTeam) return;
    setSaving(true);
    setError('');
    try {
      await teamApi.removeMember(selectedTeam.id, userId);
      await loadTeams();
      setNotice('Đã cập nhật thành viên.');
    } catch (failure) {
      setError(teamApiError(failure));
    } finally {
      setSaving(false);
    }
  };

  const renderForm = (isCreate) => (
    <Card className="rounded-2xl border-border shadow-sm max-w-2xl">
      <CardContent className="p-6">
        <form onSubmit={isCreate ? handleCreate : handleUpdate} className="space-y-4">
          <div className="space-y-1.5">
            <Label htmlFor="team-name">Tên đội *</Label>
            <Input id="team-name" value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} required maxLength={150} />
          </div>
          {isCreate && (
            <div className="space-y-1.5">
              <Label htmlFor="team-sport">Môn thể thao *</Label>
              <select id="team-sport" className="block h-9 w-full rounded-lg border border-input bg-background px-3 text-sm" value={form.sportId} onChange={(event) => setForm({ ...form, sportId: event.target.value })} required>
                <option value="">Chọn môn thể thao</option>
                {sports.map((sport) => <option key={sport.id} value={sport.id}>{sport.name}</option>)}
              </select>
            </div>
          )}
          <div className="space-y-1.5">
            <Label htmlFor="team-logo">Logo URL</Label>
            <Input id="team-logo" value={form.logoUrl} onChange={(event) => setForm({ ...form, logoUrl: event.target.value })} maxLength={500} />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="team-description">Mô tả</Label>
            <textarea id="team-description" rows={4} maxLength={5000} value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} className="block w-full rounded-lg border border-input bg-background px-3 py-2 text-sm" />
          </div>
          <div className="flex gap-2">
            <Button type="submit" disabled={saving}>{saving ? 'Đang lưu...' : 'Lưu đội'}</Button>
            <Button type="button" variant="outline" onClick={() => setView(selectedTeam ? 'detail' : 'list')}>Hủy</Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );

  return (
    <div className="py-8">
      <div className="mx-auto max-w-7xl space-y-6 px-4 sm:px-6 lg:px-8">
        <div className="flex flex-col justify-between gap-4 border-b border-border pb-6 sm:flex-row sm:items-center">
          <div>
            <span className="text-[11px] font-bold uppercase tracking-widest text-muted-foreground">ĐỘI CỦA TÔI</span>
            <h1 className="text-2xl font-black text-foreground sm:text-3xl">Cùng đồng đội, tiến xa hơn.</h1>
            <p className="mt-1 text-xs text-muted-foreground">Dữ liệu đội và thành viên được tải từ API của tài khoản đang đăng nhập.</p>
          </div>
          <div className="flex gap-2">
            {view !== 'list' && <Button variant="outline" onClick={() => setView(selectedTeam ? 'detail' : 'list')}>← Danh sách</Button>}
            {view === 'list' && <Button onClick={openCreate}><Plus className="size-4" /> Tạo đội</Button>}
          </div>
        </div>

        {error && <p role="alert" className="rounded-lg border border-destructive/30 bg-destructive/10 p-3 text-sm text-destructive">{error}</p>}
        {notice && <p role="status" className="rounded-lg border border-emerald-500/30 bg-emerald-500/10 p-3 text-sm text-emerald-700">{notice}</p>}

        {view === 'create' && renderForm(true)}
        {view === 'edit' && renderForm(false)}

        {view === 'list' && (loading ? <p role="status">Đang tải đội...</p> : (
          <div className="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
            {teams.map((team) => (
              <Card key={team.id} className="rounded-2xl border-border shadow-sm">
                <CardContent className="space-y-4 p-5">
                  <div className="flex items-start justify-between gap-3">
                    <div>
                      <p className="text-[10px] font-bold uppercase tracking-widest text-muted-foreground">{team.sportName}</p>
                      <h2 className="mt-1 text-lg font-bold">{team.name}</h2>
                    </div>
                    <Users className="size-5 text-primary" />
                  </div>
                  <p className="line-clamp-2 text-sm text-muted-foreground">{team.description || 'Chưa có mô tả.'}</p>
                  <p className="text-xs text-muted-foreground">{team.members?.length || 0} thành viên · {team.currentUserRole || 'người xem'}</p>
                  <Button className="w-full" variant="outline" onClick={() => { setSelectedTeamId(team.id); setView('detail'); setNotice(''); }}>Xem đội</Button>
                </CardContent>
              </Card>
            ))}
            {!teams.length && <Card className="rounded-2xl border-dashed md:col-span-2 lg:col-span-3"><CardContent className="p-8 text-center"><p className="text-sm text-muted-foreground">Bạn chưa tham gia đội nào.</p><Button className="mt-4" onClick={openCreate}><Plus className="size-4" /> Tạo đội đầu tiên</Button></CardContent></Card>}
          </div>
        ))}

        {view === 'detail' && selectedTeam && (
          <div className="grid gap-6 lg:grid-cols-[1fr_1.2fr]">
            <Card className="rounded-2xl border-border shadow-sm"><CardContent className="space-y-4 p-6">
              <div className="flex items-start justify-between gap-3"><div><p className="text-xs font-bold uppercase tracking-widest text-muted-foreground">{selectedTeam.sportName}</p><h2 className="mt-1 text-2xl font-black">{selectedTeam.name}</h2></div><Shield className="size-6 text-primary" /></div>
              <p className="text-sm text-muted-foreground">{selectedTeam.description || 'Chưa có mô tả.'}</p>
              <p className="text-xs text-muted-foreground">Đội trưởng: {selectedTeam.ownerUsername}</p>
              {selectedTeam.canManage && <Button onClick={openEdit}>Chỉnh sửa đội</Button>}
            </CardContent></Card>
            <Card className="rounded-2xl border-border shadow-sm"><CardContent className="space-y-5 p-6">
              <div className="flex items-center justify-between"><h3 className="font-bold">Thành viên</h3><span className="text-xs text-muted-foreground">{selectedTeam.members?.length || 0} người</span></div>
              {selectedTeam.canManage && <form onSubmit={handleAddMember} className="flex gap-2"><Input placeholder="Username hoặc email" value={memberIdentifier} onChange={(event) => setMemberIdentifier(event.target.value)} /><Button type="submit" disabled={saving}><UserPlus className="size-4" /> Thêm</Button></form>}
              <div className="space-y-2">{selectedTeam.members?.map((member) => <div key={member.userId} className="flex items-center justify-between gap-3 rounded-lg border border-border p-3"><div><p className="text-sm font-semibold">{member.username}</p><p className="text-xs text-muted-foreground">{member.email} · {member.role === 'CAPTAIN' ? 'Đội trưởng' : 'Thành viên'}</p></div>{member.role !== 'CAPTAIN' && selectedTeam.canManage && <Button variant="ghost" size="icon" disabled={saving} onClick={() => handleRemoveMember(member.userId)} aria-label={`Xóa ${member.username}`}><Trash2 className="size-4 text-destructive" /></Button>}</div>)}</div>
            </CardContent></Card>
          </div>
        )}
      </div>
    </div>
  );
}
