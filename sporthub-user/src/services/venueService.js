import axiosClient from '@/config/axiosClient';

export const getVenues = (params, signal) => axiosClient.get('/venues', { params, signal });
export const getVenue = (id, signal) => axiosClient.get(`/venues/${id}`, { signal });
export const getVenueCourts = (venueId, page, signal) =>
  axiosClient.get('/courts', { params: { venueId, page, size: 10 }, signal });
export const createVenue = (data) => axiosClient.post('/owner/venues', data);
export const updateVenue = (id, data) => axiosClient.put(`/owner/venues/${id}`, data);
export const deleteVenue = (id) => axiosClient.delete(`/owner/venues/${id}`);

export const uploadVenueImage = (file) => {
  const data = new FormData();
  data.append('file', file);
  return axiosClient.post('/owner/venues/images', data, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
};

export const venueError = (error) => {
  if (error.response?.status === 403) return 'Bạn không có quyền quản lý cơ sở này.';
  if (error.response?.status === 404) return 'Không tìm thấy cơ sở.';
  const fieldErrors = error.response?.data?.errors;
  if (fieldErrors && typeof fieldErrors === 'object') {
    const messages = Object.values(fieldErrors).filter((message) => typeof message === 'string');
    if (messages.length) return messages.join(' ');
  }
  return error.response?.data?.message || 'Không thể kết nối API. Vui lòng thử lại.';
};
