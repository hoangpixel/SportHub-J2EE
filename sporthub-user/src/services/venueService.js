import axiosClient from '@/config/axiosClient';
import { fetchVenueMapPages, lookupVenueAddress } from './venue-map-api.mjs';

export const getVenues = (params, signal) => axiosClient.get('/venues', { params, signal });
export const getVenueMapData = (params, signal) => fetchVenueMapPages(getVenues, { status: 'ACTIVE', sortBy: 'id', direction: 'asc', ...params }, signal);
export const geocodeVenueAddress = (address, options) => lookupVenueAddress(axiosClient.post.bind(axiosClient), address, options);
export const getManagedVenueMapData = async (roles, signal) => {
  if (roles.includes('ADMIN')) return getVenueMapData({}, signal);
  if (roles.includes('OWNER')) return fetchVenueMapPages((params, requestSignal) =>
    axiosClient.get('/owner/venues', { params, signal: requestSignal }), {}, signal);
  const { data } = await axiosClient.get('/staff/venues', { signal });
  if (!Array.isArray(data)) throw new Error('Dữ liệu cơ sở được phân công không hợp lệ.');
  return Promise.all(data.map(venue => getVenue(venue.id, signal).then(response => response.data)));
};
export const getVenue = (id, signal) => axiosClient.get(`/venues/${id}`, { signal });
export const getVenueCourts = (venueId, page, signal) =>
  axiosClient.get('/courts', { params: { venueId, page, size: 10 }, signal });
export const createVenue = (data) => axiosClient.post('/owner/venues', data);
export const updateVenue = (id, data) => axiosClient.put(`/owner/venues/${id}`, data);
export const deleteVenue = (id) => axiosClient.delete(`/owner/venues/${id}`);
export const setVenueStatus = (id, status) => axiosClient.put(`/owner/venues/${id}/status`, { status });

export const findVenuePeople = (role, keyword = '', signal) =>
  axiosClient.get('/venue-people', { params: { role, keyword }, signal });
export const getVenueStaff = (id, signal) => axiosClient.get(`/owner/venues/${id}/staff`, { signal });
export const assignVenueStaff = (id, userId, signal) => axiosClient.put(`/owner/venues/${id}/staff/${userId}`, null, { signal });
export const revokeVenueStaff = (id, userId, signal) => axiosClient.delete(`/owner/venues/${id}/staff/${userId}`, { signal });
export const getOperationalCourts = (params, signal) => axiosClient.get('/operations/courts', { params, signal });
export const setOperationalStatus = (id, status, signal) => axiosClient.put(`/operations/courts/${id}/status`, { status }, { signal });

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
