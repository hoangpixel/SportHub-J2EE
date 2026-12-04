import { beforeEach, expect, it, vi } from 'vitest';
import api from '@/config/axiosClient';
import {
  getTournamentVenues,
  getTournamentCourts,
  getLocationCapabilities,
} from './tournamentLocationService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
beforeEach(() => vi.resetAllMocks());
it('uses real paged Venue and Court routes and independently filters status/scope', async () => {
  api.get.mockResolvedValueOnce({
    data: {
      content: [
        { id: 41, name: 'Real', status: 'ACTIVE' },
        { id: 42, name: 'Inactive', status: 'INACTIVE' },
      ],
      number: 0,
      totalPages: 1,
    },
  });
  expect(await getTournamentVenues()).toEqual([{ id: 41, name: 'Real', status: 'ACTIVE' }]);
  expect(api.get).toHaveBeenLastCalledWith('/admin/tournaments/location-venues', {
    params: { page: 0, size: 50 },
  });
  api.get.mockResolvedValueOnce({
    data: {
      content: [
        { id: 61, name: 'Good', venueId: 41, sportId: 1, status: 'AVAILABLE' },
        { id: 62, name: 'Wrong venue', venueId: 42, sportId: 1, status: 'AVAILABLE' },
        { id: 63, name: 'Wrong sport', venueId: 41, sportId: 2, status: 'AVAILABLE' },
        { id: 64, name: 'Closed', venueId: 41, sportId: 1, status: 'MAINTENANCE' },
      ],
      number: 0,
      totalPages: 1,
    },
  });
  expect((await getTournamentCourts(41, 1)).map((c) => c.id)).toEqual([61]);
  expect(api.get).toHaveBeenLastCalledWith('/courts', {
    params: { venueId: 41, sportId: 1, status: 'AVAILABLE', page: 0, size: 50 },
  });
});
it('rejects malformed pages/unsafe IDs and never guesses a persistence capability', async () => {
  api.get.mockResolvedValueOnce({
    data: { content: [{ id: 9007199254740992, name: 'Unsafe' }], number: 0, totalPages: 1 },
  });
  await expect(getTournamentVenues()).rejects.toThrow();
  api.get.mockResolvedValueOnce({ data: { venueSupported: true } });
  await expect(getLocationCapabilities()).rejects.toThrow();
  api.get.mockResolvedValueOnce({ data: { venueSupported: true, defaultCourtSupported: false } });
  expect((await getLocationCapabilities()).defaultCourtSupported).toBe(false);
});
