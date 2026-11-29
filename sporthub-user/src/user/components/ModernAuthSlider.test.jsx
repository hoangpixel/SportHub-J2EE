import { it, expect, vi, afterEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route, useLocation, useNavigate } from 'react-router-dom';
import UserLoginPage from '../pages/login';
import UserRegisterPage from '../pages/register';
import { ModernAuthSlider, registrationUsername } from './ModernAuthSlider';
import { finishLogin } from '@/services/loginSession';
import { authService } from '@/services/authService';
import { showErrorAlert, showSuccessAlert } from '@/services/toast';
vi.mock('@/services/toast', () => ({ showToast: vi.fn(), showSuccessAlert: vi.fn(), showErrorAlert: vi.fn() }));
afterEach(() => vi.restoreAllMocks());
vi.mock('@/components/auth/GoogleSignIn', () => ({ default: ({ onSuccess }) => <button type="button" onClick={() => onSuccess({ accessToken: 'provider-session' })}>Google API sign in</button> }));
vi.mock('@/services/loginSession', () => ({ finishLogin: vi.fn() }));
it('routes the existing Google authentication component into the login session', async () => {
  render(<MemoryRouter><ModernAuthSlider /></MemoryRouter>);
  expect(screen.getAllByRole('button', { name: 'Google API sign in' })).toHaveLength(1);
  await userEvent.click(screen.getByRole('button', { name: 'Google API sign in' }));
  await waitFor(() => expect(finishLogin).toHaveBeenCalledWith({ accessToken: 'provider-session' }, expect.any(Function), undefined));
});

it('opens the password reset flow and returns to the unchanged login screen', async () => {
  render(<MemoryRouter><ModernAuthSlider /></MemoryRouter>);
  await userEvent.click(screen.getByText('Forgot Your Password?'));
  expect(screen.getByLabelText('Email đã đăng ký')).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'Quay lại đăng nhập' }));
  expect(screen.getByText('Forgot Your Password?')).toBeTruthy();
  expect(screen.getAllByRole('button', { name: 'Google API sign in' })).toHaveLength(1);
});

it('does not log an Axios login error that contains a password in its config', async () => {
  vi.spyOn(authService, 'login').mockRejectedValue({ config: { data: { password: 'synthetic-login-private-value' } } });
  const logged = vi.spyOn(console, 'error').mockImplementation(() => {});
  render(<MemoryRouter><ModernAuthSlider /></MemoryRouter>);
  const form = within(screen.getByRole('heading', { name: 'Sign In' }).closest('form'));
  await userEvent.type(form.getByPlaceholderText('Email'), 'person@example.invalid');
  await userEvent.type(form.getByPlaceholderText('Password'), 'synthetic-login-private-value');
  await userEvent.click(form.getByRole('button', { name: 'Sign In' }));
  await waitFor(() => expect(showErrorAlert).toHaveBeenCalled());
  expect(logged).not.toHaveBeenCalled();
});

it.each(['abc','a_b','a','ab','x'.repeat(80),'école','你好','validName42'])('generates DTO-compliant deterministic usernames for %s', (prefix) => {
  const email=prefix+'@example.invalid';const value=registrationUsername(email);
  expect(value).toMatch(/^[a-zA-Z0-9]{4,50}$/);
  expect(registrationUsername(email)).toBe(value);
  if(prefix==='validName42')expect(value).toBe(prefix);
  if(prefix==='你好')expect(value).toBe('user');
});

it('associates five persistent unique labels before and after panel switching', async () => {
  render(<MemoryRouter><ModernAuthSlider /></MemoryRouter>);
  const names=['Họ tên','Email đăng ký','Mật khẩu đăng ký','Tài khoản hoặc email','Mật khẩu đăng nhập'];
  const inputs=names.map(n=>screen.getByLabelText(n));
  expect(new Set(inputs.map(e=>e.id)).size).toBe(5);
  for(const input of inputs)expect(input.labels.length).toBe(1);
  expect(inputs[2].type).toBe('password');expect(inputs[4].type).toBe('password');
  await userEvent.click(document.getElementById('register'));
  await userEvent.click(document.getElementById('login'));
  for(const [i,n]of names.entries())expect(screen.getByLabelText(n)).toBe(inputs[i]);
});

