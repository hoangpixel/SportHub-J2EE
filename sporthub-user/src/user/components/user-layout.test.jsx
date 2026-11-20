import { it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { UserLayout } from './user-layout';
vi.mock('@/services/authz', () => ({ getAuthClaims: () => ({ isAuthenticated: true, username: 'alice', roles: [], permissions: [] }) }));
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn().mockResolvedValue({ data: { username: 'alice' } }) } }));
vi.mock('./support-widget', () => ({ default: ({ username }) => <section>Live support for {username}</section> }));
vi.mock('./user-footer', () => ({ UserFooter: () => null }));
it('opens the real support component from the application layout', async () => {
  render(<MemoryRouter><UserLayout>Page</UserLayout></MemoryRouter>);
  await userEvent.click(screen.getByTitle('Chat hỗ trợ nhanh'));
  expect(await screen.findByText('Live support for alice')).not.toBeNull();
  expect(screen.queryByText(/Nguyễn Thu Thủy/)).toBeNull();
});
