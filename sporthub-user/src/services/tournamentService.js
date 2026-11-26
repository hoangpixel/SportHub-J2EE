import api from '@/config/axiosClient';

export const tournamentsApi = {
  list: () => api.get('/tournaments').then(({ data }) => data),
  get: (id) => api.get(`/tournaments/${id}`).then(({ data }) => data),
  bracket: (id) => api.get(`/tournaments/${id}/bracket`).then(({ data }) => data),
  standings: (id) => api.get(`/tournaments/${id}/standings`).then(({ data }) => data),
  registrations: (id, manager) => api.get(`/tournaments/${id}/registrations${manager ? '' : '/my'}`).then(({ data }) => data),
  eligible: (id) => api.get(`/tournaments/${id}/eligible-teams`).then(({ data }) => data),
  register: (id, request) => api.post(`/tournaments/${id}/registrations`, request),
  amend: (id, entryId, userIds) => api.put(`/tournaments/${id}/registrations/${entryId}/roster`, { userIds }),
  review: (id, entryId, approve) => api.post(`/tournaments/${id}/registrations/${entryId}/review`, { approve }),
  generate: (id) => api.post(`/tournaments/${id}/bracket/generate`),
  create: (request) => api.post('/tournaments', request).then(({ data }) => data),
  update: (id, request) => api.put(`/tournaments/${id}`, request),
  remove: (id) => api.delete(`/tournaments/${id}`),
  status: (id, status, reason) => api.post(`/tournaments/${id}/status`, { status, reason }),
  schedule: (id, request) => api.put(`/matches/${id}/schedule`, request),
  start: (id, userIds) => api.post(`/matches/${id}/start`, { userIds }),
  startRoster: (id) => api.get(`/matches/${id}/start-roster`).then(({ data }) => data),
  result: (id, request, locked) => locked
    ? api.post(`/matches/${id}/result`, request)
    : api.put(`/staff/matches/${id}/result`, request),
};
