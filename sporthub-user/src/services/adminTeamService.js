import api from '@/config/axiosClient';
import { teamDto } from './teamService';
const options = { timeout: 15000 };
function invalid() {
  return Object.assign(Error('INVALID_ADMIN_TEAM_RESPONSE'), { outcomeUnknown: true });
}
function view(data) {
  if (typeof data?.canEditMetadata !== 'boolean' || typeof data.canManageMembership !== 'boolean')
    throw invalid();
  return { ...data, team: teamDto(data.team) };
}
export async function getAdminTeams({ page = 0, keyword = '', sportId = '', status = '' } = {}) {
  const { data } = await api.get('/admin/teams', {
    ...options,
    params: {
      page,
      size: 20,
      keyword: keyword || undefined,
      sportId: sportId || undefined,
      status: status || undefined,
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
    throw invalid();
  const content = data.content.map(view);
  if (new Set(content.map((r) => r.team.id)).size !== content.length) throw invalid();
  return { ...data, content };
}
export async function getAdminTeam(id) {
  if (!Number.isSafeInteger(id) || id < 1) throw Error('INVALID_TEAM_ID');
  const { data } = await api.get('/admin/teams/' + id, options);
  const result = view(data);
  if (result.team.id !== id) throw invalid();
  return result;
}
export async function findTeamOwners(keyword) {
  const { data } = await api.get('/admin/teams/owner-options', { ...options, params: { keyword } });
  if (
    !Array.isArray(data) ||
    data.some(
      (u) => !Number.isSafeInteger(u.userId) || u.userId <= 0 || typeof u.username !== 'string',
    )
  )
    throw invalid();
  return data;
}
export async function createAdminTeam(payload) {
  const { data } = await api.post('/admin/teams', payload, options);
  const team = teamDto(data);
  if (team.ownerUserId !== payload.ownerUserId || team.sportId !== payload.sportId) throw invalid();
  return team;
}
