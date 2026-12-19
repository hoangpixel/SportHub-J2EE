
vi.mock('@/components/shared/sweet-notice', () => ({
  default: ({ children, icon }) => (
    <div role={icon === 'success' ? 'status' : 'alert'}>{children}</div>
  ),
}));
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, act } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import SupportAccessRoute from './SupportAccessRoute';
import axiosClient from '@/config/axiosClient';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
beforeEach(() => {
  vi.resetAllMocks();
  localStorage.setItem('accessToken', 'synthetic-token');
  localStorage.setItem(
    'user',
    JSON.stringify({ roles: ['ADMIN'], permissions: ['MANAGE_GENERAL_SUPPORT'] }),
  );
});
const mount = () =>
  render(
    <MemoryRouter>
      <SupportAccessRoute>
        <div>Support inbox fixture</div>
      </SupportAccessRoute>
    </MemoryRouter>,
  );
describe('Support route uses current server permissions', () => {
  it.each([
    [['STAFF'], ['VIEW_GENERAL_SUPPORT']],
    [['OWNER'], ['VIEW_SUPPORT']],
    [['ADMIN'], []],
  ])('allows %j with %j', async (roles, permissions) => {
    axiosClient.get.mockResolvedValue({ data: { roles, permissions } });
    mount();
    expect(await screen.findByText('Support inbox fixture')).toBeTruthy();
  });
  it('ignores stale local admin claims and denies unprivileged staff', async () => {
    axiosClient.get.mockResolvedValue({ data: { roles: ['STAFF'], permissions: [] } });
    mount();
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.queryByText('Support inbox fixture')).toBeNull();
  });
  it('fails closed on a network error and rechecks on focus', async () => {
    axiosClient.get.mockRejectedValueOnce(new Error('offline'));
    mount();
    expect(await screen.findByRole('alert')).toBeTruthy();
    axiosClient.get.mockResolvedValue({
      data: { roles: ['STAFF'], permissions: ['VIEW_GENERAL_SUPPORT'] },
    });
    await act(async () => window.dispatchEvent(new Event('focus')));
    await waitFor(() => expect(screen.getByText('Support inbox fixture')).toBeTruthy());
  });
});

const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
};
describe('PB-04 out-of-order authorization responses', () => {
  it('keeps newer success when an older request rejects', async () => {
    const old = deferred();
    axiosClient.get.mockReturnValueOnce(old.promise);
    mount();
    axiosClient.get.mockResolvedValueOnce({
      data: { roles: ['STAFF'], permissions: ['VIEW_GENERAL_SUPPORT'] },
    });
    await act(async () => window.dispatchEvent(new Event('focus')));
    await screen.findByText('Support inbox fixture');
    await act(async () => old.reject({ response: { status: 403 } }));
    expect(screen.getByText('Support inbox fixture')).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
  });
  it('keeps newer denied state when an older request succeeds', async () => {
    const old = deferred();
    axiosClient.get.mockReturnValueOnce(old.promise);
    mount();
    axiosClient.get.mockRejectedValueOnce({ response: { status: 403 } });
    await act(async () => window.dispatchEvent(new Event('focus')));
    await screen.findByRole('alert');
    await act(async () => old.resolve({ data: { roles: ['ADMIN'], permissions: [] } }));
    expect(screen.queryByText('Support inbox fixture')).toBeNull();
    expect(screen.getByRole('alert')).toBeTruthy();
  });
  it('ignores a pending request after unmount', async () => {
    const pending = deferred();
    axiosClient.get.mockReturnValueOnce(pending.promise);
    const { unmount, container } = mount();
    unmount();
    await act(async () => pending.resolve({ data: { roles: ['ADMIN'], permissions: [] } }));
    expect(container.innerHTML).toBe('');
  });
});
