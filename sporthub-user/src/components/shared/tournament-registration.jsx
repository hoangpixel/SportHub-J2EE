import SweetNotice from '@/components/shared/sweet-notice';
import { Link } from 'react-router-dom';
export default function TournamentRegistration({ tournament, manager = false }) {
  const { id, status } = tournament;
  const open = status === 'REGISTRATION_OPEN';
  return <section className="space-y-4 rounded-xl border p-4">
    <h2 className="text-lg font-semibold">{manager ? 'Hồ sơ đăng ký' : 'Đăng ký đội'}</h2>
    {!manager && open ? <>
      <p className="text-sm text-muted-foreground">Đăng ký đội hình dùng Workflow V2. Chủ đội chỉ xuất hiện khi có membership ACTIVE hợp lệ và vượt qua kiểm tra Rank, Enrollment và điều kiện giải.</p>
      <Link className="inline-flex rounded-lg bg-primary px-4 py-2 text-sm font-semibold text-primary-foreground" to={`/tournaments/${id}/register`}>Mở đăng ký đội hình</Link>
    </> : <SweetNotice>Đăng ký đội hình được quản lý trong Workflow V2.</SweetNotice>}
  </section>;
}
