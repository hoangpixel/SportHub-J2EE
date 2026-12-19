import axiosClient from '@/config/axiosClient';
import { getSports } from './sportService';
import { inactiveSportError, inactiveSportMessage } from './sport-selection';

const options = { timeout: 15000 };
const validId = (id) => Number.isSafeInteger(id) && id > 0;
function id(value) {
  if (!validId(value)) throw new Error('INVALID_TEAM_SCOPE');
  return value;
}
function invalidResponse() {
  const error = new Error('INVALID_TEAM_RESPONSE');
  error.outcomeUnknown = true;
  return error;
}
export function teamDto(data) {
  if (
    !data ||
    !validId(data.id) ||
    !validId(data.sportId) ||
    !validId(data.ownerUserId) ||
    typeof data.name !== 'string' ||
    !data.name.trim() ||
    typeof data.sportName !== 'string' ||
    typeof data.status !== 'string' ||
    !data.status ||
    (data.ownerName != null && typeof data.ownerName !== 'string') ||
    (data.ownerAvatarUrl != null && typeof data.ownerAvatarUrl !== 'string') ||
    ![data.description, data.logoUrl, data.createdAt, data.updatedAt].every(
      (value) => value == null || typeof value === 'string',
    )
  )
    throw invalidResponse();
  const {
    id,
    sportId,
    sportName,
    ownerUserId,
    name,
    description,
    logoUrl,
    status,
    createdAt,
    updatedAt,
  } = data;
  return {
    id,
    sportId,
    sportName,
    ownerUserId,
    name,
    description: description ?? null,
    logoUrl: logoUrl ?? null,
    status,
    createdAt: createdAt ?? null,
    updatedAt: updatedAt ?? null,
    ...(data.ownerName == null ? {} : { ownerName: data.ownerName }),
    ...(data.ownerAvatarUrl == null ? {} : { ownerAvatarUrl: data.ownerAvatarUrl }),
  };
}
function springPage(data, requestedPage) {
  if (
    !Array.isArray(data?.content) ||
    !Number.isSafeInteger(data.totalElements) ||
    data.totalElements < 0 ||
    !Number.isSafeInteger(data.totalPages) ||
    data.totalPages < 0 ||
    data.content.length > 20 ||
    data.number !== requestedPage ||
    data.content.length > data.totalElements ||
    (data.totalElements > 0 && data.totalPages === 0)
  )
    throw invalidResponse();
  return data;
}
export async function getOwnTeams(page = 0) {
  if (!Number.isSafeInteger(page) || page < 0) throw new Error('INVALID_TEAM_PAGE');
  const { data } = await axiosClient.get('/teams/me', { ...options, params: { page, size: 20 } });
  const result = springPage(data, page);
  const content = result.content.map(teamDto);
  if (new Set(content.map((team) => team.id)).size !== content.length) throw invalidResponse();
  return {
    content,
    totalElements: data.totalElements,
    totalPages: data.totalPages,
    number: data.number,
  };
}
export async function getTeam(teamId) {
  const expected = id(teamId);
  const { data } = await axiosClient.get(`/teams/${expected}`, options);
  const team = teamDto(data);
  if (team.id !== expected) throw invalidResponse();
  return team;
}
export async function getTeamSports(page = 0) {
  const { data } = await getSports('', page, 20, undefined, true);
  const result = springPage(data, page);
  if (
    result.content.some(
      (sport) =>
        !validId(sport.id) || typeof sport.name !== 'string' || typeof sport.status !== 'string',
    )
  )
    throw invalidResponse();
  return result;
}
function metadata({ name, description, logoUrl }) {
  return {
    name,
    description: description === '' ? null : (description ?? null),
    logoUrl: logoUrl === '' ? null : (logoUrl ?? null),
  };
}
export async function createTeam(request) {
  const sportId = id(request.sportId);
  const { data, status } = await axiosClient.post(
    '/teams',
    { sportId, ...metadata(request) },
    options,
  );
  const team = teamDto(data);
  if (status !== 201 || team.sportId !== sportId) throw invalidResponse();
  return team;
}
export async function updateTeam(teamId, request) {
  const expected = id(teamId);
  const { data, status } = await axiosClient.put(`/teams/${expected}`, metadata(request), options);
  const team = teamDto(data);
  if (status !== 200 || team.id !== expected) throw invalidResponse();
  return team;
}
export function uncertainTeamMutation(error) {
  const status = error?.response?.status;
  return (
    !!error?.outcomeUnknown ||
    !status ||
    status >= 500 ||
    ['ECONNABORTED', 'ETIMEDOUT'].includes(error?.code)
  );
}
export function teamApiError(error) {
  if (inactiveSportError(error)) return inactiveSportMessage;
  return (
    {
      400: 'Thông tin đội chưa hợp lệ. Kiểm tra tên, môn thể thao và URL HTTPS.',
      401: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
      403: 'Bạn không có quyền thực hiện thao tác với đội này.',
      404: 'Không tìm thấy đội hoặc môn thể thao.',
      409: 'Đội hoặc điều kiện hiện tại không cho phép thao tác.',
      503: 'Dịch vụ đội hiện chưa khả dụng.',
    }[error?.response?.status] || 'Không thể xác nhận dữ liệu từ máy chủ.'
  );
}
