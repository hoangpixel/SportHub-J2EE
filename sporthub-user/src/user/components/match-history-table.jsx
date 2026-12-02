import {recordedTime} from '@/services/rank-history-contract';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ReadState, SeasonPager, useSeasonRead } from '@/components/shared/season-ui';
import { RankBadge, RankEmblem } from '@/components/shared/rank-emblem';
import { getRankAsset } from '@/services/rank-assets';
import PrivateTextPreview from '@/components/shared/private-text-preview';
import { Badge } from '@/components/ui/badge';
import { seasonService } from '@/services/seasonService';
import SearchableSelect from '@/components/shared/searchable-select';
import { Swords } from 'lucide-react';

const results={WIN:'Thắng',LOSS:'Thua',DRAW:'Hòa',FORFEIT:'Xử lý bỏ cuộc'};
export function MatchResultBadge({result}) {
  return <Badge variant="outline" className={result==='WIN'?'border-primary/25 bg-primary/10 text-primary':result==='LOSS'?'border-destructive/25 bg-destructive/5 text-destructive':'bg-muted text-foreground'}>{results[result]??'Chưa xác minh'}</Badge>;
}
export function MatchPlayedTime({value}) {return <time dateTime={value} className="block tabular-nums">{recordedTime(value)}</time>;}
const ratingVerified=m=>m.ranked===true&&[m.ratingBefore,m.ratingAfter,m.ratingChange].every(Number.isInteger);
const deltaText=m=>!ratingVerified(m)||m.ratingChange==null?'—':m.ratingChange>0?`+${m.ratingChange}`:m.ratingChange;
const deltaColor=m=>!ratingVerified(m)?'text-muted-foreground':m.ratingChange>0?'text-primary':m.ratingChange<0?'text-destructive':'text-foreground';
function TieBreak({match:m}) { return m.wonTieBreak!=null?<p className="mt-2 text-xs leading-relaxed text-muted-foreground">{m.wonTieBreak?'Thắng':'Thua'} tie-break · Elo tính hòa</p>:null; }
export function HistoryText({value,label,centered=false,emphasis=false}) {
  return <div className={`min-w-0 ${centered?'[&_button]:text-center':'[&_button]:text-left'} ${emphasis?'[&_button]:text-sm [&_button]:font-semibold [&_button]:text-foreground':'[&_button]:text-xs'}`}><PrivateTextPreview value={value} label={label}/></div>;
}
function HistoricalTier({match:m,column=false}) {
  if(!ratingVerified(m)||!m.rankTierAfter)return <span className="text-xs text-muted-foreground">{ratingVerified(m)?'Chưa có bậc':'Chưa xác minh Elo'}</span>;
  return column?<div className="flex min-w-0 flex-col items-center gap-2"><RankEmblem tier={m.rankTierAfter} size="sm"/><div className="w-full min-w-0"><HistoryText value={getRankAsset(m.rankTierAfter).label} label="Bậc sau trận" centered emphasis/></div></div>:<RankBadge tier={m.rankTierAfter} size="sm"/>;
}
export function MatchEloMovement({match:m,centered=false}) {
  return <div className="min-w-0 space-y-2">
    {m.ranked===false&&<p className="text-xs text-muted-foreground">Không tính Elo</p>}
    <p className={`flex flex-wrap items-baseline gap-x-1.5 text-base font-semibold tabular-nums ${centered?'justify-center':''}`}><span><span className="sr-only">Elo trước: </span>{m.ranked!==false&&Number.isInteger(m.ratingBefore)?m.ratingBefore:'—'}</span><span aria-hidden="true" className="text-muted-foreground">→</span><span><span className="sr-only">Elo sau: </span>{m.ranked!==false&&Number.isInteger(m.ratingAfter)?m.ratingAfter:'—'}</span></p>
    <p className={`text-sm font-bold tabular-nums ${deltaColor(m)}`}><span className="sr-only">Thay đổi Elo: </span>{deltaText(m)}</p>
  </div>;
}
function MatchIdentity({match:m,sports,centered=false}) {
  return <div className="min-w-0 space-y-2">
    <HistoryText value={`${sports.find(s=>Number(s.id)===Number(m.sportId))?.name??`Môn #${m.sportId}`} · Mùa #${m.seasonId}`} label="Môn / mùa" centered={centered}/>
    <p className="font-semibold">Trận #{m.matchId}</p><h3 className="truncate text-sm font-semibold">{m.tournamentName||'Chưa có tên giải'}</h3><HistoryText value={`${m.roundName??'Chưa rõ vòng'} · ${m.tournamentName??'Chưa có tên giải'}`} label="Vòng / giải đấu" centered={centered}/>
    <MatchPlayedTime value={m.playedAt}/>
    {m.matchDetailUrl&&/^\/matches\/\d+$/.test(m.matchDetailUrl)&&<Link to={m.matchDetailUrl} className="inline-block text-xs text-primary underline">Xem chi tiết</Link>}
  </div>;
}
function MatchTeams({match:m,centered=false}) {return <div className="min-w-0 space-y-2">{m.ownTeamName&&<HistoryText value={m.ownTeamName} label="Đội của bạn" centered={centered} emphasis/>}<HistoryText value={m.homePlayers||'—'} label="Người chơi phía chủ nhà" centered={centered} emphasis/><HistoryText value={m.awayPlayers||'—'} label="Người chơi phía khách" centered={centered}/><HistoryText value={m.opponentName||'Chưa xác định'} label="Đối thủ" centered={centered}/>{m.evidenceStatus==='LEGACY_PARTICIPANT'&&<p className="text-xs text-muted-foreground">Lịch sử người tham gia; chưa xác minh receipt kết quả.</p>}</div>;}
const matchScore=m=>m.score??'—';
export function MatchHistoryTable({items=[],sports=[]}) {
  if(!items.length)return <div role="status" className="rounded-xl border border-dashed bg-card px-5 py-10 text-center"><Swords className="mx-auto mb-4 size-10 text-primary" aria-hidden="true"/><p className="font-semibold">Không có trận đã hoàn tất phù hợp bộ lọc.</p><p className="mt-2 text-sm text-muted-foreground">Thử chọn môn, mùa giải hoặc kết quả khác để xem các trận đấu.</p></div>;
  return <><p className="text-xs text-muted-foreground">Thời gian theo múi giờ địa phương ({Intl.DateTimeFormat().resolvedOptions().timeZone}).</p>
    <div className="grid gap-4 lg:grid-cols-2 xl:hidden">{items.map(m=><article key={m.matchId} aria-label={`Trận #${m.matchId}`} className="min-w-0 space-y-4 rounded-2xl border bg-card p-4 sm:p-5">
      <header className="flex items-start justify-between gap-3"><MatchIdentity match={m} sports={sports}/><MatchResultBadge result={m.result}/></header>
      <div className="rounded-xl bg-muted/30 p-3"><MatchTeams match={m}/><p className="mt-3 text-2xl font-bold tabular-nums"><span className="sr-only">Tỷ số: </span>{matchScore(m)}</p><TieBreak match={m}/></div>
      <div className="border-t pt-3"><p className="mb-2 text-xs text-muted-foreground">Biến động Elo</p><MatchEloMovement match={m}/><div className="mt-2"><HistoricalTier match={m}/></div></div>
    </article>)}</div>
    <div className="hidden rounded-xl border xl:block">
    <table className="account-history-table w-full table-fixed text-center text-sm"><caption className="sr-only">Kết quả và Elo từ biên nhận lịch sử từng trận</caption><colgroup>{[23,21,13,9,20,14].map((width,i)=><col key={i} style={{width:`${width}%`}}/>)}</colgroup>
      <thead className="bg-muted/40"><tr>{['Trận đấu','Hai đội','Kết quả','Tỷ số','Biến động Elo','Rank'].map(label=><th scope="col" key={label} className="p-3 font-semibold">{label}</th>)}</tr></thead>
      <tbody>{items.map(m=><tr key={m.matchId} className="border-t hover:bg-muted/30">
        <td className="p-3"><MatchIdentity match={m} sports={sports} centered/></td><td className="p-3"><MatchTeams match={m} centered/></td>
        <td className="p-3"><MatchResultBadge result={m.result}/><TieBreak match={m}/></td>
        <td className="p-3 font-semibold tabular-nums [overflow-wrap:anywhere]">{matchScore(m)}</td><td className="p-3"><MatchEloMovement match={m} centered/></td><td className="p-3"><HistoricalTier match={m} column/></td>
      </tr>)}</tbody>
    </table>
  </div></>;
}
