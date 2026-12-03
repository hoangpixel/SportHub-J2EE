import { paymentSessionToken, subscribePaymentSession } from '@/services/payment-session';
import { canOpenSupport } from '@/services/supportAccess';
import UserAvatar from '@/components/auth/UserAvatar';
import { OwnerOperationsProvider } from '@/components/shared/owner-operations';
import useCurrentUserProfile from '@/hooks/use-current-user-profile';
﻿import { useLocation, Link, useNavigate } from 'react-router-dom';
import { createContext, useContext, useEffect, useState, useSyncExternalStore } from 'react';

import {
  Activity,
  ArrowUpRight,
  BarChart3,
  CalendarClock,
  CalendarDays,
  ChevronDown,
  CircleDollarSign,
  FileSignature,
  Gamepad2,
  Goal,
  Home,
  KeyRound,
  LogOut,
  Menu,
  MessageCircle,
  Moon,
  Newspaper,
  Shield,
  Sparkles,
  Star,
  Sun,
  Ticket,
  Trophy,
  User,
  Users,
  Handshake,
  Volleyball,
  X,
  Zap,
} from 'lucide-react';

import { getAuthClaims } from '@/services/authz';
import { canAccessAdminPage } from '@/services/admin-page-access';

import axiosClient from '@/config/axiosClient';
import { cn } from '@/services/utils';
import '@/admin/venue-module.css';

import {
  getStaffSupportConversations,
} from '@/services/supportService';

import {
  createSupportSocket,
  subscribeSupportInbox,
} from '@/services/supportSocket';

// ======================================================
// SIDEBAR ITEMS
// ======================================================

const operations = [
  { title: 'Tổng quan', href: '/admin', icon: Home },
  { title: 'Quản lý Rank', href: '/admin/ranks', icon: Trophy },
  { title: 'Mùa xếp hạng', href: '/admin/rank-seasons', icon: CalendarClock },
  { title: 'Cơ sở & Sân', href: '/admin/venues', icon: Goal },
  { title: 'Lịch sân', href: '/admin/schedule', icon: CalendarDays },
  { title: 'Open Play', href: '/admin/open-play', icon: Handshake },
  { title: 'Đặt sân', href: '/admin/bookings', icon: Ticket },
  { title: 'Môn thể thao', href: '/admin/sports', icon: Volleyball },
  { title: 'Tin nhắn', href: '/admin/messages', icon: MessageCircle },
  { title: 'Giải đấu', href: '/admin/tournaments', icon: Trophy },
  { title: 'Quản lý trận đấu', href: '/admin/matches', icon: Gamepad2 },
  { title: 'Đội thể thao', href: '/admin/teams', icon: Users },
  { title: 'Hợp đồng', href: '/admin/contracts', icon: FileSignature },
  { title: 'Thanh toán', href: '/admin/payments', icon: CircleDollarSign },
  { title: 'Mã giảm giá', href: '/admin/vouchers', icon: Ticket },
  { title: 'Người dùng', href: '/admin/users', icon: Shield },
  { title: 'Phân quyền', href: '/admin/permissions', icon: KeyRound },
  { title: 'Đánh giá', href: '/admin/reviews', icon: Star },
];

// ======================================================
// TOP NAV
// ======================================================

const topNav = [
  {
    label: 'TỔNG QUAN',
    href: '/admin',
  },

  {
    label: 'CƠ SỞ & SÂN',
    href: '/admin/venues',
  },

  {
    label: 'LỊCH SÂN',
    href: '/admin/schedule',
  },

  {
    label: 'ĐẶT SÂN',
    href: '/admin/bookings',
  },

  {
    label: 'TIN NHẮN',
    href: '/admin/messages',
  },

  {
    label: 'GIẢI ĐẤU',
    href: '/admin/tournaments',
  },

  {
    label: 'ĐỘI THỂ THAO',
    href: '/admin/teams',
  },

  {
    label: 'THANH TOÁN',
    href: '/admin/payments',
  },
];

// ======================================================
// ACTIVE PATH
// ======================================================

function activePath(pathname, href) {
  if (
    href === '/admin' ||
    href === '/'
  ) {
    return pathname === '/admin';
  }

  return pathname.startsWith(href);
}

// ======================================================
// ADMIN SHELL
// ======================================================

const SupportInboxContext = createContext({ canAccessSupport: false, openSupportCount: 0 });

export function useAdminSupportInbox() {
  return useContext(SupportInboxContext);
}

