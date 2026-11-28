import SweetNotice from '@/components/shared/sweet-notice';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import GoogleAccountLink from '@/components/auth/GoogleAccountLink';
import { userService } from '@/services/userService';
export default function AccountLinksPage() {
  const [profile, setProfile] = useState(null), [error, setError] = useState('');
  useEffect(() => {
    let active = true;
    userService.getProfile().then(p => { if (active) setProfile(p); }).catch(() => { if (active) setError('Không thể tải tài khoản.'); });
    return () => { active = false; };
  }, []);
  return <div className="mx-auto max-w-xl p-6 space-y-4"><h1 className="text-2xl font-bold">Liên kết đăng nhập</h1>
    {error ? <SweetNotice>{error}</SweetNotice> : !profile ? <p>Đang tải...</p> : profile.hasPassword === false
      ? <p>Đặt mật khẩu SportHub trước khi liên kết thêm tài khoản. <Link to="/change-password" className="text-primary underline">Đặt mật khẩu</Link></p>
      : <GoogleAccountLink />}
  </div>;
}
