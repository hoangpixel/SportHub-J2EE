import { useState, useEffect, useRef } from 'react';
import { Link, useNavigate, useLocation, useNavigationType } from 'react-router-dom';
import { ArrowLeft, Loader2 } from 'lucide-react';
import { authService } from '@/services/authService';
import GoogleSignIn from '@/components/auth/GoogleSignIn';
import ForgotPassword from '@/components/auth/ForgotPassword';
import { finishLogin } from '@/services/loginSession';
import { showToast, showSuccessAlert, showErrorAlert } from '@/services/toast';

// RegisterRequest: required, 4–50 ASCII alphanumeric characters. Availability is server-owned.
export function registrationUsername(email) {
  const prefix = email.trim().split('@')[0].replace(/[^a-zA-Z0-9]/g, '');
  return (prefix || 'user').padEnd(4, '0').slice(0, 50);
}

export function ModernAuthSlider({ initialSignUp = false }) {
  const navigate = useNavigate();
  const location = useLocation();
  const navigationType = useNavigationType();
  const signUpRoute = location.pathname === '/register' ||
    (location.pathname !== '/login' && initialSignUp);
  const containerRef = useRef(null);
  // The route wrappers remount this component. Carry only the animation's
  // starting panel across REPLACE navigation; direct entries/POP use the URL.
  const [isActive, setIsActive] = useState(() =>
    navigationType === 'REPLACE' && typeof location.state?.authSlideFrom === 'boolean'
      ? location.state.authSlideFrom : signUpRoute);

  // Sign In form fields
  const [signInEmail, setSignInEmail] = useState(() => location.state?.authLoginEmail || '');
  const [signInPassword, setSignInPassword] = useState('');

  // Sign Up form fields
  const [signUpName, setSignUpName] = useState('');
  const [signUpEmail, setSignUpEmail] = useState('');
  const [signUpPassword, setSignUpPassword] = useState('');

  const [isLoading, setIsLoading] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const [forgotPassword, setForgotPassword] = useState(false);

  useEffect(() => {
    // Establish the previous panel's computed style before the CSS transition.
    containerRef.current?.getBoundingClientRect();
    const frame = requestAnimationFrame(() => setIsActive(signUpRoute));
    return () => cancelAnimationFrame(frame);
  }, [signUpRoute]);

  // Replace the auth entry while preserving the protected route's return state.
  const handleToggleSignUp = () => {
    setErrorMessage('');
    if (location.pathname !== '/register') {
      navigate('/register', { replace: true, state: { ...location.state, authSlideFrom: isActive, authLoginEmail: signInEmail } });
    }
  };

  const handleToggleSignIn = (email) => {
    setErrorMessage('');
    if (location.pathname !== '/login') {
      navigate('/login', { replace: true, state: { ...location.state, authSlideFrom: isActive, authLoginEmail: typeof email === 'string' ? email : signInEmail } });
    }
  };

  // Handle Sign In Submit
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
        ['ADMIN', 'ROLE_ADMIN', 'OWNER', 'ROLE_OWNER', 'STAFF', 'ROLE_STAFF'].includes(r)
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

  // Handle Sign Up Submit
  const handleSignUpSubmit = async (e) => {
    e.preventDefault();
    setErrorMessage('');

    if (!signUpName.trim() || !signUpEmail.trim() || !signUpPassword) {
      const msg = 'Vui lòng điền đầy đủ họ tên, email và mật khẩu.';
      setErrorMessage(msg);
      showToast(msg, 'warning');
      return;
    }

    if (signUpPassword.length < 8) {
      const msg = 'Mật khẩu phải có tối thiểu 8 ký tự.';
      setErrorMessage(msg);
      showToast(msg, 'warning');
      return;
    }

    try {
      setIsLoading(true);
      const safeUsername = registrationUsername(signUpEmail);

      await authService.register({
        username: safeUsername,
        email: signUpEmail.trim(),
        fullName: signUpName.trim(),
        password: signUpPassword,
      });

      await showSuccessAlert(
        'Đăng ký thành công!',
        'Tài khoản của bạn đã được khởi tạo thành công. Hãy đăng nhập ngay!'
      );

      // Pre-fill Sign In form with registered email
      setSignInEmail(signUpEmail.trim());
      setSignInPassword('');
      handleToggleSignIn(signUpEmail.trim());
    } catch (error) {
      const msg =
        error.response?.data?.message ||
        error.response?.data?.title ||
        'Đăng ký tài khoản không thành công. Vui lòng thử lại.';
      setErrorMessage(msg);
      showErrorAlert('Đăng ký thất bại', msg);
    } finally {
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

  if (forgotPassword) return <ForgotPassword initialEmail={signInEmail} onBack={() => setForgotPassword(false)} />;

  return (
    <div className="auth-page-wrapper">
      {/* Return to Home & SportHub Brand */}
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

      {/* Main Sliding Container */}
      <div ref={containerRef} className={`auth-container ${isActive ? 'active' : ''}`} id="container" style={isActive ? { minHeight: 680 } : undefined}>
        {/* Sign Up Form Panel */}
        <div className="auth-form-container auth-sign-up">
          <form onSubmit={handleSignUpSubmit}>
            <h1>Create Account</h1>
            
            <div className="w-full my-3">{isActive && <GoogleSignIn onSuccess={data => finishLogin(data, navigate, location.state?.from?.pathname)} />}</div>

            <span className="auth-subtext">or use your email for registration</span>

            <label htmlFor="auth-register-name" className="w-full text-left text-xs font-semibold mt-2">Họ tên</label>
            <input
              id="auth-register-name"
              autoComplete="name"
              type="text"
              placeholder="Name"
              value={signUpName}
              onChange={(e) => setSignUpName(e.target.value)}
              required
              disabled={isLoading}
            />
            <label htmlFor="auth-register-email" className="w-full text-left text-xs font-semibold mt-2">Email đăng ký</label>
            <input
              id="auth-register-email"
              autoComplete="email"
              type="email"
              placeholder="Email"
              value={signUpEmail}
              onChange={(e) => setSignUpEmail(e.target.value)}
              required
              disabled={isLoading}
            />
            <label htmlFor="auth-register-password" className="w-full text-left text-xs font-semibold mt-2">Mật khẩu đăng ký</label>
            <input
              id="auth-register-password"
              autoComplete="new-password"
              type="password"
              placeholder="Password"
              value={signUpPassword}
              onChange={(e) => setSignUpPassword(e.target.value)}
              required
              disabled={isLoading}
            />

            {errorMessage && isActive && (
              <p className="text-[11px] text-red-500 font-medium my-1 max-w-[280px]">
                {errorMessage}
              </p>
            )}

            <button type="submit" className="auth-btn-main flex items-center justify-center gap-2" disabled={isLoading}>
              {isLoading && <Loader2 className="size-3.5 animate-spin text-white" />}
              <span className="text-white font-extrabold tracking-wider">{isLoading ? 'Processing...' : 'Sign Up'}</span>
            </button>

            {/* Mobile-only toggle fallback */}
            <div className="sm:hidden mt-4 text-xs text-muted-foreground">
              Đã có tài khoản?{' '}
              <button
                type="button"
                onClick={handleToggleSignIn}
                className="font-bold text-primary hover:underline"
              >
                Sign In
              </button>
            </div>
          </form>
        </div>

        {/* Sign In Form Panel */}
        <div className="auth-form-container auth-sign-in">
          <form onSubmit={handleSignInSubmit}>
            <h1>Sign In</h1>

            <div className="w-full my-3">{!isActive && <GoogleSignIn onSuccess={data => finishLogin(data, navigate, location.state?.from?.pathname)} />}</div>

            <span className="auth-subtext">or use your email password</span>

            <label htmlFor="auth-login-email" className="w-full text-left text-xs font-semibold mt-2">Tài khoản hoặc email</label>
            <input
              id="auth-login-email"
              type="text"
              placeholder="Email"
              value={signInEmail}
              onChange={(e) => setSignInEmail(e.target.value)}
              required
              disabled={isLoading}
              autoComplete="username"
            />
            <label htmlFor="auth-login-password" className="w-full text-left text-xs font-semibold mt-2">Mật khẩu đăng nhập</label>
            <input
              id="auth-login-password"
              type="password"
              placeholder="Password"
              value={signInPassword}
              onChange={(e) => setSignInPassword(e.target.value)}
              required
              disabled={isLoading}
              autoComplete="current-password"
            />

            <a href="#forgot" className="auth-forgot-link" onClick={handleForgotPassword}>
              Forgot Your Password?
            </a>

            {errorMessage && !isActive && (
              <p className="text-[11px] text-red-500 font-medium my-1 max-w-[280px]">
                {errorMessage}
              </p>
            )}

            <button type="submit" className="auth-btn-main flex items-center justify-center gap-2" disabled={isLoading}>
              {isLoading && <Loader2 className="size-3.5 animate-spin text-white" />}
              <span className="text-white font-extrabold tracking-wider">{isLoading ? 'Signing In...' : 'Sign In'}</span>
            </button>

            {/* Mobile-only toggle fallback */}
            <div className="sm:hidden mt-4 text-xs text-muted-foreground">
              Chưa có tài khoản?{' '}
              <button
                type="button"
                onClick={handleToggleSignUp}
                className="font-bold text-primary hover:underline"
              >
                Sign Up
              </button>
            </div>
          </form>
        </div>

        {/* Sliding Gradient Overlay Panel */}
        <div className="auth-toggle-container">
          <div className="auth-toggle">
            {/* Left toggle panel (visible when Sign Up is active) */}
            <div className="auth-toggle-panel auth-toggle-left">
              <h1>Welcome Back!</h1>
              <p>Enter your personal details to use all of site features</p>
              <button
                type="button"
                className="auth-btn-hidden"
                id="login"
                onClick={handleToggleSignIn}
              >
                Sign In
              </button>
            </div>

            {/* Right toggle panel (visible when Sign In is active) */}
            <div className="auth-toggle-panel auth-toggle-right">
              <h1>Hello, Friend!</h1>
              <p>Register with your personal details to use all of site features</p>
              <button
                type="button"
                className="auth-btn-hidden"
                id="register"
                onClick={handleToggleSignUp}
              >
                Sign Up
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

export default ModernAuthSlider;
