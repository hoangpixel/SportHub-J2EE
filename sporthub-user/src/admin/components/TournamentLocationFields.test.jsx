import { findDropdownOption, chooseDropdownOption } from '@/test/choose-dropdown-option';
import { useState } from 'react';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import TournamentLocationFields from './TournamentLocationFields';
import * as api from '@/services/tournamentLocationService';
vi.mock('@/services/tournamentLocationService', () => ({
  getTournamentVenues: vi.fn(),
  getTournamentCourts: vi.fn(),
  getLocationCapabilities: vi.fn(),
}));
beforeEach(() => {
  vi.resetAllMocks();
  api.getTournamentVenues.mockResolvedValue([
    { id: 41, name: 'Venue A', status: 'ACTIVE' },
    { id: 42, name: 'Venue B', status: 'ACTIVE' },
  ]);
  api.getLocationCapabilities.mockResolvedValue({
    venueSupported: true,
    defaultCourtSupported: false,
  });
  api.getTournamentCourts.mockImplementation(async (venueId) => [
    {
      id: venueId === 41 ? 61 : 62,
      name: venueId === 41 ? 'Court A' : 'Court B',
      venueId,
      sportId: 1,
      status: 'AVAILABLE',
    },
  ]);
});
afterEach(cleanup);
function Harness({ sportId = 1, sportName } = {}) {
  const [value, setValue] = useState({ venueId: null, defaultCourtId: null });
  const [blocked, setBlocked] = useState(false);
  return (
    <>
      <TournamentLocationFields
        value={value}
        onChange={setValue}
        sportId={sportId}
        sportName={sportName}
        onBlockedChange={setBlocked}
      />
      <button disabled={blocked}>Save fixture</button>
      <output aria-label="Selected Court">{value.defaultCourtId ?? 'none'}</output>
    </>
  );
}
it('explains an unavailable selector and enables it as soon as the selected sport has a court', async () => {
  api.getLocationCapabilities.mockResolvedValue({
    venueSupported: true,
    defaultCourtSupported: true,
  });
  api.getTournamentCourts.mockResolvedValueOnce([]);
  const { rerender } = render(<Harness sportId="" />);
  await findDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), 'Venue A');
  await chooseDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), '41');
  const court = screen.getByLabelText('Sân thi đấu mặc định');
  expect(court.disabled).toBe(true);
  expect(court.textContent).toContain('Chọn môn thể thao trước');
  expect(api.getTournamentCourts).not.toHaveBeenCalled();

  rerender(<Harness sportId={2} sportName="Badminton" />);
  await screen.findByText('Cơ sở này chưa có sân đang hoạt động cho môn Badminton.');
  expect(court.disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Save fixture' }).disabled).toBe(false);

  rerender(<Harness sportId={1} sportName="Football" />);
  await findDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), 'Court A');
  expect(court.disabled).toBe(false);
  await chooseDropdownOption(court, '61');
  expect(screen.getByLabelText('Selected Court').textContent).toBe('61');
});
it('requires a location for a restricted organizer before enabling save', async () => {
  api.getLocationCapabilities.mockResolvedValue({
    venueSupported: true,
    defaultCourtSupported: true,
    venueRequired: true,
  });
  render(<Harness />);
  await findDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), 'Venue A');
  const venue = screen.getByLabelText('Cơ sở tổ chức');
  const save = screen.getByRole('button', { name: 'Save fixture' });
  expect(venue.getAttribute('aria-required')).toBe('true');
  expect(save.disabled).toBe(true);
  await chooseDropdownOption(venue, '41');
  await waitFor(() => expect(save.disabled).toBe(false));
});
it('loads actual dependent choices, clears Court when Venue changes and blocks unsupported Court persistence', async () => {
  render(<Harness />);
  await findDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), 'Venue A');
  await chooseDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), '41');
  await findDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), 'Court A');
  expect(api.getTournamentCourts).toHaveBeenLastCalledWith(41, 1);
  await chooseDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), '61');
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Save fixture' }).disabled).toBe(true),
  );
  expect(screen.getByRole('alert').textContent).toContain('Bỏ chọn sân');
  await chooseDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), '42');
  expect(screen.getByLabelText('Selected Court').textContent).toBe('none');
  await findDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), 'Court B');
  expect(screen.queryByRole('option', { name: 'Court A' })).toBeNull();
  expect(screen.getByRole('button', { name: 'Save fixture' }).disabled).toBe(false);
});
it('shows safe loading/error/empty states with retry, without mock production success', async () => {
  api.getTournamentVenues.mockRejectedValueOnce(Error('secret'));
  render(<Harness />);
  expect(screen.getByText('Đang tải cơ sở…')).toBeTruthy();
  const error = await screen.findByRole('alert');
  expect(error.textContent).not.toContain('secret');
  api.getTournamentVenues.mockResolvedValueOnce([]);
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại địa điểm' }));
  await screen.findByText('Chưa có cơ sở hoạt động trong phạm vi tổ chức của tài khoản.');
});
it('ignores late responses for the previous Venue', async () => {
  let first, second;
  api.getTournamentCourts.mockImplementation(
    (venue) =>
      new Promise((resolve) => {
        if (venue === 41) first = resolve;
        else second = resolve;
      }),
  );
  render(<Harness />);
  await findDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), 'Venue A');
  await chooseDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), '41');
  await waitFor(() => expect(first).toBeTypeOf('function'));
  await chooseDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), '42');
  await waitFor(() => expect(second).toBeTypeOf('function'));
  await act(async () =>
    second([{ id: 62, name: 'Current Court', venueId: 42, sportId: 1, status: 'AVAILABLE' }]),
  );
  await act(async () =>
    first([{ id: 61, name: 'Stale Court', venueId: 41, sportId: 1, status: 'AVAILABLE' }]),
  );
  expect(await findDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), 'Current Court')).toBeTruthy();
  expect(screen.queryByRole('option', { name: 'Stale Court' })).toBeNull();
});
