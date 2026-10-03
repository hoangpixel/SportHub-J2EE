import { Link } from 'react-router-dom';
import { ArrowUpRight, Users } from 'lucide-react';

const groups = [
  { title: 'Khám phá', links: [['Đặt sân thể thao', '/venues'], ['Tìm kèo Open Play', '/open-play'], ['Giải đấu', '/tournaments']] },
  { title: 'Góc của bạn', links: [['Lịch đặt của tôi', '/my-bookings'], ['Đội của tôi', '/my-teams'], ['Hồ sơ cá nhân', '/profile']] },
];

export function UserFooter() {
  return (
    <footer className="mt-auto border-t border-border bg-card">
      <div className="mx-auto max-w-7xl px-4 py-10 sm:px-6 lg:px-8">
        <div className="grid gap-10 sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <Link to="/" className="inline-flex items-center gap-2 text-2xl font-extrabold tracking-tight">
              <img src="/cr72.png" alt="" className="size-9 object-contain dark:hidden" />
              <img src="/cr7-dark.png" alt="" className="hidden size-9 object-contain dark:block" />
              <span>Sport<span className="text-primary">Hub</span></span>
            </Link>
            <p className="mt-4 text-sm leading-6 text-muted-foreground">Đặt sân dễ dàng, tìm bạn cùng chơi. Kết nối đam mê thể thao trong từng trận đấu.</p>
          </div>
          {groups.map((group) => (
            <nav key={group.title} aria-label={`Footer: ${group.title}`}>
              <h2 className="mb-4 text-sm font-bold">{group.title}</h2>
              <ul className="space-y-3 text-sm text-muted-foreground">
                {group.links.map(([label, href]) => <li key={href}><Link to={href} className="hover:text-primary">{label}</Link></li>)}
              </ul>
            </nav>
          ))}
          <div className="rounded-2xl bg-primary/5 p-5">
            <Users className="mb-3 size-6 text-primary" />
            <h2 className="font-bold">Không cần đủ đội để ra sân</h2>
            <p className="mt-2 text-sm leading-6 text-muted-foreground">Khám phá các buổi chơi mở phù hợp với bạn.</p>
            <Link to="/open-play" className="mt-4 inline-flex items-center gap-2 text-sm font-bold text-primary">Tìm kèo ngay <ArrowUpRight className="size-4" /></Link>
          </div>
        </div>
        <div className="mt-8 flex flex-col gap-2 border-t border-border pt-6 text-xs text-muted-foreground sm:flex-row sm:justify-between">
          <p>© {new Date().getFullYear()} SportHub. Cùng chơi, cùng kết nối.</p>
          <p>Cần hỗ trợ? Sử dụng chat ở góc màn hình.</p>
        </div>
      </div>
    </footer>
  );
}
