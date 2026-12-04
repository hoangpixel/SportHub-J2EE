import AccountLayout from '../components/account-layout';
import PersonalMatchHistory from '../components/personal-match-history';

export default function MatchHistoryPage() {
  return (
    <AccountLayout>
      <div className="min-w-0 flex-1 space-y-6">
        <header className="space-y-3">
          <h1 className="text-2xl font-bold">Lịch sử thi đấu cá nhân</h1>
          <p className="text-sm text-muted-foreground">
            Theo dõi kết quả thi đấu và biến động điểm xếp hạng của bạn.
          </p>
        </header>
        <PersonalMatchHistory />
      </div>
    </AccountLayout>
  );
}
