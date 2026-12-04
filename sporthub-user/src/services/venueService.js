import axiosClient from '@/config/axiosClient';
import { hasRole } from './authz';
import { fetchVenueMapPages, lookupVenueAddress } from './venue-map-api.mjs';

export const getVenues = (params, signal) => axiosClient.get('/venues', { params, signal });
const managementVenuesPath = () => {
  if (hasRole(['ROLE_ADMIN'])) return '/venues';
  if (hasRole(['ROLE_OWNER'])) return '/owner/venues';
  return '/staff/venues';
};
export const getManagementVenues = (params, signal) => {
  const path = managementVenuesPath();
  return axiosClient.get(path === '/staff/venues' ? path + '/management' : path, {
    params,
    signal,
  });
};
export const getVenueMapData = (params, signal) =>
  fetchVenueMapPages(
    getVenues,
    { status: 'ACTIVE', sortBy: 'id', direction: 'asc', ...params },
    signal,
  );
export const geocodeVenueAddress = (address, options) =>
  lookupVenueAddress(axiosClient.post.bind(axiosClient), address, options);
export const getManagedVenueMapData = async (roles, signal) => {
  if (roles.includes('ADMIN')) return getVenueMapData({}, signal);
  if (roles.includes('OWNER'))
    return fetchVenueMapPages(
      (params, requestSignal) =>
        axiosClient.get('/owner/venues', { params, signal: requestSignal }),
      {},
      signal,
    );
  const { data } = await axiosClient.get('/staff/venues', { signal });
  if (!Array.isArray(data)) throw new Error('Dữ liệu cơ sở được phân công không hợp lệ.');
  return Promise.all(
    data.map((venue) => getVenue(venue.id, signal).then((response) => response.data)),
  );
};
export const getVenue = (id, signal) => axiosClient.get(`/venues/${id}`, { signal });
export const getManagementVenue = (id, signal) =>
  axiosClient.get(`${managementVenuesPath()}/${id}`, { signal });
export const getManagementVenueCourts = (venueId, page, signal, filters = {}) =>
  axiosClient.get(
    hasRole(['ROLE_OWNER']) && !hasRole(['ROLE_ADMIN']) ? '/owner/courts' : '/courts',
    { params: { ...filters, venueId, page, size: 10 }, signal },
  );
export const getVenueCourts = (venueId, page, signal) =>
  axiosClient.get('/courts', { params: { venueId, page, size: 10 }, signal });
export const createVenue = (data) => axiosClient.post('/owner/venues', data);
export const updateVenue = (id, data) => axiosClient.put(`/owner/venues/${id}`, data);
export const updateVenueFacilities = (id, facilities, signal) =>
  axiosClient.put(`/operations/venues/${id}/facilities`, { facilities }, { signal });
export const deleteVenue = (id) => axiosClient.delete(`/owner/venues/${id}`);
export const setVenueStatus = (id, status) =>
  axiosClient.put(`/owner/venues/${id}/status`, { status });

export const findVenuePeople = (role, keyword = '', signal, venueId) =>
  axiosClient.get('/venue-people', { params: { role, keyword, venueId }, signal });
export const getVenueStaff = (id, signal) =>
  axiosClient.get(`/owner/venues/${id}/staff`, { signal });
export const assignVenueStaff = (id, userId, signal) =>
  axiosClient.put(`/owner/venues/${id}/staff/${userId}`, null, { signal });
export const revokeVenueStaff = (id, userId, signal) =>
  axiosClient.delete(`/owner/venues/${id}/staff/${userId}`, { signal });
export const getOperationalCourts = (params, signal) =>
  axiosClient.get('/operations/courts', { params, signal });
export const setOperationalStatus = (id, status, signal) =>
  axiosClient.put(`/operations/courts/${id}/status`, { status }, { signal });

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
