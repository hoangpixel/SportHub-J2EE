import axiosClient from '@/config/axiosClient';

export const getCourts = (params, signal) => axiosClient.get('/courts', { params, signal });
export const getCourtById = (id, signal) => axiosClient.get(`/courts/${id}`, { signal });
export const createCourt = (data) => axiosClient.post('/owner/courts', data);
export const updateCourt = (id, data) => axiosClient.put(`/owner/courts/${id}`, data);
export const deleteCourt = (id) => axiosClient.delete(`/owner/courts/${id}`);
export const getOwnerCourts = (params, signal) =>
  axiosClient.get('/owner/courts', { params, signal });
export const getCourtSchedule = (id, signal) =>
  axiosClient.get(`/courts/${id}/schedule`, { signal });
export const getCourtPrices = (id, signal) => axiosClient.get(`/courts/${id}/prices`, { signal });
export const getCourtAvailability = (id, date, signal) =>
  axiosClient.get(`/courts/${id}/availability`, { params: { date }, signal });
export const reserveCourt = (id, data) => axiosClient.post(`/courts/${id}/reservations`, data);
export const reserveOperationsCourt = (id, data) =>
  axiosClient.post(`/operations/courts/${id}/reservations`, data);
export const getTimeSlots = (signal) => axiosClient.get('/time-slots', { signal });
export const setCourtSchedule = (id, data) => axiosClient.put(`/owner/courts/${id}/schedule`, data);
export const setCourtPrices = (id, data) => axiosClient.put(`/owner/courts/${id}/prices`, data);
export const setCourtStatus = (id, status) =>
  axiosClient.put(`/owner/courts/${id}/status`, { status });
export const getCourtCatalog = (params, signal) =>
  axiosClient.get('/courts/catalog', { params, signal });
export const generateCourtPrices = (id, data) =>
  axiosClient.post(`/owner/courts/${id}/auto-generate-prices`, data);
export const getManagedTimeSlots = (signal) => axiosClient.get('/owner/time-slots', { signal });
export const createTimeSlot = (data) => axiosClient.post('/owner/time-slots', data);
export const updateTimeSlot = (id, data) => axiosClient.put(`/owner/time-slots/${id}`, data);
export const deactivateTimeSlot = (id) => axiosClient.delete(`/owner/time-slots/${id}`);
export const generateStandardTimeSlots = () =>
  axiosClient.post('/owner/time-slots/generate-standards');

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
