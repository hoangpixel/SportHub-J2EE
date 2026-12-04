import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import SportsPage, { SportIcon } from './sports';
const state = vi.hoisted(() => ({ permissions: new Set(), batch: vi.fn() }));
vi.mock('@/services/authz', () => ({ hasPermission: (code) => state.permissions.has(code) }));
vi.mock('@/services/sportService', () => ({
  getSports: vi.fn(),
  createSport: vi.fn(),
  deleteSport: vi.fn(),
  updateSport: vi.fn(),
  updateSportIcon: vi.fn(),
}));
vi.mock('@/services/toast', () => ({ showErrorAlert: vi.fn(), showToast: vi.fn() }));
vi.mock('@/components/batch/BatchImportExportButton', () => ({
  default: (props) => {
    state.batch(props);
    return (
      <button onClick={() => props.onImportComplete({ status: 'COMPLETED', success: 1 })}>
        Nhập / Xuất
      </button>
    );
  },
}));
import { getSports } from '@/services/sportService';
beforeEach(() => {
  vi.clearAllMocks();
  state.permissions = new Set(['VIEW_SPORTS']);
  getSports.mockResolvedValue({ data: { content: [], totalPages: 0, totalElements: 0 } });
});
it('shows shared SPORT export entry without CREATE and passes debounced applied keyword only', async () => {
  render(<SportsPage />);
  await screen.findByRole('button', { name: 'Nhập / Xuất' });
  expect(screen.queryByRole('button', { name: 'Thêm môn thể thao' })).toBeNull();
  const input = screen.getByRole('textbox');
  await userEvent.type(input, 'pickle');
  expect(state.batch.mock.lastCall[0].filters).toEqual({ keyword: '' });
  await waitFor(() => expect(state.batch.mock.lastCall[0].filters).toEqual({ keyword: 'pickle' }));
  expect(state.batch.mock.lastCall[0].resource).toBe('SPORT');
  await waitFor(() => expect(getSports).toHaveBeenLastCalledWith('pickle', 0, 10));
  const before = getSports.mock.calls.length;
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await waitFor(() => expect(getSports.mock.calls.length).toBe(before + 1));
});
it('keeps create and shared button together for permitted actor and hides both without permissions', async () => {
  state.permissions.add('CREATE_SPORT');
  const view = render(<SportsPage />);
  expect(screen.getByRole('button', { name: 'Thêm môn thể thao' })).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Nhập / Xuất' })).toBeTruthy();
  view.unmount();
  state.permissions.clear();
  render(<SportsPage />);
  expect(screen.queryByRole('button', { name: 'Thêm môn thể thao' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Nhập / Xuất' })).toBeNull();
});

it('falls back on a broken stored URL without altering data and tries a newly selected URL', async () => {
  const view = render(<SportIcon src="/images/sports/missing.png" alt="Pickleball" />);
  fireEvent.error(screen.getByRole('img', { name: 'Pickleball' }));
  expect(screen.queryByRole('img', { name: 'Pickleball' })).toBeNull();
  expect(screen.getByLabelText('Biểu tượng mặc định: Pickleball')).toBeTruthy();
  view.rerender(<SportIcon src="https://example.test/new.png" alt="Pickleball" />);
  await waitFor(() =>
    expect(screen.getByRole('img', { name: 'Pickleball' }).getAttribute('src')).toBe(
      'https://example.test/new.png',
    ),
  );
  view.rerender(<SportIcon src={null} alt="Pickleball" />);
  expect(screen.getByLabelText('Biểu tượng mặc định: Pickleball')).toBeTruthy();
});
