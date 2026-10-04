import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Eye, EyeOff, Loader2 } from 'lucide-react';
import Swal from 'sweetalert2';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import axiosClient from '@/config/axiosClient';

export default function UserRegisterPage() {
  const navigate = useNavigate();
  const [showPassword, setShowPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);

  const [username, setUsername] = useState('');
  const [fullName, setFullName] = useState(''); // 👉 Bổ sung họ và tên
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = async (e) => {
    e.preventDefault();

    // Kiểm tra username: chỉ chữ cái (a-z, A-Z) và số (0-9), từ 4-50 ký tự
    const usernameRegex = /^[a-zA-Z0-9]{4,50}$/;
    if (!usernameRegex.test(username)) {
      Swal.fire({
        icon: 'warning',
        title: 'Tên đăng nhập không hợp lệ',
        text: 'Tên đăng nhập phải từ 4-50 ký tự, chỉ gồm chữ cái không dấu và chữ số (không khoảng cách, không ký tự đặc biệt)!',
        confirmButtonColor: '#10b981',
      });
      return;
    }

    // 1. Kiểm tra họ tên
    if (!fullName.trim()) {
      Swal.fire({
        icon: 'warning',
        title: 'Thiếu thông tin',
        text: 'Vui lòng nhập họ và tên!',
        confirmButtonColor: '#10b981',
      });
      return;
    }

    // 2. Kiểm tra mật khẩu khớp nhau
    if (password !== confirmPassword) {
      Swal.fire({
        icon: 'warning',
        title: 'Chưa khớp mật khẩu',
        text: 'Mật khẩu xác nhận không trùng khớp!',
        confirmButtonColor: '#10b981',
      });
      return;
    }

    // 3. Đồng bộ đúng min = 8 ký tự theo @Size(min = 8) của Spring Boot
    if (password.length < 8) {
      Swal.fire({
        icon: 'warning',
        title: 'Mật khẩu quá ngắn',
        text: 'Mật khẩu phải có ít nhất 8 ký tự!',
        confirmButtonColor: '#10b981',
      });
      return;
    }

    try {
      setIsSubmitting(true);

      // Gửi đúng 4 trường theo DTO RegisterRequest của Backend
      await axiosClient.post('/auth/register', {
        username: username.trim(),
        fullName: fullName.trim(),
        email: email.trim(),
        password: password,
      });

      await Swal.fire({
        icon: 'success',
        title: 'Đăng ký thành công!',
        text: 'Tài khoản đã được khởi tạo thành công. Vui lòng đăng nhập!',
        timer: 1800,
        showConfirmButton: false,
      });

      navigate('/login');

    } catch (error) {
      console.error('Lỗi đăng ký:', error);

      // Bắt các thông điệp validation từ Spring Boot trả về
      const data = error.response?.data;
      let errorMsg = 'Đăng ký tài khoản thất bại. Vui lòng thử lại!';

      if (typeof data === 'string') {
        errorMsg = data;
      } else if (data?.message) {
        errorMsg = data.message;
      } else if (data?.errors && typeof data.errors === 'object') {
        // Nếu Spring Validation trả về map các lỗi { field: "message" }
        errorMsg = Object.values(data.errors).join('\n');
      }

      Swal.fire({
        icon: 'error',
        title: 'Đăng ký thất bại',
        text: errorMsg,
        confirmButtonColor: '#ef4444',
      });
    } finally {
      setIsSubmitting(false);
    }
  };

  const isPasswordMismatch = Boolean(confirmPassword && confirmPassword !== password);

  return (
    <div className="min-h-screen bg-[#f8fafc] dark:bg-[#0f1115] flex items-center justify-center p-4 sm:p-6 lg:p-8">
      <div className="w-full max-w-md bg-card rounded-2xl border border-border shadow-xl p-8 sm:p-10">
        <div className="text-center mb-6">
          <Link to="/" className="inline-flex items-center gap-2 font-bold text-xl text-foreground mb-4">
            <img src="/cr72.png" alt="SportHub" className="size-8 object-contain dark:hidden" />
            <img src="/cr7-dark.png" alt="SportHub" className="size-8 object-contain hidden dark:block" />
            Sport<span className="text-primary">Hub</span>
          </Link>
          <h2 className="text-2xl font-bold tracking-tight text-foreground">Bắt đầu hành trình thể thao.</h2>
          <p className="text-xs text-muted-foreground mt-1">
            Tạo tài khoản để khám phá, đặt sân và kết nối cùng cộng đồng SportHub.
          </p>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4">
          {/* Tên đăng nhập */}
          <div className="space-y-1.5">
            <Label htmlFor="username" className="text-xs font-semibold">Tên đăng nhập</Label>
            <Input
              id="username"
              type="text"
              placeholder="Ví dụ: ronaldoSiuuuu"
              className="bg-background text-sm"
              value={username}
              onChange={(e) => {
                // Tự động xóa khoảng trắng và ký tự có dấu/đặc biệt ngay khi gõ
                const sanitized = e.target.value.replace(/[^a-zA-Z0-9]/g, '');
                setUsername(sanitized);
              }}
              required
            />
          </div>

          {/* Họ và tên (Bổ sung để khớp với RegisterRequest) */}
          <div className="space-y-1.5">
            <Label htmlFor="fullName" className="text-xs font-semibold">Họ và tên</Label>
            <Input
              id="fullName"
              type="text"
              placeholder="Ví dụ: Nguyễn Văn A"
              className="bg-background text-sm"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              required
            />
          </div>

          {/* Email */}
          <div className="space-y-1.5">
            <Label htmlFor="email" className="text-xs font-semibold">Email</Label>
            <Input
              id="email"
              type="email"
              placeholder="nhap@email.com"
              className="bg-background text-sm"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              required
            />
          </div>

          {/* Mật khẩu */}
          <div className="space-y-1.5">
            <Label htmlFor="password" className="text-xs font-semibold">Mật khẩu</Label>
            <div className="relative">
              <Input
                id="password"
                type={showPassword ? 'text' : 'password'}
                placeholder="Tối thiểu 8 ký tự"
                className="bg-background text-sm pr-9"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
              />
              <button
                type="button"
                onClick={() => setShowPassword(!showPassword)}
                className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground cursor-pointer"
              >
                {showPassword ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
              </button>
            </div>
          </div>

          {/* Xác nhận mật khẩu */}
          <div className="space-y-1.5">
            <Label htmlFor="confirmPassword" className="text-xs font-semibold">Xác nhận mật khẩu</Label>
            <div className="relative">
              <Input
                id="confirmPassword"
                type={showConfirmPassword ? 'text' : 'password'}
                placeholder="Nhập lại mật khẩu"
                className={`bg-background text-sm pr-9 ${
                  isPasswordMismatch ? 'border-destructive focus-visible:ring-destructive' : ''
                }`}
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                required
              />
              <button
                type="button"
                onClick={() => setShowConfirmPassword(!showConfirmPassword)}
                className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground cursor-pointer"
              >
                {showConfirmPassword ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
              </button>
            </div>
            {isPasswordMismatch ? (
              <p className="text-[11px] text-destructive mt-1 font-semibold">
                ⚠️ Mật khẩu xác nhận chưa trùng khớp.
              </p>
            ) : (
              <p className="text-[11px] text-muted-foreground mt-1">
                Mật khẩu bắt buộc có ít nhất 8 ký tự.
              </p>
            )}
          </div>

          <Button 
            type="submit" 
            disabled={isSubmitting} 
            className="w-full font-bold text-sm shadow-md mt-2"
          >
            {isSubmitting ? (
              <>
                <Loader2 className="mr-2 size-4 animate-spin" />
                Đang tạo tài khoản...
              </>
            ) : (
              'Tạo tài khoản'
            )}
          </Button>
        </form>

        <p className="mt-6 text-center text-xs text-muted-foreground">
          Đã có tài khoản?{' '}
          <Link to="/login" className="font-bold text-primary hover:underline">
            Đăng nhập
          </Link>
        </p>
      </div>
    </div>
  );
}