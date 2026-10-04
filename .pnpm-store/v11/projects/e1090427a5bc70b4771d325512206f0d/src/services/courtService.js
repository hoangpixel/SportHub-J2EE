import axiosClient from '@/config/axiosClient';

export const getCourts = (params, signal) => axiosClient.get('/courts', { params, signal });
export const getCourtById = (id, signal) => axiosClient.get(`/courts/${id}`, { signal });
export const createCourt = (data) => axiosClient.post('/owner/courts', data);
export const updateCourt = (id, data) => axiosClient.put(`/owner/courts/${id}`, data);
export const deleteCourt = (id) => axiosClient.delete(`/owner/courts/${id}`);

export const courtError = (error) => {
  if (error.response?.status === 403) return 'Bạn không có quyền quản lý sân này.';
  if (error.response?.status === 404) return 'Không tìm thấy sân.';
  const fieldErrors = error.response?.data?.errors;
  if (fieldErrors && typeof fieldErrors === 'object') {
    const messages = Object.values(fieldErrors).filter((message) => typeof message === 'string');
    if (messages.length) return messages.join(' ');
  }
  return error.response?.data?.message || 'Không thể kết nối API. Vui lòng thử lại.';
};
