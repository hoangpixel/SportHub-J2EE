import { paymentSessionToken, subscribePaymentSession } from '@/services/payment-session';
import { canOpenSupport } from '@/services/supportAccess';
import UserAvatar from '@/components/auth/UserAvatar';
import { OwnerOperationsProvider } from '@/components/shared/owner-operations';
import useCurrentUserProfile from '@/hooks/use-current-user-profile';
﻿import { useLocation, Link, useNavigate } from 'react-router-dom';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';

import {
  Activity,
  ArrowUpRight,
  BarChart3,
  CalendarDays,
  Check,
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
  Settings,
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

import { jwtDecode } from 'jwt-decode';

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
  { title: 'Quản lý Rank', href: '/admin/ranks', icon: Trophy, permissions: ['VIEW_USER_SPORT_RANKS'], strictPermission: true },
  { title: 'Mùa xếp hạng', href: '/admin/rank-seasons', icon: Trophy, permissions: ['MANAGE_RANK_SEASONS'], strictPermission: true },
  { title: 'Cơ sở & Sân', href: '/admin/venues', icon: Goal, permissions: ['VIEW_VENUES'] },
  { title: 'Lịch sân', href: '/admin/schedule', icon: CalendarDays, permissions: ['VIEW_COURTS'] },
  { title: 'Open Play', href: '/admin/open-play', icon: Handshake, permissions: ['VIEW_VENUES'] },
  { title: 'Đặt sân', href: '/admin/bookings', icon: Ticket, permissions: ['MANAGE_BOOKINGS', 'VIEW_OWNER_BOOKINGS', 'VIEW_OWN_BOOKINGS'] },
  { title: 'Môn thể thao', href: '/admin/sports', icon: Volleyball, permissions: ['VIEW_SPORTS'] },
  { title: 'Tin nhắn', href: '/admin/messages', icon: MessageCircle, permissions: ['VIEW_SUPPORT', 'MANAGE_SUPPORT'] },
  { title: 'Giải đấu', href: '/admin/tournaments', icon: Trophy, permissions: ['VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS'] },
  { title: 'Quản lý trận đấu', href: '/admin/matches', icon: Gamepad2, permissions: ['VIEW_MATCHES','MANAGE_MATCHES'] },
  { title: 'Đội thể thao', href: '/admin/teams', icon: Users, permissions: ['VIEW_TEAMS'] },
  { title: 'Hợp đồng', href: '/admin/contracts', icon: FileSignature },
  { title: 'Thanh toán', href: '/admin/payments', icon: CircleDollarSign, permissions: ['VIEW_PAYMENTS'] },
  { title: 'Mã giảm giá', href: '/admin/vouchers', icon: Ticket, permissions: ['VIEW_VOUCHERS'] },
  { title: 'Người dùng', href: '/admin/users', icon: Shield, permissions: ['VIEW_USERS'] },
  { title: 'Phân quyền', href: '/admin/permissions', icon: KeyRound, permissions: ['VIEW_ROLES', 'VIEW_PERMISSIONS'], requireAllPermissions: true },
  { title: 'Đánh giá', href: '/admin/reviews', icon: Star, permissions: ['MODERATE_REVIEWS'] },
];

// ======================================================
// TOP NAV
// ======================================================

