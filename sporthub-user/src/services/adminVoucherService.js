import { parseVietnamWallTime } from '@/services/vietnam-time';
import axios from 'axios';
import axiosClient from '@/config/axiosClient';
export const voucherToken = () => localStorage.getItem('accessToken');
export function subscribeVoucherSession(listener) {
  window.addEventListener('storage', listener);
  window.addEventListener('focus', listener);
  const timer = setInterval(listener, 500);
  return () => {
    clearInterval(timer);
    window.removeEventListener('storage', listener);
    window.removeEventListener('focus', listener);
  };
}
const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
const session = (token) => ({ headers: { Authorization: 'Bearer ' + token } });
export const voucherAdminApi = {
  profile: (token) => client.get('/users/me', session(token)).then((r) => r.data),
  list: (page, token, size = 10, filters = {}) =>
    client
      .get('/admin/vouchers', { ...session(token), params: { page, size, ...filters } })
      .then((r) => r.data),
  detail: (id, token) => client.get('/admin/vouchers/' + id, session(token)).then((r) => r.data),
  update: (id, body, token) =>
    client.put('/admin/vouchers/' + id, body, session(token)).then((r) => r.data),
  create: (body, token) => client.post('/admin/vouchers', body, session(token)).then((r) => r.data),
  status: (id, status, token) =>
    client
      .put('/admin/vouchers/' + id + '/status', null, { ...session(token), params: { status } })
      .then((r) => r.data),
  usages: (id, page, token) =>
    client
      .get('/admin/vouchers/' + id + '/usages', { ...session(token), params: { page, size: 10 } })
      .then((r) => r.data),
};
export function voucherPage(dto) {
  if (
    !Array.isArray(dto?.content) ||
    !Number.isInteger(dto.number) ||
    !Number.isInteger(dto.totalPages) ||
    !Number.isInteger(dto.totalElements) ||
    typeof dto.last !== 'boolean' ||
    dto.content.some(
      (v) =>
        !Number.isSafeInteger(v.id) ||
        !v.code ||
        !['FIXED', 'PERCENTAGE'].includes(v.discountType) ||
        !['ACTIVE', 'INACTIVE'].includes(v.status),
    )
  )
    throw new Error('VoucherResponse/Page không đúng contract.');
  return dto;
}
export async function findVoucher(code, token) {
  for (let page = 0; ; page++) {
    if (token !== voucherToken()) throw new Error('Phiên đã thay đổi.');
    const result = voucherPage(await voucherAdminApi.list(page, token, 100, { keyword: code }));
    const found = result.content.find((v) => v.code === code);
    if (found) return found;
    if (result.last || page + 1 >= result.totalPages) return null;
  }
}
export function voucherBody(form) {
  const code = form.code.trim().toUpperCase();
  if (!/^[A-Z0-9_-]{3,50}$/.test(code)) throw new Error('Mã gồm 3–50 chữ cái, số, _ hoặc -.');
  const decimal = (value, minimum, optional = false) => {
    if (optional && value === '') return null;
    if (!/^\d{1,10}(\.\d{1,2})?$/.test(value) || Number(value) < minimum)
      throw new Error('Số tiền phải hợp lệ, tối đa 10 chữ số nguyên và 2 chữ số thập phân.');
    return value;
  };
  const discountValue = decimal(form.discountValue, 0.01);
  if (form.discountType === 'PERCENTAGE' && Number(discountValue) > 100)
    throw new Error('Phần trăm giảm tối đa 100.');
  const integer = (value, optional = false) => {
    if (optional && value === '') return null;
    if (!/^[1-9]\d*$/.test(value) || Number(value) > 2147483647)
      throw new Error('Quota phải là số nguyên dương trong giới hạn Integer.');
    return Number(value);
  };
  if (!form.startAt || !form.endAt || form.startAt >= form.endAt)
    throw new Error('Thời gian bắt đầu phải trước kết thúc.');
  return {
    code,
    name: form.name.trim(),
    description: form.description.trim(),
    discountType: form.discountType,
    discountValue,
    minOrderAmount: decimal(form.minOrderAmount, 0),
    maxDiscountAmount: decimal(form.maxDiscountAmount, 0.01, true),
    startAt: form.startAt,
    endAt: form.endAt,
    usageLimit: integer(form.usageLimit, true),
    perUserLimit: integer(form.perUserLimit),
  };
}
export function voucherError(error) {
  const messages = {
    400: 'Dữ liệu voucher không hợp lệ.',
    401: 'Phiên đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Cần quyền MANAGE_VOUCHERS để quản lý voucher.',
    404: 'Không tìm thấy voucher.',
    409: 'Mã đã tồn tại hoặc dữ liệu có xung đột. Hãy kiểm tra lại.',
  };
  return (
    messages[error.response?.status] ||
    (error.code === 'ECONNABORTED'
      ? 'Yêu cầu quá thời gian chờ.'
      : error.response
        ? 'Lỗi hệ thống khi xử lý voucher.'
        : error.isAxiosError
          ? 'Mất kết nối API.'
          : error.message)
  );
}
export const usageLabels = {
  RESERVED: 'Đang giữ lượt',
  CONSUMED: 'Đã tiêu thụ',
  RELEASED: 'Đã nhả lượt',
  INCONSISTENT: 'Dữ liệu cần kiểm tra',
};

export function voucherForm(voucher) {
  if (!/^[a-f0-9]{64}$/.test(voucher?.revision || ''))
    throw new Error('Không đọc được phiên bản voucher. Hãy tải lại.');
  const form = { id: voucher.id, expectedRevision: voucher.revision };
  for (const key of [
    'code',
    'name',
    'description',
    'discountType',
    'discountValue',
    'minOrderAmount',
    'maxDiscountAmount',
    'startAt',
    'endAt',
    'usageLimit',
    'perUserLimit',
  ])
    form[key] = voucher[key] == null ? '' : String(voucher[key]);
  return form;
}
export function voucherMatches(saved, body) {
  if (!saved) return false;
  return Object.entries(body)
    .filter(([key]) => key !== 'expectedRevision')
    .every(([key, value]) => {
      if (
        [
          'discountValue',
          'minOrderAmount',
          'maxDiscountAmount',
          'usageLimit',
          'perUserLimit',
        ].includes(key)
      )
        return value == null
          ? saved[key] == null
          : saved[key] != null && Number(saved[key]) === Number(value);
      if (key.endsWith('At')) return parseVietnamWallTime(saved[key]) === parseVietnamWallTime(value);
      return String(saved[key] ?? '') === String(value ?? '');
    });
}
