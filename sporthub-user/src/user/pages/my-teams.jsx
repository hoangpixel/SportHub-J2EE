import '@/components/shared/parity-theme.css';
import TeamLogo from '@/components/teams/TeamLogo';
import TeamMembersPanel from '@/components/teams/TeamMembersPanel';
import { useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Plus, ArrowLeft, Edit } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import RankPanel from '../components/rank-panel';
import { getOwnTeams, getTeam, getTeamSports, createTeam, updateTeam, uncertainTeamMutation, teamApiError } from '@/services/teamService';

const blank = { name: '', description: '', logoUrl: '', sportId: '' };
export default function UserMyTeamsPage() {
  const [params, setParams] = useSearchParams();
  const routeValue = params.get('team');
  const routeId = routeValue && /^[1-9][0-9]*$/.test(routeValue) && Number.isSafeInteger(Number(routeValue)) ? Number(routeValue) : null;
  const [query,setQuery]=useState(''), [sportFilter,setSportFilter]=useState(''), [statusFilter,setStatusFilter]=useState('');
  const [page, setPage] = useState(0), [revision, setRevision] = useState(0);
  const [view, setView] = useState(routeId == null ? 'list' : 'detail'), [selectedId, setSelectedId] = useState(routeId);
  const [list, setList] = useState({ key: null }), [detail, setDetail] = useState({ key: null });
  const [sports, setSports] = useState({ key: null }), [sportPage, setSportPage] = useState(0);
  const [form, setForm] = useState(blank), [busy, setBusy] = useState(false), [uncertain, setUncertain] = useState(false);
  const [feedback, setFeedback] = useState(''), [formError, setFormError] = useState('');
  const lock = useRef(false);
  const unknownEpoch = useRef(0);
  useEffect(() => {
    if (selectedId !== routeId) { setSelectedId(routeId); setView(routeId == null ? 'list' : 'detail'); setFormError(''); }
  }, [routeId]); // Browser Back/Forward follows the selected server identity.
  const listKey = `${page}:${revision}`, detailKey = `${selectedId}:${revision}`, sportKey = `${sportPage}:${revision}`;
  useEffect(() => {
    let active = true;
    const startedEpoch = unknownEpoch.current; // Capture at initiation, never when the response arrives.
    getOwnTeams(page).then(data => { if (active) setList({ key: listKey, data, epoch: startedEpoch }); }, error => { if (active) setList({ key: listKey, error }); });
    return () => { active = false; };
  }, [page, revision]);
  useEffect(() => {
    if (selectedId == null) return;
    let active = true;
    getTeam(selectedId).then(data => { if (active) setDetail({ key: detailKey, data }); }, error => { if (active) setDetail({ key: detailKey, error }); });
    return () => { active = false; };
  }, [selectedId, revision]);
  useEffect(() => {
    if (view !== 'create') return;
    let active = true;
    getTeamSports(sportPage).then(data => { if (active) setSports({ key: sportKey, data }); }, error => { if (active) setSports({ key: sportKey, error }); });
    return () => { active = false; };
  }, [view, sportPage, revision]);
  const listing = list.key === listKey ? list : null;
  const current = detail.key === detailKey ? detail : null;
  const sportList = sports.key === sportKey ? sports : null;
  const team = current?.data;
  const visibleTeams=(listing?.data?.content||[]).filter(t=>t.name.toLocaleLowerCase('vi').includes(query.toLocaleLowerCase('vi'))&&(!sportFilter||String(t.sportId)===sportFilter)&&(!statusFilter||t.status===statusFilter));
  const canAcknowledge = uncertain && !busy && view === 'list' && !!listing?.data && listing.epoch === unknownEpoch.current;
  function acknowledge() {
    if (!canAcknowledge) return;
    setUncertain(false); setFeedback('Đã mở lại biểu mẫu theo xác nhận của bạn; không tự gửi lại yêu cầu cũ.');
  }
  function openCreate() { setForm(blank); setFormError(''); setSportPage(0); setView('create'); }
  function edit() {
    setForm({ name: team.name, description: team.description ?? '', logoUrl: team.logoUrl ?? '', sportId: String(team.sportId) });
    setFormError(''); setView('edit');
  }
  function reconcile() {
    setView('list'); setSelectedId(null); setParams({}); setRevision(n => n + 1); setFormError('');
    // Outcome stays uncertain; reopening a form requires explicit acknowledgement below.
  }
  async function submit(event) {
    event.preventDefault(); if (lock.current || uncertain) return;
    const creating = view === 'create';
    let request = { name: form.name, description: form.description, logoUrl: form.logoUrl };
    if (creating) {
      const sportId = Number(form.sportId);
      if (!sportList?.data?.content.some(sport => sport.id === sportId && sport.status === 'ACTIVE')) {
        setFormError('Chọn môn ACTIVE từ danh sách máy chủ trên trang hiện tại.'); return;
      }
      request.sportId = sportId;
    } else if (!team) { setFormError('Tải lại chi tiết đội trước khi sửa.'); return; }
    lock.current = true; setBusy(true); setFormError(''); setFeedback('');
    try {
      const saved = creating ? await createTeam(request) : await updateTeam(team.id, request);
      setFeedback('Máy chủ đã xác nhận lưu thông tin đội. Đang tải lại dữ liệu để đối chiếu.');
      setSelectedId(saved.id); setParams({ team: String(saved.id) }); setView('detail'); setPage(0);
      setDetail({ key: `${saved.id}:${revision}`, data: saved });
      setRevision(n => n + 1); // Authoritative GET list/detail, not optimistic local insertion.
    } catch (error) {
      if (uncertainTeamMutation(error)) {
        unknownEpoch.current += 1; // Invalidates cached data and every GET initiated before this outcome.
        setUncertain(true);
        setFeedback('Chưa xác định yêu cầu đã được lưu hay chưa. Không tự gửi lại. Hãy tải lại danh sách để đối soát trước khi mở biểu mẫu mới.');
      } else setFormError(teamApiError(error));
    } finally { lock.current = false; setBusy(false); }
  }
  function field(key, label, multiline = false) {
    const Control = multiline ? Textarea : Input;
    return <label className="block space-y-2 text-sm font-medium" key={key}>{label}
      <Control aria-label={label} value={form[key]} required={key === 'name'} maxLength={key === 'name' ? 150 : key === 'description' ? 4000 : 500}
        onChange={event => setForm(previous => ({ ...previous, [key]: event.target.value }))} />
    </label>;
  }
  const statusText = value => value === 'ACTIVE' ? 'Hoạt động' : value === 'INACTIVE' ? 'Vô hiệu hóa' : value;
  const membersPanel = <TeamMembersPanel key={view === 'detail' ? team?.id ?? 'loading' : 'inbox'} teamId={view === 'detail' ? team?.id ?? null : null} />;
  return <div className="py-8"><div className="source-parity mx-auto max-w-7xl space-y-6 px-4 sm:px-6 lg:px-8">
    <section aria-label="Đội của tôi" className="space-y-6">
      <header className="flex flex-wrap items-center justify-between gap-4 border-b border-border pb-6">
        <div><span className="text-[11px] font-bold uppercase tracking-widest text-muted-foreground">ĐỘI CỦA TÔI</span>
          <h1 className="text-2xl font-black sm:text-3xl">Cùng đồng đội, tiến xa hơn.</h1>
          <p className="mt-1 text-xs text-muted-foreground">Tạo đội và cập nhật thông tin đội của bạn.</p></div>
        <div className="flex flex-wrap gap-2">
          {view !== 'list' && <Button variant="outline" disabled={busy} onClick={() => { setView('list'); setSelectedId(null); setParams({}); setFormError(''); }}><ArrowLeft className="size-4" />Danh sách đội</Button>}
          <Button variant="outline" disabled={busy} onClick={reconcile}>Tải lại để đối soát</Button>
          {view === 'list' && <Button disabled={busy || uncertain} onClick={openCreate}><Plus className="size-4" />Tạo đội mới</Button>}
        </div>
      </header>
      {feedback && <p role="status" className="rounded-lg border bg-muted p-3 text-sm">{feedback}</p>}
      {uncertain && <div role="alert" className="space-y-3 rounded-lg border border-amber-500/50 p-4 text-sm">
        <p>Kết quả chưa xác định; biểu mẫu đang khóa để tránh gửi trùng. Vui lòng tải lại danh sách và kiểm tra trước khi thao tác tiếp.</p>
        <p>Một trang không chứng minh không có đội trùng; hãy kiểm tra các trang khác và chi tiết liên quan trước khi gửi yêu cầu mới.</p>
        <Button variant="outline" disabled={!canAcknowledge} onClick={acknowledge}>Tôi đã kiểm tra danh sách, mở lại biểu mẫu</Button>
      </div>}
      {view === 'list' ? <section className="space-y-6" aria-label="Danh sách đội sở hữu">
        {!listing ? <p role="status">Đang tải danh sách đội…</p> : listing.error ? <p role="alert" className="rounded-lg border border-destructive p-3 text-sm text-destructive">{teamApiError(listing.error)}</p> : <>
          <div className="flex flex-wrap gap-3">
            <Input aria-label="Tìm tên đội trên trang" className="max-w-xs" placeholder="Tìm theo tên đội…" maxLength={150} value={query} onChange={event => setQuery(event.target.value)} />
            <select aria-label="Lọc môn trên trang" className="rounded-md border border-input bg-background p-2 text-sm" value={sportFilter} onChange={event => setSportFilter(event.target.value)}>
              <option value="">Tất cả môn thể thao</option>{[...new Map(listing.data.content.map(item => [item.sportId,item])).values()].map(item => <option key={item.sportId} value={item.sportId}>{item.sportName}</option>)}
            </select>
            <select aria-label="Lọc trạng thái trên trang" className="rounded-md border border-input bg-background p-2 text-sm" value={statusFilter} onChange={event => setStatusFilter(event.target.value)}>
              <option value="">Tất cả trạng thái</option>{[...new Set(listing.data.content.map(item => item.status))].map(status => <option key={status} value={status}>{statusText(status)}</option>)}
            </select>
          </div>
          <div className="flex flex-wrap justify-between gap-2 text-xs text-muted-foreground"><p>Bộ lọc áp dụng cho trang đang xem.</p><p>{listing.data.totalElements} đội sở hữu</p></div>
          <div className="grid gap-6 md:grid-cols-3">{visibleTeams.map(item => <Card key={item.id} className="rounded-2xl transition-shadow hover:shadow-md"><CardContent className="space-y-4 p-6 text-center">
            <div className="flex justify-center"><TeamLogo team={item} /></div>
            <div><h2 className="break-words font-bold">{item.name}</h2><p className="mt-1 text-xs text-muted-foreground">{item.sportName} · {statusText(item.status)}</p></div>
            <p className="text-sm">Bạn là chủ đội</p>
            <Button className="w-full" variant="outline" aria-label={`Xem đội ${item.name}`} onClick={() => { setSelectedId(item.id); setParams({ team: String(item.id) }); setFormError(''); setView('detail'); }}>Xem đội →</Button>
          </CardContent></Card>)}</div>
          {!visibleTeams.length && <Card className="rounded-2xl border-dashed"><CardContent className="p-8 text-center text-sm text-muted-foreground"><p>{listing.data.content.length ? 'Chưa có đội phù hợp. Bạn có thể thay đổi bộ lọc.' : 'Bạn chưa có đội sở hữu trên trang này.'}</p>{!listing.data.content.length && <p className="mt-2">Hãy tạo đội đầu tiên cùng SportHub.</p>}</CardContent></Card>}
          {listing.data.totalElements>5&&<nav aria-label="Phân trang đội" className="flex flex-wrap items-center justify-center gap-3">
            <Button variant="outline" disabled={page === 0} onClick={() => setPage(number => number - 1)}>Trước</Button><span className="text-sm">Trang {page + 1}/{Math.max(1,listing.data.totalPages)}</span>
            <Button variant="outline" disabled={page + 1 >= listing.data.totalPages} onClick={() => setPage(number => number + 1)}>Sau</Button>
          </nav>}
        </>}
      </section> : view === 'detail' ? !current ? <p role="status">Đang tải đội…</p> : current.error ? <p role="alert" className="rounded-lg border border-destructive p-3 text-sm text-destructive">{teamApiError(current.error)}</p> : <div className="grid gap-6 lg:grid-cols-3" data-testid="team-detail-layout">
        <Card className="rounded-2xl"><CardContent className="space-y-4 p-6">
          <TeamLogo team={team} /><h2 className="break-words text-xl font-bold">{team.name}</h2>
          <p className="text-sm text-muted-foreground">{team.sportName} · {statusText(team.status)}</p>
          <p className="text-sm">Chủ đội: {team.ownerName || `#${team.ownerUserId}`}</p>
          <p className="whitespace-pre-wrap break-words text-sm">{team.description || 'Chưa có mô tả.'}</p>
          <div className="flex flex-wrap gap-2"><Button variant="outline" aria-label="Sửa thông tin đội" disabled={busy || uncertain || team.status !== 'ACTIVE'} onClick={edit}><Edit className="size-4" />Chỉnh sửa đội</Button></div>
          {team.status !== 'ACTIVE' && <p className="text-sm text-muted-foreground">Đội đang vô hiệu hóa. Thông tin được giữ lại; chỉnh sửa tạm dừng.</p>}
        </CardContent></Card>
        {membersPanel}
      </div> : <Card className="max-w-2xl rounded-2xl"><CardContent className="p-6">
        <h2 className="mb-4 text-xl font-bold">{view === 'create' ? 'Tạo đội mới' : 'Chỉnh sửa đội'}</h2>
        <form onSubmit={submit} className="space-y-4" aria-busy={busy}><fieldset disabled={busy || uncertain} className="space-y-4">
          {field('name','Tên đội')}
          {view === 'create' && <div className="space-y-2"><label className="block text-sm font-medium">Môn thể thao
            <select aria-label="Môn thể thao của đội" required value={form.sportId} onChange={event => setForm(previous => ({ ...previous, sportId: event.target.value }))} className="mt-2 w-full rounded-md border border-input bg-background p-2 text-sm">
              <option value="">Chọn môn thể thao</option>{sportList?.data?.content.filter(sport => sport.status === 'ACTIVE').map(sport => <option value={sport.id} key={sport.id}>{sport.name}</option>)}
            </select></label>
            {!sportList && <p role="status">Đang tải môn thể thao…</p>}{sportList?.error && <p role="alert">{teamApiError(sportList.error)}</p>}
            {sportList?.data && sportList.data.totalPages > 1 && <div className="flex gap-2"><Button type="button" variant="outline" disabled={sportPage === 0} onClick={() => { setForm(previous => ({ ...previous, sportId: '' })); setSportPage(number => number - 1); }}>Môn trước</Button>
              <Button type="button" variant="outline" disabled={sportPage + 1 >= sportList.data.totalPages} onClick={() => { setForm(previous => ({ ...previous, sportId: '' })); setSportPage(number => number + 1); }}>Môn sau</Button></div>}
          </div>}
          {field('logoUrl','URL logo HTTPS')}
          <p className="text-xs text-muted-foreground">Dùng liên kết ảnh HTTPS có sẵn. Tải ảnh lên sẽ được hỗ trợ sau.</p>
          {field('description','Mô tả',true)}
          <div className="flex flex-wrap gap-2"><Button type="submit" disabled={busy || uncertain || (view === 'create' && !sportList?.data)}>{busy ? 'Đang chờ máy chủ…' : 'Lưu thông tin đội'}</Button>
            <Button type="button" variant="outline" disabled={busy} onClick={() => { setFormError(''); setView(selectedId == null ? 'list' : 'detail'); }}>Hủy</Button></div>
        </fieldset></form>
      </CardContent></Card>}
      {formError && <p role="alert" className="rounded-lg border border-destructive/40 p-3 text-sm text-destructive">{formError}</p>}
      {view !== 'detail' && membersPanel}
    </section>
    <section aria-label="Hạng cá nhân từ máy chủ" className="space-y-3"><h2 className="font-semibold">Hạng cá nhân — độc lập với đội</h2><RankPanel /></section>
  </div></div>;

}