const topNav = [
  {
    label: 'TỔNG QUAN',
    href: '/admin',
    permissions: [
      'VIEW_ADMIN_DASHBOARD',
      'VIEW_OWNER_DASHBOARD',
    ],
  },

  {
    label: 'CƠ SỞ & SÂN',
    href: '/admin/venues',
    permissions: [
      'VIEW_VENUES',
    ],
  },

  {
    label: 'LỊCH SÂN',
    href: '/admin/schedule',
    permissions: [
      'VIEW_COURTS',
    ],
  },

  {
    label: 'ĐẶT SÂN',
    href: '/admin/bookings',
    permissions: [
      'MANAGE_BOOKINGS',
      'VIEW_OWNER_BOOKINGS',
    ],
  },

  {
    label: 'TIN NHẮN',
    href: '/admin/messages',
    permissions: [
      'VIEW_SUPPORT',
      'MANAGE_SUPPORT',
    ],
  },

  {
    label: 'GIẢI ĐẤU',
    href: '/admin/tournaments',
    permissions: [
      'VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS',
    ],
  },

  {
    label: 'ĐỘI THỂ THAO',
    href: '/admin/teams',
    permissions: [
      'VIEW_TEAMS',
    ],
  },

  {
    label: 'THANH TOÁN',
    href: '/admin/payments',
    permissions: [
      'VIEW_PAYMENTS',
    ],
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

export function AdminShell({ children }) {
  const { pathname } = useLocation();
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

  const supportClientRef =
    useRef(null);

  const supportInboxSubscriptionRef =
    useRef(null);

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
  // LANGUAGE
  // ====================================================

  const [lang, setLang] =
    useState('vi');

  const [
    langOpen,
    setLangOpen,
  ] = useState(false);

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

  const isAuthenticated =
    Boolean(
      token &&
        token !== 'undefined' &&
        token !== 'null'
    );

  let username = '';
  let roles = [];
  let permissions = [];

  if (isAuthenticated) {
    try {
      const decoded =
        jwtDecode(token);

      username =
        decoded.sub || '';

      roles =
        decoded.roles || [];

      permissions =
        decoded.permissions || [];
    } catch (error) {
      console.error(
        'Token không hợp lệ:',
        error
      );
    }
  }

  // ====================================================
  // PERMISSION HELPERS
  // ====================================================

  const hasPermission = (
    permission
  ) => {
    if (roles.includes('ROLE_ADMIN') || roles.includes('ADMIN')) return true;
    return permissions.includes(
      permission
    );
  };

  const hasAnyPermission = (
    requiredPermissions = []
  ) => {
    if (roles.includes('ROLE_ADMIN') || roles.includes('ADMIN')) return true;
    // Item không yêu cầu permission
    if (
      !requiredPermissions ||
      requiredPermissions.length === 0
    ) {
      return true;
    }

    return requiredPermissions.some(
      (permission) =>
        permissions.includes(
          permission
        )
    );
  };

  const hasRole = (role) => {
    return roles.includes(role);
  };

  // ====================================================
  // FILTER MENU
  // ====================================================

  const visibleOperations =
    operations.filter((item) =>
      item.href === '/admin/contracts' ? ['ROLE_ADMIN','ROLE_OWNER','ROLE_STAFF','ADMIN','OWNER','STAFF'].some(hasRole)
        : item.href === '/admin/matches' ? ['ROLE_ADMIN','ROLE_OWNER','ROLE_STAFF','ADMIN','OWNER','STAFF'].some(hasRole) && hasAnyPermission(item.permissions)
        : item.href === '/admin/open-play' ? ['ROLE_ADMIN','ROLE_OWNER','ROLE_STAFF','ADMIN','OWNER','STAFF'].some(hasRole) && hasAnyPermission(item.permissions)
        : item.href === '/admin/users' ? hasRole('ROLE_ADMIN') && hasAnyPermission(item.permissions)
        : item.href === '/admin/messages' ? canOpenSupport(supportProfile) : hasAnyPermission(
        item.permissions
      )
    );

  const visibleTopNav =
    topNav.filter((item) =>
      item.href === '/admin/messages' ? canOpenSupport(supportProfile) : hasAnyPermission(
        item.permissions
      )
    );

  // ====================================================
  // SUPPORT ACCESS
  // ====================================================

  const canAccessSupport = canOpenSupport(supportProfile);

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
  // LOAD SUPPORT COUNT
  // ====================================================

  const loadOpenSupportCount =
    async () => {
      if (
        !canAccessSupport
      ) {
        setOpenSupportCount(0);
        return;
      }

      try {
        const response =
          await getStaffSupportConversations(
            'OPEN',
            0,
            1
          );

        setOpenSupportCount(
          Number(
            response.data
              .totalElements || 0
          )
        );
      } catch (error) {
        console.error(
          'Không thể tải số lượng yêu cầu hỗ trợ:',
          error
        );
      }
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

  // ====================================================
  // LOAD CURRENT USER
  // ====================================================



  // ====================================================
  // LOAD SUPPORT COUNT
  // ====================================================

  useEffect(() => {
    if (
      !token ||
      !canAccessSupport
    ) {
      return;
    }

    loadOpenSupportCount();
  }, [
    token,
    canAccessSupport,
  ]);

  // ====================================================
  // SUPPORT WEBSOCKET
  // ====================================================

  useEffect(() => {
    if (
      !token ||
      !canAccessSupport
    ) {
      return;
    }

    const client =
      createSupportSocket(
        token,

        () => {
          supportInboxSubscriptionRef
            .current
            ?.unsubscribe();

          supportInboxSubscriptionRef.current =
            subscribeSupportInbox(
              client,
              () => {
                loadOpenSupportCount();
              }
            );
        },

        (error) =>
          console.error(
            'Admin header WebSocket error:',
            error
          )
      );

    supportClientRef.current =
      client;

    client.activate();

    return () => {
      supportInboxSubscriptionRef
        .current
        ?.unsubscribe();

      supportInboxSubscriptionRef.current =
        null;

      client.deactivate();

      supportClientRef.current =
        null;
    };
  }, [
    token,
    canAccessSupport,
  ]);

  // ====================================================
  // SUPPORT STATUS EVENT
  // ====================================================

  useEffect(() => {
    const handleSupportStatusChanged =
      () => {
        loadOpenSupportCount();
      };

    window.addEventListener(
      'support-status-changed',
      handleSupportStatusChanged
    );

    return () => {
      window.removeEventListener(
        'support-status-changed',
        handleSupportStatusChanged
      );
    };
  }, [canAccessSupport]);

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
    setLangOpen(false);
  }, [pathname]);

  // ====================================================
  // RENDER
  // ====================================================

  return (
    <div className={cn('admin-shell min-h-screen bg-background text-foreground', venueModule && 'venue-admin-shell')}>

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
            className="min-[761px]:hidden"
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
            className="mr-3 rounded-lg p-2 hover:bg-muted min-[761px]:hidden"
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
            {/* LANGUAGE */}
            {/* ======================================= */}

            <div className="relative">
              <button
                onClick={() =>
                  setLangOpen(
                    (value) =>
                      !value
                  )
                }
                className="relative flex size-9 items-center justify-center rounded-full border border-border bg-card/80 p-2 text-foreground transition-colors hover:bg-muted"
                aria-label="Chuyển đổi ngôn ngữ"
                title={`Ngôn ngữ: ${
                  lang === 'vi'
                    ? 'Tiếng Việt'
                    : 'English'
                }`}
              >
                <Settings className="size-4 transition-transform duration-200 hover:rotate-45" />

                <span className="absolute -bottom-1 -right-1 flex h-3.5 min-w-3.5 items-center justify-center rounded-full bg-primary px-0.5 font-mono text-[8px] font-bold text-primary-foreground shadow-sm">
                  {lang.toUpperCase()}
                </span>
              </button>

              {langOpen && (
                <>
                  <div
                    className="fixed inset-0 z-40"
                    onClick={() =>
                      setLangOpen(
                        false
                      )
                    }
                  />

                  <div className="absolute right-0 top-full z-50 mt-2 min-w-[150px] rounded-xl border border-border bg-popover p-1.5 text-popover-foreground shadow-lg">

                    <p className="px-2.5 py-1 text-[10px] font-semibold uppercase tracking-wider text-muted-foreground">
                      Ngôn ngữ /
                      Language
                    </p>

                    <button
                      onClick={() => {
                        setLang('vi');
                        setLangOpen(
                          false
                        );
                      }}
                      className={cn(
                        'flex w-full items-center justify-between gap-2 rounded-lg px-2.5 py-1.5 text-xs font-medium transition-colors hover:bg-accent',

                        lang ===
                          'vi' &&
                          'bg-accent/70 font-bold text-primary'
                      )}
                    >
                      <span className="flex items-center gap-1.5">
                        🇻🇳 Tiếng
                        Việt
                      </span>

                      {lang ===
                        'vi' && (
                        <Check className="size-3.5 text-primary" />
                      )}
                    </button>

                    <button
                      onClick={() => {
                        setLang('en');
                        setLangOpen(
                          false
                        );
                      }}
                      className={cn(
                        'flex w-full items-center justify-between gap-2 rounded-lg px-2.5 py-1.5 text-xs font-medium transition-colors hover:bg-accent',

                        lang ===
                          'en' &&
                          'bg-accent/70 font-bold text-primary'
                      )}
                    >
                      <span className="flex items-center gap-1.5">
                        🇬🇧 English
                      </span>

                      {lang ===
                        'en' && (
                        <Check className="size-3.5 text-primary" />
                      )}
                    </button>

                  </div>
                </>
              )}
            </div>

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

        {pathname ===
        '/admin' ? (
          children
        ) : (
          <main className="flex min-h-[calc(100vh-70px)] w-full flex-col gap-6 p-4 sm:p-6 lg:p-8">
            <OwnerOperationsProvider>{children}</OwnerOperationsProvider>
          </main>
        )}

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
