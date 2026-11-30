import api from '@/config/axiosClient';
const root='/admin/tournaments';
const integer=n=>Number.isSafeInteger(n)&&n>0;
const id=v=>typeof v==='string'&&/^[1-9][0-9]*$/.test(v);
const uuid=v=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(v);
function reject(){throw new Error('INVALID_START_RESPONSE');}
export function validateStructure(v){
 if(!v||v.protocol!=='TOURNAMENT_START_V2'||!uuid(v.commandId)||!id(v.tournamentId)||!id(v.version)||!/^[0-9A-F]{64}$/.test(v.fingerprint)||!/^[0-9A-F]{64}$/.test(v.generationFingerprint)||!Number.isFinite(Date.parse(v.startedAt)))reject();
 for(const k of ['entrants','groups','rounds','fixtures','qualifiers','sources'])if(!Array.isArray(v[k]))reject();
 if(v.fixtures.length<2||v.fixtures.length>128||v.rounds.length<1)reject();
 if(v.entrants.length<3||v.entrants.length>32||v.entrants.some(e=>!id(e.entryId)||!Number.isSafeInteger(e.seed)||e.seed<0||!integer(e.drawLot)||!uuid(e.materializationCommandId)||!/^[0-9A-F]{64}$/.test(e.rosterFingerprint))||new Set(v.entrants.map(e=>e.entryId)).size!==v.entrants.length)reject();
 const entrants=new Set(v.entrants.map(e=>e.entryId)),groups=new Set(v.groups.map(g=>g.number)),fixtures=new Map(v.fixtures.map(f=>[f.number,f])),rounds=new Set(v.rounds.map(r=>r.number)),qualifiers=new Set(v.qualifiers.map(q=>q.number));
 if(groups.size!==v.groups.length||fixtures.size!==v.fixtures.length||rounds.size!==v.rounds.length||qualifiers.size!==v.qualifiers.length||new Set(v.fixtures.map(f=>f.id)).size!==v.fixtures.length)reject();
 if(v.groups.some(g=>!integer(g.number)||typeof g.name!=='string'||!Array.isArray(g.entries)||g.entries.some(e=>!entrants.has(e)))||v.rounds.some(r=>!id(r.id)||!integer(r.number)))reject();
 if(v.fixtures.some(f=>!id(f.id)||!integer(f.number)||!integer(f.round)||!integer(f.matchNumber)||!rounds.has(f.round)||f.group!=null&&!groups.has(f.group)||typeof f.thirdPlace!=='boolean'))reject();
 if(v.qualifiers.some(q=>!integer(q.number)||!['GROUP_PLACE','ALGORITHM_SLOT'].includes(q.kind)))reject();
 const destinations=new Set();if(v.sources.length!==2*v.fixtures.length)reject();
 for(const s of v.sources){const f=fixtures.get(s.fixture),key=s.fixture+':'+s.slot;if(!f||!['TEAM1','TEAM2'].includes(s.slot)||destinations.has(key))reject();destinations.add(key);
  if(s.kind==='Entrant'){if(!entrants.has(s.entryId)||s.sourceFixture!=null||s.qualifier!=null)reject();}
  else if(['Winner','Loser'].includes(s.kind)){if(!fixtures.has(s.sourceFixture)||fixtures.get(s.sourceFixture).round>=f.round||s.entryId!=null||s.qualifier!=null)reject();}
  else if(s.kind==='Qualification'){if(!qualifiers.has(s.qualifier)||s.entryId!=null||s.sourceFixture!=null)reject();}else reject();
 }
 return v;
}
function path(t){if(!(id(t)||integer(t)))throw new Error('INVALID_START_ID');return root+'/'+t;}
export async function competitionCapabilities(t){const {data}=await api.get(path(t)+'/competition-capabilities');if(!data||typeof data.available!=='boolean')reject();return data;}
export async function getStructure(t){const {data}=await api.get(path(t)+'/structure');const result=validateStructure(data);if(result.tournamentId!==String(t))reject();return result;}
export async function startTournament(t,command){if(!uuid(command?.commandId)||!(id(command.expectedVersion)||integer(command.expectedVersion)))throw new Error('INVALID_START_COMMAND');const {data}=await api.post(path(t)+'/start',{commandId:command.commandId,expectedVersion:command.expectedVersion});const result=validateStructure(data);if(result.tournamentId!==String(t)||result.commandId!==command.commandId)reject();return result;}
export function unknownStart(e){return !e?.response||e.response.status>=500&&e.response.status!==503;}
export function startError(e){const status=e?.response?.status;return ({400:'Th?ng tin START kh?ng h?p l?.',401:'Vui l?ng ??ng nh?p l?i.',403:'Kh?ng c? quy?n qu?n l? gi?i trong ph?m vi n?y.',404:'Ch?a c? c?u tr?c ?? l?u.',409:'D? li?u thay ??i ho?c ch?a ?? ?i?u ki?n. T?i l?i.',503:'Ch?a x?c minh schema/runtime START.'})[status]||'Ch?a x?c ??nh k?t qu?. Kh?ng g?i l?i. T?i c?u tr?c ?? ??i chi?u command g?c.';}
