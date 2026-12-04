import { it, expect, vi, beforeEach } from 'vitest';
import api from '@/config/axiosClient';
import { uploadTeamLogo, validateTeamLogo } from './teamLogoService';
vi.mock('@/config/axiosClient', () => ({ default: { post: vi.fn() } }));
beforeEach(() => vi.resetAllMocks());
it('uploads multipart to Team endpoint without client actor or storage credentials', async () => {
  const file = new File(['fixture'], 'logo.png', { type: 'image/png' });
  api.post.mockResolvedValue({ data: { url: 'https://example.invalid/logo.png' } });
  expect(await uploadTeamLogo(file, 7)).toBe('https://example.invalid/logo.png');
  const [path, body, options] = api.post.mock.calls[0];
  expect(path).toBe('/teams/logo');
  expect(body.get('file')).toBe(file);
  expect(options.params).toEqual({ teamId: 7 });
  expect(options.headers['Content-Type']).toBeUndefined();
});
it('rejects unsupported type/size and malformed response without success or retry', async () => {
  expect(() => validateTeamLogo(new File(['x'], 'x.svg', { type: 'image/svg+xml' }))).toThrow();
  expect(() => validateTeamLogo({ type: 'image/png', size: 5 * 1024 * 1024 + 1 })).toThrow();
  expect(api.post).not.toHaveBeenCalled();
  api.post.mockResolvedValue({ data: { url: 'http://unsafe.invalid/x' } });
  await expect(uploadTeamLogo(new File(['x'], 'x.png', { type: 'image/png' }))).rejects.toThrow();
  expect(api.post).toHaveBeenCalledTimes(1);
});
