import {Link,useParams} from 'react-router-dom';
import {useSeasonRead} from '@/components/shared/season-ui';
import {discoverTournament} from '@/services/tournamentDiscoveryService';
import {userTournamentError} from '@/services/userTournamentRegistration';
import TournamentResultsView from '@/components/tournaments/TournamentResultsView';
import {buttonVariants,Button} from '@/components/ui/button';
export default function TournamentDetailPage(){
 const {id}=useParams(),read=useSeasonRead(()=>discoverTournament(id),[id]);
 return <section className="min-w-0 space-y-6"><Link className={buttonVariants({variant:'outline'})} to="/admin/tournaments">Quản lý giải đấu</Link>
 {read.loading?<p role="status">Đang tải giải đấu…</p>:read.error||!read.data?<div role="alert">{read.error?userTournamentError(read.error):'Chưa xác minh được giải đấu.'}<Button variant="outline" onClick={read.retry}>Thử tải lại</Button></div>:<><header><h1 className="text-2xl font-bold">{read.data.name}</h1><p className="text-sm text-muted-foreground">{read.data.sportName} · #{read.data.id}</p></header><TournamentResultsView tournament={read.data}/></>}
 </section>;
}
