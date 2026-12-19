import { it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import Page from './ranks';
import { initializeMyRanks } from '@/services/rankInitializationService';
vi.mock('@/services/rankInitializationService', () => ({ initializeMyRanks: vi.fn() }));
vi.mock('@/services/authz', () => ({ getAuthClaims: () => ({ isAuthenticated: true }) }));
vi.mock('../components/rank-panel', () => ({ default: () => <div>Server Rank view</div> }));
vi.mock('../components/profile-season-history', () => ({ default: () => null }));
beforeEach(() => vi.resetAllMocks());
afterEach(cleanup);
it('catchup is explicit and double clicks cannot send duplicate requests', async () => {
  let resolve;
  initializeMyRanks.mockReturnValue(
    new Promise((r) => {
      resolve = r;
    }),
  );
  render(
    <MemoryRouter>
      <Page />
    </MemoryRouter>,
  );
  expect(initializeMyRanks).not.toHaveBeenCalled();
  const button = screen.getByRole('button', { name: 'Bổ sung Rank còn thiếu' });
  fireEvent.click(button);
  fireEvent.click(button);
  expect(initializeMyRanks).toHaveBeenCalledTimes(1);
  resolve({ deferredSportIds: [6] });
  await screen.findByText(/Một số môn chưa tiếp nhận Rank mới: 6/);
  expect(initializeMyRanks).toHaveBeenCalledTimes(1);
});
it('failure does not claim initialized ranks or automatically POST again', async () => {
  initializeMyRanks.mockRejectedValue(Error('network'));
  render(
    <MemoryRouter>
      <Page />
    </MemoryRouter>,
  );
  fireEvent.click(screen.getByRole('button', { name: 'Bổ sung Rank còn thiếu' }));
  await screen.findByText(/Chưa xác nhận được kết quả/);
  await waitFor(() => expect(initializeMyRanks).toHaveBeenCalledTimes(1));
});
