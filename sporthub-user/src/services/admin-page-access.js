import { getAuthClaims } from './authz';

const staffRoles = ['ADMIN', 'OWNER', 'STAFF'];
const permissionsByPage = {
  '/admin/booking-revenue': ['VIEW_ADMIN_DASHBOARD', 'VIEW_OWNER_DASHBOARD'],
  '/admin/bookings': ['MANAGE_BOOKINGS', 'VIEW_OWNER_BOOKINGS'],
  '/admin/matches': ['VIEW_MATCHES', 'MANAGE_MATCHES'],
  '/admin/open-play': ['VIEW_VENUES'],
  '/admin/schedule': ['VIEW_COURTS'],
  '/admin/sports': ['VIEW_SPORTS'],
  '/admin/teams': ['VIEW_TEAMS'],
  '/admin/tournaments': ['VIEW_TOURNAMENTS', 'MANAGE_TOURNAMENTS'],
  '/admin/vouchers': ['MANAGE_VOUCHERS'],
};

export function canAccessAdminPage(page, claims = getAuthClaims({ mergeStoredUser: false })) {
  if (!claims.isAuthenticated) return false;
  const { roles, permissions } = claims;
  const role = staffRoles.find(value => roles.includes('ROLE_' + value));
  const has = permission => permissions.includes(permission);
  // These workflows use explicit grants rather than an administrative role.
  if (page === '/admin/ranks') return has('VIEW_USER_SPORT_RANKS');
  if (page === '/admin/rank-seasons') return has('MANAGE_RANK_SEASONS');
  if (!role) return false;

  switch (page) {
    case '/admin': return role === 'ADMIN' || ['VIEW_ADMIN_DASHBOARD', 'VIEW_OWNER_DASHBOARD', 'VIEW_VENUES'].some(has);
    case '/admin/contracts': return true;
    // The owner directory uses GET /owner/venues, which requires CREATE_VENUE.
    case '/admin/venues': return has('VIEW_VENUES') && (role !== 'OWNER' || has('CREATE_VENUE'));
    case '/admin/users': return role === 'ADMIN' && has('VIEW_USERS');
    case '/admin/permissions': return has('VIEW_ROLES') && has('VIEW_PERMISSIONS');
    case '/admin/payments': return role !== 'STAFF' && has('VIEW_PAYMENTS');
    case '/admin/reviews': return role === 'ADMIN' ? has('MODERATE_REVIEWS') : role === 'OWNER' && has('VIEW_OWNER_DASHBOARD');
    case '/admin/bookings/operations': return role === 'ADMIN' ? has('MANAGE_BOOKINGS') : has('VIEW_OWNER_BOOKINGS');
    default: return permissionsByPage[page]?.some(has) ?? false;
  }
}
