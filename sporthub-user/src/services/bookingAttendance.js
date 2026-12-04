import api from '@/config/axiosClient';

const path = (venueId) => `/operations/venues/${venueId}/attendance`;

export const bookingAttendance = {
  code: (id, signal) =>
    api.post(`/bookings/${id}/check-in-code`, null, { signal }).then(({ data }) => data),
  list: (venueId, day, signal) =>
    api.get(path(venueId), { params: { day }, signal }).then(({ data }) => data),
  scan: (venueId, code, signal) =>
    api.post(`${path(venueId)}/scan`, { code }, { signal }).then(({ data }) => data),
  update: (venueId, { id, bookingId, day, action }) =>
    api.put(`${path(venueId)}/${id}`, { bookingId, day, action }).then(({ data }) => data),
};
