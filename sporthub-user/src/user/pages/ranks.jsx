import '@/components/shared/parity-theme.css';
import { Link } from 'react-router-dom';
import ProfileSeasonHistory from '../components/profile-season-history';
import RankPanel from '../components/rank-panel';
import { Trophy } from 'lucide-react';
export default function RanksPage() {
  return <div className="source-parity mx-auto w-full min-w-0 max-w-6xl space-y-7 px-4 py-8 sm:px-6 sm:py-10 lg:px-8">
    <header className="space-y-3">
      <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-widest text-muted-foreground"><Trophy aria-hidden="true" className="size-4" />Xếp hạng SportHub</div>
      <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">Bảng xếp hạng theo mùa</h1>
      <p className="max-w-2xl text-sm leading-relaxed text-muted-foreground">Theo dõi phong độ hiện tại và thành tích các mùa đã chốt. Dữ liệu mùa chưa khả dụng trên Java; bảng dưới đây là Rank hiện tại.</p>
    </header>
    <RankPanel variant="full" />
    <Link to="/match-history" className="inline-block font-semibold text-primary underline">Lịch sử thi đấu cá nhân</Link>
    <ProfileSeasonHistory showLeaderboardLink={false}/>
  </div>;
}
