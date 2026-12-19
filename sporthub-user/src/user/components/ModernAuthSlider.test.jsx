import { it, expect, vi, afterEach, beforeEach } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route, useLocation, useNavigate } from 'react-router-dom';
import UserLoginPage from '../pages/login';
import UserRegisterPage from '../pages/register';
import { ModernAuthSlider, registrationErrors } from './ModernAuthSlider';
import { finishLogin } from '@/services/loginSession';
import { authService } from '@/services/authService';
import { showErrorAlert, showSuccessAlert } from '@/services/toast';
vi.mock('@/services/toast', () => ({
  showToast: vi.fn(),
  showSuccessAlert: vi.fn(),
  showErrorAlert: vi.fn(),
}));
beforeEach(() => vi.clearAllMocks());
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllEnvs();
});
vi.mock('@/components/auth/GoogleSignIn', () => ({
  default: ({ onSuccess }) => (
    <button type="button" onClick={() => onSuccess({ accessToken: 'provider-session' })}>
      Google API sign in
    </button>
  ),
}));
vi.mock('@/services/loginSession', () => ({ finishLogin: vi.fn() }));
it('routes the existing Google authentication component into the login session', async () => {
  render(
    <MemoryRouter>
      <ModernAuthSlider />
    </MemoryRouter>,
  );
  expect(screen.getAllByRole('button', { name: 'Google API sign in' })).toHaveLength(1);
  await userEvent.click(screen.getByRole('button', { name: 'Google API sign in' }));
  await waitFor(() =>
    expect(finishLogin).toHaveBeenCalledWith(
      { accessToken: 'provider-session' },
      expect.any(Function),
      undefined,
    ),
  );
});

it('opens the password reset flow and returns to the unchanged login screen', async () => {
  render(
    <MemoryRouter>
      <ModernAuthSlider />
    </MemoryRouter>,
  );
  await userEvent.click(screen.getByText('Quên mật khẩu?'));
  expect(screen.getByLabelText('Email đã đăng ký')).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'Quay lại đăng nhập' }));
  expect(screen.getByText('Quên mật khẩu?')).toBeTruthy();
  expect(screen.getAllByRole('button', { name: 'Google API sign in' })).toHaveLength(1);
});

it('does not log an Axios login error that contains a password in its config', async () => {
  vi.spyOn(authService, 'login').mockRejectedValue({
    config: { data: { password: 'synthetic-login-private-value' } },
  });
  const logged = vi.spyOn(console, 'error').mockImplementation(() => {});
  render(
    <MemoryRouter>
      <ModernAuthSlider />
    </MemoryRouter>,
  );
  const form = within(screen.getByRole('heading', { name: 'Đăng nhập' }).closest('form'));
  await userEvent.type(form.getByLabelText('Tài khoản hoặc email'), 'person@example.invalid');
  await userEvent.type(form.getByLabelText('Mật khẩu đăng nhập'), 'synthetic-login-private-value');
  await userEvent.click(form.getByRole('button', { name: 'Đăng nhập' }));
  await waitFor(() => expect(showErrorAlert).toHaveBeenCalled());
  expect(logged).not.toHaveBeenCalled();
});

it.each(['abc', 'a_b', 'a', 'ab', 'x'.repeat(51), '\u00e9cole', '\u4f60\u597d', ''])(
  'rejects invalid explicit username %s rather than generating one',
  (username) => {
    const errors = registrationErrors({
      username,
      fullName: 'Test Name',
      email: '123@example.invalid',
      password: 'Synthetic-password',
      confirmPassword: 'Synthetic-password',
    });
    expect(errors.username).toBeTruthy();
  },
);
it('validates every required field and accepts exact username boundaries without generating values', () => {
  expect(Object.keys(registrationErrors({})).sort()).toEqual([
    'confirmPassword',
    'email',
    'fullName',
    'password',
    'username',
  ]);
  for (const username of ['test01', 'a'.repeat(4), 'A'.repeat(50)])
    expect(
      registrationErrors({
        username,
        fullName: 'Full Name',
        email: '123@example.invalid',
        password: 'Synthetic-password',
        confirmPassword: 'Synthetic-password',
      }),
    ).toEqual({});
});

