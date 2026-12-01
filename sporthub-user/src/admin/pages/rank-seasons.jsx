import '@/components/shared/parity-theme.css';
import {AdminReadState} from '@/admin/components/admin-read-state';
import { versionText, versionHelp, sourceText, statusText, navStyle } from '@/services/season-admin-copy';
import '@/admin/components/season-admin.css';
import { useEffect, useRef, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { Trophy, Plus, ArrowLeft, CalendarClock, Eye, Info, ListChecks } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Button, buttonVariants } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Dialog, DialogContent, DialogTitle, DialogDescription, DialogFooter } from '@/components/ui/dialog';
import * as api from '@/services/seasonRegistrationV2';
import {hasPermission} from '@/services/authz';
import {useSeasonCommands} from '@/admin/components/use-season-commands';
import SeasonTerminalPanel from '@/admin/components/SeasonTerminalPanel';
import {vietnamTimeToUtc, vietnamDate as localDate, seasonRow, readSeason, seasonUiError as seasonError} from '@/services/season-admin-v2';
import { getPublicSports } from '@/services/parity-adapters';
import { seasonAction, seasonLabels } from '@/services/season-contract';
import { SeasonPager, SeasonStatus, useSeasonRead } from '@/components/shared/season-ui';
import { showToast } from '@/services/toast';
import { cn } from '@/services/utils';
import { validateSeasonCreation, validCreationSports } from '@/services/season-create-form';

