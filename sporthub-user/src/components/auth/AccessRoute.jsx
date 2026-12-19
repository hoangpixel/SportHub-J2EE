import { Navigate } from 'react-router-dom';
import { getAuthClaims } from '@/services/authz';
import { canAccessAdminPage } from '@/services/admin-page-access';

export default function AccessRoute({
  children,
  allowedRoles = [],
  allowedPermissions = [],
  requireAllPermissions = false,
  adminPage,
}) {
  const token = localStorage.getItem('accessToken');

  if (!token || token === 'undefined' || token === 'null') {
    return <Navigate to="/login" replace />;
  }

  const claims = getAuthClaims({ mergeStoredUser: !adminPage });
  const { roles, permissions, isAuthenticated } = claims;
  if (!isAuthenticated) return <Navigate to="/login" replace />;

  if (adminPage)
    return canAccessAdminPage(adminPage, claims) ? children : <Navigate to="/" replace />;

  const hasRequiredRole =
    allowedRoles.length === 0 || allowedRoles.some((role) => roles.includes(role));

  const hasRequiredPermission =
    allowedPermissions.length === 0 ||
    (requireAllPermissions
      ? allowedPermissions.every((permission) => permissions.includes(permission))
      : allowedPermissions.some((permission) => permissions.includes(permission)));

  if (!hasRequiredRole || !hasRequiredPermission) {
    return <Navigate to="/" replace />;
  }

  return children;
}
