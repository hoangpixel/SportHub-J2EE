import { getSports, getSportById } from './sportService';
import { getCourtById } from './courtService';

export const inactiveSportMessage = 'Môn thể thao đã ngừng hoạt động. Vui lòng chọn lại môn đang hoạt động.';
export const isActiveSport = (sport) => sport?.status === 'ACTIVE';

export async function loadSportsForSelection(signal) {
  const sports = [];
  let page = 0;
  let last;
  do {
    const { data } = await getSports('', page++, 100, signal, true);
    sports.push(...data.content.filter(isActiveSport));
    last = data.last ?? page >= (data.totalPages ?? 1);
  } while (!last && !signal?.aborted);
  return sports;
}

export async function requireActiveSport(id, signal) {
  const { data } = await getSportById(id, signal);
  if (!isActiveSport(data)) throw new Error(inactiveSportMessage);
  return data;
}

export async function requireActiveCourtSport(courtId) {
  const { data } = await getCourtById(courtId);
  return requireActiveSport(data.sportId);
}

export function inactiveSportError(error) {
  return error?.message === inactiveSportMessage ||
    error?.response?.data?.message === 'SPORT_INACTIVE' ||
    error?.response?.data?.code === 'SPORT_INACTIVE';
}
