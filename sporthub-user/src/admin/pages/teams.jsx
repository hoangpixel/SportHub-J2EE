import {useEffect,useRef,useState} from 'react';
import {Link} from 'react-router-dom';
import {Card,CardContent} from '@/components/ui/card';
import {Button} from '@/components/ui/button';
import {Input} from '@/components/ui/input';
import {Textarea} from '@/components/ui/textarea';
import {Dialog,DialogContent,DialogTitle,DialogDescription} from '@/components/ui/dialog';
import TeamLogo from '@/components/teams/TeamLogo';
import TeamMembersPanel from '@/components/teams/TeamMembersPanel';
import {getAdminTeams,getAdminTeam} from '@/services/adminTeamService';
import {updateTeam,teamApiError,uncertainTeamMutation} from '@/services/teamService';
import {getPublicSports} from '@/services/parity-adapters';
import {hasPermission} from '@/services/authz';

const statusText=value=>({ACTIVE:'Hoạt động',INACTIVE:'Vô hiệu hóa'})[value]||value;
const selectClass='h-10 rounded-lg border border-input bg-background px-3 text-sm';
export default function TeamsPage(){
  const [page,setPage]=useState(0),[keyword,setKeyword]=useState(''),[sportId,setSport]=useState(''),[status,setStatus]=useState(''),[revision,refresh]=useState(0);
  const [sports,setSports]=useState([]),[sportError,setSportError]=useState(''),[state,setState]=useState({loading:true}),[selected,setSelected]=useState(null),[mode,setMode]=useState('detail');
  const [detail,setDetail]=useState({}),[form,setForm]=useState({}),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState(''),[unknown,setUnknown]=useState(null);
  const lock=useRef(false),detailTicket=useRef(0);
  const allowed=hasPermission('VIEW_TEAMS');
  const key=[page,keyword,sportId,status,revision,allowed].join(':');
  useEffect(()=>{let active=true;getPublicSports().then(r=>{if(active)setSports(r.data);},()=>{if(active)setSportError('Không tải được bộ lọc môn thể thao.');});return()=>{active=false;};},[]);
  useEffect(()=>{let active=true;setState({key,loading:true});
    if(!allowed){setState({key,error:'Bạn không có quyền xem danh sách đội.'});return;}
    getAdminTeams({page,keyword,sportId,status}).then(data=>{if(active)setState({key,data});},e=>{if(active)setState({key,error:teamApiError(e)});});
    return()=>{active=false;};
  },[key]);
  const list=state.key===key?state:{loading:true};
  async function loadDetail(id,requestedMode='detail'){
    const ticket=++detailTicket.current;setSelected(id);setMode('detail');setDetail({loading:true});setError('');setNotice('');
    try{const data=await getAdminTeam(id);if(ticket!==detailTicket.current)return;setDetail({data});
      if(requestedMode==='edit'&&data.canEditMetadata){setForm({name:data.team.name,description:data.team.description||'',logoUrl:data.team.logoUrl||''});setMode('edit');}
    }catch(e){if(ticket===detailTicket.current)setDetail({error:teamApiError(e)});}
  }
  function close(){if(busy)return;detailTicket.current++;setSelected(null);setDetail({});setError('');}
  async function submit(e){
    e.preventDefault();if(lock.current||unknown||!detail.data?.canEditMetadata)return;
    const payload={name:form.name.trim(),description:form.description.trim()||null,logoUrl:form.logoUrl.trim()||null};
    if(!payload.name){setError('Nhập tên đội.');return;}
    lock.current=true;setBusy(true);setError('');let accepted=false;
    try{await updateTeam(selected,payload);accepted=true;
      const next=await getAdminTeam(selected);
      if(next.team.name!==payload.name||next.team.description!==payload.description||next.team.logoUrl!==payload.logoUrl)throw Error('READBACK_MISMATCH');
      setDetail({data:next});setMode('detail');setNotice('Đã lưu và đọc lại thông tin đội từ máy chủ.');refresh(n=>n+1);
    }catch(e){setError(teamApiError(e));if(accepted||uncertainTeamMutation(e))setUnknown({id:selected,payload});}
    finally{lock.current=false;setBusy(false);}
  }
  async function reconcile(){
    if(lock.current||!unknown)return;lock.current=true;setBusy(true);setError('');
    try{const next=await getAdminTeam(unknown.id);const t=next.team,p=unknown.payload;
      if(t.name!==p.name||t.description!==p.description||t.logoUrl!==p.logoUrl)throw Error('UNCONFIRMED_METADATA');
      setUnknown(null);if(selected===t.id){setDetail({data:next});setMode('detail');}refresh(n=>n+1);setNotice('Đã đối chiếu thông tin đội với máy chủ.');
    }catch{setError('Chưa đối chiếu được thay đổi. Không gửi lại; hãy kiểm tra với quản trị viên.');}
    finally{lock.current=false;setBusy(false);}
  }
  const team=detail.data?.team;
  return <section className="source-parity space-y-6" aria-label="Quản lý đội thể thao"><header className="flex flex-wrap items-center justify-between gap-4 border-b pb-6"><div><p className="text-xs font-bold uppercase tracking-widest text-muted-foreground">Đội thể thao</p><h1 className="text-2xl font-black sm:text-3xl">Quản lý đội thể thao</h1><p className="mt-1 text-sm text-muted-foreground">Xem đội, chủ đội và thành viên được máy chủ xác minh.</p></div><Link className="text-sm text-primary underline" to="/my-teams">Đội của tôi / Tạo đội</Link></header>
    <div className="flex flex-wrap gap-3"><Input className="max-w-xs" aria-label="Tìm tên đội" placeholder="Tìm tên đội…" maxLength={150} value={keyword} onChange={e=>{setKeyword(e.target.value);setPage(0);}}/><select className={selectClass} aria-label="Lọc môn thể thao" value={sportId} onChange={e=>{setSport(e.target.value);setPage(0);}}><option value="">Tất cả môn thể thao</option>{sports.map(s=><option key={s.id} value={s.id}>{s.name}</option>)}</select><select className={selectClass} aria-label="Lọc trạng thái" value={status} onChange={e=>{setStatus(e.target.value);setPage(0);}}><option value="">Tất cả trạng thái</option><option value="ACTIVE">Hoạt động</option><option value="INACTIVE">Vô hiệu hóa</option></select><Button variant="outline" disabled={list.loading||busy} onClick={()=>refresh(n=>n+1)}>Tải lại danh sách</Button></div>
    {sportError&&<p role="alert">{sportError}</p>}
    {unknown&&<div role="alert" className="rounded-xl border border-amber-400 p-4 space-y-3"><p>Kết quả thay đổi đội chưa rõ. Không tự gửi lại; đối chiếu dữ liệu trước khi chỉnh sửa tiếp.</p><Button variant="outline" disabled={busy} onClick={reconcile}>Đối chiếu thông tin đội</Button></div>}
    {error&&!selected&&<p role="alert">{error}</p>}{notice&&!selected&&<p role="status">{notice}</p>}
    {list.loading?<p role="status">Đang tải danh sách đội…</p>:list.error?<div role="alert" className="rounded-xl border border-destructive p-4">{list.error}<Button variant="ghost" onClick={()=>refresh(n=>n+1)}>Thử tải lại</Button></div>:<>
      <div className="grid gap-6 sm:grid-cols-2 xl:grid-cols-3">{list.data.content.map(view=><Card key={view.team.id} className="min-w-0 rounded-2xl hover:shadow-md"><CardContent className="flex h-full flex-col items-center gap-4 p-6 text-center"><TeamLogo team={view.team}/><div><h2 className="break-words text-lg font-bold">{view.team.name}</h2><p className="text-sm text-muted-foreground">{view.team.sportName} · {statusText(view.team.status)}</p></div><p className="text-sm">Chủ đội: {view.team.ownerName||'Tài khoản #'+view.team.ownerUserId}</p><p className="text-xs text-muted-foreground">Xem thành viên và lời mời trong chi tiết.</p><div className="mt-auto flex flex-wrap justify-center gap-2"><Button variant="outline" onClick={()=>loadDetail(view.team.id)} aria-label={'Chi tiết '+view.team.name}>Chi tiết</Button>{view.canEditMetadata&&<Button variant="outline" disabled={busy||!!unknown} onClick={()=>loadDetail(view.team.id,'edit')} aria-label={'Chỉnh sửa '+view.team.name}>Chỉnh sửa</Button>}</div></CardContent></Card>)}</div>
      {!list.data.content.length&&<Card className="rounded-2xl border-dashed"><CardContent className="p-8 text-center text-muted-foreground">Chưa có đội phù hợp bộ lọc.</CardContent></Card>}
      {list.data.totalElements>5&&<nav className="flex flex-wrap items-center justify-center gap-3" aria-label="Phân trang đội"><Button variant="outline" disabled={page===0} onClick={()=>setPage(n=>n-1)}>Trước</Button><span>Trang {page+1}/{Math.max(1,list.data.totalPages)} · {list.data.totalElements} đội</span><Button variant="outline" disabled={page+1>=list.data.totalPages} onClick={()=>setPage(n=>n+1)}>Sau</Button></nav>}
    </>}
    <Dialog open={selected!==null} onOpenChange={open=>{if(!open)close();}}><DialogContent className="flex max-h-[90dvh] flex-col gap-0 overflow-hidden p-0 sm:max-w-3xl" showCloseButton={!busy}>
      <header className="shrink-0 border-b p-5 pr-12 sm:p-6"><DialogTitle>{team?.name||'Chi tiết đội'}</DialogTitle><DialogDescription>{team?team.sportName+' · '+statusText(team.status):'Đọc thông tin đội từ máy chủ.'}</DialogDescription></header>
      <div className="min-h-0 space-y-5 overflow-y-auto p-5 sm:p-6">
        {detail.loading?<p role="status">Đang tải đội…</p>:detail.error?<div role="alert">{detail.error}<Button variant="outline" onClick={()=>loadDetail(selected)}>Thử tải lại đội</Button></div>:team&&<>
          <div className="flex items-start gap-4"><TeamLogo team={team}/><div className="space-y-2"><p className="font-semibold">Chủ đội: {team.ownerName||'Tài khoản #'+team.ownerUserId}</p><p className="text-sm whitespace-pre-wrap">{team.description||'Chưa có mô tả.'}</p>{team.createdAt&&<p className="text-xs text-muted-foreground">Ngày tạo: {team.createdAt.replace('T',' ')}</p>}</div></div>
          {error&&<p role="alert" className="text-destructive">{error}</p>}{notice&&<p role="status">{notice}</p>}
          {mode==='edit'&&detail.data.canEditMetadata?<form className="space-y-4 rounded-xl border p-4" onSubmit={submit}><h2 className="font-semibold">Chỉnh sửa đội</h2><label className="block space-y-1">Tên đội<Input required maxLength={150} value={form.name} disabled={busy||!!unknown} onChange={e=>setForm(f=>({...f,name:e.target.value}))}/></label><label className="block space-y-1">Mô tả<Textarea maxLength={4000} value={form.description} disabled={busy||!!unknown} onChange={e=>setForm(f=>({...f,description:e.target.value}))}/></label><label className="block space-y-1">URL logo HTTPS<Input type="url" maxLength={500} value={form.logoUrl} disabled={busy||!!unknown} onChange={e=>setForm(f=>({...f,logoUrl:e.target.value}))}/></label><p className="text-xs text-muted-foreground">Chỉ cập nhật tên, mô tả và URL logo. Không đổi chủ đội, môn hoặc trạng thái.</p><div className="flex gap-2"><Button type="submit" disabled={busy||!!unknown}>{busy?'Đang lưu…':'Lưu thay đổi'}</Button><Button type="button" variant="outline" disabled={busy} onClick={()=>setMode('detail')}>Hủy chỉnh sửa</Button></div></form>:detail.data.canEditMetadata&&<Button variant="outline" disabled={busy||!!unknown} onClick={()=>{setForm({name:team.name,description:team.description||'',logoUrl:team.logoUrl||''});setMode('edit');}}>Chỉnh sửa thông tin đội</Button>}
          {!detail.data.canManageMembership&&<p className="rounded-lg bg-muted p-3 text-sm">Chỉ chủ đội hiện tại được mời, hủy lời mời hoặc xóa thành viên. Quyền sửa thông tin đội không cấp quyền quản lý thành viên.</p>}
          <TeamMembersPanel key={team.id} teamId={team.id} adminView/>
        </>}
      </div><footer className="flex shrink-0 justify-end border-t p-4"><Button variant="outline" disabled={busy} onClick={close}>Đóng</Button></footer>
    </DialogContent></Dialog>
  </section>;
}
