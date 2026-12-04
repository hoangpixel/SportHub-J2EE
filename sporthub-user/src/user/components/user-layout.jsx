import { paymentSessionToken, subscribePaymentSession } from '@/services/payment-session';
import { useLocation, Link, useNavigate } from 'react-router-dom';
import { useState, useEffect, useSyncExternalStore } from 'react';
import {
  Search,
  Bell,
  User,
  Menu,
  X,
  Moon,
  Sun,
  ChevronDown,
  Send,
  LogOut,
  Shield,
  KeyRound,
  CalendarDays,
  Users,
  Trophy,
} from 'lucide-react';
import { cn } from '@/services/utils';
import { jwtDecode } from 'jwt-decode';
import { getAuthClaims } from '@/services/authz';
import axiosClient from '@/config/axiosClient';
import { UserFooter } from './user-footer';
import SupportWidget from './support-widget';
import UserAvatar from '@/components/auth/UserAvatar';
import useCurrentUserProfile from '@/hooks/use-current-user-profile';

const navLinks = [
  { title: 'Xếp hạng', href: '/ranks' },
  { title: 'Khám phá', href: '/' },
  { title: 'Đặt sân', href: '/venues' },
  { title: 'Tìm kèo', href: '/open-play' },
  { title: 'Giải đấu', href: '/tournaments' },
  { title: 'Đội của tôi', href: '/my-teams' },
  { title: 'Lịch đặt của tôi', href: '/my-bookings' },
];

function activePath(pathname, href) {
  if (href === '/') return pathname === '/';
  return pathname.startsWith(href);
}

