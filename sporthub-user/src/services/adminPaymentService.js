import axios from 'axios';
import axiosClient from '@/config/axiosClient';

export { paymentSessionToken, subscribePaymentSession } from './payment-session';


const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
const session = (token) => ({ headers: { Authorization: 'Bearer ' + token } });
export const adminPaymentApi = {
  profile: (token) => client.get('/users/me', session(token)).then(({ data }) => data),
  list: (scope, page, token) => {
    if (!['owner', 'admin'].includes(scope))
      return Promise.reject(new Error('Phạm vi thanh toán chưa được hỗ trợ.'));
    return client
      .get('/' + scope + '/payments', { ...session(token), params: { page, size: 10 } })
      .then(({ data }) => data);
  },
  refundQueue: (page, token) => client
    .get('/admin/payments/refund-queue', { ...session(token), params: { page, size: 10 } })
    .then(({ data }) => data),
  reconciliationQueue: (page, token) => client
    .get('/admin/payments/reconciliation-queue', { ...session(token), params: { page, size: 10 } })
    .then(({ data }) => data),
};

export function paymentAccess(profile) {
  const roles = profile.roles || [];
  const permitted = (profile.permissions || []).includes('VIEW_PAYMENTS');
  if (roles.includes('ADMIN')) return permitted
    ? { scope: 'admin', ...((profile.permissions || []).includes('REFUND_PAYMENT') && { canRefund: true }) }
    : { denied: true };
  if (roles.includes('OWNER')) return permitted ? { scope: 'owner' } : { denied: true };
  return roles.includes('STAFF') ? { unsupported: true } : { denied: true };
}

export const paymentStates = {
  COMPLETED: { label: 'Đã thanh toán', tone: 'success' },
  REFUNDED: { label: 'Đã hoàn toàn phần', tone: 'success' },
  PARTIALLY_REFUNDED: { label: 'Đã hoàn một phần', tone: 'success' },
  PENDING: { label: 'Đang chờ', tone: 'info' },
  FAILED: { label: 'Thất bại', tone: 'neutral' },
};
export const paymentState = (status) => paymentStates[status] || { label: status, tone: 'neutral' };
export const paymentMethods = {
  CASH: 'Tiền mặt',
  BANK_TRANSFER: 'Chuyển khoản',
  MOMO: 'MoMo',
  VNPAY: 'VNPay',
};
export const paymentTimestamp = (value) => (value ? value.replace('T', ' ').slice(0, 19) : '—');
export const paymentMoney = (cents) =>
  (cents / 100).toLocaleString('vi-VN', { maximumFractionDigits: 2 }) + 'đ';

function cents(value) {
  if (!/^\d+(\.\d{1,2})?$/.test(String(value)))
    throw new Error('Số tiền trong PaymentResponse không hợp lệ.');
  const [whole, fraction = ''] = String(value).split('.');
  const result = Number(whole) * 100 + Number(fraction.padEnd(2, '0'));
  if (!Number.isSafeInteger(result)) throw new Error('Số tiền vượt giới hạn hiển thị an toàn.');
  return result;
}

export function mapManagedPayment(dto) {
  const validId = (id) => Number.isSafeInteger(id) && id > 0;
  const validTarget =
    (validId(dto?.bookingId) && dto?.bookingGroupId == null) ||
    (validId(dto?.bookingGroupId) && dto?.bookingId == null);
  if (
    !dto ||
    !validId(dto.id) ||
    !validTarget ||
    typeof dto.status !== 'string' ||
    typeof dto.paymentMethod !== 'string' ||
    typeof dto.mock !== 'boolean'
  ) {
    throw new Error('PaymentResponse không đúng contract.');
  }
  const amount = cents(dto.amount),
    refunded = cents(dto.refundedAmount),
    net = cents(dto.netAmount);
  if (refunded > amount || net !== amount - refunded)
    throw new Error('Tiền gốc, tiền hoàn và tiền ròng từ API không nhất quán.');
  return {
    id: dto.id,
    bookingId: dto.bookingId,
    ...(dto.bookingGroupId == null ? {} : { bookingGroupId: dto.bookingGroupId }),
    method: dto.paymentMethod,
    transactionCode: dto.transactionCode,
    status: dto.status,
    amount,
    refunded,
    net,
    paidAt: dto.paidAt,
    mock: dto.mock,
    refundedAt: dto.refundedAt,
    refundTransactionCode: dto.refundTransactionCode,
    orderCode: dto.orderCode,
    reconciliationReason: dto.reconciliationReason,
    received: dto.receivedAmount == null ? null : cents(dto.receivedAmount),
    refundRequested: dto.refundRequestedAmount == null ? null : cents(dto.refundRequestedAmount),
  };
}

export function mapPaymentPage(dto) {
  if (
    !Array.isArray(dto?.content) ||
    !Number.isSafeInteger(dto.number) ||
    dto.number < 0 ||
    !Number.isSafeInteger(dto.totalPages) ||
    dto.totalPages < 0 ||
    !Number.isSafeInteger(dto.totalElements) ||
    dto.totalElements < 0 ||
    typeof dto.last !== 'boolean'
  ) {
    throw new Error('Dữ liệu phân trang Payment không đúng contract.');
  }
  return { ...dto, rows: dto.content.map(mapManagedPayment) };
}

export function paymentTotals(rows) {

  return rows
    .filter((row) => ['COMPLETED', 'PARTIALLY_REFUNDED', 'REFUNDED'].includes(row.status))
    .reduce(
      (total, row) => ({
        amount: total.amount + row.amount,
        refunded: total.refunded + row.refunded,
        net: total.net + row.net,
        count: total.count + 1,
      }),
      { amount: 0, refunded: 0, net: 0, count: 0 },
    );
}

export function paymentError(error) {
  const status = error.response?.status;
  const messages = {
    400: 'Tham số thanh toán không hợp lệ. Hãy tải lại trang dữ liệu.',
    401: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Không có quyền xem thanh toán trong phạm vi này.',
    404: 'Không tìm thấy dữ liệu thanh toán yêu cầu.',
    409: 'Dữ liệu thanh toán đã thay đổi hoặc có xung đột. Hãy tải lại.',
  };
  if (messages[status]) return messages[status];
  if (error.code === 'ECONNABORTED') return 'Yêu cầu quá thời gian chờ. Hãy thử tải lại dữ liệu.';
  if (error.response) return 'Hệ thống chưa tải được thanh toán. Vui lòng thử lại sau.';
  return error.isAxiosError ? 'Mất kết nối API. Vui lòng kiểm tra mạng và tải lại.' : error.message;
}
