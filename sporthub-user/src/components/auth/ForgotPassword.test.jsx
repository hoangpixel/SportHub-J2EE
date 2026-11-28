// Test feature state separately from SweetAlert presentation (covered by sweet-notice.test.jsx).
vi.mock('@/components/shared/sweet-notice', () => ({ default: ({ children, icon }) => <div role={icon === 'success' ? 'status' : 'alert'}>{children}</div> }));
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import ForgotPassword from './ForgotPassword';
import { authService } from '@/services/authService';
vi.mock('@/services/authService', () => ({ authService: {
  requestPasswordOtp: vi.fn(), verifyPasswordOtp: vi.fn(), resetPassword: vi.fn(),
} }));
let user;
beforeEach(() => {
  // Control countdown/expiry without replacing user-event/RTL's async task queue.
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  vi.setSystemTime(new Date('2030-01-01T00:00:00Z'));
  user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  localStorage.clear();
  authService.requestPasswordOtp.mockResolvedValue({ expiresInSeconds: 300, resendAfterSeconds: 60, challengeId: '00000000-0000-0000-0000-000000000001' });
  authService.verifyPasswordOtp.mockResolvedValue({ resetToken: 'synthetic-grant', expiresInSeconds: 300 });
  authService.resetPassword.mockResolvedValue({});
});
afterEach(() => { vi.restoreAllMocks(); vi.useRealTimers(); });
async function send() {
  await user.type(screen.getByLabelText('Email đã đăng ký'), 'person@example.invalid');
  await user.click(screen.getByRole('button', { name: 'Gửi mã xác thực' }));
  await screen.findByLabelText('Mã xác thực 6 chữ số');
}
async function verify() {
  await send();
  await user.type(screen.getByLabelText('Mã xác thực 6 chữ số'), '123456');
  await user.click(screen.getByRole('button', { name: 'Xác thực mã' }));
  await screen.findByLabelText('Mật khẩu mới');
}
it('completes email/OTP/password flow, stores no reset proof and returns to login', async () => {
  const back = vi.fn();render(<ForgotPassword onBack={back} />);
  await verify();
  expect(authService.verifyPasswordOtp).toHaveBeenCalledWith('person@example.invalid', '123456', '00000000-0000-0000-0000-000000000001');
  await user.type(screen.getByLabelText('Mật khẩu mới'), 'new-password');
  await user.type(screen.getByLabelText('Xác nhận mật khẩu mới'), 'new-password');
  await user.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }));
  await screen.findByText('Mật khẩu đã được cập nhật');
  expect(authService.resetPassword).toHaveBeenCalledWith('person@example.invalid', 'synthetic-grant', 'new-password', 'new-password');
  expect(localStorage.length).toBe(0);expect(sessionStorage.length).toBe(0);
  await user.click(screen.getByRole('button', { name: 'Về trang đăng nhập' }));expect(back).toHaveBeenCalled();
});
it('shows generic request response, cooldown, expiration and resend behavior', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await send();
  expect(screen.getByRole('status').textContent).toContain('Nếu địa chỉ đủ điều kiện');
  expect(screen.getByRole('button', { name: 'Gửi lại sau 60 giây' }).disabled).toBe(true);
  await act(async () => { vi.advanceTimersByTime(301000); });
  expect(screen.getByText('Mã đã hết hạn. Vui lòng yêu cầu mã mới.')).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Xác thực mã' }).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Gửi lại mã' }));
  await act(async () => { await Promise.resolve(); });
  expect(authService.requestPasswordOtp).toHaveBeenCalledTimes(2);
  expect(screen.getByRole('button', { name: 'Gửi lại sau 60 giây' }).disabled).toBe(true);
});
it('does not display server data or secrets on wrong OTP or failed SMTP request', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await send();
  authService.verifyPasswordOtp.mockRejectedValue({ response: { status: 400, data: { message: 'sensitive-provider-response' } } });
  await user.type(screen.getByLabelText('Mã xác thực 6 chữ số'), '123456');
  await user.click(screen.getByRole('button', { name: 'Xác thực mã' }));
  expect((await screen.findByRole('alert')).textContent).toContain('Không thể hoàn tất');
  expect(screen.queryByText('sensitive-provider-response')).toBeNull();
});
it('rejects mismatched passwords and expired grant without submitting reset', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await verify();
  await user.type(screen.getByLabelText('Mật khẩu mới'), 'new-password');
  await user.type(screen.getByLabelText('Xác nhận mật khẩu mới'), 'different-password');
  await user.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }));
  expect(screen.getByRole('alert').textContent).toContain('không khớp');expect(authService.resetPassword).not.toHaveBeenCalled();
  await act(async () => { vi.advanceTimersByTime(301000); });
  expect(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }).disabled).toBe(true);
});
it('blocks duplicate requests while loading and safely ignores a response after leaving', async () => {
  let resolve;authService.requestPasswordOtp.mockReturnValue(new Promise(r => { resolve = r; }));
  const { unmount } = render(<ForgotPassword initialEmail="person@example.invalid" onBack={vi.fn()} />);
  await user.click(screen.getByRole('button', { name: 'Gửi mã xác thực' }));
  expect(screen.getByRole('button', { name: 'Gửi mã xác thực' }).disabled).toBe(true);
  unmount();await act(async () => resolve({ expiresInSeconds: 300, resendAfterSeconds: 60 }));
});
it('shows a safe service-unavailable message and permits retry', async () => {
  authService.requestPasswordOtp.mockRejectedValue({ response: { status: 503 } });
  render(<ForgotPassword initialEmail="person@example.invalid" onBack={vi.fn()} />);
  await user.click(screen.getByRole('button', { name: 'Gửi mã xác thực' }));
  expect((await screen.findByRole('alert')).textContent).toContain('tạm thời chưa sẵn sàng');
  await waitFor(() => expect(screen.getByRole('button', { name: 'Gửi mã xác thực' }).disabled).toBe(false));
});
it('explains an oversized Unicode password without submitting a reset', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await verify();
  await user.type(screen.getByLabelText('Mật khẩu mới'), 'é'.repeat(40));
  await user.type(screen.getByLabelText('Xác nhận mật khẩu mới'), 'é'.repeat(40));
  await user.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }));
  expect(screen.getByRole('alert').textContent).toContain('Mật khẩu quá dài');expect(authService.resetPassword).not.toHaveBeenCalled();
});

