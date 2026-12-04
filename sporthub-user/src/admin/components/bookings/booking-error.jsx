import { Link, useLocation } from 'react-router-dom';
import { adminBookingError } from '@/services/adminBookingService';

export function BookingManagementError({ error }) {
  const location = useLocation();
  return error ? (
    <div className="space-y-2">
      <p role="alert" className="text-sm text-destructive break-words">
        {adminBookingError(error)}
      </p>
      {error.response?.status === 401 && (
        <Link to="/login" state={{ from: location }} className="text-primary text-sm">
          Đăng nhập lại
        </Link>
      )}
    </div>
  ) : null;
}
