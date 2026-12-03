import client from '@/config/axiosClient';
import {workflowId,workflowError,nominationReceipt} from './seasonRegistrationV2';
export function userTournamentError(e){
  if(e?.response?.data?.message==='PLAYER_OUTSIDE_RATING_BOUNDS')return 'Điểm Rank của một hoặc nhiều cầu thủ nằm ngoài giới hạn của giải.';
  return ({409:'Điều kiện giải, quyền sở hữu hoặc thành viên đã thay đổi. Hãy tải lại để kiểm tra.',422:'Đội hoặc danh sách người chơi không đáp ứng điều kiện giải.',503:'Đăng ký hiện chưa khả dụng trên máy chủ.'})[e?.response?.status]||workflowError(e);
}
export async function registrationPreparation(tournamentId,teamId){
  const tournament=workflowId(tournamentId),team=workflowId(teamId);
  const {data}=await client.get('/workflows/v2/tournaments/'+tournament+'/registration-preparation',{timeout:15000,params:{teamId:team}});
  if(data?.tournamentId!==tournament||data.teamId!==team||!Number.isInteger(data.minimum)||data.minimum<1||!Number.isInteger(data.maximum)||data.maximum<data.minimum||data.maximum>100||!Array.isArray(data.players)||!Number.isFinite(Date.parse(data.observedAt)))throw Error('INVALID_REGISTRATION_PREPARATION');
  workflowId(data.seasonId);for(const p of data.players){workflowId(p.userId);workflowId(p.membershipId);workflowId(p.generation);}
  if(new Set(data.players.map(p=>p.userId)).size!==data.players.length)throw Error('INVALID_REGISTRATION_PREPARATION');
  return data;
}

// A current PENDING row is state evidence, never proof that an unknown UUID committed.
// Readback needs the original validated receipt, retained from POST or recovered through authenticated GET.
export function reconcileNomination(tournamentId,intent,data){
  const receipt=nominationReceipt(intent?.receipt,tournamentId,intent);
  const sameSet=(a,b)=>Array.isArray(a)&&Array.isArray(b)&&a.length>0&&a.length===b.length&&new Set(a).size===a.length&&new Set(b).size===b.length&&JSON.stringify(a.map(workflowId).sort())===JSON.stringify(b.map(workflowId).sort());
  const row=data?.content?.[0];
  if(data?.tournamentId!==workflowId(tournamentId)||data?.teamId!==workflowId(intent.teamId)||data?.seasonId!==receipt.seasonId||data?.content?.length!==1||!row||row.id!==receipt.registrationId||row.teamId!==receipt.teamId||!sameSet(row.nominatedUserIds,intent.players))throw Error('UNCONFIRMED_REGISTRATION_IDENTITY');
  const version=BigInt(workflowId(row.version)),revision=BigInt(workflowId(row.nominationVersion));
  // AMEND advances both; APPROVE/REJECT advances only the request version.
  if(!['PENDING','APPROVED','REJECTED'].includes(row.status)||version<BigInt(receipt.version)||revision<BigInt(receipt.nominationVersion)||
    (row.status==='PENDING'?version!==revision:version!==revision+1n))throw Error('UNCONFIRMED_REGISTRATION_VERSION');
  return row;
}

export async function recoverNominationReceipt(tournamentId,intent){
  if(!intent||!['SUBMIT','AMEND'].includes(intent.operation)||typeof intent.commandId!=='string'||!/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(intent.commandId))throw Error('INVALID_RECOVERY_INTENT');
  const {data}=await client.get('/workflows/v2/tournaments/'+workflowId(tournamentId)+'/registration-commands/'+intent.commandId,{timeout:15000,params:{teamId:workflowId(intent.teamId)}});
  const recovered={...intent,registrationId:intent.registrationId??(intent.operation==='AMEND'?data?.receipt?.registrationId:null),receipt:data?.receipt};
  nominationReceipt(recovered.receipt,tournamentId,recovered);
  const ids=data?.memberUserIds;
  if(!Array.isArray(ids)||!Array.isArray(intent.players)||!ids.length||ids.length!==intent.players.length||new Set(ids).size!==ids.length||new Set(intent.players).size!==intent.players.length||JSON.stringify(ids.map(workflowId).sort())!==JSON.stringify(intent.players.map(workflowId).sort()))throw Error('RECOVERY_NOMINATIONS_CHANGED');
  return recovered;
}
