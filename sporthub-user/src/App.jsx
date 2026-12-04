import OpenPlayManagementPage from '@/admin/pages/open-play';
import AdminRanksPage from '@/admin/pages/ranks';
import {
  RankSeasonDetailPage,
  RankReadinessPage,
  RankSchedulerPage,
} from '@/admin/pages/rank-seasons';
import RankSeasonsPage from '@/admin/pages/rank-seasons';
import ProfileHistoryPage from '@/user/pages/profile-history';
import { Routes, Route, Navigate } from 'react-router-dom';


import { AdminShell } from '@/admin/components/admin-shell';
import DashboardPage from '@/admin/pages/dashboard';
import BookingRevenuePage from '@/admin/pages/booking-revenue';
import VenueBookingsPage from '@/admin/pages/venue-bookings';
import BookingsPage from '@/admin/pages/bookings';
import MessagesPage from '@/admin/pages/messages';
import SupportAccessRoute from '@/components/auth/SupportAccessRoute';
import PermissionsPage from '@/admin/pages/permissions';
import PaymentsPage from '@/admin/pages/payments';
import ReviewsPage from '@/admin/pages/reviews';
import SchedulePage from '@/admin/pages/schedule';
import TeamsPage from '@/admin/pages/teams';
import TournamentsPage from '@/admin/pages/tournaments';
import ContractsPage from '@/admin/pages/contracts';

import TournamentDetailPage from '@/admin/pages/tournament-detail';
import UsersPage from '@/admin/pages/users';
import VenuesPage from '@/admin/pages/venues';
import VenueDetailPage from '@/admin/pages/venue-detail';
import VouchersPage from '@/admin/pages/vouchers';
import SportsPage from '@/admin/pages/sports';


import { UserLayout } from '@/user/components/user-layout';
import UserHomePage from '@/user/pages/home';
import UserVenuesPage from '@/user/pages/venues';
import UserVenueDetailPage from '@/user/pages/venue-detail';
import UserCourtBookingPage from '@/user/pages/court-booking';
import UserBookingConfirmPage from '@/user/pages/booking-confirm';
import UserPaymentPage from '@/user/pages/payment';
import UserPaymentHistoryPage from '@/user/pages/payment-history';
import UserMyBookingsPage from '@/user/pages/my-bookings';
import UserReviewPage from '@/user/pages/reviews';
import UserProfilePage from '@/user/pages/profile';
import UserChangePasswordPage from '@/user/pages/change-password';
import UserMyTeamsPage from '@/user/pages/my-teams';
import UserTournamentsPage from '@/user/pages/tournaments';
import UserLoginPage from '@/user/pages/login';
import UserRegisterPage from '@/user/pages/register';
import UserOpenPlayPage from '@/user/pages/open-play';
import OpenPlayDetailPage from '@/user/pages/open-play-detail';
import UserMatchHistoryPage from '@/user/pages/match-history';


import ProtectedRoute from '@/components/auth/ProtectedRoute';
import AccessRoute from '@/components/auth/AccessRoute';
import RanksPage from '@/user/pages/ranks';
import MatchesPage from '@/admin/pages/matches';

