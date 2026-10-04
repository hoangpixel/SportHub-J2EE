import { jwtDecode } from 'jwt-decode';

export const getAuthClaims = () => {
  const token = localStorage.getItem('accessToken');

  if (!token || token === 'undefined' || token === 'null') {
    return {
      username: '',
      roles: [],
      permissions: [],
    };
  }

  try {
    const decoded = jwtDecode(token);

    return {
      username: decoded.sub || '',
      roles: decoded.roles || [],
      permissions: decoded.permissions || [],
    };
  } catch (error) {
    console.error('Không thể đọc JWT:', error);

    return {
      username: '',
      roles: [],
      permissions: [],
    };
  }
};

export const hasRole = (role) => {
  const { roles } = getAuthClaims();
  return roles.includes(role);
};

export const hasAnyRole = (...requiredRoles) => {
  const { roles } = getAuthClaims();
  return requiredRoles.some((role) => roles.includes(role));
};

export const hasPermission = (permission) => {
  const { permissions } = getAuthClaims();
  return permissions.includes(permission);
};

export const hasAnyPermission = (...requiredPermissions) => {
  const { permissions } = getAuthClaims();
  return requiredPermissions.some((permission) => permissions.includes(permission));
};

export const hasAllPermissions = (...requiredPermissions) => {
  const { permissions } = getAuthClaims();
  return requiredPermissions.every((permission) => permissions.includes(permission));
};