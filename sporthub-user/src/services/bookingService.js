import { inactiveSportError, inactiveSportMessage } from './sport-selection';
import axiosClient from '@/config/axiosClient';

export const bookingApi = {
  venues: (params) => axiosClient.get('/venues', { params }).then(({ data }) => data),
  courts: (params) => axiosClient.get('/courts', { params }).then(({ data }) => data),
  court: (id) => axiosClient.get('/courts/' + id).then(({ data }) => data),
  venue: (id) => axiosClient.get('/venues/' + id).then(({ data }) => data),
  availability: (id, date) =>
    axiosClient
      .get('/courts/' + id + '/availability', { params: { date } })
      .then(({ data }) => data),
  profile: () => axiosClient.get('/users/me').then(({ data }) => data),
  quote: (code, amount) =>
    axiosClient.get('/vouchers/validate', { params: { code, amount } }).then(({ data }) => data),
  bookingQuote: (body) => axiosClient.post('/bookings/quote', body).then(({ data }) => data),
  create: (body) => axiosClient.post('/bookings', body).then(({ data }) => data),
  get: (id) => axiosClient.get('/bookings/' + id).then(({ data }) => data),
  mine: (page = 0, { singleOnly } = {}) =>
    axiosClient
      .get('/bookings/my', { params: { page, size: 10, singleOnly } })
      .then(({ data }) => data),
  pay: (bookingId) =>
    axiosClient
      .post('/payments/payos/bookings/' + bookingId, {}, { timeout: 40000 })
      .then(({ data }) => data),
  payment: (bookingId) =>
    axiosClient.get('/payments/payos/bookings/' + bookingId).then(({ data }) => data),
  paymentStatus: () => axiosClient.get('/payments/payos/status').then(({ data }) => data),
  cancellationQuote: (id) =>
    axiosClient.get('/bookings/' + id + '/cancellation-quote').then(({ data }) => data),
  cancel: (id, expectedRefundAmount, details) =>
    axiosClient
      .put('/bookings/' + id + '/cancel', { expectedRefundAmount, ...details }, { timeout: 20000 })
      .then(({ data }) => data),
};

export const money = (value) => Number(value || 0).toLocaleString('vi-VN') + 'đ';
export const apiError = (error) =>
  inactiveSportError(error)
    ? inactiveSportMessage
    : error.response?.data?.message || 'Không kết nối được API. Kiểm tra backend và thử lại.';
export const bookingDateToday = () =>
  new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Ho_Chi_Minh',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(new Date());

export function readBookingDraft() {
  try {
    return JSON.parse(sessionStorage.getItem('bookingDraft') || 'null');
  } catch {
    return null;
  }
}
