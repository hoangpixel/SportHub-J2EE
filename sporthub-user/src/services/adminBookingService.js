import axios from 'axios';
import axiosClient from '@/config/axiosClient';
import { formatVietnamTimestamp } from './vietnam-time';


const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
client.interceptors.request.use((config) => {
  const token = localStorage.getItem('accessToken');
  if (token) config.headers.Authorization = 'Bearer ' + token;
  return config;
});
const data = ({ data }) => data;
export const adminBookingApi = {
  customers: (search) =>
    client.get('/admin/bookings/create-options', { params: { search } }).then(data),
  quoteFor: (customerId, body) =>
    client.post('/admin/bookings/quote', body, { params: { customerId } }).then(data),
  createFor: (customerId, body) =>
    client.post('/admin/bookings', body, { params: { customerId } }).then(data),
  profile: () => client.get('/users/me').then(data),
  list: (scope, page = 0) => {
    if (!['owner', 'admin', 'staff'].includes(scope))
      return Promise.reject(new Error('Phạm vi quản lý chưa được hỗ trợ.'));
    return client.get('/' + scope + '/bookings', { params: { page, size: 10 } }).then(data);
  },
  detail: (id, scope) =>
    client.get((scope === 'staff' ? '/staff/bookings/' : '/bookings/') + id).then(data),
  complete: (id) => client.put('/bookings/' + id + '/complete').then(data),
  cancel: (id, reason) => client.put('/owner/bookings/' + id + '/cancel', { reason }).then(data),
};



export function bookingAccess(profile) {

  const roles = profile.roles || [];
  const permissions = profile.permissions || [];
  if (roles.includes('ADMIN'))
    return permissions.includes('MANAGE_BOOKINGS')
      ? { scope: 'admin', canManage: true }
      : { denied: true };
  if (roles.includes('OWNER'))
    return permissions.includes('VIEW_OWNER_BOOKINGS')
      ? { scope: 'owner', canManage: permissions.includes('MANAGE_BOOKINGS') }
      : { denied: true };
  return roles.includes('STAFF') && permissions.includes('VIEW_OWNER_BOOKINGS')
    ? { scope: 'staff', canManage: false }
    : { denied: true };
}

export const bookingStates = {
  PENDING: { label: 'Đang giữ chỗ', tone: 'warning' },
  EXPIRED: { label: 'Hết hạn', tone: 'neutral' },
  CONFIRMED: { label: 'Đã xác nhận', tone: 'info' },
  COMPLETED: { label: 'Hoàn thành', tone: 'success' },
  CANCELLED: { label: 'Đã hủy', tone: 'destructive' },
};
export const bookingState = (status) =>
  bookingStates[status] || { label: status || 'Không có trạng thái', tone: 'neutral' };
export const bookingMoney = (value) =>
  value == null ? 'Không có dữ liệu' : Number(value).toLocaleString('vi-VN') + 'đ';
export const bookingTimestamp = (value) => {
  if (!value) return '—';
  const wallTime = /(?:Z|[+-]\d{2}:\d{2})$/i.test(value) ? value : value + '+07:00';
  return formatVietnamTimestamp(wallTime);
};



export function mapManagedBooking(dto) {
  if (!dto || !Number.isSafeInteger(dto.id) || !Array.isArray(dto.details))
    throw new Error('BookingResponse không đúng contract.');
  const slots = dto.details.map((slot) => ({
    courtId: slot.courtId,
    courtName: slot.courtName,
    timeSlotId: slot.timeSlotId,
    startTime: slot.startTime,
    endTime: slot.endTime,
    unitPrice: slot.unitPrice,
  }));
  const starts = slots.map((slot) => Date.parse(dto.bookingDate + 'T' + slot.startTime + '+07:00'));
  const ends = slots.map((slot) => Date.parse(dto.bookingDate + 'T' + slot.endTime + '+07:00'));
  return {
    id: dto.id,
    code: dto.bookingCode,
    bookingGroupId: dto.bookingGroupId,
    userId: dto.userId,
    date: dto.bookingDate,
    type: dto.bookingType,
    status: dto.status,
    subtotal: dto.subtotal,
    discount: dto.discountAmount,
    total: dto.totalAmount,
    voucherCode: dto.voucherCode,
    createdAt: dto.createdAt,
    expiresAt: dto.expiresAt,
    note: dto.note,
    slots,
    startsAt: starts.length ? Math.min(...starts) : NaN,
    endsAt: ends.length ? Math.max(...ends) : NaN,
    cancelledBy: dto.cancelledBy,
    cancelledAt: dto.cancelledAt,
    cancellationSource: dto.cancellationSource,
    cancellationReason: dto.cancellationReason,
    refundStatus: dto.refundStatus,
  };
}

export function bookingActions(booking, access, now = Date.now()) {
  if (!access.canManage)
    return {
      complete: false,
      cancel: false,
      explanation: 'Tài khoản của bạn chỉ có quyền xem lượt đặt này.',
    };
  const complete =
    booking.status === 'CONFIRMED' && Number.isFinite(booking.endsAt) && now >= booking.endsAt;
  const explanation =
    booking.status === 'CONFIRMED' && Number.isFinite(booking.endsAt) && now < booking.endsAt
      ? 'Chưa thể hoàn tất đặt sân. Vui lòng chờ đến khi khung giờ cuối kết thúc.'
      : '';
  if (booking.bookingGroupId)
    return { complete, cancel: false, explanation: [explanation, 'Buổi này thuộc nhóm đặt sân cố định.'].filter(Boolean).join(' ') };
  const liveHold =
    booking.status !== 'PENDING' ||
    (booking.expiresAt && now < Date.parse(booking.expiresAt + '+07:00'));
  const cancel =
    ['PENDING', 'CONFIRMED'].includes(booking.status) &&
    Number.isFinite(booking.startsAt) &&
    now < booking.startsAt &&
    Boolean(liveHold);
  return {
    complete,
    cancel,
    explanation,
  };
}

export function adminBookingError(error) {
  const status = error.response?.status;
  const messages = {
    401: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Bạn không có quyền quản lý lượt đặt này hoặc sân nằm ngoài phạm vi phụ trách.',
    404: 'Không tìm thấy lượt đặt sân.',
    409: 'Lượt đặt hiện không đủ điều kiện thực hiện thao tác. Vui lòng kiểm tra lại trạng thái.',
  };
  if (messages[status]) return messages[status];
  if (status === 400)
    return [
      error.response.data?.message || 'Dữ liệu không hợp lệ.',
      ...Object.values(error.response.data?.errors || {}),
    ].join(' ');
  if (error.code === 'ECONNABORTED')
    return 'Hệ thống phản hồi chậm. Chưa xác nhận được kết quả.';
  if (error.response) return 'Hệ thống chưa xử lý được yêu cầu. Vui lòng kiểm tra lại trạng thái.';
  return error.isAxiosError ? 'Mất kết nối. Chưa xác nhận được kết quả.' : 'Không thể tải thông tin lượt đặt.';
}