const selectClass = 'h-10 rounded-lg border border-input bg-background px-3 text-sm w-full';
const sportsRead = () => getPublicSports().then(r => r.data);
export const enrollmentHelp = 'Số người chơi có bản ghi tham gia mùa do máy chủ trả về; bao gồm người được ghi nhận sau khi mùa bắt đầu.';
export const seasonVersionHelp = versionHelp;
export function SeasonAdminTable({ items, sports = [] }) {
  return <div className="space-y-3">
    <p id="enrollment-help" className="flex items-start gap-2 text-xs leading-relaxed text-muted-foreground"><Info size={15} className="mt-0.5 shrink-0" aria-hidden="true"/><span>Người chơi đã ghi nhận: {enrollmentHelp}</span></p>
    <p className="text-xs text-muted-foreground xl:hidden">Cuộn ngang trong bảng để xem đầy đủ thông tin.</p>
    <div tabIndex={0} role="region" aria-label="Danh sách mùa giải, có thể cuộn ngang" className="overflow-x-auto rounded-lg focus-visible:outline-2 focus-visible:outline-ring">
      <table className="w-full min-w-[1080px] table-fixed text-left text-sm">
        <caption className="sr-only">Danh sách mùa giải xếp hạng</caption>
        <colgroup>{[230,85,130,170,150,165,150].map((width,i)=><col key={i} style={{width}}/>)}</colgroup>
        <thead><tr className="border-b bg-muted/30">{['Mùa','Môn','Trạng thái','Thời gian Việt Nam','Người chơi đã ghi nhận','Phiên bản dữ liệu','Thao tác'].map(t=><th scope="col" className="p-3 font-semibold" title={t==='Người chơi đã ghi nhận'?enrollmentHelp:t==='Phiên bản dữ liệu'?seasonVersionHelp:undefined} aria-describedby={t==='Người chơi đã ghi nhận'?'enrollment-help':t==='Phiên bản dữ liệu'?'season-version-help':undefined} key={t}>{t}</th>)}</tr></thead>
        <tbody>{items.map(s=><tr key={s.id} className="border-b hover:bg-muted/40">
          <td className="p-3 font-semibold"><span tabIndex={0} title={s.name} className="line-clamp-2 break-all rounded-sm focus:line-clamp-none focus-visible:outline-2 focus-visible:outline-ring">#{s.seasonNumber} · {s.name}</span></td>
          <td className="p-3 break-words">{sports.find(x=>String(x.id)===String(s.sportId))?.name || `Môn #${s.sportId}`}</td>
          <td className="p-3"><SeasonStatus status={s.status}/></td>
          <td className="p-3 text-xs leading-relaxed whitespace-nowrap">{localDate(s.startAt)}<br/>{localDate(s.endAt)}</td>
          <td className="p-3 tabular-nums">{s.enrollmentCount ?? 'Chưa xác định'}</td><td className="p-3">{versionText(s.version)}</td>
          <td className="p-3"><Link className={cn(buttonVariants({variant:'outline',size:'sm'}))} to={`/admin/rank-seasons/${s.id}?sportId=${s.sportId}`} aria-label={`Xem chi tiết mùa ${s.seasonNumber}: ${s.name}`}><Eye size={15} aria-hidden="true"/>Xem chi tiết</Link></td>
        </tr>)}</tbody>
      </table>
    </div>
    <p id="season-version-help" className="flex items-start gap-2 text-xs leading-relaxed text-muted-foreground"><Info size={15} className="mt-0.5 shrink-0" aria-hidden="true"/><span>Phiên bản dữ liệu: {seasonVersionHelp}</span></p>
  </div>;
}
export function SeasonFilters({ sports, sportId, onSport }) {
  return <label className="space-y-1 text-sm font-medium">Môn thể thao<select className={selectClass} aria-label="Môn thể thao" value={sportId} onChange={e => onSport(e.target.value)}><option value="">Chọn môn thể thao</option>{sports.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}</select></label>;
}
export function CreateSeasonDialog({ open, close, sports, onCreated, onError, openerRef, onSubmit, available = false, blocked = false }) {
  const [form, setForm] = useState({ sportId:'', seasonNumber:'', name:'', startAt:'', endAt:'' });
  const [busy, setBusy] = useState(false), [error, setError] = useState('');
  const lock = useRef(false);
  const [touched,setTouched]=useState({});
  const choices=validCreationSports(sports);
  const fields=validateSeasonCreation(form,sports,vietnamTimeToUtc);
  const zone='Việt Nam (UTC+07:00)';
  const invalid=Object.keys(fields).length>0;
  function change(key,value){setForm(previous=>({...previous,[key]:value}));setTouched(previous=>({...previous,[key]:true}));setError('');}
  const fieldError=key=>touched[key]&&fields[key];
  function input(key,label,type,helper){return <div className="min-w-0 space-y-2"><Label htmlFor={`create-${key}`}>{label}</Label><Input id={`create-${key}`} className="h-11 w-full min-w-0 bg-background" type={type} required min={type==='number'?1:undefined} max={type==='number'?2147483647:undefined} step={type==='number'?1:undefined} maxLength={key==='name'?150:undefined} disabled={busy || blocked} value={form[key]} onChange={e=>change(key,e.target.value)} onBlur={()=>setTouched(p=>({...p,[key]:true}))} aria-invalid={!!fieldError(key)} aria-describedby={`create-${key}-help${fieldError(key)?` create-${key}-error`:''}`}/><p id={`create-${key}-help`} className="text-xs leading-relaxed text-muted-foreground">{helper}</p>{fieldError(key)&&<p id={`create-${key}-error`} role="alert" className="text-xs text-destructive">{fieldError(key)}</p>}</div>;}
  async function submit(e) {
    e.preventDefault(); if (lock.current || !available || blocked) return;
    setTouched({sportId:true,seasonNumber:true,name:true,startAt:true,endAt:true});
    if(invalid)return;
    let payload; try { payload = {number:Number(form.seasonNumber),name:form.name.trim(),startAt:vietnamTimeToUtc(form.startAt),endAt:vietnamTimeToUtc(form.endAt)}; } catch (err) { setError(err.message); return; }
    lock.current = true; setBusy(true); setError('');
    try {
      const result = await onSubmit(form.sportId, 'CREATE', payload);
      if (!result) return;
      onCreated(result, form.sportId); close();
      showToast('Đã tạo mùa và đọc lại dữ liệu máy chủ.', 'success');
    } catch (err) { setError(seasonError(err)); onError?.(err); }
    finally { lock.current = false; setBusy(false); }
  }
  return <Dialog open={open} onOpenChange={value => { if (!value && !busy) close(); }}><DialogContent finalFocus={openerRef} className="flex max-h-[90dvh] flex-col gap-0 overflow-hidden p-0 sm:max-w-2xl" showCloseButton={!busy}>
    <header className="shrink-0 border-b p-5 pr-14 sm:p-6 sm:pr-14"><div className="flex items-start gap-3"><span className="rounded-xl bg-primary/10 p-2.5 text-primary"><CalendarClock className="size-5" aria-hidden="true"/></span><div className="space-y-2"><DialogTitle className="text-xl">Tạo mùa xếp hạng</DialogTitle><DialogDescription className="text-sm leading-relaxed">Thiết lập mùa cho một môn thể thao. Tạo mùa không thay đổi Elo hoặc tự kích hoạt mùa.</DialogDescription></div></div></header>
    <form onSubmit={submit} noValidate className="flex min-h-0 flex-1 flex-col" aria-busy={busy}>
      <div className="min-h-0 space-y-6 overflow-y-auto p-5 sm:p-6">
        <fieldset disabled={busy || blocked} className="space-y-4"><legend className="mb-3 text-sm font-semibold">Thông tin mùa giải</legend><div className="grid items-start gap-4 sm:grid-cols-2"><div className="space-y-2"><Label htmlFor="create-sportId">Môn thể thao</Label><select id="create-sportId" required className="h-11 w-full rounded-lg border border-input bg-background px-3 text-sm focus-visible:outline-2 focus-visible:outline-ring" value={form.sportId} onChange={e=>change('sportId',e.target.value)} onBlur={()=>setTouched(p=>({...p,sportId:true}))} disabled={busy||blocked||!choices.length} aria-invalid={!!fieldError('sportId')} aria-describedby={`create-sport-help${fieldError('sportId')?' create-sport-error':''}`}><option value="" disabled>Chọn môn thể thao</option>{choices.map(s=><option key={s.id} value={s.id}>{s.name}</option>)}</select><p id="create-sport-help" role={!choices.length?'status':undefined} className="text-xs text-muted-foreground">{choices.length?'Mỗi mùa chỉ thuộc một môn thể thao.':'Chưa có môn thể thao hợp lệ. Hãy tải lại danh sách trước khi tạo mùa.'}</p>{fieldError('sportId')&&<p id="create-sport-error" role="alert" className="text-xs text-destructive">{fieldError('sportId')}</p>}</div>{input('seasonNumber','Số mùa','number','Số nguyên dương, duy nhất trong môn đã chọn.')}</div>{input('name','Tên mùa giải','text','Tên hiển thị cho người chơi, tối đa 150 ký tự.')}</fieldset>
        <fieldset disabled={busy || blocked} className="space-y-4 rounded-xl border bg-muted/20 p-4"><legend className="px-1 text-sm font-semibold">Lịch mùa giải</legend><p className="flex items-center gap-2 text-xs text-muted-foreground"><CalendarClock className="size-4 shrink-0" aria-hidden="true"/>Giờ {zone}. Máy chủ lưu UTC; thời điểm kết thúc không thuộc kỳ mùa.</p><div className="grid items-start gap-4 sm:grid-cols-2">{input('startAt','Bắt đầu (giờ Việt Nam)','datetime-local','Chọn đầy đủ ngày và giờ bắt đầu.')}{input('endAt','Kết thúc (giờ Việt Nam)','datetime-local','Phải sau thời điểm bắt đầu; giữ đúng thời lượng dự kiến.')}</div></fieldset>
        {error&&<p role="alert" className="rounded-xl border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive">{error}</p>}
      </div>
      <footer className="flex shrink-0 items-center justify-end gap-3 border-t bg-muted/20 p-4 sm:px-6"><Button type="button" variant="outline" disabled={busy} onClick={close}>Hủy</Button><Button type="submit" disabled={busy || blocked || !available || invalid}><Plus className="size-4" aria-hidden="true"/>{busy?'Đang tạo…':'Tạo mùa'}</Button></footer>
    </form></DialogContent></Dialog>;
}
function WorkflowNotice({capability, commands, permitted, onReconciled}) {
  return <>
    {!permitted && <p role="alert">Bạn không có quyền quản lý mùa.</p>}
    {!capability.loading && !capability.data?.available && <p role="status" className="rounded-xl border bg-muted/20 p-4 text-sm">Chức năng quản lý mùa hiện chưa khả dụng. Không gửi thao tác khi máy chủ chưa sẵn sàng.</p>}
    {capability.error && <p role="alert">{seasonError(capability.error)}</p>}
    {commands.error && <p role="alert" className="text-destructive">{commands.error}</p>}
    {commands.pending && <div className="rounded-xl border border-amber-400 p-4 space-y-3" role="status"><p>Kết quả thao tác chưa được xác nhận. Không gửi lại; đối chiếu dữ liệu máy chủ trước khi tiếp tục.</p><Button variant="outline" disabled={commands.busy || !capability.data?.available || !permitted} onClick={async()=>{const row=await commands.reconcile();if(row)onReconciled?.(row);}}>Đối chiếu kết quả với máy chủ</Button></div>}
  </>;
}
export default function RankSeasonsPage() {
  const createOpener = useRef(null);
  const [sportId,setSport] = useState(''), [status,setStatus] = useState(''), [category,setCategory] = useState(''), [search,setSearch] = useState(''), [page,setPage] = useState(1), [create,setCreate] = useState(false);
  const sports = useSeasonRead(sportsRead);
  const capability = useSeasonRead(api.capabilities);
  const permitted = hasPermission('MANAGE_RANK_SEASONS');
  const enabled = capability.data?.available === true && permitted;
  const commands = useSeasonCommands(enabled, permitted);
  useEffect(()=>{if(sports.data?.length)setSport(String(sports.data[0].id));},[sports.data]);
  const list = useSeasonRead(()=>enabled && sportId ? api.seasonList(sportId,page-1,{keyword:search,status}) : null,[enabled,sportId,page,search,status]);
  const items = (list.data?.content || []).map(seasonRow).filter(s=>!category || (category==='current' ? s.status==='ACTIVE' : category==='upcoming' ? s.status==='UPCOMING' : ['CLOSING','CLOSED','VOIDED'].includes(s.status)));
  const change = setter => value => {setter(value);setPage(1);};
  function created(row, sport) {setSport(String(sport));setPage(1);setStatus('');setCategory('');setSearch('');list.retry();}
  return <div className="source-parity season-admin space-y-6"><header className="flex flex-wrap items-center justify-between gap-4"><div><p className="text-sm font-semibold text-primary flex items-center gap-2"><Trophy size={18}/> Quản trị xếp hạng</p><h1 className="text-3xl font-bold mt-2">Mùa xếp hạng</h1><p className="text-muted-foreground mt-2">Theo dõi vòng đời mùa theo từng môn thể thao.</p></div><Button ref={createOpener} disabled={!permitted || commands.busy || !!commands.pending} onClick={()=>setCreate(true)}><Plus size={16}/> Tạo mùa</Button></header>
    <WorkflowNotice capability={capability} commands={commands} permitted={permitted} onReconciled={row=>{created(row,row.sportId);setCreate(false);}}/>
    <details className="rounded-xl border p-4"><summary className="cursor-pointer rounded font-semibold focus-visible:outline-2 focus-visible:outline-ring">Công cụ quản trị nâng cao</summary><p className="mt-2 text-sm text-muted-foreground">Kiểm tra điều kiện nâng cao, lịch tự động, nhật ký đầy đủ, hủy và chốt mùa chưa được kết nối với dịch vụ hiện tại. Các công cụ chỉ xem giữ nguyên trạng thái chưa khả dụng; không tự chốt mùa hoặc reset Elo.</p><nav aria-label="Công cụ quản lý mùa giải" className="mt-3 flex flex-wrap gap-3"><Link className={navStyle} to="/admin/rank-seasons/readiness"><ListChecks size={17}/>Kiểm tra điều kiện</Link><Link className={navStyle} to="/admin/rank-seasons/scheduler"><CalendarClock size={17}/>Lịch tự động</Link></nav></details>
    <Card><CardContent className="space-y-5"><div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4"><SeasonFilters sports={sports.data || []} sportId={sportId} onSport={change(setSport)}/><label className="text-sm space-y-1">Nhóm (trang hiện tại)<select aria-label="Nhóm mùa" className={selectClass} value={category} onChange={e=>setCategory(e.target.value)}><option value="">Tất cả</option><option value="current">Hiện tại</option><option value="upcoming">Sắp diễn ra</option><option value="history">Lịch sử</option></select></label><label className="text-sm space-y-1">Trạng thái<select aria-label="Trạng thái mùa" className={selectClass} value={status} onChange={e=>change(setStatus)(e.target.value)}><option value="">Tất cả</option>{Object.entries(seasonLabels).map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label><label className="text-sm space-y-1">Tìm tên mùa<Input aria-label="Tìm tên mùa" maxLength={150} value={search} onChange={e=>change(setSearch)(e.target.value)}/></label></div>
      {sports.error && <p role="alert">Không tải được danh sách môn thể thao.</p>}
      <p className="text-xs text-muted-foreground">Danh sách theo môn, tên, trạng thái và phân trang được đọc từ máy chủ. Nhóm chỉ lọc trên trang hiện tại; tổng số vẫn là tổng do máy chủ trả về. Thời gian hiển thị theo Việt Nam (UTC+07:00).</p>
      <Button variant="outline" disabled={list.loading || !enabled || !sportId || commands.busy} onClick={list.retry}>Tải lại danh sách</Button>
      <AdminReadState loading={list.loading || capability.loading} empty={!!list.data && !items.length}/>
      {list.error && <p role="alert">{seasonError(list.error)}</p>}
      <SeasonAdminTable items={items} sports={sports.data || []}/>
      {list.data && <SeasonPager total={list.data.total} page={page} size={20} onPage={setPage} disabled={list.loading || commands.busy}/>}
    </CardContent></Card>
    <CreateSeasonDialog key={create?'open':'closed'} openerRef={createOpener} open={create} close={()=>setCreate(false)} sports={sports.data || []} available={enabled} blocked={!!commands.pending} onSubmit={commands.execute} onCreated={created}/>
  </div>;
}
export function LifecycleAudit({ audits }) {
  return <div tabIndex={0} role="region" aria-label="Lịch sử chuyển trạng thái, có thể cuộn ngang" className="overflow-x-auto rounded-lg focus-visible:outline-2 focus-visible:outline-ring"><table className="w-full text-sm text-left"><caption className="text-left font-semibold py-3">Lịch sử chuyển trạng thái</caption><thead><tr className="border-b">{['Nguồn / Người thực hiện','Chuyển trạng thái','Phiên bản dữ liệu','Thời điểm địa phương'].map(t => <th key={t} scope="col" className="p-2">{t}</th>)}</tr></thead><tbody>{audits.items.map(a => <tr className="border-b" key={a.id}><td className="p-2">{sourceText(a.source)} · {a.actorUserId ? `Người dùng #${a.actorUserId}` : 'Hệ thống'}</td><td className="p-2">{a.previousStatus ? statusText(a.previousStatus) : 'Tạo mới'} → {statusText(a.newStatus)}</td><td className="p-2">{versionText(a.previousVersion)} → {versionText(a.newVersion)}</td><td className="p-2">{localDate(a.occurredAt)}</td></tr>)}</tbody></table>{audits.total === 0 && <p className="py-3 text-muted-foreground">Chưa có lịch sử chuyển trạng thái được ghi nhận.</p>}</div>;
}
export function RankSeasonDetailPage() {
  const { id } = useParams();
  return <SeasonDetail key={id} id={id}/>;
}
export function SeasonDetail({id}) {
  const [params] = useSearchParams();
  const [sportId,setSport] = useState(params.get('sportId') || '');
  const [action,setAction] = useState(null);
  const sports = useSeasonRead(sportsRead), capability = useSeasonRead(api.capabilities);
  const permitted = hasPermission('MANAGE_RANK_SEASONS');
  const enabled = capability.data?.available === true && permitted;
  const commands = useSeasonCommands(enabled,permitted);
  const detail = useSeasonRead(()=>enabled && sportId ? readSeason(sportId,id) : null,[enabled,sportId,id]);
  const season = detail.data;
  const possible = seasonAction(season);
  async function submit(e) {
    e.preventDefault();
    if(!season || !action)return;
    try {
      const row = await commands.execute(sportId,action,{seasonId:season.id,expectedVersion:season.version});
      if(row){setAction(null);detail.retry();showToast('Đã cập nhật và đọc lại dữ liệu máy chủ.','success');}
    } catch {setAction(null);detail.retry();}
  }
  return <div className="source-parity season-admin space-y-6"><div className="flex flex-wrap justify-between gap-3"><Link className="text-primary inline-flex gap-2" to="/admin/rank-seasons"><ArrowLeft size={18}/> Danh sách mùa</Link><Button variant="outline" disabled={!enabled || !sportId || detail.loading || commands.busy} onClick={detail.retry}>Làm mới trạng thái mùa</Button></div>
    <WorkflowNotice capability={capability} commands={commands} permitted={permitted} onReconciled={()=>{setAction(null);detail.retry();}}/>
    <SeasonFilters sports={sports.data || []} sportId={sportId} onSport={setSport}/>
    {!sportId && <p role="status">Chọn môn thể thao để đọc mùa từ máy chủ.</p>}
    <AdminReadState loading={detail.loading || capability.loading}/>{detail.error && <p role="alert">{seasonError(detail.error)}</p>}
    {season && <Card><CardContent className="space-y-5"><div className="flex flex-wrap items-start justify-between gap-3"><div><h1 className="text-2xl font-bold">#{season.seasonNumber} · {season.name}</h1><p className="text-muted-foreground">{sports.data?.find(s=>String(s.id)===season.sportId)?.name || 'Môn #'+season.sportId}</p></div><SeasonStatus status={season.status}/></div><dl className="grid gap-4 sm:grid-cols-2">{[['Bắt đầu (giờ Việt Nam)',localDate(season.startAt)],['Kết thúc (giờ Việt Nam)',localDate(season.endAt)],['Phiên bản dữ liệu',versionText(season.version)],['Người chơi đã ghi nhận',season.enrollmentCount],['Bằng chứng kích hoạt mùa',localDate(season.activatedAt)]].map(([label,value])=><div key={label}><dt className="text-sm text-muted-foreground">{label}</dt><dd className="font-medium">{value}</dd></div>)}</dl>
      <p className="rounded-xl bg-muted p-4 text-sm">Ngừng nhận trận mới chỉ chuyển mùa sang đối soát. Không chốt mùa hoặc reset Elo. Máy chủ xác minh quyền, thời gian, trận đấu và enrollment trong cùng giao dịch.</p>
      {possible && <Button disabled={!enabled || commands.busy || !!commands.pending || detail.loading} onClick={()=>{commands.clearError();setAction(possible.toUpperCase());}}>{possible==='activate'?'Kích hoạt mùa':'Ngừng nhận trận xếp hạng mới'}</Button>}
      <SeasonTerminalPanel key={`${season.id}:${season.version}`} season={season} onSaved={detail.retry}/>
    </CardContent></Card>}
    <Dialog open={!!action} onOpenChange={value=>{if(!value&&!commands.busy)setAction(null);}}><DialogContent showCloseButton={!commands.busy}><DialogTitle>{action==='CLOSE'?'Ngừng nhận trận xếp hạng mới':'Xác nhận kích hoạt mùa'}</DialogTitle><DialogDescription>{season?.name} · {versionText(season?.version)}. Máy chủ kiểm tra lại điều kiện trước khi lưu. Thao tác không chốt mùa hay reset Elo.</DialogDescription><form onSubmit={submit} className="space-y-4"><DialogFooter><Button type="button" variant="outline" disabled={commands.busy} onClick={()=>setAction(null)}>Hủy</Button><Button type="submit" disabled={!enabled || commands.busy || !!commands.pending}>{commands.busy?'Đang xử lý…':'Xác nhận'}</Button></DialogFooter></form></DialogContent></Dialog>
  </div>;
}
export { Findings, ReadinessView, RankReadinessPage, SchedulerView, RankSchedulerPage } from '@/admin/components/season-monitoring';
