import axiosClient from '@/config/axiosClient';

const data = ({ data }) => data;
const group = (id) => '/booking-groups/' + id;
const ownerCourt = (id) => '/owner/courts/' + id;
const requests = '/recurring-booking-requests';
const ownerRequests = '/owner' + requests;

export function recurringCustomerError(error, fallback) {
  const response = error.response;
  if (!response) return 'Kết nối bị gián đoạn. Vui lòng thử lại.';
  const message = typeof response.data?.message === 'string' ? response.data.message : '';
  if (response.status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (response.status === 403) return 'Tài khoản của bạn hiện chưa thể thực hiện thao tác này.';
  if (response.status === 404) return 'Thông tin này không còn khả dụng. Vui lòng tải lại trang.';
  if (message === 'Sân chưa mở đặt cố định' || message === 'Sân chưa hoạt động.')
    return 'Sân này hiện chưa nhận yêu cầu đặt cố định. Bạn có thể chọn sân khác.';
  if (message === 'Ngày bắt đầu không hợp lệ')
    return 'Vui lòng chọn ngày bắt đầu từ hôm nay trở đi.';
  if (message === 'Đề nghị đã hết hạn.')
    return 'Đề nghị đã hết hạn. Bạn có thể liên hệ chủ sân để trao đổi lịch mới.';
  if (message.startsWith('Đề nghị đã thay đổi.'))
    return 'Chủ sân đã cập nhật đề nghị. Hãy bấm Cập nhật để xem lịch và giá mới.';
  if (message.startsWith('Lịch sân, giá hoặc điều kiện đã thay đổi.'))
    return 'Lịch sân hoặc giá đã thay đổi. Vui lòng liên hệ chủ sân để nhận đề nghị mới.';
  if (response.status === 409)
    return 'Yêu cầu hoặc lịch sân đã thay đổi. Vui lòng cập nhật thông tin và kiểm tra lại.';
  return fallback;
}

export const recurringApi = {
  quote: (selection) => axiosClient.post('/booking-groups/quote', selection).then(data),
  submit: (body) => axiosClient.post(requests, body).then(data),
  requests: (owner, page, keyword) =>
    axiosClient
      .get(owner ? ownerRequests : requests + '/my', { params: { page, keyword } })
      .then(data),
  previewOffer: (id, terms) =>
    axiosClient.post(ownerRequests + '/' + id + '/quote', terms).then(data),
  offer: (id, body) => axiosClient.put(ownerRequests + '/' + id + '/offer', body).then(data),
  accept: (id, version) => axiosClient.put(requests + '/' + id + '/accept', { version }).then(data),
  reject: (id, owner, body) =>
    axiosClient.put((owner ? ownerRequests : requests) + '/' + id + '/reject', body).then(data),
  mine: (page, keyword) =>
    axiosClient.get('/booking-groups/my', { params: { page, keyword } }).then(data),
  detail: (id) => axiosClient.get(group(id)).then(data),
  cancel: (id) => axiosClient.put(group(id) + '/cancel').then(data),
  pay: (id) => axiosClient.post('/payments/payos' + group(id), {}, { timeout: 40000 }).then(data),
  payment: (id) => axiosClient.get('/payments/payos' + group(id)).then(data),
  ownerPolicy: (id) => axiosClient.get(ownerCourt(id) + '/recurring-policy').then(data),
  savePolicy: (id, policy) =>
    axiosClient.put(ownerCourt(id) + '/recurring-policy', policy).then(data),
  ownerDetail: (id, groupId) => axiosClient.get(ownerCourt(id) + group(groupId)).then(data),
  owned: (id, page) =>
    axiosClient.get(ownerCourt(id) + '/booking-groups', { params: { page } }).then(data),
  admin: (page) => axiosClient.get('/admin/booking-groups', { params: { page } }).then(data),
  adminDetail: (id) => axiosClient.get('/admin' + group(id)).then(data),
};
