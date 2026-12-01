import {useCallback,useId,useRef,useState} from 'react';
import {CalendarDays,Clock3,MapPin,Users} from 'lucide-react';
import TournamentFormatOptions from './TournamentFormatOptions';
import RegistrationWorkflowV2 from './RegistrationWorkflowV2';
import TournamentStartPanel from './TournamentStartPanel';
import TournamentResultsPanel from './TournamentResultV2Panel';
import {supportedCounts,formatOptions} from '@/services/tournamentFormats';
import {TournamentStatus,dateRange} from './TournamentManagementCards';
function Section({title,icon:Icon,children}){return <section className="grid min-w-0 gap-3 rounded-xl border border-border/60 p-4"><h3 className="flex items-center gap-2 text-sm font-semibold"><Icon aria-hidden="true" className="size-4 text-primary"/>{title}</h3>{children}</section>;}
function Stat({label,value}){return <div className="min-w-0 rounded-xl border bg-muted/25 p-4"><dt className="text-xs text-muted-foreground">{label}</dt><dd className="mt-1 break-words text-xl font-semibold tabular-nums">{value??'Chưa tải'}</dd></div>;}
const tabs=[['overview','Tổng quan'],['registration','Đăng ký & duyệt đội'],['format','Thể thức & lịch đấu'],['results','Kết quả & bảng điểm']];
export default function TournamentManagementDetail({row,statusNames,onBusyChange}){
 const [tab,setTab]=useState(row.status==='ONGOING'||row.status==='COMPLETED'?'format':'overview'),[visited,setVisited]=useState({registration:true}),[inventory,setInventory]=useState(null);
 const chosen=useRef(false),defaultsApplied=useRef(false),buttons=useRef([]),prefix=useId();
 const receive=useCallback(value=>{setInventory(value);if(!defaultsApplied.current){defaultsApplied.current=true;if(!chosen.current&&row.status==='UPCOMING'&&BigInt(value.pending)>0n)setTab('registration');}},[row.status]);
 function select(id){chosen.current=true;setTab(id);setVisited(old=>({...old,[id]:true}));}
 function navigate(event,index){let next;if(event.key==='ArrowRight')next=(index+1)%tabs.length;else if(event.key==='ArrowLeft')next=(index+tabs.length-1)%tabs.length;else if(event.key==='Home')next=0;else if(event.key==='End')next=tabs.length-1;else return;event.preventDefault();select(tabs[next][0]);buttons.current[next]?.focus();}
 const summary=inventory?{total:String(BigInt(inventory.pending)+BigInt(inventory.approved)+BigInt(inventory.rejected)),pending:inventory.pending,approved:inventory.approved+'/'+inventory.maximum,rejected:inventory.rejected}:null;
 return <div className="min-w-0 space-y-5">
  <div role="tablist" aria-label="Quản lý giải đấu" className="grid grid-cols-2 gap-1 rounded-xl bg-muted/50 p-1 md:grid-cols-4">{tabs.map(([id,label],index)=><button key={id} ref={node=>buttons.current[index]=node} id={prefix+'-'+id} type="button" role="tab" aria-selected={tab===id} aria-controls={prefix+'-panel-'+id} tabIndex={tab===id?0:-1} onKeyDown={e=>navigate(e,index)} onClick={()=>select(id)} className={'min-w-0 rounded-lg px-3 py-3 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-ring sm:text-sm '+(tab===id?'bg-background text-primary shadow-sm':'text-muted-foreground hover:bg-background/60')}>{label}</button>)}</div>
  <section role="tabpanel" id={prefix+'-panel-overview'} aria-labelledby={prefix+'-overview'} hidden={tab!=='overview'} className="min-w-0 space-y-4">
   <section className="rounded-xl bg-muted/25 p-4"><div className="flex flex-wrap items-start justify-between gap-2"><div><p className="text-xs font-medium text-primary">{row.sportName}</p><h2 className="mt-1 break-words text-xl font-semibold">{row.name}</h2></div><TournamentStatus value={row.status} names={statusNames}/></div><p className="mt-3 whitespace-pre-wrap break-words text-sm text-muted-foreground">{row.description||'Chưa có mô tả'}</p><p className="mt-3 text-xs text-muted-foreground">Mùa liên kết: {inventory?'#'+inventory.seasonId:'Chưa tải được từ máy chủ'} · Phiên bản quản lý: {row.version??'Dữ liệu cũ — chỉ đọc'}</p></section>
   <dl className="grid grid-cols-2 gap-3 xl:grid-cols-4"><Stat label="Tổng số đăng ký" value={summary?.total}/><Stat label="Chờ duyệt" value={summary?.pending}/><Stat label="Đã duyệt / sức chứa" value={summary?.approved}/><Stat label="Bị từ chối" value={summary?.rejected}/></dl>
   {!inventory&&<p className="text-xs text-muted-foreground">Thống kê đăng ký chỉ hiển thị sau khi máy chủ xác nhận; không suy từ số đội chính thức.</p>}
   <div className="grid gap-4 lg:grid-cols-2"><Section title="Lịch trình" icon={CalendarDays}><dl className="grid gap-3 text-sm"><div><dt>Thời gian đăng ký</dt><dd>{dateRange(row.registrationStart,row.registrationEnd)}</dd></div><div><dt>Thời gian thi đấu</dt><dd>{dateRange(row.startDate,row.endDate)}</dd></div></dl></Section><Section title="Địa điểm" icon={MapPin}><dl className="grid gap-3 text-sm"><div><dt>Cơ sở tổ chức</dt><dd className="break-words">{row.location?.venueName||'Chưa chọn cơ sở'}</dd></div><div><dt>Sân mặc định</dt><dd>{row.location?.defaultCourtName||'Chưa được cấu hình'}</dd></div></dl><p className="text-xs text-muted-foreground">Sân mặc định không thay thế việc đặt lịch và kiểm tra khả dụng cho từng trận.</p></Section></div>
   <Section title="Sức chứa" icon={Users}><dl className="grid grid-cols-2 gap-3 sm:grid-cols-3"><Stat label="Số đội tối đa" value={row.maxTeams}/><Stat label="Vận động viên tối thiểu mỗi đội" value={row.minPlayersPerTeam??1}/><Stat label="Vận động viên tối đa mỗi đội" value={row.maxPlayersPerTeam??100}/></dl></Section>
   <Section title="Cấu hình thi đấu" icon={Clock3}><dl className="grid grid-cols-2 gap-3 text-sm"><div><dt>Thời lượng trận đã lưu</dt><dd>{row.matchDurationMinutes??'—'} phút/trận</dd></div><div><dt>Nghỉ giữa trận</dt><dd>{row.breakDurationMinutes} phút</dd></div><div><dt>Phân loại</dt><dd>{row.ranked?'Xếp hạng':'Phong trào'}</dd></div><div><dt>Trận đã tạo</dt><dd>{row.matches}</dd></div></dl></Section>
   {row.cancellationReason&&<p className="rounded-xl bg-destructive/5 p-4">Lý do hủy: {row.cancellationReason}</p>}
  </section>
  <section role="tabpanel" id={prefix+'-panel-registration'} aria-labelledby={prefix+'-registration'} hidden={tab!=='registration'}><RegistrationWorkflowV2 tournamentId={row.id} onInventory={receive} onBusyChange={onBusyChange}/></section>
  <section role="tabpanel" id={prefix+'-panel-format'} aria-labelledby={prefix+'-format'} hidden={tab!=='format'} className="space-y-4">
   {(visited.format||tab==='format')&&<><p className="text-sm text-muted-foreground">Cấu hình dưới đây theo số đội đã duyệt hiện tại khi được hỗ trợ. Cấu trúc đã lưu chỉ lấy từ máy chủ; không tự tạo trận.</p>{row.options&&<TournamentFormatOptions options={formatOptions(row.options,row.maxTeams)} maxTeams={row.maxTeams} actualCount={supportedCounts.includes(Number(inventory?.approved??row.approvedTeams))?Number(inventory?.approved??row.approvedTeams):null} readOnly/>}<TournamentStartPanel row={row}/></>}
  </section>
  <section role="tabpanel" id={prefix+'-panel-results'} aria-labelledby={prefix+'-results'} hidden={tab!=='results'}>{visited.results&&<TournamentResultsPanel tournamentId={row.id}/>}</section>
 </div>;
}
