import { useEffect, useRef, useState } from 'react';
import TeamMembershipCard from './TeamMembershipCard';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import {Dialog,DialogContent,DialogTitle,DialogDescription} from '@/components/ui/dialog';
import { getMembers, getInvitations, getJoinedTeams, lookupInvitee, newMembershipIntent, executeMembership, membershipError, membershipUnknown } from '@/services/teamMembershipService';

const label = { INVITED:'Đang chờ phản hồi', ACTIVE:'Đang hoạt động', DECLINED:'Đã từ chối', CANCELLED:'Đã hủy', LEFT:'Đã rời đội', REMOVED:'Đã xóa' };
function MembershipActionDialog({modal,title,busy,onClose,children}) {
  return modal ? <Dialog open onOpenChange={open=>{if(!open&&!busy)onClose();}}><DialogContent className="max-h-[85dvh] overflow-y-auto sm:max-w-lg" showCloseButton={!busy}><DialogTitle>{title}</DialogTitle><DialogDescription>Máy chủ kiểm tra quyền và xác nhận thao tác. Không chấp nhận lời mời thay người nhận.</DialogDescription>{children}</DialogContent></Dialog>
    : <section role="dialog" aria-label={title} className="space-y-4 rounded-xl border bg-background p-5"><h3 className="font-semibold">{title}</h3>{children}</section>;
}
export default function TeamMembersPanel({ teamId = null, adminView = false }) {
  const [page,setPage]=useState(0),[joinedPage,setJoinedPage]=useState(0),[revision,refresh]=useState(0),[state,setState]=useState({}),[busy,setBusy]=useState(false);
  const [dialog,setDialog]=useState(null),[email,setEmail]=useState(''),[candidate,setCandidate]=useState(null),[reason,setReason]=useState('');
  const [error,setError]=useState(''),[notice,setNotice]=useState(''),[unknown,setUnknown]=useState(false),[reconciled,setReconciled]=useState(false);
  const lock=useRef(false),epoch=useRef(0);
  const key=String(teamId)+':'+page+':'+joinedPage+':'+revision;
  useEffect(()=>{setPage(0);setJoinedPage(0);setDialog(null);setCandidate(null);setError('');setNotice('');},[teamId]);
  useEffect(()=>{
    let active=true;const started=epoch.current;
    (teamId ? getMembers(teamId,page) : Promise.all([getInvitations(page),getJoinedTeams(joinedPage)]).then(([invitations,joined])=>({ ...invitations, joined }))).then(data=>{
      if(active){setState({key,data});if(started===epoch.current)setReconciled(true);}
    },e=>{if(active){setState({key,error:membershipError(e)});setReconciled(false);}});
    return()=>{active=false;};
  },[teamId,page,joinedPage,revision]);
  const loaded=state.key===key ? state : null;
  const data=loaded?.data, entries=teamId ? data?.members : data;
  const totalPages=Math.max(1,entries?.totalPages||0);
  const owner=teamId && data?.actorUserId===data?.ownerUserId;
  const available=!!data && !busy && !unknown;
  async function search(e){
    e.preventDefault();if(lock.current)return;lock.current=true;setBusy(true);setError('');setCandidate(null);
    try{setCandidate(await lookupInvitee(teamId,email));}catch(e){setError(membershipError(e));}finally{lock.current=false;setBusy(false);}
  }
  function open(operation,row){setError('');setReason('');setCandidate(null);setDialog({operation,row});}
  async function submit(){
    if(lock.current||unknown)return;
    const subject=dialog.operation==='invite'?candidate:dialog.row;if(!subject)return;
    if(dialog.operation==='remove'&&!reason.trim()){setError('Nhập lý do xóa thành viên.');return;}
    let intent;
    try{intent=newMembershipIntent(dialog.operation,teamId||subject.teamId,subject,dialog.operation==='remove'?reason:null);}catch{setError('Trình duyệt không thể tạo yêu cầu an toàn.');return;}
    lock.current=true;setBusy(true);setError('');setNotice('');
    try{
      await executeMembership(intent);
      setNotice('Máy chủ đã xác nhận thao tác. Đang tải lại danh sách.');setDialog(null);setCandidate(null);setPage(0);setJoinedPage(0);refresh(n=>n+1);
    }catch(e){
      setError(membershipError(e));
      if(membershipUnknown(e)){epoch.current+=1;setUnknown(true);setReconciled(false);}
    }finally{lock.current=false;setBusy(false);}
  }
  return <Card className="rounded-2xl lg:col-span-2"><CardContent className="space-y-4 p-6">
    <div className="flex flex-wrap items-center justify-between gap-3"><h2 className="font-bold">{teamId?'Thành viên của đội':'Lời mời tham gia đội'}</h2>
      <Button variant="outline" disabled={busy} onClick={()=>{setReconciled(false);refresh(n=>n+1);}}>Tải lại thành viên</Button></div>
    {notice&&<p role="status">{notice}</p>}{error&&<p role="alert" className="text-sm text-destructive">{error}</p>}
    {unknown&&<div role="alert" className="space-y-2 text-sm"><p>Kết quả chưa xác định. Không gửi lại thao tác trước khi đối chiếu danh sách và lời mời liên quan.</p>
      <Button variant="outline" disabled={!reconciled||!data||busy} onClick={()=>{setUnknown(false);setDialog(null);setCandidate(null);setError('');}}>Tôi đã kiểm tra, tiếp tục</Button></div>}
    {!loaded?<p role="status">Đang tải thành viên…</p>:loaded.error?<p role="alert" className="text-sm text-muted-foreground">{loaded.error}</p>:<>
      {!entries.content.length&&<p className="text-sm text-muted-foreground">{teamId?'Chưa có thành viên hoặc lời mời đang chờ. Chủ đội không tự động trở thành thành viên.':'Không có lời mời đang chờ.'}</p>}
      {!teamId&&<section aria-label="Đội đang tham gia" className="space-y-4"><h3 className="text-sm font-semibold">Đội đang tham gia</h3>
        {!data.joined.content.length&&<p className="text-sm text-muted-foreground">Chưa có đội tham gia với tư cách thành viên ACTIVE.</p>}
        <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">{data.joined.content.map(t=><TeamMembershipCard key={t.id} team={t}/>)}</div>
        {data.joined.totalElements>5&&<nav aria-label="Phân trang đội tham gia" className="flex flex-wrap items-center justify-center gap-3"><Button variant="outline" disabled={busy||joinedPage===0} onClick={()=>setJoinedPage(n=>n-1)}>Trang trước</Button><span>{joinedPage+1}/{Math.max(1,data.joined.totalPages)}</span><Button variant="outline" disabled={busy||joinedPage+1>=data.joined.totalPages} onClick={()=>setJoinedPage(n=>n+1)}>Trang sau</Button></nav>}
      </section>}
      {adminView&&<p className="text-xs text-muted-foreground">Thành viên và lời mời được phân nhóm trong trang hiện tại. Tổng {entries.totalElements} bản ghi; chủ đội không được tự tính là người chơi ACTIVE.</p>}
      <ul className={teamId ? "divide-y" : "grid gap-4 sm:grid-cols-2 xl:grid-cols-3"}>{(adminView?[...entries.content].sort((a,b)=>a.status.localeCompare(b.status)):entries.content).map((m,index,all)=><li key={m.membershipId} className={teamId ? "flex flex-wrap items-center justify-between gap-3 py-3" : "min-w-0"} >
        {adminView&&(index===0||all[index-1].status!==m.status)&&<h3 className="w-full text-sm font-semibold">{m.status==='ACTIVE'?'Thành viên ACTIVE':'Lời mời đang chờ'} (trang hiện tại)</h3>}
        {!teamId?<TeamMembershipCard pending team={{id:m.teamId,name:m.teamName,sportName:m.sportName,status:m.teamStatus,logoUrl:m.logoUrl}}><Button disabled={!available} onClick={()=>open('accept',m)}>Chấp nhận</Button><Button variant="outline" disabled={!available} onClick={()=>open('decline',m)}>Từ chối</Button></TeamMembershipCard>:<>
        <div><p className="text-sm font-semibold">{m.displayName} <span className="font-normal text-muted-foreground">@{m.username}</span></p><p className="text-xs text-muted-foreground">{!teamId&&m.teamName+' · '}{label[m.status]}{adminView&&' · Vai trò: '+(m.teamRole==='MEMBER'?'Thành viên':m.teamRole||'Chưa có dữ liệu')}</p></div>
        <div className="flex flex-wrap gap-2">
          {owner&&m.status==='INVITED'&&<Button variant="outline" disabled={!available} onClick={()=>open('cancel',m)}>Hủy lời mời</Button>}
          {owner&&m.status==='ACTIVE'&&m.userId!==data.ownerUserId&&<Button variant="outline" disabled={!available||!data.teamActive} onClick={()=>open('remove',m)}>Xóa {m.displayName}</Button>}
          {m.status==='ACTIVE'&&m.userId===data.actorUserId&&m.userId!==data.ownerUserId&&<Button variant="outline" disabled={!available||!data.teamActive} onClick={()=>open('leave',m)}>Rời đội</Button>}
        </div>
      </>}
      </li>)}</ul>
      {entries.totalElements>5&&<nav aria-label={teamId?"Phân trang thành viên":"Phân trang lời mời"} className="flex items-center gap-3"><Button variant="outline" disabled={busy||page===0} onClick={()=>setPage(n=>n-1)}>Trang trước</Button><span>{page+1}/{totalPages}</span><Button variant="outline" disabled={busy||page+1>=totalPages} onClick={()=>setPage(n=>n+1)}>Trang sau</Button></nav>}
    </>}
    <div className="flex flex-wrap gap-2">
      <Button variant="outline" disabled={!available||!owner||!data?.teamActive} onClick={()=>{open('invite',null);setEmail('');}}>Mời thành viên</Button>
      {(!owner||!available)&&<Button variant="outline" disabled>Xóa thành viên</Button>}
      <Button variant="outline" disabled>Đăng ký giải</Button>
    </div>
    {!teamId&&<p className="text-xs text-muted-foreground">Mở chi tiết đội để mời hoặc quản lý thành viên của đội đó.</p>}
    {dialog&&<MembershipActionDialog modal={adminView} busy={busy} onClose={()=>setDialog(null)} title={dialog.operation==='invite'?'Mời thành viên vào đội':'Xác nhận thành viên'}>
      <p className="font-semibold">{dialog.operation==='invite'?'Mời tài khoản đã đăng ký':'Xác nhận thao tác với '+dialog.row.displayName}</p>
      {dialog.operation==='invite'&&<form onSubmit={search} className="space-y-3"><label className="block text-sm">Email tài khoản<Input type="email" required maxLength={150} value={email} disabled={busy||unknown} onChange={e=>{setEmail(e.target.value);setCandidate(null);}}/></label><Button type="submit" variant="outline" disabled={busy||unknown}>Tìm tài khoản</Button></form>}
      {candidate&&<p>{candidate.displayName} (@{candidate.username}) — chỉ gửi lời mời; người nhận cần chấp nhận.</p>}
      {dialog.operation==='remove'&&<label className="block text-sm">Lý do xóa<Input required maxLength={500} value={reason} disabled={busy||unknown} onChange={e=>setReason(e.target.value)}/></label>}
      <div className="flex gap-2"><Button disabled={busy||unknown||(dialog.operation==='invite'&&!candidate)} onClick={submit}>{busy?'Đang chờ máy chủ…':'Xác nhận'}</Button><Button variant="outline" disabled={busy} onClick={()=>setDialog(null)}>Hủy</Button></div>
    </MembershipActionDialog>}
  </CardContent></Card>;
}
