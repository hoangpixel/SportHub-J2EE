import { expect, it, vi } from 'vitest';
import { vietnamTimeToUtc, vietnamDate, findSeason } from './season-admin-v2';
import * as api from './seasonRegistrationV2';
vi.mock('./seasonRegistrationV2', () => ({ seasonList: vi.fn(), workflowError: vi.fn() }));
it('Vietnam input and display use fixed UTC+7 across midnight, leap days and machine timezones', () => {
  expect(vietnamTimeToUtc('2026-11-30T00:00')).toBe('2026-11-29T17:00:00.000Z');
  expect(vietnamTimeToUtc('2024-02-29T07:30')).toBe('2024-02-29T00:30:00.000Z');
  expect(vietnamDate('2026-11-29T17:00:00Z')).toContain('30/11/2026');
  expect(vietnamDate('2026-11-29T17:00:00Z')).toContain('00:00');
  for (const value of [
    '',
    '2026-02-29T00:00',
    '2026-04-31T00:00',
    '2026-11-30T25:00',
    '2026-11-30T00:00Z',
  ])
    expect(() => vietnamTimeToUtc(value)).toThrow();
});
it('detail uses genuine paginated sport inventory instead of a guessed endpoint or cached row', async () => {
  api.seasonList
    .mockResolvedValueOnce({ content: [{ id: '1' }], total: '21' })
    .mockResolvedValueOnce({ content: [{ id: '9', number: 2, enrolledUsers: '4' }], total: '21' });
  expect(await findSeason('6', (r) => r.id === '9')).toMatchObject({
    id: '9',
    seasonNumber: 2,
    enrollmentCount: '4',
  });
  expect(api.seasonList).toHaveBeenNthCalledWith(1, '6', 0);
  expect(api.seasonList).toHaveBeenNthCalledWith(2, '6', 1);
});
it('missing detail is an explicit not found, never a fabricated season', async () => {
  api.seasonList.mockResolvedValue({ content: [], total: '0' });
  await expect(findSeason('6', (r) => r.id === '9')).rejects.toMatchObject({
    response: { status: 404 },
  });
});
