import { Link } from 'react-router-dom';
import { ProfileSidebar } from './profile';
import PersonalMatchHistory from '../components/personal-match-history';

export default function MatchHistoryPage() {
  return <div className="mx-auto max-w-6xl px-4 py-8 sm:px-6"><div className="flex flex-col gap-8 md:flex-row">
    <ProfileSidebar activeTab="match-history" />
    <div className="min-w-0 flex-1 space-y-6"><header className="space-y-3">
      <h1 className="text-2xl font-bold">Lịch sử thi đấu cá nhân</h1>
      <p className="text-sm text-muted-foreground">Bản ghi trận từ API J2EE; không thay thế cho snapshot thành tích cuối mùa.</p>
      <Link className="inline-block text-sm font-semibold text-primary underline" to="/profile/season-history">Lịch sử theo mùa</Link>
    </header><PersonalMatchHistory /></div>
  </div></div>;
}