it('keeps cooldown when returning to edit email and releases exactly at 60 seconds', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await send();
  await user.click(screen.getByRole('button', { name: 'Sửa địa chỉ email' }));
  expect(document.activeElement).toBe(screen.getByLabelText('Email đã đăng ký'));
  expect(screen.getByRole('button', { name: 'Gửi mã xác thực' }).disabled).toBe(true);
  await act(async () => { vi.advanceTimersByTime(59000); });
  expect(screen.getByRole('button', { name: 'Gửi mã xác thực' }).disabled).toBe(true);
  await act(async () => { vi.advanceTimersByTime(1000); });
  await user.click(screen.getByRole('button', { name: 'Gửi mã xác thực' }));
  expect(authService.requestPasswordOtp).toHaveBeenCalledTimes(2);
});

it('guards duplicate submit events before loading has rendered', async () => {
  let resolve;
  authService.requestPasswordOtp.mockReturnValue(new Promise(r => { resolve = r; }));
  render(<ForgotPassword initialEmail="person@example.invalid" onBack={vi.fn()} />);
  const form=screen.getByLabelText('Email đã đăng ký').closest('form');
  act(() => { fireEvent.submit(form);fireEvent.submit(form); });
  expect(authService.requestPasswordOtp).toHaveBeenCalledTimes(1);
  await act(async () => resolve({ expiresInSeconds: 300, resendAfterSeconds: 60, challengeId: 'new-challenge' }));
});

it('uses the new challenge after resend and focuses the active step', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await send();
  expect(document.activeElement).toBe(screen.getByLabelText('Mã xác thực 6 chữ số'));
  await user.type(screen.getByLabelText('Mã xác thực 6 chữ số'), '123456');
  await act(async () => { vi.advanceTimersByTime(60000); });
  authService.requestPasswordOtp.mockResolvedValueOnce({ expiresInSeconds: 300, resendAfterSeconds: 60, challengeId: 'replacement-challenge' });
  await user.click(screen.getByRole('button', { name: 'Gửi lại mã' }));
  expect(screen.getByLabelText('Mã xác thực 6 chữ số').value).toBe('');
  expect(document.activeElement).toBe(screen.getByLabelText('Mã xác thực 6 chữ số'));
  await user.type(screen.getByLabelText('Mã xác thực 6 chữ số'), '654321');
  await user.click(screen.getByRole('button', { name: 'Xác thực mã' }));
  expect(authService.verifyPasswordOtp).toHaveBeenLastCalledWith('person@example.invalid', '654321', 'replacement-challenge');
  expect(document.activeElement).toBe(screen.getByLabelText('Mật khẩu mới'));
});

