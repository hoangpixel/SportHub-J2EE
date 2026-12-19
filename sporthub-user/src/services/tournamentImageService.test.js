import { beforeEach, expect, it, vi } from 'vitest';
import api from '@/config/axiosClient';
import {
  validImageUrl,
  uploadTournamentImage,
  saveTournamentImage,
} from './tournamentImageService';
vi.mock('@/config/axiosClient', () => ({ default: { post: vi.fn(), put: vi.fn() } }));
beforeEach(() => vi.resetAllMocks());
it('rejects unsafe links and unsupported files before upload', async () => {
  expect(validImageUrl('')).toBe(true);
  expect(validImageUrl('https://example.com/a.png')).toBe(true);
  for (const value of ['data:image/png,x', 'javascript:alert(1)', 'https://u:p@example.com/a'])
    expect(validImageUrl(value)).toBe(false);
  await expect(
    uploadTournamentImage(new File(['x'], 'a.svg', { type: 'image/svg+xml' })),
  ).rejects.toThrow();
  expect(api.post).not.toHaveBeenCalled();
});
it('uploads multipart and saves an optional URL with the observed version', async () => {
  const file = new File(['image'], 'a.png', { type: 'image/png' });
  api.post.mockResolvedValue({ data: { imageUrl: 'https://example.com/a.png' } });
  expect(await uploadTournamentImage(file)).toBe('https://example.com/a.png');
  expect(api.post.mock.calls[0][1].get('file')).toBe(file);
  api.put.mockResolvedValue({ data: { version: 2 } });
  await saveTournamentImage(7, '', 1);
  expect(api.put).toHaveBeenCalledWith('/admin/tournaments/7/image', {
    imageUrl: null,
    expectedVersion: 1,
  });
});
