import SweetNotice from '@/components/shared/sweet-notice';
import { useState, useEffect, useRef } from 'react';
import { Link, useNavigate, useLocation, useNavigationType } from 'react-router-dom';
import { ArrowLeft, Loader2 } from 'lucide-react';
import { authService } from '@/services/authService';
import GoogleSignIn from '@/components/auth/GoogleSignIn';
import ForgotPassword from '@/components/auth/ForgotPassword';
import { finishLogin } from '@/services/loginSession';
import { showToast, showSuccessAlert, showErrorAlert } from '@/services/toast';
import { reservedDemoIdentityErrors } from '@/services/reservedDemoIdentity';


export function registrationErrors({
  username = '',
  fullName = '',
  email = '',
  password = '',
  confirmPassword = '',
}) {
  const errors = {};
  if (!fullName.trim()) errors.fullName = 'Vui lòng nhập họ tên.';
  if (!username.trim()) errors.username = 'Vui lòng nhập tên đăng nhập.';
  else if (!/^[a-zA-Z0-9]{4,50}$/.test(username.trim()))
    errors.username = 'Tên đăng nhập phải có 4–50 ký tự, chỉ gồm chữ cái không dấu và số.';
  if (!/^[^\s@]+@[^\s@]+$/.test(email.trim())) errors.email = 'Vui lòng nhập email hợp lệ.';
  if (password.length < 8) errors.password = 'Mật khẩu phải có tối thiểu 8 ký tự.';
  if (!confirmPassword) errors.confirmPassword = 'Vui lòng xác nhận mật khẩu.';
  else if (password !== confirmPassword) errors.confirmPassword = 'Mật khẩu xác nhận không khớp.';
  return { ...errors, ...reservedDemoIdentityErrors({ username, email }) };
}

