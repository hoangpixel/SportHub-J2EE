import axios from 'axios';
import axiosClient from '@/config/axiosClient';

// Isolate Booking Management's timeout/error handling from other modules.
const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
client.interceptors.request.use((config) => {
  const token = localStorage.getItem('accessToken');
  if (token) config.headers.Authorization = 'Bearer ' + token;
  return config;
});
const data = ({ data }) => data;
export const adminBookingApi = {
  customers: (search) => client.get('/admin/bookings/create-options', { params:{search} }).then(data),
  quoteFor: (customerId, body) => client.post('/admin/bookings/quote',body,{params:{customerId}}).then(data),
  createFor: (customerId, body) => client.post('/admin/bookings',body,{params:{customerId}}).then(data),
  profile: () => client.get('/users/me').then(data),
  list: (scope, page = 0) => {
    if (!['owner', 'admin', 'staff'].includes(scope)) return Promise.reject(new Error('Phạm vi quản lý chưa được hỗ trợ.'));
    return client.get('/' + scope + '/bookings', { params: { page, size: 10 } }).then(data);
  },
  detail: (id, scope) => client.get((scope === 'staff' ? '/staff/bookings/' : '/bookings/') + id).then(data),
  complete: (id) => client.put('/bookings/' + id + '/complete').then(data),
  cancel: (id, reason) => client.put('/owner/bookings/' + id + '/cancel', { reason }).then(data),
};

// Use current server profile, not old JWT permission claims, for endpoint/action
// selection. A multi-role Admin must satisfy the Admin contract; no fallback.
export function bookingAccess(profile) {
  // UserResponse roles are bare names (OWNER); JWT authorities use ROLE_OWNER.
  const roles = profile.roles || [];
  const permissions = profile.permissions || [];
  if (roles.includes('ADMIN')) return permissions.includes('MANAGE_BOOKINGS') ? { scope: 'admin', canManage: true } : { denied: true };
  if (roles.includes('OWNER')) return permissions.includes('VIEW_OWNER_BOOKINGS') ? { scope: 'owner', canManage: permissions.includes('MANAGE_BOOKINGS') } : { denied: true };
  return roles.includes('STAFF') && permissions.includes('VIEW_OWNER_BOOKINGS') ? { scope: 'staff', canManage: false } : { denied: true };
}

export const bookingStates = {
  PENDING: { label: 'Đang giữ chỗ', tone: 'warning' },
  EXPIRED: { label: 'Hết hạn', tone: 'neutral' },
  CONFIRMED: { label: 'Đã xác nhận', tone: 'info' },
  COMPLETED: { label: 'Hoàn thành', tone: 'success' },
  CANCELLED: { label: 'Đã hủy', tone: 'destructive' },
};
export const bookingState = (status) => bookingStates[status] || { label: status || 'Không có trạng thái', tone: 'neutral' };
export const bookingMoney = (value) => value == null ? 'Không có dữ liệu' : Number(value).toLocaleString('vi-VN') + 'đ';
export const bookingTimestamp = (value) => value ? value.replace('T', ' ').slice(0, 19) : '—';

// BookingResponse -> view model, only fields actually returned by the DTO.
// No contact/payment/refund/status-history data is inferred.
export function mapManagedBooking(dto) {
  if (!dto || !Number.isSafeInteger(dto.id) || !Array.isArray(dto.details)) throw new Error('BookingResponse không đúng contract.');
  const slots = dto.details.map((slot) => ({
    courtId: slot.courtId, courtName: slot.courtName, timeSlotId: slot.timeSlotId,
    startTime: slot.startTime, endTime: slot.endTime, unitPrice: slot.unitPrice,
  }));
  const starts = slots.map((slot) => Date.parse(dto.bookingDate + 'T' + slot.startTime + '+07:00'));
  const ends = slots.map((slot) => Date.parse(dto.bookingDate + 'T' + slot.endTime + '+07:00'));
  return {
    id: dto.id, code: dto.bookingCode, bookingGroupId: dto.bookingGroupId, userId: dto.userId, date: dto.bookingDate,
    type: dto.bookingType, status: dto.status, subtotal: dto.subtotal, discount: dto.discountAmount,
    total: dto.totalAmount, voucherCode: dto.voucherCode, createdAt: dto.createdAt, expiresAt: dto.expiresAt,
    note: dto.note, slots, startsAt: starts.length ? Math.min(...starts) : NaN, endsAt: ends.length ? Math.max(...ends) : NaN,
    cancelledBy: dto.cancelledBy, cancelledAt: dto.cancelledAt,
    cancellationSource: dto.cancellationSource, cancellationReason: dto.cancellationReason,
  };
}

export function bookingActions(booking, access, now = Date.now()) {
  if (!access.canManage) return { complete: false, cancel: false, explanation: 'Tài khoản chưa có quyền MANAGE_BOOKINGS.' };
  const complete = booking.status === 'CONFIRMED' && Number.isFinite(booking.endsAt) && now >= booking.endsAt;
  if (booking.bookingGroupId) return { complete, cancel: false, explanation: 'Buổi thuộc nhóm đặt sân cố định.' };
  const liveHold = booking.status !== 'PENDING' || (booking.expiresAt && now < Date.parse(booking.expiresAt + '+07:00'));
  const cancel = ['PENDING', 'CONFIRMED'].includes(booking.status) && Number.isFinite(booking.startsAt) && now < booking.startsAt && Boolean(liveHold);
  return {
    complete, cancel,
    explanation: booking.status === 'CONFIRMED'
      ? 'Chỉ hoàn tất sau khi kết thúc slot cuối; server kiểm tra payment COMPLETED. Phía sân chỉ hủy trước giờ chơi.'
      : 'Chỉ hủy PENDING còn hiệu lực trước giờ chơi. Trạng thái kết thúc không có thao tác thay đổi tùy ý.',
  };
}

export function adminBookingError(error) {
  const status = error.response?.status;
  const messages = {
    401: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Không có quyền quản lý booking này hoặc sân không thuộc phạm vi của bạn.',
    404: 'Booking không còn tồn tại hoặc không tìm thấy.',
    409: 'Trạng thái, thời gian hoặc thanh toán không còn đủ điều kiện. Kiểm tra lại dữ liệu từ server.',
  };
  if (messages[status]) return messages[status];
  if (status === 400) return [error.response.data?.message || 'Dữ liệu không hợp lệ.', ...Object.values(error.response.data?.errors || {})].join(' ');
  if (error.code === 'ECONNABORTED') return 'Yêu cầu quá thời gian chờ. Chưa xác định kết quả trên server.';
  if (error.response) return 'Hệ thống chưa xử lý được yêu cầu. Vui lòng kiểm tra lại trạng thái.';
  return error.isAxiosError ? 'Mất kết nối API. Chưa xác định kết quả trên server.' : error.message;
}
