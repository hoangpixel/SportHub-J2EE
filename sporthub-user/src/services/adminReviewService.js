import axios from 'axios';
import axiosClient from '@/config/axiosClient';

export const reviewSessionToken = () => localStorage.getItem('accessToken');
export function subscribeReviewSession(listener) {
  window.addEventListener('storage', listener);
  window.addEventListener('focus', listener);
  const timer = setInterval(listener, 500);
  return () => { window.removeEventListener('storage', listener); window.removeEventListener('focus', listener); clearInterval(timer); };
}

// Keep moderation errors on this page, including ambiguous mutation outcomes.
const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
const session = (token) => ({ headers: { Authorization: 'Bearer ' + token } });
export const adminReviewApi = {
  profile: (token) => client.get('/users/me', session(token)).then(({ data }) => data),
  list: (scope, page, token, size = 10, { venueId, signal } = {}) => {
    if (!['owner', 'admin'].includes(scope)) return Promise.reject(new Error('Phạm vi Review chưa được hỗ trợ.'));
    return client.get('/' + scope + '/reviews', { ...session(token), params: { page, size, venueId }, signal }).then(({ data }) => data);
  },
  status: (scope, id, status, token) => {
    if (!['owner', 'admin'].includes(scope)) return Promise.reject(new Error('Phạm vi Review chưa được hỗ trợ.'));
    return client.put('/' + scope + '/reviews/' + id + '/status', { status }, session(token)).then(({ data }) => data);
  },
};

export function reviewManagementAccess(profile) {
  const roles = profile.roles || [], permissions = profile.permissions || [];
  if (roles.includes('ADMIN')) return permissions.includes('MODERATE_REVIEWS') ? { scope: 'admin', canModerate: true } : { denied: true };
  if (roles.includes('OWNER')) return permissions.includes('VIEW_OWNER_DASHBOARD') ? { scope: 'owner', canModerate: permissions.includes('MODERATE_REVIEWS') } : { denied: true };
  return roles.includes('STAFF') ? { unsupported: true } : { denied: true };
}

export function mapManagedReview(dto) {
  if (!dto || !['id', 'bookingId', 'courtId', 'userId'].every((key) => Number.isSafeInteger(dto[key]) && dto[key] > 0) ||
      !Number.isInteger(dto.rating) || dto.rating < 1 || dto.rating > 5 || !['VISIBLE', 'HIDDEN'].includes(dto.status) ||
      typeof dto.username !== 'string' || typeof dto.createdAt !== 'string' ||
      (dto.comment != null && typeof dto.comment !== 'string') || (dto.updatedAt != null && typeof dto.updatedAt !== 'string')) {
    throw new Error('ManagedReviewResponse không đúng contract.');
  }
  return { id: dto.id, bookingId: dto.bookingId, courtId: dto.courtId, userId: dto.userId, username: dto.username,
    rating: dto.rating, comment: dto.comment, status: dto.status, createdAt: dto.createdAt, updatedAt: dto.updatedAt,
    venueId: dto.venueId, venueName: dto.venueName, courtName: dto.courtName, bookingCode: dto.bookingCode };
}

export function mapReviewPage(dto) {
  if (!Array.isArray(dto?.content) || !Number.isSafeInteger(dto.number) || dto.number < 0 ||
      !Number.isSafeInteger(dto.totalPages) || dto.totalPages < 0 || !Number.isSafeInteger(dto.totalElements) || dto.totalElements < 0 || typeof dto.last !== 'boolean') {
    throw new Error('Dữ liệu phân trang Review không đúng contract.');
  }
  return { ...dto, rows: dto.content.map(mapManagedReview) };
}

// There is no managed detail endpoint. A row may move to another page while
// moderation is in flight, so verify it across the current authorized list.
export async function readBackReview(scope, id, token, currentPage) {
  const existing = currentPage.rows.find((row) => row.id === id);
  if (existing) return existing;
  for (let page = 0; ; page++) {
    if (token !== reviewSessionToken()) throw new Error('Phiên đăng nhập đã thay đổi.');
    const result = mapReviewPage(await adminReviewApi.list(scope, page, token, 100));
    const review = result.rows.find((row) => row.id === id);
    if (review) return review;
    if (result.last || page + 1 >= result.totalPages) return null;
  }
}

export const reviewTimestamp = (value) => value ? value.replace('T', ' ').slice(0, 19) : '—';
export function managementReviewError(error) {
  const messages = {
    400: 'Tham số hoặc trạng thái Review không hợp lệ. Hãy tải lại dữ liệu.',
    401: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Không có quyền xem hoặc kiểm duyệt đánh giá trong phạm vi này.',
    404: 'Không tìm thấy đánh giá. Hãy tải lại dữ liệu.',
    409: 'Đánh giá đã thay đổi hoặc có xung đột. Hãy tải lại trước khi thao tác.',
  };
  if (messages[error.response?.status]) return messages[error.response.status];
  if (error.code === 'ECONNABORTED') return 'Yêu cầu quá thời gian chờ.';
  if (error.response) return 'Hệ thống chưa xử lý được yêu cầu Review. Vui lòng tải lại sau.';
  return error.isAxiosError ? 'Mất kết nối API. Vui lòng kiểm tra mạng.' : error.message;
}