export function ModernAuthSlider({ initialSignUp = false }) {
  const navigate = useNavigate();
  const location = useLocation();
  const navigationType = useNavigationType();
  const signUpRoute =
    location.pathname === '/register' || (location.pathname !== '/login' && initialSignUp);
  const containerRef = useRef(null);


  const [isActive, setIsActive] = useState(() =>
    navigationType === 'REPLACE' && typeof location.state?.authSlideFrom === 'boolean'
      ? location.state.authSlideFrom
      : signUpRoute,
  );


  const [signInEmail, setSignInEmail] = useState(() => location.state?.authLoginEmail || '');
  const [signInPassword, setSignInPassword] = useState('');


  const [signUpName, setSignUpName] = useState('');
  const [signUpUsername, setSignUpUsername] = useState('');
  const [signUpEmail, setSignUpEmail] = useState('');
  const [signUpPassword, setSignUpPassword] = useState('');
  const [signUpConfirm, setSignUpConfirm] = useState('');
  const [fieldErrors, setFieldErrors] = useState({});
  const visibleFieldErrors = {
    ...fieldErrors,
    ...reservedDemoIdentityErrors({ username: signUpUsername, email: signUpEmail }),
  };
  const registrationLock = useRef(false);
  const fieldError = (field) =>
    visibleFieldErrors[field] && (
      <p
        id={`auth-register-${field}-error`}
        role="alert"
        className="w-full text-left text-xs text-red-500"
      >
        {visibleFieldErrors[field]}
      </p>
    );

  const [isLoading, setIsLoading] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const [forgotPassword, setForgotPassword] = useState(false);

  useEffect(() => {

    containerRef.current?.getBoundingClientRect();
    const frame = requestAnimationFrame(() => setIsActive(signUpRoute));
    return () => cancelAnimationFrame(frame);
  }, [signUpRoute]);


  const handleToggleSignUp = () => {
    setErrorMessage('');
    if (location.pathname !== '/register') {
      navigate('/register', {
        replace: true,
        state: { ...location.state, authSlideFrom: isActive, authLoginEmail: signInEmail },
      });
    }
  };

  const handleToggleSignIn = (email) => {
    setErrorMessage('');
    if (location.pathname !== '/login') {
      navigate('/login', {
        replace: true,
        state: {
          ...location.state,
          authSlideFrom: isActive,
          authLoginEmail: typeof email === 'string' ? email : signInEmail,
        },
      });
    }
  };


  const handleSignInSubmit = async (e) => {
    e.preventDefault();
    setErrorMessage('');

    if (!signInEmail.trim() || !signInPassword) {
      const msg = 'Vui lòng nhập đầy đủ tài khoản/email và mật khẩu.';
      setErrorMessage(msg);
      showToast(msg, 'warning');
      return;
    }

    try {
      setIsLoading(true);
      const res = await authService.login({
        usernameOrEmail: signInEmail.trim(),
        password: signInPassword,
      });

      showToast('Đăng nhập thành công!', 'success');

      const fromPath = location.state?.from?.pathname;
      if (fromPath) {
        navigate(fromPath, { replace: true });
        return;
      }

      const roles = (res.roles || []).map((r) => r.toUpperCase());
      const isAdminOrStaff = roles.some((r) =>
        ['ADMIN', 'ROLE_ADMIN', 'OWNER', 'ROLE_OWNER', 'STAFF', 'ROLE_STAFF'].includes(r),
      );

      if (isAdminOrStaff) {
        navigate('/admin', { replace: true });
      } else {
        navigate('/', { replace: true });
      }
    } catch (error) {
      const msg =
        error.response?.data?.message ||
        error.response?.data?.title ||
        'Tên đăng nhập hoặc mật khẩu không chính xác.';
      setErrorMessage(msg);
      showErrorAlert('Đăng nhập thất bại', msg);
    } finally {
      setIsLoading(false);
    }
  };


  const handleSignUpSubmit = async (e) => {
    e.preventDefault();
    if (registrationLock.current) return;
    setErrorMessage('');
    const errors = registrationErrors({
      username: signUpUsername,
      fullName: signUpName,
      email: signUpEmail,
      password: signUpPassword,
      confirmPassword: signUpConfirm,
    });
    setFieldErrors(errors);
    if (Object.keys(errors).length) return;

    try {
      registrationLock.current = true;
      setIsLoading(true);

      await authService.register({
        username: signUpUsername.trim(),
        email: signUpEmail.trim(),
        fullName: signUpName.trim(),
        password: signUpPassword,
      });

      await showSuccessAlert(
        'Đăng ký thành công!',
        'Tài khoản của bạn đã được khởi tạo thành công. Hãy đăng nhập ngay!',
      );


      setSignInEmail(signUpEmail.trim());
      setSignInPassword('');
      handleToggleSignIn(signUpEmail.trim());
    } catch (error) {
      const serverErrors = error.response?.data?.errors || {};
      const mapped = Object.fromEntries(
        ['username', 'fullName', 'email', 'password']
          .filter((k) => typeof serverErrors[k] === 'string')
          .map((k) => [
            k,
            serverErrors[k]
              .replaceAll('Username', 'Tên đăng nhập')
              .replaceAll('Password', 'Mật khẩu'),
          ]),
      );
      if (error.response?.status === 409) {
        const reason = error.response?.data?.message || '';
        if (/username|tên đăng nhập/i.test(reason))
          mapped.username = 'Tên đăng nhập đã tồn tại. Hãy chọn tên khác.';
        else if (/email/i.test(reason))
          mapped.email = 'Email đã được đăng ký. Hãy đăng nhập hoặc dùng email khác.';
      }
      setFieldErrors(mapped);
      const msg =
        error.response?.data?.message ||
        error.response?.data?.title ||
        'Chưa xác nhận được đăng ký. Hãy kiểm tra bằng thao tác đăng nhập; hệ thống không tự gửi lại yêu cầu.';
      setErrorMessage(msg);
      showErrorAlert('Đăng ký thất bại', msg);
    } finally {
      registrationLock.current = false;
      setIsLoading(false);
    }
  };

  const handleSocialClick = (platform) => {
    showToast(`Đăng nhập qua ${platform} đang được chuẩn bị kết nối!`, 'info');
  };

  const handleForgotPassword = (e) => {
    e.preventDefault();
    setSignInPassword('');
    setForgotPassword(true);
  };

  if (forgotPassword)
    return <ForgotPassword initialEmail={signInEmail} onBack={() => setForgotPassword(false)} />;

  return (
    <div className="auth-page-wrapper">

      <div className="w-full max-w-[768px] mb-4 flex items-center justify-between px-2">
        <Link
          to="/"
          className="inline-flex items-center gap-2 text-xs font-bold text-muted-foreground hover:text-foreground transition-colors group"
        >
          <span className="flex size-7 items-center justify-center rounded-full bg-card border border-border shadow-2xs group-hover:border-primary/50 transition-colors">
            <ArrowLeft className="size-3.5 text-primary" />
          </span>
          <span>Về trang chủ</span>
        </Link>
        <Link to="/" className="flex items-center gap-2 group">
          <img
            src="/cr72.png"
            alt="SportHub"
            className="size-7 object-contain dark:hidden transition-transform group-hover:scale-105"
          />
          <img
            src="/cr7-dark.png"
            alt="SportHub"
            className="size-7 object-contain hidden dark:block transition-transform group-hover:scale-105"
          />
          <span className="text-sm font-black tracking-tight text-foreground">
            SPORT<span className="text-primary font-black">HUB</span>
          </span>
        </Link>
      </div>


      <div
        ref={containerRef}
        className={`auth-container ${isActive ? 'active' : ''}`}
        id="container"
        style={isActive ? { minHeight: 840 } : undefined}
      >

        <div className="auth-form-container auth-sign-up">
          <form onSubmit={handleSignUpSubmit} noValidate>
            <h1>Tạo tài khoản</h1>

            <div className="w-full my-3">
              {isActive && (
                <GoogleSignIn
                  onSuccess={(data) => finishLogin(data, navigate, location.state?.from?.pathname)}
                />
              )}
            </div>

            <span className="auth-subtext">Hoặc đăng ký bằng email</span>

            <label
              htmlFor="auth-register-name"
              className="w-full text-left text-xs font-semibold mt-2"
            >
              Họ tên
            </label>
            <input
              id="auth-register-name"
              autoComplete="name"
              type="text"
              placeholder="Nhập họ và tên"
              value={signUpName}
              onChange={(e) => setSignUpName(e.target.value)}
              required
              disabled={isLoading}
              aria-invalid={!!fieldErrors.fullName}
              aria-describedby={fieldErrors.fullName ? 'auth-register-fullName-error' : undefined}
            />
            {fieldError('fullName')}
            <label
              htmlFor="auth-register-username"
              className="w-full text-left text-xs font-semibold mt-2"
            >
              Tên đăng nhập
            </label>
            <input
              id="auth-register-username"
              type="text"
              autoComplete="username"
              placeholder="Ví dụ: test01"
              value={signUpUsername}
              onChange={(e) => {
                setSignUpUsername(e.target.value);
                setFieldErrors((current) => ({ ...current, username: undefined }));
              }}
              required
              minLength={4}
              maxLength={50}
              disabled={isLoading}
              aria-invalid={!!visibleFieldErrors.username}
              aria-describedby={visibleFieldErrors.username ? 'auth-register-username-error' : undefined}
            />
            {fieldError('username')}
            <label
              htmlFor="auth-register-email"
              className="w-full text-left text-xs font-semibold mt-2"
            >
              Email đăng ký
            </label>
            <input
              id="auth-register-email"
              aria-invalid={!!visibleFieldErrors.email}
              aria-describedby={visibleFieldErrors.email ? 'auth-register-email-error' : undefined}
              autoComplete="email"
              type="email"
              placeholder="Nhập địa chỉ email"
              value={signUpEmail}
              onChange={(e) => {
                setSignUpEmail(e.target.value);
                setFieldErrors((current) => ({ ...current, email: undefined }));
              }}
              required
              disabled={isLoading}
            />
            {fieldError('email')}
            <label
              htmlFor="auth-register-password"
              className="w-full text-left text-xs font-semibold mt-2"
            >
              Mật khẩu đăng ký
            </label>
            <input
              id="auth-register-password"
              aria-invalid={!!fieldErrors.password}
              aria-describedby={fieldErrors.password ? 'auth-register-password-error' : undefined}
              autoComplete="new-password"
              type="password"
              placeholder="Nhập mật khẩu"
              value={signUpPassword}
              onChange={(e) => setSignUpPassword(e.target.value)}
              required
              disabled={isLoading}
            />
            {fieldError('password')}
            <label
              htmlFor="auth-register-confirm"
              className="w-full text-left text-xs font-semibold mt-2"
            >
              Xác nhận mật khẩu
            </label>
            <input
              id="auth-register-confirm"
              type="password"
              placeholder="Nhập lại mật khẩu"
              autoComplete="new-password"
              value={signUpConfirm}
              onChange={(e) => setSignUpConfirm(e.target.value)}
              required
              disabled={isLoading}
              aria-invalid={!!fieldErrors.confirmPassword}
              aria-describedby={
                fieldErrors.confirmPassword ? 'auth-register-confirmPassword-error' : undefined
              }
            />
            {fieldError('confirmPassword')}

            {errorMessage && isActive && <SweetNotice>{errorMessage}</SweetNotice>}

            <button
              type="submit"
              className="auth-btn-main flex items-center justify-center gap-2"
              disabled={isLoading}
            >
              {isLoading && <Loader2 className="size-3.5 animate-spin" />}
              <span className="font-extrabold tracking-wider">
                {isLoading ? 'Đang đăng ký…' : 'Đăng ký'}
              </span>
            </button>


            <div className="sm:hidden mt-4 text-xs text-muted-foreground">
              Đã có tài khoản?{' '}
              <button
                type="button"
                onClick={handleToggleSignIn}
                className="font-bold text-primary hover:underline"
              >
                Đăng nhập
              </button>
            </div>
          </form>
        </div>


        <div className="auth-form-container auth-sign-in">
          <form onSubmit={handleSignInSubmit}>
            <h1>Đăng nhập</h1>

            <div className="w-full my-3">
              {!isActive && (
                <GoogleSignIn
                  onSuccess={(data) => finishLogin(data, navigate, location.state?.from?.pathname)}
                />
              )}
            </div>

            <span className="auth-subtext">Hoặc đăng nhập bằng mật khẩu</span>

            <label
              htmlFor="auth-login-email"
              className="w-full text-left text-xs font-semibold mt-2"
            >
              Tài khoản hoặc email
            </label>
            <input
              id="auth-login-email"
              type="text"
              placeholder="Nhập tên đăng nhập hoặc email"
              value={signInEmail}
              onChange={(e) => setSignInEmail(e.target.value)}
              required
              disabled={isLoading}
              autoComplete="username"
            />
            <label
              htmlFor="auth-login-password"
              className="w-full text-left text-xs font-semibold mt-2"
            >
              Mật khẩu đăng nhập
            </label>
            <input
              id="auth-login-password"
              type="password"
              placeholder="Nhập mật khẩu"
              value={signInPassword}
              onChange={(e) => setSignInPassword(e.target.value)}
              required
              disabled={isLoading}
              autoComplete="current-password"
            />

            <a href="#forgot" className="auth-forgot-link" onClick={handleForgotPassword}>
              Quên mật khẩu?
            </a>

            {errorMessage && !isActive && <SweetNotice>{errorMessage}</SweetNotice>}

            <button
              type="submit"
              className="auth-btn-main flex items-center justify-center gap-2"
              disabled={isLoading}
            >
              {isLoading && <Loader2 className="size-3.5 animate-spin" />}
              <span className="font-extrabold tracking-wider">
                {isLoading ? 'Đang đăng nhập…' : 'Đăng nhập'}
              </span>
            </button>


            <div className="sm:hidden mt-4 text-xs text-muted-foreground">
              Chưa có tài khoản?{' '}
              <button
                type="button"
                onClick={handleToggleSignUp}
                className="font-bold text-primary hover:underline"
              >
                Đăng ký
              </button>
            </div>
          </form>
        </div>


        <div className="auth-toggle-container">
          <div className="auth-toggle">

            <div className="auth-toggle-panel auth-toggle-left">
              <h1>Chào mừng trở lại!</h1>
              <p>Đăng nhập để tiếp tục sử dụng SportHub.</p>
              <button
                type="button"
                className="auth-btn-hidden"
                id="login"
                onClick={handleToggleSignIn}
              >
                Đăng nhập
              </button>
            </div>


            <div className="auth-toggle-panel auth-toggle-right">
              <h1>Chào bạn!</h1>
              <p>Tạo tài khoản để đặt sân, tìm kèo và tham gia giải đấu.</p>
              <button
                type="button"
                className="auth-btn-hidden"
                id="register"
                onClick={handleToggleSignUp}
              >
                Đăng ký
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

export default ModernAuthSlider;
