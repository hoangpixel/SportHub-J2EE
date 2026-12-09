import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom';
import Page from './tournament-detail';
import { getTournament } from '@/services/tournamentManagementService';
vi.mock('@/services/tournamentManagementService', () => ({
  getTournament: vi.fn(),
  tournamentError: () => 'Không tìm thấy giải trên máy chủ.',
}));
vi.mock('@/admin/components/TournamentManagementDetail', () => ({
  default: ({ row }) => <div data-testid="server-detail">{row.name}</div>,
}));
beforeEach(() => {
  getTournament.mockReset();
});
afterEach(cleanup);
function Navigation() {
  const navigate = useNavigate();
  return <button onClick={() => navigate('/admin/tournaments/8')}>Mở giải 8</button>;
}
function show(id = '7') {
  return render(
    <MemoryRouter initialEntries={['/admin/tournaments/' + id]}>
      <Navigation />
      <Routes>
        <Route path="/admin/tournaments/:id" element={<Page />} />
      </Routes>
    </MemoryRouter>,
  );
}
it('loads the deep-linked tournament from the real service contract', async () => {
  getTournament.mockResolvedValue({ id: 7, name: 'Giải từ API' });
  show();
  expect((await screen.findByTestId('server-detail')).textContent).toBe('Giải từ API');
  expect(getTournament).toHaveBeenCalledWith(7, expect.any(AbortSignal));
});
it('shows a missing server record without substituting a mock tournament', async () => {
  getTournament.mockRejectedValue({ response: { status: 404 } });
  show();
  expect((await screen.findByRole('alert')).textContent).toBe('Không tìm thấy giải trên máy chủ.');
  expect(screen.queryByTestId('server-detail')).toBeNull();
});
it('rejects invalid route identifiers before issuing a request', async () => {
  show('abc');
  expect((await screen.findByRole('alert')).textContent).toBe('Mã giải đấu không hợp lệ.');
  expect(getTournament).not.toHaveBeenCalled();
});
it('ignores an old response after navigation changes the tournament', async () => {
  let resolve;
  getTournament
    .mockImplementationOnce(
      () =>
        new Promise((done) => {
          resolve = done;
        }),
    )
    .mockResolvedValue({ id: 8, name: 'Giải mới' });
  show();
  await waitFor(() => expect(getTournament).toHaveBeenCalledTimes(1));
  const [, signal] = getTournament.mock.calls[0];
  fireEvent.click(screen.getByRole('button', { name: 'Mở giải 8' }));
  expect(signal.aborted).toBe(true);
  expect((await screen.findByTestId('server-detail')).textContent).toBe('Giải mới');
  await act(async () => resolve({ id: 7, name: 'Giải cũ' }));
  expect(screen.getByTestId('server-detail').textContent).toBe('Giải mới');
});
