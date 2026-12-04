import axiosClient from '@/config/axiosClient';

export const registrationApi = {
  mine: () => axiosClient.get('/tournament-registrations/my').then(({ data }) => data),
  options: (id) =>
    axiosClient
      .get('/tournament-registrations/tournaments/' + id + '/options')
      .then(({ data }) => data),
  register: (id, body) =>
    axiosClient.post('/tournament-registrations/tournaments/' + id, body).then(({ data }) => data),
};