export default function App() {
  return (
    <Routes>

      <Route path="/login" element={<UserLoginPage />} />
      <Route path="/register" element={<UserRegisterPage />} />


      <Route
        path="/account-links"
        element={
          <ProtectedRoute>
            <Navigate to="/profile" replace />
          </ProtectedRoute>
        }
      />
      <Route
        path="/profile/season-history"
        element={
          <ProtectedRoute>
            <UserLayout>
              <ProfileHistoryPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/admin/ranks"
        element={
          <AccessRoute adminPage="/admin/ranks">
            <AdminShell>
              <AdminRanksPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/rank-seasons"
        element={
          <AccessRoute adminPage="/admin/rank-seasons">
            <AdminShell>
              <RankSeasonsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/rank-seasons/readiness"
        element={
          <AccessRoute adminPage="/admin/rank-seasons">
            <AdminShell>
              <RankReadinessPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/rank-seasons/scheduler"
        element={
          <AccessRoute adminPage="/admin/rank-seasons">
            <AdminShell>
              <RankSchedulerPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/rank-seasons/:id"
        element={
          <AccessRoute adminPage="/admin/rank-seasons">
            <AdminShell>
              <RankSeasonDetailPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route path="/profile/seasons" element={<Navigate to="/profile/season-history" replace />} />
      <Route path="/profile/matches" element={<Navigate to="/match-history" replace />} />
      <Route path="/leaderboard" element={<Navigate to="/ranks" replace />} />
      <Route
        path="/ranks"
        element={
          <ProtectedRoute>
            <UserLayout>
              <RanksPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/"
        element={
          <UserLayout>
            <UserHomePage />
          </UserLayout>
        }
      />
      <Route
        path="/venues"
        element={
          <UserLayout>
            <UserVenuesPage />
          </UserLayout>
        }
      />
      <Route
        path="/venues/:id"
        element={
          <UserLayout>
            <UserVenueDetailPage />
          </UserLayout>
        }
      />
      <Route
        path="/court-booking/:courtId"
        element={
          <UserLayout>
            <UserCourtBookingPage />
          </UserLayout>
        }
      />
      <Route
        path="/booking-confirm"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserBookingConfirmPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/payment"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserPaymentPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/payment-history"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserPaymentHistoryPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/my-bookings"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserMyBookingsPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/review-court"
        element={
          <UserLayout>
            <UserReviewPage />
          </UserLayout>
        }
      />
      <Route
        path="/review-court/write"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserReviewPage writeMode />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/profile"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserProfilePage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/change-password"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserChangePasswordPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/my-teams"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserMyTeamsPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route path="/my-registrations" element={<Navigate to="/tournaments" replace />} />
      <Route
        path="/tournaments/:id/register"
        element={
          <ProtectedRoute>
            <UserLayout>
              <UserTournamentsPage />
            </UserLayout>
          </ProtectedRoute>
        }
      />
      <Route
        path="/tournaments"
        element={
          <UserLayout>
            <UserTournamentsPage />
          </UserLayout>
        }
      />
      <Route
        path="/tournaments/:id"
        element={
          <UserLayout>
            <UserTournamentsPage />
          </UserLayout>
        }
      />
      <Route
        path="/open-play/:id"
        element={
          <UserLayout>
            <OpenPlayDetailPage />
          </UserLayout>
        }
      />
      <Route
        path="/open-play"
        element={
          <UserLayout>
            <UserOpenPlayPage />
          </UserLayout>
        }
      />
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


      <Route
        path="/admin"
        element={
          <AccessRoute adminPage="/admin">
            <AdminShell>
              <DashboardPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/open-play"
        element={
          <AccessRoute adminPage="/admin/open-play">
            <AdminShell>
              <OpenPlayManagementPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/booking-revenue"
        element={
          <AccessRoute adminPage="/admin/booking-revenue">
            <AdminShell>
              <BookingRevenuePage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/venue-bookings"
        element={
          <AccessRoute adminPage="/admin/bookings">
            <AdminShell>
              <VenueBookingsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/bookings"
        element={
          <AccessRoute adminPage="/admin/bookings">
            <AdminShell>
              <VenueBookingsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/bookings/operations"
        element={
          <AccessRoute adminPage="/admin/bookings/operations">
            <AdminShell>
              <BookingsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/messages"
        element={
          <SupportAccessRoute>
            <AdminShell>
              <MessagesPage />
            </AdminShell>
          </SupportAccessRoute>
        }
      />
      <Route
        path="/admin/permissions"
        element={
          <AccessRoute adminPage="/admin/permissions">
            <AdminShell>
              <PermissionsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/payments"
        element={
          <AccessRoute adminPage="/admin/payments">
            <AdminShell>
              <PaymentsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/reviews"
        element={
          <AccessRoute adminPage="/admin/reviews">
            <AdminShell>
              <ReviewsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/schedule"
        element={
          <AccessRoute adminPage="/admin/schedule">
            <AdminShell>
              <SchedulePage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/teams"
        element={
          <AccessRoute adminPage="/admin/teams">
            <AdminShell>
              <TeamsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/matches"
        element={
          <AccessRoute adminPage="/admin/matches">
            <AdminShell>
              <MatchesPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/tournaments"
        element={
          <AccessRoute adminPage="/admin/tournaments">
            <AdminShell>
              <TournamentsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/contracts"
        element={
          <AccessRoute adminPage="/admin/contracts">
            <AdminShell>
              <ContractsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/tournaments/:id"
        element={
          <AccessRoute adminPage="/admin/tournaments">
            <AdminShell>
              <TournamentDetailPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/users"
        element={
          <AccessRoute adminPage="/admin/users">
            <AdminShell>
              <UsersPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/sports"
        element={
          <AccessRoute adminPage="/admin/sports">
            <AdminShell>
              <SportsPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/venues"
        element={
          <AccessRoute adminPage="/admin/venues">
            <AdminShell>
              <VenuesPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/venues/:id"
        element={
          <AccessRoute adminPage="/admin/venues">
            <AdminShell>
              <VenueDetailPage />
            </AdminShell>
          </AccessRoute>
        }
      />
      <Route
        path="/admin/vouchers"
        element={
          <AccessRoute adminPage="/admin/vouchers">
            <AdminShell>
              <VouchersPage />
            </AdminShell>
          </AccessRoute>
        }
      />


      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
