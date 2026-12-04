import ProfileSeasonHistory from '../components/profile-season-history';
import AccountLayout from '../components/account-layout';
export default function ProfileHistoryPage() {
  return (
    <AccountLayout>
      <header>
        <h1 className="text-2xl font-bold tracking-tight">Lịch sử mùa giải</h1>
        <p className="mt-2 text-sm text-muted-foreground">
          Xem phong độ hiện tại và thành tích các mùa đã chốt.
        </p>
      </header>
      <ProfileSeasonHistory />
    </AccountLayout>
  );
}
