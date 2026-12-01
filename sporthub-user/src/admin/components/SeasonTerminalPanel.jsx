import {useRef,useState} from 'react';
import client from '@/config/axiosClient';
import {hasPermission,getAuthClaims} from '@/services/authz';
import {Button} from '@/components/ui/button';
import {Dialog,DialogContent,DialogTitle,DialogDescription} from '@/components/ui/dialog';

export default function SeasonTerminalPanel({season,onSaved}){
  const path=`/workflows/v2/sports/${season.sportId}/seasons/${season.id}`;
  const key=`season-finalize:${getAuthClaims().userId}:${season.sportId}:${season.id}`;
  const [pending,setPending]=useState(()=>{try{return JSON.parse(sessionStorage.getItem(key)||'null');}catch{return {invalid:true};}});
  const [proof,setProof]=useState(null),[error,setError]=useState(''),[busy,setBusy]=useState(false),[ack,setAck]=useState(false);
  const lock=useRef(false);
  const permitted=hasPermission('FINALIZE_RANK_SEASONS');
  const eligible=permitted&&season.status==='CLOSING'&&Date.parse(season.endAt)<=Date.now();
  const verify=(data,command)=>{if(data?.protocol!=='SEASON_LIFECYCLE_V2'||data.commandId!==command.commandId||data.operation!=='FINALIZE'||data.seasonId!==String(season.id)||data.sportId!==String(season.sportId)||data.version!==command.expectedVersion+1||data.status!=='CLOSED'||!(/^[0-9A-F]{64}$/).test(data.fingerprint))throw Error('Biên nhận chưa đủ bằng chứng.');return data;};
  async function prepare(){if(lock.current||pending||!eligible)return;setBusy(true);setError('');try{const {data}=await client.get(path+'/terminal-preview');if(data?.scope?.status!=='VERIFIED'||String(data.scope.seasonId)!==String(season.id)||data.scope.version!==season.version||!(/^[0-9A-F]{64}$/).test(data.fingerprint))throw Error('Chưa đủ bằng chứng chốt mùa.');setProof(data);setAck(false);}catch(e){setError(e.response?.data?.message||e.message||'Không thể xác minh điều kiện.');}finally{setBusy(false);}}
  async function submit(){if(lock.current||pending||!proof||!ack||!eligible)return;lock.current=true;setBusy(true);setError('');const command={commandId:crypto.randomUUID(),expectedVersion:season.version,evidenceFingerprint:proof.fingerprint,confirmation:'FINALIZE_SEASON_V1'};
    try{sessionStorage.setItem(key,JSON.stringify(command));setPending(command);const {data}=await client.post(path+'/finalize',command);verify(data,command);sessionStorage.removeItem(key);setPending(null);setProof(null);onSaved();}
    catch(e){setProof(null);setError('Kết quả chưa rõ hoặc bị từ chối. Chỉ tra cứu biên nhận gốc, không gửi lại yêu cầu. '+(e.response?.data?.message||''));}
    finally{lock.current=false;setBusy(false);}}
  async function reconcile(){if(lock.current||!pending||pending.invalid)return;lock.current=true;setBusy(true);try{const {data}=await client.get(path+'/terminal-receipt',{params:{commandId:pending.commandId}});verify(data,pending);sessionStorage.removeItem(key);setPending(null);setError('');onSaved();}catch(e){setError('Chưa xác minh được biên nhận gốc. Giữ nguyên yêu cầu để đối soát.');}finally{lock.current=false;setBusy(false);}}
  return <section className="space-y-3 rounded-xl border p-4"><h2 className="font-semibold">Chốt mùa và khởi tạo lại điểm xếp hạng</h2><p className="text-sm text-muted-foreground">Chỉ chốt mùa đã kết thúc, đang đối soát và đủ lịch sử trận. Lưu thành tích cuối mùa trước khi áp dụng floor(Elo × 50%); giữ nguyên lịch sử và bộ đếm.</p>
    {!eligible&&<p className="text-sm">Cần quyền chốt mùa, trạng thái đối soát và thời gian kết thúc hợp lệ. Máy chủ tiếp tục kiểm tra giải và trận chưa hoàn tất.</p>}
    {error&&<p role="alert">{error}</p>}
    {pending?<Button disabled={busy||pending.invalid} onClick={reconcile}>Tra cứu kết quả yêu cầu gốc</Button>:<Button disabled={!eligible||busy} onClick={prepare}>Kiểm tra điều kiện chốt mùa</Button>}
    <Dialog open={!!proof} onOpenChange={open=>{if(!open&&!busy)setProof(null);}}><DialogContent><DialogTitle>Xác nhận chốt mùa</DialogTitle><DialogDescription>{season.name} · Phiên bản {season.version}. Thao tác lưu snapshot bất biến và reset điểm theo chính sách hiện hành.</DialogDescription><label className="flex gap-2"><input type="checkbox" checked={ack} onChange={e=>setAck(e.target.checked)} disabled={busy}/>Tôi xác nhận chốt mùa và áp dụng reset điểm 50%.</label><Button disabled={!ack||busy||!!pending} onClick={submit}>{busy?'Đang xử lý…':'Chốt mùa và reset điểm'}</Button></DialogContent></Dialog>
  </section>;
}
