import { it, expect, vi, afterEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { ModernAuthSlider } from './ModernAuthSlider';
import { finishLogin } from '@/services/loginSession';
import { authService } from '@/services/authService';
import { showErrorAlert } from '@/services/toast';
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
