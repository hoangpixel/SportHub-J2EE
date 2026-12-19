import axiosClient from '@/config/axiosClient';
export const getStaffMatches = (page = 0, tournamentId, filters = {}, signal) =>
  axiosClient.get('/staff/matches', {
    params: { page, size: 20, tournamentId, ...filters },
    signal,
  });
export const getMatchTournaments = (signal) =>
  axiosClient.get('/staff/matches/tournaments', { signal });
export const getMatchRoster = (teamId) => axiosClient.get(`/staff/matches/roster/${teamId}`);
export const startMatch = (id) => axiosClient.put(`/staff/matches/${id}/start`);
export const recordMatchResult = (id, data) => axiosClient.put(`/staff/matches/${id}/result`, data);
