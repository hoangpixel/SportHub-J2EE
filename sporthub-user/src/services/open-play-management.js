import api from '@/config/axiosClient';
const base = '/operations/open-play';
export const openPlayManagement = {
  list: (params, signal) => api.get(base, { params, signal }).then((r) => r.data),
  courts: (signal) => api.get(base + '/courts', { signal }).then((r) => r.data),
  detail: (id, signal) => api.get(`${base}/${id}`, { signal }).then((r) => r.data),
  participants: (id, signal) =>
    api.get(`${base}/${id}/participants`, { signal }).then((r) => r.data),
  guests: (id, signal) => api.get(`${base}/${id}/guests`, { signal }).then((r) => r.data),
  addGuest: (id, input) => api.post(`${base}/${id}/guests`, input).then((r) => r.data),
  removeGuest: (id, guestId, reason) =>
    api.post(`${base}/${id}/guests/${guestId}/remove`, { reason }).then((r) => r.data),
  close: (id, reason) => api.post(`${base}/${id}/close`, { reason }).then((r) => r.data),
};
export const openPlayStates = {
  OPEN: ['Đang nhận người', 'success'],
  FULL: ['Đã đủ', 'info'],
  EXPIRED: ['Hết hạn đăng ký', 'warning'],
  ENDED: ['Đã kết thúc', 'neutral'],
  CLOSED: ['Đã đóng', 'destructive'],
  CANCELLED: ['Booking đã hủy', 'destructive'],
  UNAVAILABLE: ['Booking hết hiệu lực', 'warning'],
};
