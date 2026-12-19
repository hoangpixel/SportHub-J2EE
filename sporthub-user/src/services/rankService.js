import axiosClient from '@/config/axiosClient';
export const getMyRank = (sportId) => axiosClient.get('/ranks/me', { params: { sportId } });
export const getLeaderboard = (sportId, page = 0, size = 20) =>
  axiosClient.get('/ranks/leaderboard', { params: { sportId, page, size } });
