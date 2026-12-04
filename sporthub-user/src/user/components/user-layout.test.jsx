import { it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { UserLayout } from './user-layout';
vi.mock('@/services/authz', () => ({
  getAuthClaims: () => ({ isAuthenticated: true, username: 'alice', roles: [], permissions: [] }),
}));
vi.mock('@/config/axiosClient', () => ({
  default: { get: vi.fn().mockResolvedValue({ data: { username: 'alice' } }) },
}));
vi.mock('./support-widget', () => ({
  default: ({ username }) => <section>Live support for {username}</section>,
}));
vi.mock('./user-footer', () => ({ UserFooter: () => null }));
it('opens the real support component from the application layout', async () => {
  render(
    <MemoryRouter>
      <UserLayout>Page</UserLayout>
    </MemoryRouter>,
  );
  await userEvent.click(screen.getByTitle('Chat hỗ trợ nhanh'));
  expect(await screen.findByText('Live support for alice')).not.toBeNull();
  expect(screen.queryByText(/Nguyễn Thu Thủy/)).toBeNull();
});
it('keeps the compact header controls and mobile navigation keyboard-operable', async () => {
  render(
    <MemoryRouter>
      <UserLayout>Page</UserLayout>
    </MemoryRouter>,
  );
  expect(screen.getByRole('link', { name: 'SportHub — Trang chủ' })).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'Chế độ tối' }));
  expect(document.documentElement.classList.contains('dark')).toBe(true);
  await userEvent.click(screen.getByRole('button', { name: 'Chế độ sáng' }));
  expect(document.documentElement.classList.contains('dark')).toBe(false);
  const menu = screen.getByRole('button', { name: 'Mở menu' });
  menu.focus();
  await userEvent.keyboard('{Enter}');
  expect(screen.getByRole('button', { name: 'Đóng' })).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'Đóng' }));
  expect(screen.queryByRole('button', { name: 'Đóng' })).toBeNull();
  const support = screen.getByTitle('Chat hỗ trợ nhanh');
  support.focus();
  await userEvent.keyboard('{Enter}');
  expect(await screen.findByText('Live support for alice')).toBeTruthy();
});
