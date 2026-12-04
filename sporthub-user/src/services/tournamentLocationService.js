import api from '@/config/axiosClient';
const positive = (n) => Number.isSafeInteger(n) && n > 0;
async function all(path, params) {
  const rows = [];
  for (let page = 0; page < 100; page++) {
    const { data } = await api.get(path, { params: { ...params, page, size: 50 } });
    if (
      !Array.isArray(data?.content) ||
      !Number.isSafeInteger(data.totalPages) ||
      data.totalPages < 0 ||
      data.number !== page
    )
      throw Error('INVALID_LOCATION_RESPONSE');
    for (const row of data.content) {
      if (!positive(row.id) || typeof row.name !== 'string')
        throw Error('INVALID_LOCATION_RESPONSE');
      rows.push(row);
    }
    if (page + 1 >= data.totalPages) return rows;
  }
  throw Error('LOCATION_INVENTORY_LIMIT');
}
export async function getTournamentVenues() {
  return (await all('/admin/tournaments/location-venues', {})).filter((v) => v.status === 'ACTIVE');
}
export async function getTournamentCourts(venueId, sportId) {
  if (!positive(Number(venueId)) || !positive(Number(sportId)))
    throw Error('INVALID_LOCATION_SCOPE');
  return (
    await all('/courts', {
      venueId: Number(venueId),
      sportId: Number(sportId),
      status: 'AVAILABLE',
    })
  ).filter(
    (c) =>
      c.status === 'AVAILABLE' && c.venueId === Number(venueId) && c.sportId === Number(sportId),
  );
}
export async function getLocationCapabilities() {
  const { data } = await api.get('/admin/tournaments/location-capabilities');
  if (data?.venueSupported !== true || typeof data.defaultCourtSupported !== 'boolean')
    throw Error('INVALID_LOCATION_RESPONSE');
  return data;
}
