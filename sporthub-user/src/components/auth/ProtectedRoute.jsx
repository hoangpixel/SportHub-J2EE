import { Navigate, useLocation } from 'react-router-dom';
import { isAuthenticated } from '@/services/authz';

export default function ProtectedRoute({ children }) {
  const location = useLocation();

  const token = localStorage.getItem('accessToken');

  if (!token || !isAuthenticated()) {
    return (
      <Navigate
        to="/login"
        replace
        state={{ from: location }}
      />
    );
  }

  return children;
}
