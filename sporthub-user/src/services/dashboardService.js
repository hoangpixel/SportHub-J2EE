import api from '@/config/axiosClient';
export async function getDashboard(range = '7d', signal) {
  const { data } = await api.get('/operations/dashboard', { params: { range }, signal });
  if (
    !data ||
    !Array.isArray(data.daily) ||
    !Array.isArray(data.bookings) ||
    typeof data.today !== 'string'
  )
    throw Error('Dữ liệu tổng quan không hợp lệ.');
  return data;
}
export const dashboardMoney = (value) =>
  value == null
    ? '—'
    : Number(value).toLocaleString('vi-VN', {
        style: 'currency',
        currency: 'VND',
        maximumFractionDigits: 0,
      });
export const dashboardDate = (value) =>
  value ? value.slice(0, 10).split('-').reverse().join('/') : '—';
