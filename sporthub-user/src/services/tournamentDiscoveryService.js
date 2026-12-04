import api from '@/config/axiosClient';
const positive = (value) =>
  typeof value === 'string' && /^[1-9][0-9]*$/.test(value) && BigInt(value) <= 9223372036854775807n;
function row(r) {
  if (
    !r ||
    !positive(r.id) ||
    !positive(r.sportId) ||
    typeof r.name !== 'string' ||
    typeof r.sportName !== 'string' ||
    typeof r.status !== 'string' ||
    typeof r.ranked !== 'boolean' ||
    typeof r.registrationAvailable !== 'boolean' ||
    !Number.isSafeInteger(r.registeredTeams) ||
    r.registeredTeams < 0
  )
    throw Error('INVALID_TOURNAMENT_RESPONSE');
  return r;
}
export async function discoverTournaments(
  keyword = '',
  page = 0,
  { sportId = '', status = '' } = {},
) {
  if (!Number.isSafeInteger(page) || page < 0) throw Error('INVALID_PAGE');
  const { data } = await api.get('/tournaments', {
    timeout: 15000,
    params: {
      keyword,
      page,
      size: 20,
      ...(sportId ? { sportId } : {}),
      ...(status ? { status } : {}),
    },
  });
  if (
    !Array.isArray(data?.content) ||
    data.number !== page ||
    !Number.isSafeInteger(data.totalElements) ||
    data.totalElements < 0 ||
    !Number.isSafeInteger(data.totalPages) ||
    data.totalPages < 0 ||
    data.content.length > 20 ||
    data.content.length > data.totalElements
  )
    throw Error('INVALID_TOURNAMENT_RESPONSE');
  data.content.forEach(row);
  return data;
}
export async function discoverTournament(id) {
  if (!positive(String(id))) throw Error('INVALID_SCOPE');
  const { data } = await api.get('/tournaments/' + id, { timeout: 15000 });
  row(data);
  if (data.id !== String(id)) throw Error('INVALID_TOURNAMENT_RESPONSE');
  return data;
}