it('associates seven persistent unique labels before and after panel switching', async () => {
  render(
    <MemoryRouter>
      <ModernAuthSlider />
    </MemoryRouter>,
  );
  const names = [
    'Họ tên',
    'Email đăng ký',
    'Mật khẩu đăng ký',
    'Tài khoản hoặc email',
    'Mật khẩu đăng nhập',
    'Tên đăng nhập',
    'Xác nhận mật khẩu',
  ];
  const inputs = names.map((n) => screen.getByLabelText(n));
  expect(new Set(inputs.map((e) => e.id)).size).toBe(7);
  for (const input of inputs) expect(input.labels.length).toBe(1);
  expect(inputs[2].type).toBe('password');
  expect(inputs[4].type).toBe('password');
  await userEvent.click(document.getElementById('register'));
  await userEvent.click(document.getElementById('login'));
  for (const [i, n] of names.entries()) expect(screen.getByLabelText(n)).toBe(inputs[i]);
});

it('submits the explicit username and preserves backend duplicate error without success', async () => {
  const register = vi
    .spyOn(authService, 'register')
    .mockRejectedValue({
      response: { status: 409, data: { message: 'Tên đăng nhập đã tồn tại' } },
    });
  render(
    <MemoryRouter>
      <ModernAuthSlider initialSignUp />
    </MemoryRouter>,
  );
  await userEvent.type(screen.getByLabelText('Họ tên'), 'Synthetic User');
  await userEvent.type(screen.getByLabelText('Tên đăng nhập'), 'test01');
  await userEvent.type(screen.getByLabelText('Email đăng ký'), 'abc@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng ký'), 'Synthetic-password');
  await userEvent.type(screen.getByLabelText('Xác nhận mật khẩu'), 'Synthetic-password');
  await userEvent.click(
    within(screen.getByLabelText('Họ tên').closest('form')).getByRole('button', {
      name: 'Đăng ký',
    }),
  );
  await waitFor(() =>
    expect(register).toHaveBeenCalledWith(
      expect.objectContaining({ username: 'test01', email: 'abc@example.invalid' }),
    ),
  );
  expect(showErrorAlert).toHaveBeenCalledWith('Đăng ký thất bại', 'Tên đăng nhập đã tồn tại');
  expect(screen.getByText('Tên đăng nhập đã tồn tại. Hãy chọn tên khác.')).toBeTruthy();
  expect(showSuccessAlert).not.toHaveBeenCalled();
});
it('missing username and mismatched confirmation show field errors without a POST', async () => {
  const register = vi.spyOn(authService, 'register');
  render(
    <MemoryRouter>
      <ModernAuthSlider initialSignUp />
    </MemoryRouter>,
  );
  const form = screen.getByLabelText('Họ tên').closest('form');
  await userEvent.type(screen.getByLabelText('Họ tên'), 'Test Name');
  await userEvent.type(screen.getByLabelText('Email đăng ký'), '123@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng ký'), 'Synthetic-password');
  await userEvent.type(screen.getByLabelText('Xác nhận mật khẩu'), 'different-password');
  await userEvent.click(within(form).getByRole('button', { name: 'Đăng ký' }));
  expect(screen.getByText('Vui lòng nhập tên đăng nhập.')).toBeTruthy();
  expect(screen.getByText('Mật khẩu xác nhận không khớp.')).toBeTruthy();
  expect(register).not.toHaveBeenCalled();
  expect(showSuccessAlert).not.toHaveBeenCalled();
});
it('blocks reserved production registration until both identity fields are corrected', async () => {
  vi.stubEnv('VITE_VERCEL_ENV', 'production');
  const register = vi.spyOn(authService, 'register').mockResolvedValue({});
  render(
    <MemoryRouter>
      <ModernAuthSlider initialSignUp />
    </MemoryRouter>,
  );
  for (const [label, value] of [
    ['Họ tên', 'Test Name'],
    ['Tên đăng nhập', '  USER10 '],
    ['Email đăng ký', 'user09@example.com'],
    ['Mật khẩu đăng ký', 'Synthetic-password'],
    ['Xác nhận mật khẩu', 'Synthetic-password'],
  ]) {
    fireEvent.change(screen.getByLabelText(label), { target: { value } });
  }
  const form = screen.getByLabelText('Họ tên').closest('form');
  expect(within(form).getAllByRole('alert')).toHaveLength(2);
  fireEvent.submit(form);
  expect(register).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Tên đăng nhập'), { target: { value: 'user21' } });
  fireEvent.change(screen.getByLabelText('Email đăng ký'), { target: { value: 'user21@example.com' } });
  expect(within(form).queryByRole('alert')).toBeNull();
  fireEvent.submit(form);
  await waitFor(() =>
    expect(register).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({
      username: 'user21',
      email: 'user21@example.com',
    })),
  );
});
it('backend field validation is attached to the matching input', async () => {
  vi.spyOn(authService, 'register').mockRejectedValue({
    response: {
      status: 400,
      data: { message: 'Dữ liệu không hợp lệ', errors: { username: 'Tên đăng nhập không hợp lệ' } },
    },
  });
  render(
    <MemoryRouter>
      <ModernAuthSlider initialSignUp />
    </MemoryRouter>,
  );
  for (const [label, value] of [
    ['Họ tên', 'Test Name'],
    ['Tên đăng nhập', 'test01'],
    ['Email đăng ký', '123@example.invalid'],
    ['Mật khẩu đăng ký', 'Synthetic-password'],
    ['Xác nhận mật khẩu', 'Synthetic-password'],
  ])
    await userEvent.type(screen.getByLabelText(label), value);
  await userEvent.click(
    within(screen.getByLabelText('Họ tên').closest('form')).getByRole('button', {
      name: 'Đăng ký',
    }),
  );
  await screen.findByText('Tên đăng nhập không hợp lệ');
  expect(screen.getByLabelText('Tên đăng nhập').getAttribute('aria-invalid')).toBe('true');
  expect(showSuccessAlert).not.toHaveBeenCalled();
});