it('retains reset inputs after a network failure, safely retries and focuses success', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await verify();
  await user.type(screen.getByLabelText('Mật khẩu mới'), 'new-password');
  await user.type(screen.getByLabelText('Xác nhận mật khẩu mới'), 'new-password');
  authService.resetPassword.mockRejectedValueOnce({ config: { data: 'private-reset-proof' } });
  await user.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }));
  expect(screen.getByRole('alert').textContent).toContain('kiểm tra mạng');
  // Focus is owned by the SweetAlert popup, covered by its presentation tests.
  expect(screen.getByLabelText('Mật khẩu mới').value).toBe('new-password');
  expect(screen.queryByText('private-reset-proof')).toBeNull();
  await user.click(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }));
  expect(screen.getByRole('heading', { name: 'Mật khẩu đã được cập nhật' })).toBe(document.activeElement);
  expect(authService.resetPassword).toHaveBeenCalledTimes(2);
});

it('handles rate limiting safely and leaves OTP retry available', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await send();
  authService.verifyPasswordOtp.mockRejectedValueOnce({ response: { status: 429, data: { emailExists: true } } });
  await user.type(screen.getByLabelText('Mã xác thực 6 chữ số'), '123456');
  await user.click(screen.getByRole('button', { name: 'Xác thực mã' }));
  expect(screen.getByRole('alert').textContent).toContain('quá nhiều yêu cầu');
  expect(screen.getByRole('button', { name: 'Xác thực mã' }).disabled).toBe(false);
  expect(screen.queryByText('emailExists')).toBeNull();
});

it('clears expired reset secrets and refuses submission between timer ticks', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await verify();
  await user.type(screen.getByLabelText('Mật khẩu mới'), 'new-password');
  await user.type(screen.getByLabelText('Xác nhận mật khẩu mới'), 'new-password');
  // Move wall clock without firing the interval: disabled UI may be one tick behind.
  vi.setSystemTime(new Date(Date.now()+300000));
  fireEvent.submit(screen.getByLabelText('Mật khẩu mới').closest('form'));
  expect(authService.resetPassword).not.toHaveBeenCalled();
  expect(screen.getByLabelText('Mật khẩu mới').value).toBe('');
  expect(screen.getByLabelText('Xác nhận mật khẩu mới').value).toBe('');
  expect(screen.getByRole('button', { name: 'Đặt lại mật khẩu' }).disabled).toBe(true);
});

it('does not accept whitespace-only passwords or programmatic expired OTP submits', async () => {
  render(<ForgotPassword onBack={vi.fn()} />);await send();
  vi.setSystemTime(new Date(Date.now()+300000));
  fireEvent.change(screen.getByLabelText('Mã xác thực 6 chữ số'), { target: { value: '123456' } });
  fireEvent.submit(screen.getByLabelText('Mã xác thực 6 chữ số').closest('form'));
  expect(authService.verifyPasswordOtp).not.toHaveBeenCalled();
  await act(async () => { vi.advanceTimersByTime(1000); });
  await user.click(screen.getByRole('button', { name: 'Gửi lại mã' }));
  await user.type(screen.getByLabelText('Mã xác thực 6 chữ số'), '123456');
  await user.click(screen.getByRole('button', { name: 'Xác thực mã' }));
  fireEvent.change(screen.getByLabelText('Mật khẩu mới'), { target: { value: '        ' } });
  fireEvent.change(screen.getByLabelText('Xác nhận mật khẩu mới'), { target: { value: '        ' } });
  fireEvent.submit(screen.getByLabelText('Mật khẩu mới').closest('form'));
  expect(screen.getByRole('alert').textContent).toContain('khoảng trắng');
  expect(authService.resetPassword).not.toHaveBeenCalled();
});
