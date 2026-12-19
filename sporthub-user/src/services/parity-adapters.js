import { getSports } from './sportService';
import axiosClient from '@/config/axiosClient';

export async function getPublicSports() {
  const sports = [];
  let response;
  let page = 0;
  do {
    response = await getSports('', page++, 100);
    if (!Array.isArray(response.data?.content)) throw new Error('Danh sách môn chưa hợp lệ.');
    sports.push(...response.data.content);
  } while (page < (response.data.totalPages ?? 1));
  return { ...response, data: sports };
}
export const parityUserService = {
  getMyRanks: async () => {
    const { data } = await axiosClient.get('/ranks/me');
    if (!Array.isArray(data)) throw new Error('Dữ liệu Rank chưa hợp lệ.');
    return data;
  },
};
