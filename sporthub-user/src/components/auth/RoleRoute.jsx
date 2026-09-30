import { Navigate } from 'react-router-dom';
import { jwtDecode } from 'jwt-decode';

export default function RoleRoute({ children, allowedRoles = [] }) {
  const token = localStorage.getItem('accessToken');

  if (!token) {
    return <Navigate to="/login" replace />;
  }

  try {
    const decoded = jwtDecode(token);
    const roles = decoded.roles || [];

    const hasRole = roles.some(role =>
      allowedRoles.includes(role)
    );

    if (!hasRole) {
      return <Navigate to="/" replace />;
    }

    return children;
  } catch {
    localStorage.removeItem('accessToken');
    return <Navigate to="/login" replace />;
  }
}