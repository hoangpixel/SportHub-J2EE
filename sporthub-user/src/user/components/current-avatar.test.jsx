import { beforeEach, it, expect, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { UserLayout } from './user-layout';
import UserProfilePage from '../pages/profile';
import { userService } from '@/services/userService';
import { publishCurrentUserProfile } from '@/services/currentUserProfile';

vi.mock('@/services/authz', () => ({
  getAuthClaims: () => ({ isAuthenticated: true, username: 'alice', roles: [], permissions: [] }),
}));
vi.mock('@/services/userService', () => ({
  userService: { getProfile: vi.fn(), updateAvatar: vi.fn(), updateProfile: vi.fn() },
}));
vi.mock('./rank-panel', () => ({ default: () => null }));
vi.mock('./support-widget', () => ({ default: () => null }));
vi.mock('./user-footer', () => ({ UserFooter: () => null }));
vi.mock('@/services/toast', () => ({ showToast: vi.fn(), showErrorAlert: vi.fn() }));
vi.mock('@/components/shared/sweet-notice', () => ({
  default: ({ children }) => <div role="alert">{children}</div>,
}));
const google = {
  id: 1,
  username: 'alice',
  fullName: 'Alice Sport',
  avatarUrl: 'https://lh3.googleusercontent.com/google',
  roles: ['USER'],
};
const custom = { ...google, avatarUrl: 'https://fixture.blob.core.windows.net/avatar.png' };
beforeEach(() => {
  vi.resetAllMocks();
  localStorage.setItem('accessToken', 'fixture');
  userService.getProfile.mockResolvedValue(google);
});
const mount = () =>
  render(
    <MemoryRouter>
      <UserLayout>
        <UserProfilePage />
      </UserLayout>
    </MemoryRouter>,
  );

it('reloads backend avatars after a page refresh instead of using stale localStorage', async () => {
  localStorage.setItem('user', JSON.stringify({ ...google, avatarUrl: 'stale-image' }));
  const view = mount();
  await waitFor(() =>
    expect(screen.getAllByRole('img', { name: 'Ảnh đại diện của Alice Sport' })).toHaveLength(2),
  );
  for (const root of screen.getAllByRole('img', { name: 'Ảnh đại diện của Alice Sport' }))
    expect(root.querySelector('img').getAttribute('src')).toBe(google.avatarUrl);
  view.unmount();
  userService.getProfile.mockResolvedValue(custom);
  mount();
  await waitFor(() =>
    expect(screen.getAllByRole('img', { name: 'Ảnh đại diện của Alice Sport' })).toHaveLength(2),
  );
  for (const root of screen.getAllByRole('img', { name: 'Ảnh đại diện của Alice Sport' }))
    expect(root.querySelector('img').getAttribute('src')).toBe(custom.avatarUrl);
});

it('synchronizes a successful upload even if saving the other profile fields fails', async () => {
  userService.updateAvatar.mockResolvedValue(custom);
  userService.updateProfile.mockRejectedValue(new Error('offline'));
  vi.stubGlobal('URL', { ...URL, createObjectURL: () => 'blob:preview', revokeObjectURL: vi.fn() });
  const { container } = mount();
  await screen.findByRole('heading', { name: 'Alice Sport' });
  fireEvent.change(container.querySelector('input[type=file]'), {
    target: { files: [new File(['image'], 'avatar.png', { type: 'image/png' })] },
  });
  fireEvent.submit(document.querySelector('form'));
  await waitFor(() => expect(userService.updateAvatar).toHaveBeenCalled());
  await waitFor(() =>
    expect(JSON.parse(localStorage.getItem('user')).avatarUrl).toBe(custom.avatarUrl),
  );
  expect(
    screen
      .getAllByRole('img', { name: 'Ảnh đại diện của Alice Sport', hidden: true })[0]
      .querySelector('img')
      .getAttribute('src'),
  ).toBe(custom.avatarUrl);
  vi.unstubAllGlobals();
});

it('does not let an older header GET overwrite a published avatar', async () => {
  let resolve;
  userService.getProfile.mockImplementationOnce(
    () =>
      new Promise((r) => {
        resolve = r;
      }),
  );
  render(
    <MemoryRouter>
      <UserLayout>Page</UserLayout>
    </MemoryRouter>,
  );
  act(() => publishCurrentUserProfile(custom));
  await act(async () => resolve(google));
  expect(
    screen
      .getByRole('img', { name: 'Ảnh đại diện của Alice Sport' })
      .querySelector('img')
      .getAttribute('src'),
  ).toBe(custom.avatarUrl);
});
