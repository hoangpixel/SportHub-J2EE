import { afterEach, beforeEach, it, expect, vi } from 'vitest';
import { authService } from './authService';
import axiosClient from '@/config/axiosClient';
vi.mock('@/config/axiosClient', () => ({ default: { post: vi.fn() } }));
beforeEach(() => { localStorage.clear(); vi.clearAllMocks(); });
afterEach(() => { vi.unstubAllGlobals(); localStorage.clear(); });
it('stores the server login session and passes the entered identifier', async () => {
  axiosClient.post.mockResolvedValue({ data: { accessToken: 'session', username: 'alice' } });
  await authService.login({ usernameOrEmail: ' alice@example.invalid ', password: 'password' });
  expect(axiosClient.post).toHaveBeenCalledWith('/auth/login', expect.objectContaining({ username: 'alice@example.invalid', password: 'password' }));
  expect(localStorage.getItem('accessToken')).toBe('session');
});
it('clears all local authentication data on logout', () => {
  localStorage.setItem('accessToken','session'); localStorage.setItem('user','user');
  const location = { href: '' }; vi.stubGlobal('window', { location }); authService.logout();
  expect(localStorage.getItem('accessToken')).toBeNull(); expect(localStorage.getItem('user')).toBeNull(); expect(location.href).toBe('/login');
});
it('keeps OTP/grants in request memory and clears the login session only after reset success', async () => {
  axiosClient.post.mockResolvedValue({ data: { message: 'ok' } });
  localStorage.setItem('accessToken', 'old-session');localStorage.setItem('user', 'old-user');
  await authService.requestPasswordOtp('person@example.invalid');
  await authService.verifyPasswordOtp('person@example.invalid', '123456', 'challenge-id');
  expect(axiosClient.post).toHaveBeenCalledWith('/auth/password-reset/verify', { email: 'person@example.invalid', otp: '123456', challengeId: 'challenge-id' });
  expect(localStorage.getItem('accessToken')).toBe('old-session');
  await authService.resetPassword('person@example.invalid', 'grant', 'new-password', 'new-password');
  expect(axiosClient.post).toHaveBeenCalledWith('/auth/password-reset/reset', expect.objectContaining({ resetToken: 'grant' }));
  expect(localStorage.getItem('accessToken')).toBeNull();
  expect(localStorage.getItem('user')).toBeNull();expect(localStorage.getItem('resetToken')).toBeNull();
});
it('preserves the existing login session when password reset fails', async () => {
  localStorage.setItem('accessToken', 'existing-session');localStorage.setItem('user', 'existing-user');
  axiosClient.post.mockRejectedValueOnce(new Error('synthetic-network-failure'));
  await expect(authService.resetPassword('person@example.invalid','grant','new-password','new-password')).rejects.toThrow('synthetic-network-failure');
  expect(localStorage.getItem('accessToken')).toBe('existing-session');expect(localStorage.getItem('user')).toBe('existing-user');
  expect(sessionStorage.length).toBe(0);
});
