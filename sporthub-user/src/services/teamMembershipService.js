import axiosClient from '@/config/axiosClient';

const options = { timeout: 15000 };
const statuses = ['INVITED', 'ACTIVE', 'DECLINED', 'CANCELLED', 'LEFT', 'REMOVED'];
const positive = (n) => Number.isSafeInteger(n) && n > 0;
const nonnegative = (n) => Number.isSafeInteger(n) && n >= 0;
function invalid() {
  const e = new Error('INVALID_MEMBERSHIP_RESPONSE');
  e.outcomeUnknown = true;
  return e;
}
function id(n) {
  if (!positive(n)) throw new Error('INVALID_MEMBERSHIP_SCOPE');
  return n;
}
function member(r) {
  if (
    !r ||
    ![r.membershipId, r.teamId, r.userId, r.invitationGeneration, r.version].every(positive) ||
    r.version < r.invitationGeneration ||
    !statuses.includes(r.status) ||
    ![r.username, r.displayName, r.teamName, r.sportName, r.teamStatus].every(
      (s) => typeof s === 'string' && s.length > 0,
    )
  )
    throw invalid();
  return r;
}
function page(r, requested) {
  if (
    !r ||
    !Array.isArray(r.content) ||
    r.content.length > 20 ||
    r.number !== requested ||
    !nonnegative(r.totalElements) ||
    !nonnegative(r.totalPages) ||
    r.content.length > r.totalElements ||
    (r.totalElements > 0 && r.totalPages === 0)
  )
    throw invalid();
  r.content.forEach(member);
  if (new Set(r.content.map((m) => m.membershipId)).size !== r.content.length) throw invalid();
  return r;
}
export async function getMembers(teamId, number = 0) {
  const { data } = await axiosClient.get('/teams/' + id(teamId) + '/members', {
    ...options,
    params: { page: number, size: 20 },
  });
  if (
    !positive(data?.actorUserId) ||
    !positive(data.ownerUserId) ||
    typeof data.teamActive !== 'boolean'
  )
    throw invalid();
  page(data.members, number);
  if (
    data.members.content.some(
      (m) => m.teamId !== teamId || !['ACTIVE', 'INVITED'].includes(m.status),
    )
  )
    throw invalid();
  return data;
}
export async function getInvitations(number = 0) {
  const { data } = await axiosClient.get('/team-memberships/invitations/me', {
    ...options,
    params: { page: number, size: 20 },
  });
  page(data, number);
  if (data.content.some((m) => m.status !== 'INVITED')) throw invalid();
  return data;
}
export async function getJoinedTeams(number = 0) {
  const { data } = await axiosClient.get('/team-memberships/teams/me', {
    ...options,
    params: { page: number, size: 20 },
  });
  if (
    !Array.isArray(data?.content) ||
    data.content.length > 20 ||
    data.number !== number ||
    !nonnegative(data.totalElements) ||
    !nonnegative(data.totalPages) ||
    data.content.length > data.totalElements ||
    (data.totalElements > 0 && data.totalPages === 0) ||
    data.content.some(
      (t) =>
        !positive(t.id) ||
        ![t.name, t.sportName, t.status].every((s) => typeof s === 'string' && s.length > 0),
    ) ||
    new Set(data.content.map((t) => t.id)).size !== data.content.length
  )
    throw invalid();
  return data;
}
export async function lookupInvitee(teamId, email) {
  const { data } = await axiosClient.post(
    '/teams/' + id(teamId) + '/membership-invitee',
    { email },
    options,
  );
  if (
    !positive(data?.userId) ||
    ![data.username, data.displayName].every((s) => typeof s === 'string' && s.length > 0) ||
    !nonnegative(data.invitationGeneration) ||
    !nonnegative(data.expectedVersion) ||
    (data.status == null
      ? data.invitationGeneration !== 0 || data.expectedVersion !== 0
      : !['DECLINED', 'CANCELLED', 'LEFT', 'REMOVED'].includes(data.status) ||
        data.invitationGeneration < 1 ||
        data.expectedVersion < data.invitationGeneration)
  )
    throw invalid();
  return data;
}
export function newMembershipIntent(operation, teamId, subject, reason = null) {
  if (!['invite', 'accept', 'decline', 'cancel', 'leave', 'remove'].includes(operation))
    throw new Error('INVALID_OPERATION');
  return {
    operation,
    teamId: id(teamId),
    userId: id(subject.userId),
    request: {
      commandId: crypto.randomUUID(),
      invitationGeneration: subject.invitationGeneration,
      expectedVersion: subject.expectedVersion ?? subject.version,
      reason,
    },
  };
}
export async function executeMembership(intent) {
  const { operation, teamId, userId, request } = intent;
  if (!['invite', 'accept', 'decline', 'cancel', 'leave', 'remove'].includes(operation))
    throw new Error('INVALID_OPERATION');
  const { commandId, invitationGeneration, expectedVersion, reason } = request;
  if (
    !/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(commandId) ||
    !nonnegative(invitationGeneration) ||
    !nonnegative(expectedVersion)
  )
    throw new Error('INVALID_COMMAND');
  const { data } = await axiosClient.post(
    '/teams/' + id(teamId) + '/memberships/' + id(userId) + '/' + operation,
    { commandId, invitationGeneration, expectedVersion, reason },
    options,
  );
  const expected = {
    invite: 'INVITED',
    accept: 'ACTIVE',
    decline: 'DECLINED',
    cancel: 'CANCELLED',
    leave: 'LEFT',
    remove: 'REMOVED',
  }[operation];
  if (
    !positive(data?.auditId) ||
    !positive(data.membershipId) ||
    !positive(data.actorUserId) ||
    data.commandId !== commandId ||
    data.teamId !== teamId ||
    data.userId !== userId ||
    data.status !== expected ||
    data.version !== expectedVersion + 1 ||
    data.invitationGeneration !== invitationGeneration + (operation === 'invite' ? 1 : 0)
  )
    throw invalid();
  return data;
}
export function membershipUnknown(e) {
  return (
    !!e?.outcomeUnknown ||
    !e?.response ||
    (e.response.status >= 500 && e.response.data?.message !== 'MEMBERSHIP_RUNTIME_NOT_READY')
  );
}
export function membershipError(e) {
  return (
    {
      400: 'Thông tin lời mời chưa hợp lệ.',
      401: 'Vui lòng đăng nhập lại.',
      403: 'Bạn không có quyền thực hiện thao tác này.',
      404: 'Không tìm thấy đội, thành viên hoặc tài khoản.',
      409: 'Dữ liệu đã thay đổi hoặc lời mời đã tồn tại. Vui lòng tải lại.',
      503: 'Quản lý thành viên chưa được mở trên hệ thống này. Không có thao tác nào được xác nhận thành công.',
    }[e?.response?.status] ||
    'Chưa xác định kết quả. Không tự gửi lại; hãy tải lại và kiểm tra trước khi tiếp tục.'
  );
}