it('submits the generated username and preserves backend duplicate error without success', async () => {
  const register=vi.spyOn(authService,'register').mockRejectedValue({response:{data:{message:'Tên đăng nhập đã tồn tại'}}});
  render(<MemoryRouter><ModernAuthSlider initialSignUp /></MemoryRouter>);
  await userEvent.type(screen.getByLabelText('Họ tên'),'Synthetic User');
  await userEvent.type(screen.getByLabelText('Email đăng ký'),'abc@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng ký'),'Synthetic-password');
  await userEvent.click(within(screen.getByLabelText('Họ tên').closest('form')).getByRole('button',{name:'Sign Up'}));
  await waitFor(()=>expect(register).toHaveBeenCalledWith(expect.objectContaining({username:'abc0',email:'abc@example.invalid'})));
  expect(showErrorAlert).toHaveBeenCalledWith('Đăng ký thất bại','Tên đăng nhập đã tồn tại');
  expect(showSuccessAlert).not.toHaveBeenCalled();
});

function AuthRouterProbe() {
  const location = useLocation(), navigate = useNavigate();
  return <><output data-testid="auth-route">{JSON.stringify({ path: location.pathname, state: location.state })}</output>
    <button onClick={() => navigate(-1)}>History back</button><button onClick={() => navigate(1)}>History forward</button></>;
}
function AuthRoutes() {
  return <><AuthRouterProbe /><Routes>
    <Route path="/login" element={<UserLoginPage />} />
    <Route path="/register" element={<UserRegisterPage />} />
    <Route path="/change-password" element={<h2>Intended return</h2>} />
    <Route path="/prior" element={<h2>Prior entry</h2>} />
  </Routes></>;
}
it('synchronizes both auth routes/panels across real route-wrapper remounts and retains intended return state', async () => {
  vi.spyOn(authService, 'login').mockResolvedValue({ roles: ['USER'] });
  const state = { from: { pathname: '/change-password' }, marker: 'preserved' };
  render(<MemoryRouter initialEntries={[{ pathname: '/login', state }]}><AuthRoutes /></MemoryRouter>);
  await userEvent.click(document.getElementById('register'));
  await waitFor(() => expect(document.getElementById('container').classList.contains('active')).toBe(true));
  expect(JSON.parse(screen.getByTestId('auth-route').textContent)).toMatchObject({ path: '/register', state });
  await userEvent.click(document.getElementById('login'));
  await waitFor(() => expect(document.getElementById('container').classList.contains('active')).toBe(false));
  expect(JSON.parse(screen.getByTestId('auth-route').textContent)).toMatchObject({ path: '/login', state });
  await userEvent.type(screen.getByLabelText('Tài khoản hoặc email'), 'fixture@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng nhập'), 'Synthetic-password');
  await userEvent.click(within(screen.getByLabelText('Mật khẩu đăng nhập').closest('form')).getByRole('button', { name: 'Sign In' }));
  expect(await screen.findByRole('heading', { name: 'Intended return' })).toBeTruthy();
});
it('uses the URL for direct register entry and Back/Forward without native history manipulation', async () => {
  render(<MemoryRouter initialEntries={['/prior', '/register']}><AuthRoutes /></MemoryRouter>);
  expect(document.getElementById('container').classList.contains('active')).toBe(true);
  await userEvent.click(screen.getByRole('button', { name: 'History back' }));
  expect(await screen.findByRole('heading', { name: 'Prior entry' })).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'History forward' }));
  await waitFor(() => expect(document.getElementById('container').classList.contains('active')).toBe(true));
  expect(JSON.parse(screen.getByTestId('auth-route').textContent).path).toBe('/register');
});
it('keeps registration-success email prefill across the real auth route remount without carrying passwords in history',async()=>{
  vi.spyOn(authService,'register').mockResolvedValue({});
  render(<MemoryRouter initialEntries={['/register']}><AuthRoutes /></MemoryRouter>);
  await userEvent.type(screen.getByLabelText('Họ tên'),'Synthetic User');
  await userEvent.type(screen.getByLabelText('Email đăng ký'),'fixture@example.invalid');
  await userEvent.type(screen.getByLabelText('Mật khẩu đăng ký'),'Synthetic-password');
  await userEvent.click(within(screen.getByLabelText('Họ tên').closest('form')).getByRole('button',{name:'Sign Up'}));
  await waitFor(()=>expect(JSON.parse(screen.getByTestId('auth-route').textContent).path).toBe('/login'));
  expect(screen.getByLabelText('Tài khoản hoặc email').value).toBe('fixture@example.invalid');
  expect(screen.getByLabelText('Mật khẩu đăng nhập').value).toBe('');
  expect(screen.getByTestId('auth-route').textContent).not.toContain('Synthetic-password');
});
