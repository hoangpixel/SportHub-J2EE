import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, waitFor, act } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { AdminShell } from './admin-shell';
import axiosClient from '@/config/axiosClient';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
vi.mock('jwt-decode', () => ({
  jwtDecode: () => ({ sub: 'synthetic', roles: ['STAFF'], permissions: [] }),
}));
vi.mock('@/hooks/use-current-user-profile', () => ({ default: () => null }));
vi.mock('@/services/supportService', () => ({
  getStaffSupportConversations: vi
    .fn()
    .mockResolvedValue({ data: { content: [], totalElements: 0 } }),
}));
vi.mock('@/services/supportSocket', () => ({
  createSupportSocket: () => ({ activate() {}, deactivate() {} }),
  subscribeSupportInbox: () => ({ unsubscribe() {} }),
}));
beforeEach(() => {
  vi.clearAllMocks();
  localStorage.setItem('accessToken', 'synthetic');
});
describe('Support menu uses fresh server profile', () => {
  it.each([
    [['STAFF'], ['VIEW_GENERAL_SUPPORT'], true],
    [['STAFF'], [], false],
    [['OWNER'], [], false],
    [['OWNER'], ['VIEW_SUPPORT'], true],
    [['ADMIN'], [], true],
  ])('%j %j visible=%s', async (roles, permissions, visible) => {
    axiosClient.get.mockResolvedValue({ data: { roles, permissions } });
    const { container } = render(
      <MemoryRouter initialEntries={['/admin']}>
        <AdminShell>
          <div>Fixture</div>
        </AdminShell>
      </MemoryRouter>,
    );
    await act(async () => {});
    await waitFor(() => expect(axiosClient.get).toHaveBeenCalledWith('/users/me'));
    await waitFor(() =>
      expect(container.querySelectorAll('a[href="/admin/messages"]').length > 0).toBe(visible),
    );
  });
});