export function UserLayout({ children }) {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [userMenuOpen, setUserMenuOpen] = useState(false);
  const [chatWidgetOpen, setChatWidgetOpen] = useState(false);


  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  const { roles, username: authUsername, email: authEmail, isAuthenticated } = getAuthClaims();
  let username = authUsername;
  let email = authEmail;

  const canAccessAdmin = roles?.some((r) =>
    ['ROLE_ADMIN', 'ROLE_OWNER', 'ROLE_STAFF', 'ADMIN', 'OWNER', 'STAFF'].includes(r),
  );

  const handleOpenSupportChat = () => {
    if (!isAuthenticated) {
      navigate('/login');
      return;
    }
    setChatWidgetOpen((v) => !v);
  };

  const [isDark, setIsDark] = useState(() => {
    if (typeof window !== 'undefined') {
      return (
        document.documentElement.classList.contains('dark') ||
        localStorage.getItem('theme') === 'dark'
      );
    }
    return false;
  });

  const userProfile = useCurrentUserProfile(token);

  useEffect(() => {
    if (isDark) {
      document.documentElement.classList.add('dark');
      localStorage.setItem('theme', 'dark');
    } else {
      document.documentElement.classList.remove('dark');
      localStorage.setItem('theme', 'light');
    }
  }, [isDark]);

  useEffect(() => {
    setMobileOpen(false);
    setUserMenuOpen(false);
  }, [pathname]);

  const handleLogout = () => {
    localStorage.removeItem('accessToken');
    localStorage.removeItem('user');
    navigate('/login');
  };

  const currentDisplayName =
    userProfile?.fullName || userProfile?.username || username || 'Thành viên';
  const avatarUrl = userProfile?.avatarUrl;

  return (
    <div className="min-h-screen bg-background text-foreground font-sans flex flex-col antialiased">

      <header className="sticky top-0 z-50 border-b border-border/70 bg-card/90 backdrop-blur-md supports-[backdrop-filter]:bg-card/80">
        <div className="mx-auto flex h-16 max-w-7xl items-center justify-between gap-2 sm:gap-4 px-4 sm:px-6 lg:px-8">
          <Link
            to="/"
            aria-label="SportHub — Trang chủ"
            className="flex items-center gap-2.5 text-xl font-black tracking-tight shrink-0 group"
          >
            <img
              src="/cr72.png"
              alt="SportHub"
              className="size-8 object-contain dark:hidden transition-transform group-hover:scale-105"
            />
            <img
              src="/cr7-dark.png"
              alt="SportHub"
              className="size-8 object-contain hidden dark:block transition-transform group-hover:scale-105"
            />
            <span className="hidden min-[360px]:inline text-foreground tracking-tighter text-lg font-black">
              SPORT<span className="text-primary font-black">HUB</span>
            </span>
          </Link>

          <nav className="hidden md:flex items-center gap-7" aria-label="Menu chính">
            {navLinks.map((item) => {
              const active = activePath(pathname, item.href);
              return (
                <Link
                  key={item.href}
                  to={item.href}
                  className={cn(
                    'text-xs font-bold tracking-tight transition-all relative py-1.5',
                    active
                      ? 'text-foreground font-extrabold after:absolute after:bottom-0 after:left-0 after:right-0 after:h-0.5 after:bg-foreground after:rounded-full'
                      : 'text-muted-foreground hover:text-foreground',
                  )}
                >
                  {item.title}
                </Link>
              );
            })}
          </nav>

          <div className="flex items-center gap-1 sm:gap-3">
            <button
              onClick={() => navigate('/venues')}
              className="flex size-9 items-center justify-center rounded-full hover:bg-muted transition-colors cursor-pointer text-muted-foreground hover:text-foreground"
              aria-label="Tìm kiếm"
              title="Tìm kiếm"
            >
              <Search className="size-5" />
            </button>

            <button
              onClick={() => setIsDark((v) => !v)}
              className="flex size-9 items-center justify-center rounded-full hover:bg-muted transition-colors cursor-pointer text-muted-foreground hover:text-foreground"
              aria-label={isDark ? 'Chế độ sáng' : 'Chế độ tối'}
            >
              {isDark ? <Sun className="size-5 text-amber-400" /> : <Moon className="size-5" />}
            </button>

            {isAuthenticated ? (
              <div className="relative">
                <button
                  onClick={() => setUserMenuOpen((v) => !v)}
                  className="flex items-center gap-2 rounded-full p-1 hover:bg-muted transition-colors cursor-pointer border border-border/60"
                >
                  <UserAvatar
                    src={avatarUrl}
                    name={currentDisplayName}
                    className="size-7 text-[10px]"
                  />

                  <span className="text-xs font-bold hidden sm:inline-block max-w-[120px] truncate">
                    {currentDisplayName}
                  </span>
                  <ChevronDown className="size-3.5 text-muted-foreground mr-1" />
                </button>

                {userMenuOpen && (
                  <>
                    <div className="fixed inset-0 z-40" onClick={() => setUserMenuOpen(false)} />
                    <div className="absolute right-0 top-full mt-2 w-56 rounded-2xl bg-card p-2 shadow-xl border border-border z-50 text-foreground animate-in fade-in zoom-in-95 duration-100">
                      <div className="px-3 py-2 border-b border-border mb-1">
                        <p className="text-xs font-bold truncate">{currentDisplayName}</p>
                        <p className="text-[11px] text-muted-foreground truncate">
                          {userProfile?.email || email}
                        </p>
                      </div>

                      <button
                        onClick={() => navigate('/profile')}
                        className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium hover:bg-accent cursor-pointer w-full text-left"
                      >
                        <User className="size-4 text-primary" /> Hồ sơ cá nhân
                      </button>

                      <Link
                        to="/change-password"
                        className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium hover:bg-accent cursor-pointer"
                      >
                        <KeyRound className="size-4 text-primary" /> Đổi mật khẩu
                      </Link>

                      <Link
                        to="/my-bookings"
                        className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium hover:bg-accent cursor-pointer"
                      >
                        <CalendarDays className="size-4 text-primary" /> Lịch đặt của tôi
                      </Link>

                      <Link
                        to="/my-teams"
                        className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium hover:bg-accent cursor-pointer"
                      >
                        <Users className="size-4 text-primary" /> Đội của tôi
                      </Link>

                      <div className="my-1 border-t border-border" />

                      {canAccessAdmin && (
                        <Link
                          to="/admin"
                          className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium hover:bg-accent text-warning-ink cursor-pointer"
                        >
                          <Shield className="size-4" /> Trang Quản trị (Admin)
                        </Link>
                      )}

                      <button
                        onClick={handleLogout}
                        className="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium hover:bg-destructive/10 text-destructive cursor-pointer w-full text-left"
                      >
                        <LogOut className="size-4" /> Đăng xuất
                      </button>
                    </div>
                  </>
                )}
              </div>
            ) : (
              <div className="flex items-center gap-2">
                <Link
                  to="/login"
                  className="inline-flex items-center justify-center rounded-xl bg-foreground text-background px-4 py-2 text-xs font-extrabold shadow-sm hover:opacity-90 transition-all cursor-pointer"
                >
                  Đăng nhập
                </Link>
              </div>
            )}

            <button
              className="flex size-9 items-center justify-center rounded-lg hover:bg-muted md:hidden cursor-pointer"
              onClick={() => setMobileOpen(true)}
              aria-label="Mở menu"
            >
              <Menu className="size-5" />
            </button>
          </div>
        </div>
      </header>


      {mobileOpen && (
        <div className="fixed inset-0 z-50 md:hidden">
          <div
            className="absolute inset-0 bg-black/50 backdrop-blur-sm"
            onClick={() => setMobileOpen(false)}
          />
          <aside className="absolute right-0 top-0 h-full w-72 bg-card p-6 shadow-xl flex flex-col justify-between">
            <div>
              <div className="flex items-center justify-between mb-6">
                <span className="font-bold text-lg">Menu</span>
                <button onClick={() => setMobileOpen(false)} aria-label="Đóng">
                  <X className="size-5" />
                </button>
              </div>
              <nav className="flex flex-col gap-1">
                {navLinks.map((item) => {
                  const active = activePath(pathname, item.href);
                  return (
                    <Link
                      key={item.href}
                      to={item.href}
                      className={cn(
                        'flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-semibold transition-colors',
                        active
                          ? 'bg-primary/10 text-primary'
                          : 'text-muted-foreground hover:bg-muted hover:text-foreground',
                      )}
                    >
                      {item.title}
                    </Link>
                  );
                })}
              </nav>
            </div>
            {canAccessAdmin && (
              <div className="border-t pt-4">
                <Link
                  to="/admin"
                  className="flex items-center gap-2 text-xs font-semibold text-warning-ink mb-2"
                >
                  <Shield className="size-4" /> Chuyển sang Admin Portal
                </Link>
              </div>
            )}
          </aside>
        </div>
      )}


      <main className="flex-1 w-full">{children}</main>


      <UserFooter />

      {chatWidgetOpen && isAuthenticated && (
        <SupportWidget username={username} onClose={() => setChatWidgetOpen(false)} />
      )}


      <button
        onClick={handleOpenSupportChat}
        className="fixed bottom-6 right-6 z-40 flex size-12 items-center justify-center rounded-full bg-primary text-primary-foreground shadow-lg hover:scale-110 transition-transform cursor-pointer"
        data-slot="support-launcher"
        title="Chat hỗ trợ nhanh"
      >
        {chatWidgetOpen ? (
          <X className="size-6 text-white" />
        ) : (
          <div className="relative">
            <svg viewBox="0 0 24 24" className="size-6 fill-current">
              <path d="M12 2C6.477 2 2 6.145 2 11.259c0 2.913 1.454 5.513 3.731 7.218v3.523l3.376-1.853c.928.257 1.905.394 2.893.394 5.523 0 10-4.145 10-9.282C22 6.145 17.523 2 12 2zm1.092 12.398l-2.553-2.724-4.981 2.724 5.48-5.817 2.617 2.724 4.917-2.724-5.48 5.817z" />
            </svg>
            <span className="absolute -top-1 -right-1 flex size-2.5 rounded-full bg-amber-400 ring-2 ring-primary" />
          </div>
        )}
      </button>
    </div>
  );
}
