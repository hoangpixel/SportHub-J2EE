import axiosClient from '@/config/axiosClient';

// Reuse the existing bearer-token interceptor. No local receipts, retry or optimistic state.
export function teamTournamentError(error) {
  const status = error?.response?.status;
  return ({
    400: 'Thông tin chưa hợp lệ. Vui lòng kiểm tra lại yêu cầu.',
    401: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Bạn không có quyền thực hiện thao tác này trên dữ liệu hiện tại.',
    404: 'Không tìm thấy dữ liệu được yêu cầu.',
    409: 'Dữ liệu hoặc phiên bản đã thay đổi. Hãy tải lại trước khi thử thao tác mới.',
    503: 'Tính năng hiện chưa khả dụng. Yêu cầu chưa được xác nhận thành công; không có thay đổi hiển thị nào được áp dụng.',
  })[status] || 'Không thể xác nhận kết quả từ máy chủ. Không tự gửi lại yêu cầu; vui lòng kiểm tra trước khi tiếp tục.';
}

function id(value) {
  if ((typeof value === 'number' && Number.isSafeInteger(value) && value > 0)
      || (typeof value === 'string' && /^[1-9]\d*$/.test(value) && BigInt(value) <= 9223372036854775807n)) return value;
  throw new Error('ID máy chủ không hợp lệ.');
}

function membershipBody(request) {
  const { commandId, invitationGeneration, expectedVersion, reason } = request;
  return { commandId, invitationGeneration, expectedVersion, reason };
}

export async function membershipCommand(operation, teamId, userId, request) {
  if (!['invite', 'accept', 'decline', 'cancel', 'leave', 'remove'].includes(operation)) throw new Error('Thao tác không hợp lệ.');
  const response = await axiosClient.post(`/teams/${id(teamId)}/memberships/${id(userId)}/${operation}`, membershipBody(request));
  // Never manufacture a receipt if a proxy/server unexpectedly returns an empty 2xx.
  if (!response.data?.auditId || response.data.commandId !== request.commandId) throw new Error('Không nhận được biên nhận hợp lệ.');
  return response.data;
}

export async function submitTournamentRegistration(tournamentId, { teamId, memberUserIds }) {
  const response = await axiosClient.post(`/tournaments/${id(tournamentId)}/registrations`, {
    teamId: id(teamId), memberUserIds: memberUserIds.map(id),
  });
  return response.data;
}

export async function approveTournamentRegistration(tournamentId, entryId, { expectedVersion }) {
  const response = await axiosClient.post(`/tournaments/${id(tournamentId)}/registrations/${id(entryId)}/approve`, { expectedVersion });
  return response.data;
}
