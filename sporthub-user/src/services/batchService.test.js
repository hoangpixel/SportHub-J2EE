import { it, expect, vi } from 'vitest';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
import { batchError } from './batchService';
it('keeps command uncertainty distinct from safe read retries', () => {
  const timeout = new Error('timeout');
  expect(batchError(timeout)).toContain('Không tự gửi lại lệnh');
  expect(batchError(timeout, 'download')).toContain('không cần xuất lại');
  expect(batchError(timeout, 'history')).toBe('Chưa tải được lịch sử xử lý. Vui lòng thử lại.');
  expect(batchError(timeout, 'status')).toContain('trạng thái tác vụ');
  expect(batchError({ response: { status: 409 } }, 'download')).toContain('File chưa sẵn sàng');
  expect(batchError({ response: { status: 401 } }, 'download')).toBe('Vui lòng đăng nhập lại.');
  expect(batchError({ response: { status: 410 } }, 'download')).toContain('File đã hết hạn');
});
