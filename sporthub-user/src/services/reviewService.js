import axios from 'axios';
import axiosClient from '@/config/axiosClient';

// Public requests omit bearer tokens. Handle private failures in the Review UI
// so an expired session cannot redirect readers away from public reviews.
const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
const privateConfig = () => ({ headers: { Authorization: `Bearer ${localStorage.getItem('accessToken') || ''}` } });
const data = (response) => response.data;

export const reviewApi = {
  latest: (signal) => client.get('/reviews/public/latest', { signal }).then(data),
  courts: (params, signal) => client.get('/courts', { params, signal }).then(data),
  court: (id) => client.get(`/courts/${id}`).then(data),
  publicReviews: (id, page = 0, size = 10, signal) => client.get(`/courts/${id}/reviews`, { params: { page, size }, signal }).then(data),
  rating: (id, signal) => client.get(`/courts/${id}/rating`, { signal }).then(data),
  profile: () => client.get('/users/me', privateConfig()).then(data),
  booking: (id) => client.get(`/bookings/${id}`, privateConfig()).then(data),
  mine: (page = 0, size = 10) => client.get('/reviews/my', { ...privateConfig(), params: { page, size } }).then(data),
  create: (body) => client.post('/reviews', body, privateConfig()).then(data),
  edit: (id, body) => client.put('/reviews/' + id, body, privateConfig()).then(data),
  venueRating: (id) => client.get('/venues/' + id + '/rating').then(data),
};

export function positiveId(value) {
  return /^[1-9]\d*$/.test(String(value)) && Number.isSafeInteger(Number(value)) ? Number(value) : null;
}

// Include every page and HIDDEN reviews: uniqueness is per booking, regardless
// of court or visibility. A failed request must never become an empty list.
export async function reviewsByBooking() {
  const reviews = new Map();
  let page = 0;
  let result;
  do {
    result = await reviewApi.mine(page++, 100);
    result.content.forEach((review) => reviews.set(String(review.bookingId), review));
  } while (!result.last && page < result.totalPages);
  return reviews;
}

export async function reviewedBookingIds() {
  return new Set((await reviewsByBooking()).keys());
}

export function requireReviewBooking(booking, profile, courtId, reviewedIds) {
  if (String(booking.userId) !== String(profile.id)) throw new Error('Bạn chỉ được đánh giá booking của chính mình.');
  if (booking.status !== 'COMPLETED') throw new Error('Chỉ booking COMPLETED mới được đánh giá.');
  if (!booking.details.some((detail) => String(detail.courtId) === String(courtId))) throw new Error('Sân không thuộc booking này.');
  if (reviewedIds.has(String(booking.id))) throw new Error('Booking này đã được đánh giá, kể cả đánh giá đã ẩn.');
  return booking;
}

export function reviewError(error) {
  const status = error.response?.status;
  const messages = {
    401: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Bạn không có quyền đánh giá hoặc xem dữ liệu này.',
    404: 'Không tìm thấy booking hoặc sân được yêu cầu.',
    409: 'Booking chưa đủ điều kiện hoặc đã được đánh giá. Hãy tải lại trạng thái.',
  };
  if (messages[status]) return messages[status];
  if (status === 400) return [error.response.data?.message || 'Dữ liệu không hợp lệ.', ...Object.values(error.response.data?.errors || {})].join(' ');
  if (error.response) return 'Không tải được dữ liệu từ hệ thống. Vui lòng thử lại.';
  if (error.isAxiosError) return 'Không kết nối được API. Kiểm tra kết nối và thử lại.';
  return error.message || 'Không thể thực hiện yêu cầu.';
}