function AuthRouterProbe() {
  const location = useLocation(),
    navigate = useNavigate();
  return (
    <>
      <output data-testid="auth-route">
        {JSON.stringify({ path: location.pathname, state: location.state })}
      </output>
      <button onClick={() => navigate(-1)}>History back</button>
      <button onClick={() => navigate(1)}>History forward</button>
    </>
  );
}
function AuthRoutes() {
  return (
    <>
      <AuthRouterProbe />
      <Routes>
        <Route path="/login" element={<UserLoginPage />} />
        <Route path="/register" element={<UserRegisterPage />} />
        <Route path="/change-password" element={<h2>Intended return</h2>} />
        <Route path="/prior" element={<h2>Prior entry</h2>} />
      </Routes>
    </>
  );
}
it('synchronizes both auth routes/panels across real route-wrapper remounts and retains intended return state', async () => {
  vi.spyOn(authService, 'login').mockResolvedValue({ roles: ['USER'] });
  const state = { from: { pathname: '/change-password' }, marker: 'preserved' };
  render(
    <MemoryRouter initialEntries={[{ pathname: '/login', state }]}>
      <AuthRoutes />
    </MemoryRouter>,
  );
  await userEvent.click(document.getElementById('register'));
  await waitFor(() =>
    expect(document.getElementById('container').classList.contains('active')).toBe(true),
  );
  expect(JSON.parse(screen.getByTestId('auth-route').textContent)).toMatchObject({
    path: '/register',
    state,
  });
  await userEvent.click(document.getElementById('login'));
  await waitFor(() =>
    expect(document.getElementById('container').classList.contains('active')).toBe(false),
  );
  expect(JSON.parse(screen.getByTestId('auth-route').textContent)).toMatchObject({
    path: '/login',
    state,
  });
  await userEvent.type(screen.getByLabelText('Tài khoản hoặc email'), 'fixture@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng nhập'), 'Synthetic-password');
  await userEvent.click(
    within(screen.getByLabelText('Mật khẩu đăng nhập').closest('form')).getByRole('button', {
      name: 'Đăng nhập',
    }),
  );
  expect(await screen.findByRole('heading', { name: 'Intended return' })).toBeTruthy();
});
it('uses the URL for direct register entry and Back/Forward without native history manipulation', async () => {
  render(
    <MemoryRouter initialEntries={['/prior', '/register']}>
      <AuthRoutes />
    </MemoryRouter>,
  );
  expect(document.getElementById('container').classList.contains('active')).toBe(true);
  await userEvent.click(screen.getByRole('button', { name: 'History back' }));
  expect(await screen.findByRole('heading', { name: 'Prior entry' })).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'History forward' }));
  await waitFor(() =>
    expect(document.getElementById('container').classList.contains('active')).toBe(true),
  );
  expect(JSON.parse(screen.getByTestId('auth-route').textContent).path).toBe('/register');
});
it('keeps registration-success email prefill across the real auth route remount without carrying passwords in history', async () => {
  vi.spyOn(authService, 'register').mockResolvedValue({
    id: 1,
    username: 'test01',
    email: 'fixture@example.invalid',
    fullName: 'Synthetic User',
  });
  render(
    <MemoryRouter initialEntries={['/register']}>
      <AuthRoutes />
    </MemoryRouter>,
  );
  await userEvent.type(screen.getByLabelText('Họ tên'), 'Synthetic User');
  await userEvent.type(screen.getByLabelText('Tên đăng nhập'), 'test01');
  await userEvent.type(screen.getByLabelText('Email đăng ký'), 'fixture@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng ký'), 'Synthetic-password');
  await userEvent.type(screen.getByLabelText('Xác nhận mật khẩu'), 'Synthetic-password');
  await userEvent.click(
    within(screen.getByLabelText('Họ tên').closest('form')).getByRole('button', {
      name: 'Đăng ký',
    }),
  );
  await waitFor(() =>
    expect(JSON.parse(screen.getByTestId('auth-route').textContent).path).toBe('/login'),
  );
  expect(screen.getByLabelText('Tài khoản hoặc email').value).toBe('fixture@example.invalid');
  expect(screen.getByLabelText('Mật khẩu đăng nhập').value).toBe('');
  expect(screen.getByTestId('auth-route').textContent).not.toContain('Synthetic-password');
});

