import api from '@/config/axiosClient';

const path = (sportId) => '/admin/sports/' + encodeURIComponent(sportId) + '/rank-backfill';

export const previewSportRankBackfill = async (sportId) =>
  (await api.get(path(sportId) + '/preview', { timeout: 15000 })).data;

export const applySportRankBackfill = async (sportId, fingerprint) =>
  (await api.post(path(sportId), { fingerprint }, { timeout: 60000 })).data;
