import axiosClient from '@/config/axiosClient';

export const teamApi = {
  mine: () => axiosClient.get('/teams/my').then(({ data }) => data),
  get: (id) => axiosClient.get(`/teams/${id}`).then(({ data }) => data),
  create: (body) => axiosClient.post('/teams', body).then(({ data }) => data),
  update: (id, body) => axiosClient.put(`/teams/${id}`, body).then(({ data }) => data),
  addMember: (id, usernameOrEmail) => axiosClient.post(`/teams/${id}/members`, { usernameOrEmail }).then(({ data }) => data),
  removeMember: (id, userId) => axiosClient.delete(`/teams/${id}/members/${userId}`),
};

export const teamApiError = (error) => error.response?.data?.message || 'Không thể tải dữ liệu đội. Vui lòng thử lại.';