it('returns password login to the exact shared Open Play session', async () => {
  vi.spyOn(authService, 'login').mockResolvedValue({ roles: ['USER'] });
  render(
    <MemoryRouter
      initialEntries={[{ pathname: '/login', state: { from: { pathname: '/open-play/9' } } }]}
    >
      <Routes>
        <Route path="/login" element={<UserLoginPage />} />
        <Route path="/open-play/:id" element={<h1>Shared Open Play destination</h1>} />
      </Routes>
    </MemoryRouter>,
  );
  await userEvent.type(screen.getByLabelText('Tài khoản hoặc email'), 'fixture@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng nhập'), 'Synthetic-password');
  await userEvent.click(
    within(screen.getByLabelText('Mật khẩu đăng nhập').closest('form')).getByRole('button', {
      name: 'Đăng nhập',
    }),
  );
  expect(await screen.findByRole('heading', { name: 'Shared Open Play destination' })).toBeTruthy();
});
it('passes the Open Play return route into the existing Google login completion', async () => {
  render(
    <MemoryRouter
      initialEntries={[{ pathname: '/login', state: { from: { pathname: '/open-play/9' } } }]}
    >
      <UserLoginPage />
    </MemoryRouter>,
  );
  await userEvent.click(screen.getByRole('button', { name: 'Google API sign in' }));
  await waitFor(() =>
    expect(finishLogin).toHaveBeenCalledWith(
      { accessToken: 'provider-session' },
      expect.any(Function),
      '/open-play/9',
    ),
  );
});
