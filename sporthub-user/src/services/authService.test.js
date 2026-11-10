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
