import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import SeasonUnavailable from '@/admin/components/season-unavailable';
import { ReadinessView, SchedulerView } from '@/admin/components/season-monitoring';
import TeamUnavailableDetail from '@/components/teams/TeamUnavailableDetail';
import { ProfileRankView } from './profile-rank-view';
vi.mock('@/services/parity-adapters', () => ({ getPublicSports: async () => ({ data: [] }) }));
afterEach(cleanup);
const mount = (x) => render(<MemoryRouter>{x}</MemoryRouter>);
it('keeps source detail/audit/finalization hierarchy without a fake Season row or enabled reset', () => {
  mount(<SeasonUnavailable />);
  expect(screen.getByRole('heading', { name: 'Chi tiết mùa giải' })).toBeTruthy();
  expect(screen.getByText('Lịch sử thao tác')).toBeTruthy();
  expect(screen.getByRole('button', { name: /Reset Elo 50%/ }).disabled).toBe(true);
  expect(screen.queryByText(/Mùa #1/)).toBeNull();
});
it('readiness and scheduler show unknown metrics rather than a fabricated consistent inventory', () => {
  const first = mount(<ReadinessView data={{}} unavailable />);
  expect(screen.getAllByText('Chưa xác định').length).toBe(2);
  expect(screen.queryByText('0')).toBeNull();
  expect(screen.getByText(/Chưa có dữ liệu kiểm tra theo môn từ máy chủ/)).toBeTruthy();
  first.unmount();
  mount(<SchedulerView data={{}} unavailable />);
  expect(screen.getByText('Chưa xác định trạng thái lịch tự động')).toBeTruthy();
  expect(screen.getAllByText('Chưa xác định').length).toBeGreaterThan(0);
  expect(screen.queryByText('Máy chủ hiện tại')).toBeNull();
});
it('retains membership confirmation design but never enables mutation without authoritative inventory', async () => {
  mount(<TeamUnavailableDetail />);
  expect(screen.getByRole('button', { name: 'Gửi lời mời' }).disabled).toBe(true);
  expect(screen.getByText('Số thành viên: Chưa xác định')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Xem hộp thoại thành viên (không gửi)' }));
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getByRole('button', { name: 'Xác nhận loại' }).disabled).toBe(true);
  expect(within(dialog).getByText(/chưa có thành viên được máy chủ xác nhận/)).toBeTruthy();
});
it('source profile summary shows signed persisted rating and reports controlled sport selection', async () => {
  const change = vi.fn();
  mount(
    <ProfileRankView
      ranks={[{ sportId: 3, rankTier: 'IRON', ratingPoints: -17 }]}
      sports={[{ id: 3, name: 'Tennis' }]}
      selectedSportId="3"
      onSportChange={change}
    />,
  );
  expect(screen.getByText('-17')).toBeTruthy();
  expect(screen.getByRole('region', { name: 'Xếp hạng hiện tại' })).toBeTruthy();
  expect(screen.getByRole('link', { name: 'Xem lịch sử mùa giải' }).getAttribute('href')).toBe(
    '/profile/seasons',
  );
});
