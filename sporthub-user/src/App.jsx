import { Routes, Route, Navigate } from 'react-router-dom';

// Admin Shell & Pages
import { AdminShell } from '@/admin/components/admin-shell';
import DashboardPage from '@/admin/pages/dashboard';
import BookingsPage from '@/admin/pages/bookings';
import MessagesPage from '@/admin/pages/messages';
import PermissionsPage from '@/admin/pages/permissions';
import PaymentsPage from '@/admin/pages/payments';
import ReviewsPage from '@/admin/pages/reviews';
import SchedulePage from '@/admin/pages/schedule';
import TeamsPage from '@/admin/pages/teams';
import TournamentsPage from '@/admin/pages/tournaments';
import TournamentDetailPage from '@/admin/pages/tournament-detail';
import UsersPage from '@/admin/pages/users';
import VenuesPage from '@/admin/pages/venues';
import VenueDetailPage from '@/admin/pages/venue-detail';
import VouchersPage from '@/admin/pages/vouchers';

// User Layout & Pages
import { UserLayout } from '@/user/components/user-layout';
import UserHomePage from '@/user/pages/home';
import UserVenuesPage from '@/user/pages/venues';
import UserVenueDetailPage from '@/user/pages/venue-detail';
import UserCourtBookingPage from '@/user/pages/court-booking';
import UserBookingConfirmPage from '@/user/pages/booking-confirm';
import UserPaymentPage from '@/user/pages/payment';
import UserMyBookingsPage from '@/user/pages/my-bookings';
import UserReviewPage from '@/user/pages/reviews';
import UserProfilePage from '@/user/pages/profile';
import UserChangePasswordPage from '@/user/pages/change-password';
import UserMyTeamsPage from '@/user/pages/my-teams';
import UserTournamentsPage from '@/user/pages/tournaments';
import UserLoginPage from '@/user/pages/login';
import UserRegisterPage from '@/user/pages/register';

import ProtectedRoute from '@/components/auth/ProtectedRoute';
import RoleRoute from '@/components/auth/RoleRoute';

import UserMatchHistoryPage from '@/user/pages/match-history';

import SportsPage from '@/admin/pages/sports';

export default function App() {
  return (
    <Routes>
      {/* ===== Auth standalone routes ===== */}
      <Route path="/login" element={<UserLoginPage />} />
      <Route path="/register" element={<UserRegisterPage />} />

      {/* ===== User Facing Routes ===== */}
      <Route path="/" element={<UserLayout><UserHomePage /></UserLayout>} />
      <Route path="/venues" element={<UserLayout><UserVenuesPage /></UserLayout>} />
      <Route path="/venues/:id" element={<UserLayout><UserVenueDetailPage /></UserLayout>} />
      <Route path="/court-booking/:courtId" element={<UserLayout><UserCourtBookingPage /></UserLayout>} />
      <Route path="/booking-confirm" element={<ProtectedRoute><UserLayout><UserBookingConfirmPage /></UserLayout></ProtectedRoute>} />
      <Route path="/payment" element={<ProtectedRoute><UserLayout><UserPaymentPage /></UserLayout></ProtectedRoute>} />
      <Route path="/my-bookings" element={<ProtectedRoute><UserLayout><UserMyBookingsPage /></UserLayout></ProtectedRoute>} />
      <Route path="/review-court" element={<UserLayout><UserReviewPage /></UserLayout>} />
      <Route path="/profile" element={<ProtectedRoute><UserLayout><UserProfilePage /></UserLayout></ProtectedRoute>}/>
      <Route path="/change-password" element={<ProtectedRoute><UserLayout><UserChangePasswordPage /></UserLayout></ProtectedRoute>} />
      <Route path="/my-teams" element={<ProtectedRoute><UserLayout><UserMyTeamsPage /></UserLayout></ProtectedRoute>} />
      <Route path="/tournaments" element={<UserLayout><UserTournamentsPage /></UserLayout>} />
      <Route path="/tournaments/:id" element={<UserLayout><UserTournamentsPage /></UserLayout>} />
      <Route
        path="/match-history"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserMatchHistoryPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />

      {/* ===== Admin Routes ===== */}
      <Route path="/admin" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><DashboardPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/bookings" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><BookingsPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/messages" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER', 'ROLE_STAFF']}><AdminShell><MessagesPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/permissions" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><PermissionsPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/payments" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><PaymentsPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/reviews" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><ReviewsPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/schedule" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><SchedulePage /></AdminShell></RoleRoute>} />
      <Route path="/admin/teams" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><TeamsPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/tournaments" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><TournamentsPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/tournaments/:id" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><TournamentDetailPage /></AdminShell></RoleRoute>} />
      <Route path="/admin/users" element={<RoleRoute allowedRoles={['ROLE_ADMIN', 'ROLE_OWNER']}><AdminShell><UsersPage /></AdminShell></RoleRoute>} />
      <Route
        path="/admin/sports"
        element={
          <RoleRoute allowedRoles={['ROLE_ADMIN']}>
            <AdminShell>
              <SportsPage />
            </AdminShell>
          </RoleRoute>
        }
      />
      <Route path="/admin/venues" element={<AdminShell><VenuesPage /></AdminShell>} />
      <Route path="/admin/venues/:id" element={<AdminShell><VenueDetailPage /></AdminShell>} />
      <Route path="/admin/vouchers" element={<AdminShell><VouchersPage /></AdminShell>} />

      {/* Fallback */}
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
