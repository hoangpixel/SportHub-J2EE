import {useEffect,useRef,useState} from 'react';
import {Button} from '@/components/ui/button';
import {getAuthClaims,hasPermission} from '@/services/authz';
import * as api from '@/services/tournamentResultV2Service';
import TournamentMatchLifecyclePanel from './TournamentMatchLifecyclePanel';

const inputClass='w-full rounded-lg border bg-background p-2 text-sm';
function integer(text,fair=false){if(!(fair?/^(0|-[1-9][0-9]*)$/:/^(0|[1-9][0-9]*)$/).test(text))return null;const n=Number(text);return Number.isInteger(n)&&n>=(fair?-2147483648:0)&&n<= (fair?0:2147483647)?n:null;}
export default function TournamentResultV2Panel({tournamentId}){
 const claims=getAuthClaims(),allowed=claims.isAuthenticated&&hasPermission(['MANAGE_MATCHES']);
 const [page,setPage]=useState(0),[listing,setListing]=useState(null),[matchId,setMatchId]=useState(''),[view,setView]=useState(null),[rosters,setRosters]=useState(null),[players,setPlayers]=useState([[],[]]);
 const [home,setHome]=useState(''),[away,setAway]=useState(''),[fairHome,setFairHome]=useState(''),[fairAway,setFairAway]=useState(''),[confirmed,setConfirmed]=useState(false);
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState(''),[pending,setPending]=useState(false),[full,setFull]=useState(null);
 const alive=useRef(true),ticket=useRef(0),listTicket=useRef(0),fullTicket=useRef(0),lock=useRef(false);
 const key='sporthub.result.v2.'+String(claims.userId??claims.username)+'.'+tournamentId+'.'+matchId;
 const metadata=listing?.content.find(m=>m.id===matchId);
 function intent(){try{const raw=sessionStorage.getItem(key);if(!raw)return null;const value=JSON.parse(raw);return value&&['attest','result'].includes(value.kind)&&typeof value.commandId==='string'&&typeof value.version==='string'?value:{blocked:true};}catch{return {blocked:true};}}
 async function loadList(){const n=++listTicket.current;setListing(null);try{const data=await api.fixtures(tournamentId,page);if(alive.current&&n===listTicket.current)setListing(data);}catch(e){if(alive.current&&n===listTicket.current)setError(api.errorMessage(e));}}
 async function refresh(){if(!matchId||!allowed)return;const n=++ticket.current;fullTicket.current++;setBusy(true);setView(null);setRosters(null);setFull(null);setError('');setNotice('');
  try{const data=await api.readMatch(tournamentId,matchId);if(!alive.current||n!==ticket.current)return;setView(data);const old=intent();
   const reconciled=old&&!old.blocked&&(old.kind==='attest'?data.attestationCommandId===old.commandId: data.status==='COMPLETED'&&data.lastCommandId===old.commandId&&data.version===(BigInt(old.version)+1n).toString());
   if(reconciled){sessionStorage.removeItem(key);setPending(false);setNotice(old.kind==='attest'?'Đã xác minh xác nhận tinh thần thể thao đã lưu. Kết quả là thao tác riêng.':'Đã xác minh trận đã hoàn tất. Lượt đọc này không trả tỷ số hoặc bảng điểm.');}else setPending(!!old);
   if(data.status==='IN_PROGRESS'&&data.homeEntryId&&data.awayEntryId){const [a,b]=await Promise.all([api.frozenPlayers(data.homeEntryId),api.frozenPlayers(data.awayEntryId)]);if(!alive.current||n!==ticket.current)return;if(a.some(id=>b.includes(id)))throw Error('OVERLAPPING_FROZEN_ROSTERS');setRosters([a,b]);}
  }catch(e){if(alive.current&&n===ticket.current){setError(api.errorMessage(e));setRosters(null);setPending(!!intent());}}
  finally{if(alive.current&&n===ticket.current)setBusy(false);}
 }
 useEffect(()=>{alive.current=true;return()=>{alive.current=false;ticket.current++;listTicket.current++;fullTicket.current++;};},[]);
 useEffect(()=>{if(allowed)loadList();},[tournamentId,page,allowed]);
 useEffect(()=>{setPlayers([[],[]]);setHome('');setAway('');setFairHome('');setFairAway('');setConfirmed(false);setView(null);setRosters(null);setPending(!!intent());if(matchId&&allowed)refresh();return()=>{ticket.current++;};},[matchId,tournamentId,allowed,key]);
 function choose(id){if(busy||lock.current)return;setMatchId(id);}
 function toggle(side,id){setPlayers(old=>old.map((list,i)=>i!==side?list:list.includes(id)?list.filter(x=>x!==id):[...list,id]));}
 let selectionValid=false;try{if(rosters){api.selectedPlayers(players[0],players[1],...rosters);selectionValid=true;}}catch{/* Invalid or revoked selections remain disabled. */}
 const eligible=allowed&&view?.status==='IN_PROGRESS'&&view.homeEntryId&&view.awayEntryId&&rosters&&!pending&&!busy;
 const fairValid=integer(fairHome,true)!==null&&integer(fairAway,true)!==null&&confirmed;
 const scoreValid=integer(home)!==null&&integer(away)!==null&&(view?.stage==='GROUP'||home!==away&&Number(home)!==Number(away));
 async function submit(kind,event){event.preventDefault();if(lock.current||!eligible||kind==='attest'&&(!fairValid||view.attestationCommandId)||kind==='result'&&(!view.attestationCommandId||!selectionValid||!scoreValid))return;
  lock.current=true;ticket.current++;fullTicket.current++;setBusy(true);setError('');setNotice('');setFull(null);let returned=false;
  try{const commandId=crypto.randomUUID();if(commandId===view.attestationCommandId)throw Error('DISTINCT_RESULT_COMMAND_REQUIRED');
   const command={commandId,expectedVersion:view.version};sessionStorage.setItem(key,JSON.stringify({kind,commandId,version:view.version}));setPending(true);
   if(kind==='attest')await api.attest(tournamentId,matchId,{...command,homeFairPlay:integer(fairHome,true),awayFairPlay:integer(fairAway,true)});
   else await api.record(tournamentId,matchId,{...command,homeScore:integer(home),awayScore:integer(away),team1Players:players[0],team2Players:players[1]},view,...rosters);
   returned=true;if(alive.current)await refresh();
  }catch(e){if(alive.current){setError(api.errorMessage(e));if(!returned&&!api.unknownOutcome(e)){try{sessionStorage.removeItem(key);setPending(false);}catch{setPending(true);}setView(null);setRosters(null);}else setPending(true);}}
  finally{lock.current=false;if(alive.current)setBusy(false);}
 }
 async function fullRead(){const n=++fullTicket.current;setFull(null);try{const data=await api.readCompetition(tournamentId,matchId);if(alive.current&&n===fullTicket.current)setFull(data);}catch(e){if(alive.current&&n===fullTicket.current)setError(api.errorMessage(e));}}
 function teamName(side){const entry=side===0?view?.homeEntryId:view?.awayEntryId;const listed=side===0?metadata?.team1TournamentTeamId:metadata?.team2TournamentTeamId;return entry&&listed===entry?(side===0?metadata.team1Name:metadata.team2Name)||'Đội tham dự #'+entry:entry?'Đội tham dự #'+entry:'Chưa xác định';}
 return <section aria-label="Kết quả trận đấu" className="grid min-w-0 gap-4 rounded-xl border p-4"><h3 className="font-semibold">Kết quả trận đấu</h3>
  <p className="text-sm text-muted-foreground">Chọn người chơi thực tế từ đội hình đã đóng băng. Xác nhận tinh thần thể thao và lưu kết quả là hai thao tác riêng; máy chủ kiểm tra quyền.</p>
  {!allowed&&<p role="status">Bạn cần đăng nhập và có quyền quản lý trận đấu.</p>}
  {error&&<p role="alert" className="text-sm text-destructive">{error}</p>}{notice&&<p role="status">{notice}</p>}
  {pending&&<div role="status" className="rounded-lg border p-3 text-sm">Kết quả chưa rõ. Không gửi lại; tải lại trận gốc để đối chiếu. Thao tác vẫn khóa đến khi máy chủ xác nhận lệnh gốc.</div>}
  <div className="flex flex-wrap items-end gap-2"><label className="grid min-w-0 flex-1 gap-1 text-sm">Trận đấu đã lưu<select aria-label="Trận đấu đã lưu" className={inputClass} disabled={!allowed||busy} value={matchId} onChange={e=>choose(e.target.value)}><option value="">Chọn trận đấu</option>{listing?.content.map(m=><option key={m.id} value={m.id}>#{m.id} · {m.team1Name||'Chưa xác định'} / {m.team2Name||'Chưa xác định'}</option>)}</select></label><Button variant="outline" disabled={!allowed||busy||!matchId} onClick={refresh}>Tải lại trận đấu</Button><Button variant="outline" disabled={!allowed||busy} onClick={loadList}>Tải lại danh sách trận</Button></div>
  {listing?.totalElements>20&&<nav aria-label="Phân trang trận đấu" className="flex gap-2"><Button variant="outline" disabled={busy||page===0} onClick={()=>{setMatchId('');setPage(p=>p-1);}}>Trước</Button><span>{page+1} / {listing.totalPages}</span><Button variant="outline" disabled={busy||page+1>=listing.totalPages} onClick={()=>{setMatchId('');setPage(p=>p+1);}}>Sau</Button></nav>}
  {view&&<><div className="rounded-lg bg-muted/30 p-3 text-sm"><p>Giải #{view.tournamentId} · Trận #{view.matchId} · {view.stage==='GROUP'?'Vòng bảng':'Loại trực tiếp'} · {{CREATED:'Đã tạo',SCHEDULED:'Đã lên lịch',IN_PROGRESS:'Đang thi đấu',COMPLETED:'Hoàn tất',CANCELLED:'Đã hủy'}[view.status]||'Chưa xác định'} · Phiên bản {view.version}</p><p>{teamName(0)} – {teamName(1)}{metadata?.roundName?' · '+metadata.roundName:''}</p>{view.attestationCommandId&&<p className="break-all">Xác nhận tinh thần thể thao: {view.attestationCommandId}. Lượt đọc này không trả các tổng đã lưu.</p>}</div>
   {['CREATED','SCHEDULED'].includes(view.status)&&<TournamentMatchLifecyclePanel key={tournamentId+'.'+matchId} view={view} metadata={metadata} canSchedule={claims.isAuthenticated&&hasPermission(['MANAGE_TOURNAMENTS'])} userId={String(claims.userId??claims.username)} onBusy={setBusy} onFailure={setError} onNotice={setNotice} onChanged={async()=>{await refresh();await loadList();}}/>}
   {!rosters&&view.status==='IN_PROGRESS'&&<p role="status">Chưa xác minh được đội hình đã đóng băng. Không thể chọn người chơi hoặc lưu kết quả.</p>}
   <div className="grid gap-3 sm:grid-cols-2">{[0,1].map(side=><fieldset key={side} className="min-w-0 rounded-lg border p-3" disabled={!eligible}><legend className="px-1 text-sm font-semibold">{side===0?'Đội 1':'Đội 2'} người chơi thực tế · {teamName(side)}</legend>{rosters?.[side].map(id=><label key={id} className="flex items-center gap-2 py-1 text-sm"><input type="checkbox" checked={players[side].includes(id)} onChange={()=>toggle(side,id)}/>Người chơi #{id}</label>)}</fieldset>)}</div>
   <form onSubmit={e=>submit('attest',e)} className="grid gap-3 rounded-lg border p-3"><h4 className="font-semibold">1. Xác nhận tổng tinh thần thể thao</h4><div className="grid gap-3 sm:grid-cols-2">{[[fairHome,setFairHome,'Tinh thần thể thao đội 1'],[fairAway,setFairAway,'Tinh thần thể thao đội 2']].map(([value,set,label])=><label key={label} className="text-sm">{label}<input aria-label={label} required type="number" max="0" min="-2147483648" step="1" className={inputClass} disabled={!eligible||!!view.attestationCommandId} value={value} onChange={e=>set(e.target.value)}/></label>)}</div><label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={confirmed} disabled={!eligible||!!view.attestationCommandId} onChange={e=>setConfirmed(e.target.checked)}/>Tôi xác nhận cả hai tổng cuối cùng, bao gồm giá trị 0 được nhập có chủ đích.</label><Button type="submit" disabled={!eligible||!fairValid||!!view.attestationCommandId}>Xác nhận tinh thần thể thao</Button></form>
   <form onSubmit={e=>submit('result',e)} className="grid gap-3 rounded-lg border p-3"><h4 className="font-semibold">2. Ghi nhận kết quả trận đấu</h4><div className="grid gap-3 sm:grid-cols-2">{[[home,setHome,'Điểm đội 1'],[away,setAway,'Điểm đội 2']].map(([value,set,label])=><label key={label} className="text-sm">{label}<input aria-label={label} required type="number" min="0" max="2147483647" step="1" className={inputClass} value={value} disabled={!eligible} onChange={e=>set(e.target.value)}/></label>)}</div><p className="text-sm text-muted-foreground">Vòng bảng được phép hòa. Loại trực tiếp phải xác định kết quả thắng thua. Giao diện không tính Elo.</p><Button type="submit" disabled={!eligible||!view.attestationCommandId||!selectionValid||!scoreValid}>Lưu kết quả trận đấu</Button></form>
  </>}
  {full?.matches.filter(m=>m.matchId===matchId).map(m=><p key={m.matchId} role="status">Trận #{m.matchId}: {m.matchStatus} · {m.homeScore??'—'} – {m.awayScore??'—'}{m.winnerEntryId?' · Đội thắng #'+m.winnerEntryId:''}</p>)}
  <div className="grid gap-2"><Button variant="outline" disabled={!allowed||busy||!matchId} onClick={fullRead}>Tải lại bảng xếp hạng</Button><p className="text-xs text-muted-foreground">Lượt đọc trận tối thiểu không có tỷ số hoặc bảng điểm. Dữ liệu kết quả đầy đủ có thể chưa khả dụng; dữ liệu đang nhập không được coi là kết quả đã lưu.</p>{full?.groups.map(g=><div key={g.number} className="overflow-x-auto"><h4>{g.name}</h4><table className="w-full text-left text-sm"><thead><tr><th>Đội chính thức</th><th>Đã đấu</th><th>Điểm</th><th>Bàn thắng</th><th>Bàn thua</th></tr></thead><tbody>{g.rows.map(r=><tr key={r.entryId}><td>#{r.entryId}</td><td>{r.played}</td><td>{r.points}</td><td>{r.goalsFor}</td><td>{r.goalsAgainst}</td></tr>)}</tbody></table></div>)}</div>
 </section>;
}
