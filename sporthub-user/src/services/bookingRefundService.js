import axiosClient from '@/config/axiosClient';

const path = (id) => '/bookings/' + id + '/refund';
export const bookingRefundApi = {
  get: (id) => axiosClient.get(path(id)).then(({ data }) => data),
  correct: (id, fields) => axiosClient.put(path(id) + '/bank', fields).then(({ data }) => data),
  adminGet: (id) => axiosClient.get('/admin' + path(id)).then(({ data }) => data),
  adminUpdate: (id, action, body) =>
    axiosClient.put('/admin' + path(id) + '/' + action, body).then(({ data }) => data),
  confirm: (id, form) =>
    axiosClient.post('/admin' + path(id) + '/confirm', form, {
      headers: { 'Content-Type': undefined },
    }).then(({ data }) => data),
  async saveBill(id, admin = false) {
    const { data } = await axiosClient.get((admin ? '/admin' : '') + path(id) + '/bill', {
      responseType: 'blob',
    });
    const url = URL.createObjectURL(data);
    const link = document.createElement('a');
    const extension = { 'application/pdf': 'pdf', 'image/png': 'png', 'image/jpeg': 'jpg' }[data.type];
    link.href = url;
    link.download = 'bill-hoan-tien-' + id + '.' + (extension || 'bin');
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  },
};

export const refundLabels = {
  PENDING: 'Chờ hoàn tiền',
  PROCESSING: 'Đang xử lý hoàn tiền',
  NEEDS_DETAILS: 'Cần bổ sung thông tin ngân hàng',
  RECONCILING: 'Chờ đối soát chuyển khoản',
  REFUNDED: 'Đã hoàn tiền',
};
