import SweetNotice from '@/components/shared/sweet-notice';
import { useEffect, useState } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import axiosClient from '@/config/axiosClient';
import { canOpenSupport } from '@/services/supportAccess';

export default function SupportAccessRoute({ children }) {
  const { pathname } = useLocation();
  const [state, setState] = useState('loading');
  const token = localStorage.getItem('accessToken');
  useEffect(() => {
    let active = true,
      revision = 0;
    if (!token) return;
    const check = () => {
      const request = ++revision;
      setState('loading');
      axiosClient
        .get('/users/me')
        .then(({ data }) => {
          if (active && request === revision)
            setState(canOpenSupport(data) ? 'allowed' : 'forbidden');
        })
        .catch((e) => {
          if (active && request === revision)
            setState(e.response?.status === 403 ? 'forbidden' : 'error');
        });
    };
    check();
    window.addEventListener('focus', check);
    return () => {
      active = false;
      window.removeEventListener('focus', check);
    };
  }, [token, pathname]);
  if (!token) return <Navigate to="/login" replace />;
  if (state === 'loading') return <p role="status">Đang kiểm tra quyền hỗ trợ...</p>;
  if (state === 'forbidden') return <SweetNotice>Bạn không có quyền truy cập Hỗ trợ.</SweetNotice>;
  if (state === 'error')
    return <SweetNotice>Không thể kiểm tra quyền hỗ trợ. Vui lòng tải lại trang.</SweetNotice>;
  return children;
}
