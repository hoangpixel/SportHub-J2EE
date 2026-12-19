import api from '@/config/axiosClient';
export async function initializeMyRanks() {
  const { data } = await api.post('/auth/rank-initialization', {}, { timeout: 15000 });
  if (
    !Array.isArray(data?.deferredSportIds) ||
    data.deferredSportIds.some((id) => !Number.isSafeInteger(id) || id <= 0) ||
    new Set(data.deferredSportIds).size !== data.deferredSportIds.length
  )
    throw Error('INVALID_RANK_INITIALIZATION_RESPONSE');
  return data;
}