export function AdminShell({ children }) {
  const { pathname } = useLocation();
  const seasonModule = pathname === '/admin/rank-seasons' || pathname.startsWith('/admin/rank-seasons/');
  const venueModule = pathname.startsWith('/admin/venues') || pathname.startsWith('/admin/schedule');
  const navigate = useNavigate();

  // ====================================================
  // UI STATE
  // ====================================================

  const [
    mobileOpen,
    setMobileOpen,
  ] = useState(false);

  const [
    adminMenuOpen,
    setAdminMenuOpen,
  ] = useState(false);

  const [
    openSupportCount,
    setOpenSupportCount,
  ] = useState(0);

  // ====================================================
  // DARK MODE
  // ====================================================

  const [
    isDark,
    setIsDark,
  ] = useState(() => {
    if (
      typeof window !==
      'undefined'
    ) {
      return (
        document.documentElement.classList.contains(
          'dark'
        ) ||
        localStorage.getItem(
          'theme'
        ) === 'dark'
      );
    }

    return false;
  });

  // ====================================================
  // JWT
  // ====================================================

  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  const adminProfile = useCurrentUserProfile(token);
  // Support navigation uses current server claims, never merged localStorage claims.
  const [supportProfile, setSupportProfile] = useState(null);
  useEffect(() => {
    let active = true, revision = 0;
    const refresh = () => {
      const request = ++revision;
      setSupportProfile(null);
      if (!token) return;
      axiosClient.get('/users/me').then(({ data }) => {
        if (active && request === revision) setSupportProfile(data);
      }).catch(() => { if (active && request === revision) setSupportProfile(null); });
    };
    refresh(); window.addEventListener('focus', refresh);
    return () => { active = false; window.removeEventListener('focus', refresh); };
  }, [token, pathname]);

  const claims = getAuthClaims({ mergeStoredUser: false });
  const { username, roles } = claims;
  const hasRole = role => roles.includes(role);
  const canAccessSupport = canOpenSupport(supportProfile);
  const canSee = item => item.href === '/admin/messages'
    ? canAccessSupport : canAccessAdminPage(item.href, claims);
  const visibleOperations = operations.filter(canSee);
  const visibleTopNav = topNav.filter(canSee);

  // ====================================================
  // ROLE LABEL
  // ====================================================

  const getRoleLabel = () => {
    if (
      hasRole('ROLE_ADMIN') ||
      hasRole('ADMIN')
    ) {
      return 'Admin';
    }

    if (
      hasRole('ROLE_STAFF') ||
      hasRole('STAFF')
    ) {
      return 'Nhân viên hỗ trợ';
    }

    if (
      hasRole('ROLE_OWNER') ||
      hasRole('OWNER')
    ) {
      return 'Chủ sân';
    }

    return 'Thành viên';
  };

  // ====================================================
  // LOGOUT
  // ====================================================

  const handleLogout = () => {
    localStorage.removeItem(
      'accessToken'
    );

    navigate('/login');
  };

  useEffect(() => {
    setOpenSupportCount(0);
    if (!token || !canAccessSupport) return;

    let active = true;
    let revision = 0;
    let subscription;
    async function refresh() {
      const request = ++revision;
      try {
        const { data } = await getStaffSupportConversations('OPEN', 0, 1);
        if (active && request === revision) setOpenSupportCount(Number(data.totalElements || 0));
      } catch (error) {
        if (active && request === revision) console.error('Không thể tải số lượng yêu cầu hỗ trợ:', error);
      }
    }

    const client = createSupportSocket(token, () => {
      if (!active) return;
      subscription?.unsubscribe();
      subscription = subscribeSupportInbox(client, refresh);
      refresh();
    }, (error) => console.error('Admin header WebSocket error:', error));
    refresh();
    client.activate();
    window.addEventListener('support-status-changed', refresh);

    return () => {
      active = false;
      window.removeEventListener('support-status-changed', refresh);
      subscription?.unsubscribe();
      client.deactivate();
    };
  }, [token, canAccessSupport]);

  // ====================================================
  // DARK MODE EFFECT
  // ====================================================

  useEffect(() => {
    if (isDark) {
      document.documentElement.classList.add(
        'dark'
      );

      localStorage.setItem(
        'theme',
        'dark'
      );
    } else {
      document.documentElement.classList.remove(
        'dark'
      );

      localStorage.setItem(
        'theme',
        'light'
      );
    }
  }, [isDark]);

  // ====================================================
  // CLOSE MENU WHEN ROUTE CHANGES
  // ====================================================

  useEffect(() => {
    setMobileOpen(false);
    setAdminMenuOpen(false);
  }, [pathname]);

  // ====================================================
  // RENDER
  // ====================================================

  return (
    <div className={cn('admin-shell min-h-screen bg-background text-foreground', venueModule && 'venue-admin-shell', seasonModule && 'season-admin-shell')}>

      {/* =============================================== */}
      {/* SIDEBAR */}
      {/* =============================================== */}

      <aside
        className={cn(
          'sports-rail',
          mobileOpen &&
            'sports-rail-open'
        )}
      >
        <div className="flex items-center justify-between px-2 lg:justify-center">

          <Link
            to="/admin"
            className="flex items-center justify-center transition-transform hover:scale-105"
            aria-label="SportHub"
          >
            <img
              src="/cr72.png"
              alt="SportHub Logo"
              className="size-9 shrink-0 object-contain dark:hidden"
            />

            <img
              src="/cr7-dark.png"
              alt="SportHub Logo"
              className="hidden size-9 shrink-0 object-contain dark:block"
            />
            <span className="venue-brand"><b>Sport<em>Hub</em></b><small>ADMIN PORTAL</small></span>
          </Link>

          <button
            className={seasonModule ? "lg:hidden" : "min-[761px]:hidden"}
            onClick={() =>
              setMobileOpen(false)
            }
            aria-label="Đóng menu"
          >
            <X className="size-5" />
          </button>

        </div>

        <div className="my-5 h-px bg-border/70" />

        {/* ================================ */}
        {/* PERMISSION FILTERED MENU */}
        {/* ================================ */}

        <p className="venue-nav-caption">DANH MỤC QUẢN LÝ</p>
        <nav
          className="flex flex-col gap-2 px-2"
          aria-label="Điều hướng quản trị"
        >
          {visibleOperations.map(
            (item) => {
              const Icon =
                item.icon;

              const active =
                activePath(
                  pathname,
                  item.href
                );

              return (
                <Link
                  key={item.href}
                  to={item.href}
                  onClick={() =>
                    setMobileOpen(
                      false
                    )
                  }
                  className={cn(
                    'rail-link group',
                    active &&
                      'rail-link-active'
                  )}
                  title={
                    item.title
                  }
                >
                  <Icon className="size-5" />

                  {item.href ===
                    '/admin/messages' &&
                    openSupportCount >
                      0 && (
                      <span className="notification-dot">
                        {openSupportCount >
                        99
                          ? '99+'
                          : openSupportCount}
                      </span>
                    )}

                  <span className="rail-label">
                    {item.title}
                  </span>
                </Link>
              );
            }
          )}
        </nav>
        <div className="venue-rail-account"><span className="venue-account-avatar">{(adminProfile?.fullName || username || 'A').charAt(0).toUpperCase()}</span><div><b>{adminProfile?.fullName || username || 'Tài khoản'}</b><small>{getRoleLabel()}</small></div><button onClick={handleLogout} aria-label="Đăng xuất" className="venue-icon-button"><LogOut size={16} /></button></div>
      </aside>

      {/* =============================================== */}
      {/* CONTENT */}
      {/* =============================================== */}

      <div className="sports-content">

        {/* ============================================= */}
        {/* HEADER */}
        {/* ============================================= */}

        <header className="sports-header">

          {/* MOBILE MENU */}

          <button
            className={cn("mr-3 rounded-lg p-2 hover:bg-muted", seasonModule ? "lg:hidden" : "min-[761px]:hidden")}
            onClick={() =>
              setMobileOpen(true)
            }
            aria-label="Mở menu"
          >
            <Menu className="size-5" />
          </button>

          {/* LOGO */}

          <Link
            to="/admin"
            className="sports-wordmark"
            aria-label="SportHub"
          >
            Sport<span>Hub</span>
          </Link>

          {/* ========================================= */}
          {/* TOP NAV */}
          {/* ========================================= */}

          <nav
            className="top-nav hidden lg:flex"
            aria-label="Danh mục"
          >
            {visibleTopNav.map(
              (item) => (
                <Link
                  key={
                    item.label
                  }
                  to={item.href}
                  className={cn(
                    'top-nav-link flex items-center gap-1.5',

                    activePath(
                      pathname,
                      item.href
                    ) &&
                      'top-nav-link-active'
                  )}
                >
                  <span>
                    {item.label}
                  </span>

                  {item.href ===
                    '/admin/messages' &&
                    openSupportCount >
                      0 && (
                      <span className="flex h-4 min-w-4 items-center justify-center rounded-full bg-amber-500 px-1 font-mono text-[9px] font-bold text-white shadow-sm">
                        {openSupportCount >
                        99
                          ? '99+'
                          : openSupportCount}
                      </span>
                    )}
                </Link>
              )
            )}
          </nav>

          {/* ========================================= */}
          {/* HEADER ACTIONS */}
          {/* ========================================= */}

          <div className="ml-auto flex items-center gap-2">

            {/* DARK MODE */}

            <button
              onClick={() =>
                setIsDark(
                  (value) =>
                    !value
                )
              }
              className="flex size-9 items-center justify-center rounded-full border border-border bg-card/80 p-2 text-foreground transition-colors hover:bg-muted"
              aria-label={
                isDark
                  ? 'Chuyển sang chế độ sáng'
                  : 'Chuyển sang chế độ tối'
              }
              title={
                isDark
                  ? 'Chuyển sang chế độ sáng'
                  : 'Chuyển sang chế độ tối'
              }
            >
              {isDark ? (
                <Sun className="size-4 text-amber-400" />
              ) : (
                <Moon className="size-4" />
              )}
            </button>

            {/* ======================================= */}
            {/* ADMIN PROFILE */}
            {/* ======================================= */}

            <div className="relative">

              <button
                onClick={() =>
                  setAdminMenuOpen(
                    (value) =>
                      !value
                  )
                }
                className="flex items-center gap-2 rounded-full border border-border bg-card/80 px-2 py-1.5 transition-colors hover:bg-muted"
              >
                <UserAvatar src={adminProfile?.avatarUrl} name={adminProfile?.fullName || adminProfile?.username || username || 'Tài khoản'} className="size-7 text-[10px]" />

                <div className="hidden text-left sm:block">

                  <p className="max-w-[120px] truncate text-xs font-bold">
                    {adminProfile?.fullName ||
                      adminProfile?.username ||
                      username ||
                      'Tài khoản'}
                  </p>

                  <p className="text-[10px] text-muted-foreground">
                    {getRoleLabel()}
                  </p>

                </div>

                <ChevronDown className="size-3.5 text-muted-foreground" />

              </button>

              {/* PROFILE DROPDOWN */}

              {adminMenuOpen && (
                <>
                  <div
                    className="fixed inset-0 z-40"
                    onClick={() =>
                      setAdminMenuOpen(
                        false
                      )
                    }
                  />

                  <div className="absolute right-0 top-full z-50 mt-2 w-56 rounded-xl border border-border bg-popover p-2 text-popover-foreground shadow-lg">

                    <div className="border-b border-border px-3 py-2">

                      <p className="truncate text-xs font-bold">
                        {adminProfile?.fullName ||
                          adminProfile?.username ||
                          username ||
                          'Tài khoản'}
                      </p>

                      <p className="truncate text-[11px] text-muted-foreground">
                        {adminProfile?.email ||
                          'Chưa cập nhật email'}
                      </p>

                      <p className="mt-1 text-[10px] font-semibold text-primary">
                        {getRoleLabel()}
                      </p>

                    </div>

                    {/* PROFILE */}

                    <button
                      onClick={() =>
                        navigate(
                          '/profile'
                        )
                      }
                      className="mt-1 flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-xs font-medium transition-colors hover:bg-accent"
                    >
                      <User className="size-4" />

                      Hồ sơ cá nhân
                    </button>

                    <Link
                      to="/"
                      className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-xs font-medium transition-colors hover:bg-accent"
                    >
                      <ArrowUpRight className="size-4" aria-hidden="true" />
                      Giao diện người dùng
                    </Link>

                    {/* LOGOUT */}

                    <button
                      onClick={
                        handleLogout
                      }
                      className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-xs font-medium text-destructive transition-colors hover:bg-destructive/10"
                    >
                      <LogOut className="size-4" />

                      Đăng xuất
                    </button>

                  </div>
                </>
              )}

            </div>
          </div>
        </header>

        {/* ============================================= */}
        {/* PAGE CONTENT */}
        {/* ============================================= */}

        <SupportInboxContext.Provider value={{ canAccessSupport, openSupportCount }}>
          {pathname ===
          '/admin' ? (
            children
          ) : (
            <main className="flex min-h-[calc(100vh-70px)] w-full flex-col gap-6 p-4 sm:p-6 lg:p-8">
              <OwnerOperationsProvider>{children}</OwnerOperationsProvider>
            </main>
          )}
        </SupportInboxContext.Provider>

      </div>
    </div>
  );
}

// ======================================================
// OTHER EXPORTS
// ======================================================

export function SportsSectionIcon({
  icon: Icon,
  label,
}) {
  return (
    <span className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-muted-foreground">
      <Icon className="size-4" />
      {label}
    </span>
  );
}

export const sportsIcons = {
  Activity,
  BarChart3,
  Gamepad2,
  MessageCircle,
  Newspaper,
  Shield,
  Sparkles,
  Volleyball,
  Zap,
};
