import api from '@/config/axiosClient';

export const seasonRuntimeAvailable = false;
export const unavailableSeason = () =>
  Object.assign(new Error('Thao tác quản lý mùa chưa khả dụng.'), {
    response: { status: 503 },
    code: 'SEASON_WRITE_UNAVAILABLE',
  });
const blocked = () => Promise.reject(unavailableSeason());
const base = (sport) => `/ranks/sports/${sport}/seasons`;
const read = async (url) => {
  const { data } = await api.get(url, { timeout: 15000 });
  return data;
};
const invalid = () => {
  throw Error('INVALID_SEASON_READ');
};
const scope = (season, sport, id) => {
  if (
    !season ||
    !Number.isSafeInteger(season.id) ||
    season.id <= 0 ||
    String(season.sportId) !== String(sport) ||
    (id != null && String(season.id) !== String(id)) ||
    !['UPCOMING', 'ACTIVE', 'CLOSING', 'CLOSED', 'VOIDED'].includes(season.status) ||
    typeof season.name !== 'string' ||
    !Number.isFinite(Date.parse(season.startAt)) ||
    !Number.isFinite(Date.parse(season.endAt))
  )
    invalid();
  return season;
};
const page = async (url, params) => {
  const { data } = await api.get(url, { params, timeout: 15000 });
  if (!Array.isArray(data?.items) || !Number.isSafeInteger(data.total) || data.total < 0) invalid();
  return data;
};
export const seasonService = Object.freeze({
  ...Object.fromEntries(
    [
      'preview',
      'completionPreview',
      'complete',
      'finalize',
      'create',
      'transition',
      'void',
      'mine',
      'matches',
    ].map((name) => [name, blocked]),
  ),
  list: async (params) => (await api.get('/rank-seasons', { params, timeout: 15000 })).data,
  detail: async (id, params) => (await api.get('/rank-seasons/' + encodeURIComponent(id), { params, timeout: 15000 })).data,
  readiness: async (id, params = {}) => {
    const path = id == null ? '/rank-seasons/readiness' : '/rank-seasons/' + encodeURIComponent(id) + '/readiness';
    return (await api.get(path, { params, timeout: 15000 })).data;
  },
  scheduler: () => read('/rank-seasons/scheduler'),
  history: async (options = {}) => {
    const data = await page('/ranks/seasons/me', options);
    if (
      data.page !== (options.page ?? 0) ||
      data.size !== (options.size ?? 10) ||
      data.items.length > data.size
    )
      invalid();
    data.items.forEach((row) => {
      scope(row.season, options.sportId ?? row.season.sportId, options.seasonId ?? row.season.id);
      if (
        !['CURRENT', 'PROVISIONAL_CLOSING', 'FINAL', 'VOIDED_NO_ACHIEVEMENT'].includes(
          row.dataStatus,
        )
      )
        invalid();
    });
    return { ...data, items: data.items.map((row) => ({ ...row, final: row.finalResult })) };
  },
  seasons: async (sport, options = {}) => {
    const data = await page(base(sport), options);
    data.items.forEach((s) => scope(s, sport));
    return data;
  },
  current: async (sport) => {
    const data = await read(base(sport) + '/current');
    if (!['CURRENT', 'NO_CURRENT_SEASON', 'AMBIGUOUS_CURRENT_SEASON'].includes(data?.dataStatus))
      invalid();
    if (data.dataStatus === 'CURRENT') scope(data.season, sport);
    else if (data.season !== null) invalid();
    return data;
  },
  leaderboard: async (sport, season, options = {}) => {
    const data = await page(base(sport) + `/${season}/leaderboard`, options);
    scope(data.season, sport, season);
    if (
      !['CURRENT', 'PROVISIONAL_CLOSING', 'FINAL', 'SCHEDULED', 'VOIDED_NO_ACHIEVEMENT'].includes(
        data.dataStatus,
      )
    )
      invalid();
    return data;
  },
  own: async (sport, season) => {
    const data = await read(base(sport) + `/${season}/me`);
    scope(data?.season, sport, season);
    if (
      ![
        'CURRENT',
        'PROVISIONAL_CLOSING',
        'FINAL',
        'SCHEDULED',
        'VOIDED_NO_ACHIEVEMENT',
        'NOT_ENROLLED',
        'NO_SNAPSHOT_FOR_USER',
      ].includes(data.dataStatus)
    )
      invalid();
    return { ...data, final: data.finalResult };
  },
});
