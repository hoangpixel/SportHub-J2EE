import { beforeEach, expect, it, vi } from 'vitest';
import { getSportById, getSports } from './sportService';
import { getCourtById } from './courtService';
import {
  inactiveSportMessage,
  loadSportsForSelection,
  requireActiveCourtSport,
  requireActiveSport,
} from './sport-selection';

vi.mock('./sportService', () => ({ getSports: vi.fn(), getSportById: vi.fn() }));
vi.mock('./courtService', () => ({ getCourtById: vi.fn() }));

beforeEach(() => vi.resetAllMocks());

it('loads all active-selection pages and handles an empty catalog', async () => {
  getSports
    .mockResolvedValueOnce({ data: { content: [{ id: 1, status: 'ACTIVE' }], last: false } })
    .mockResolvedValueOnce({ data: { content: [{ id: 2, status: 'INACTIVE' }], last: true } })
    .mockResolvedValueOnce({ data: { content: [], totalPages: 0 } });
  await expect(loadSportsForSelection()).resolves.toEqual([{ id: 1, status: 'ACTIVE' }]);
  expect(getSports).toHaveBeenNthCalledWith(1, '', 0, 100, undefined, true);
  expect(getSports).toHaveBeenNthCalledWith(2, '', 1, 100, undefined, true);
  await expect(loadSportsForSelection()).resolves.toEqual([]);
});

it('reads current status on submit and allows the same ID after reactivation', async () => {
  getSportById
    .mockResolvedValueOnce({ data: { id: 3, status: 'INACTIVE' } })
    .mockResolvedValueOnce({ data: { id: 3, status: 'ACTIVE' } });
  getCourtById.mockResolvedValue({ data: { id: 12, sportId: 3 } });
  await expect(requireActiveSport(3)).rejects.toThrow(inactiveSportMessage);
  await expect(requireActiveCourtSport(12)).resolves.toEqual({ id: 3, status: 'ACTIVE' });
  expect(getSportById).toHaveBeenCalledTimes(2);
});
