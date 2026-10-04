import axiosClient from '@/config/axiosClient';

export const getMyMatchHistory = (page = 0, size = 10) =>
  axiosClient.get('/users/me/match-history', {
    params: { page, size },
  });