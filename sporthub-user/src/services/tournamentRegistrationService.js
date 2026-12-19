import api from '@/config/axiosClient';
const options = { timeout: 15000 };
const uuid = (value) =>
  typeof value === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(value);
const positive = (value) => Number.isSafeInteger(value) && value > 0;
const long = (value) =>
  typeof value === 'string' && /^[1-9][0-9]*$/.test(value) && BigInt(value) <= 9223372036854775807n;
const scope = (value) => {
  if (positive(value) || long(value)) return String(value);
  throw Error('INVALID_REGISTRATION_SCOPE');
};
function invalid() {
  const e = Error('INVALID_REGISTRATION_RESPONSE');
  e.outcomeUnknown = true;
  return e;
}
function submission(row, command, tournament) {
  if (
    !row ||
    row.contractVersion !== 'SUBMIT_V1' ||
    !uuid(row.commandId) ||
    row.commandId !== command ||
    row.event !== 'SUBMIT' ||
    row.tournamentId !== scope(tournament) ||
    ![row.auditId, row.entryId, row.teamId, row.sportId, row.actorUserId].every(long) ||
    row.registrationStatusAtSubmission !== 'PENDING' ||
    row.registrationVersionAtSubmission !== '1' ||
    row.captureState !== 'FROZEN' ||
    !positive(row.memberCount) ||
    !Array.isArray(row.members) ||
    row.members.length !== row.memberCount ||
    !Number.isFinite(Date.parse(row.capturedAt)) ||
    !/^([0-9A-F]{64})$/.test(row.commandFingerprint)
  )
    throw invalid();
  for (const m of row.members)
    if (
      ![m.userId, m.membershipId, m.membershipGeneration].every(long) ||
      !Number.isInteger(m.ratingPointsSnapshot) ||
      typeof m.rankTierSnapshot !== 'string'
    )
      throw invalid();
  if (new Set(row.members.map((m) => m.userId)).size !== row.memberCount) throw invalid();
  return row;
}
export async function submitRegistration(tournamentId, { commandId, teamId, memberUserIds }) {
  if (
    !uuid(commandId) ||
    !positive(teamId) ||
    !Array.isArray(memberUserIds) ||
    !memberUserIds.length ||
    !memberUserIds.every(positive) ||
    new Set(memberUserIds).size !== memberUserIds.length
  )
    throw Error('INVALID_REGISTRATION_COMMAND');
  const { data } = await api.post(
    '/tournaments/' + scope(tournamentId) + '/registrations',
    { commandId, teamId, memberUserIds: [...memberUserIds] },
    options,
  );
  const result = submission(data, commandId, tournamentId);
  if (
    result.teamId !== String(teamId) ||
    JSON.stringify(result.members.map((m) => m.userId).sort()) !==
      JSON.stringify(memberUserIds.map(String).sort())
  )
    throw invalid();
  return result;
}
export async function approveRegistration(tournamentId, entryId, { commandId, expectedVersion }) {
  if (!uuid(commandId) || expectedVersion !== 1) throw Error('INVALID_APPROVAL_COMMAND');
  const { data } = await api.post(
    '/tournaments/' + scope(tournamentId) + '/registrations/' + scope(entryId) + '/approve',
    { commandId, expectedVersion },
    options,
  );
  if (
    !data ||
    data.contractVersion !== 'APPROVE_V1' ||
    data.commandId !== commandId ||
    data.event !== 'APPROVE' ||
    data.entryId !== scope(entryId) ||
    data.tournamentId !== scope(tournamentId) ||
    ![data.auditId, data.teamId, data.sportId, data.actorUserId].every(long) ||
    data.previousStatus !== 'PENDING' ||
    data.newStatus !== 'APPROVED' ||
    data.expectedVersion !== '1' ||
    data.newVersion !== '2' ||
    !Number.isFinite(Date.parse(data.approvedAt)) ||
    !/^([0-9A-F]{64})$/.test(data.commandFingerprint) ||
    !/^([0-9A-F]{64})$/.test(data.captureFingerprint)
  )
    throw invalid();
  const original = submission(data.submission, data.submission?.commandId, tournamentId);
  if (
    original.commandId === data.commandId ||
    original.entryId !== data.entryId ||
    original.teamId !== data.teamId ||
    original.sportId !== data.sportId
  )
    throw invalid();
  return data;
}
export async function registrationCapabilities(tournamentId) {
  const { data } = await api.get(
    '/tournaments/' + scope(tournamentId) + '/registrations/capabilities',
    options,
  );
  if (
    !data ||
    !['submitAvailable', 'approveAvailable', 'inventoryAvailable'].every(
      (k) => typeof data[k] === 'boolean',
    )
  )
    throw invalid();
  return data;
}
export async function registrationInventory(tournamentId, page = 0) {
  if (!Number.isSafeInteger(page) || page < 0) throw Error('INVALID_REGISTRATION_PAGE');
  const { data } = await api.get('/tournaments/' + scope(tournamentId) + '/registrations', {
    ...options,
    params: { page, size: 20 },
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
  for (const row of data.content)
    if (
      ![row.entryId, row.teamId, row.ownerUserId].every(long) ||
      row.tournamentId !== scope(tournamentId) ||
      !['PENDING', 'APPROVED'].includes(row.status) ||
      row.version !== (row.status === 'PENDING' ? 1 : 2) ||
      typeof row.teamName !== 'string' ||
      typeof row.ownerName !== 'string' ||
      !Number.isFinite(Date.parse(row.capturedAt)) ||
      !Array.isArray(row.members) ||
      !row.members.length ||
      !row.members.every(
        (m) =>
          long(m.userId) &&
          Number.isInteger(m.ratingPointsSnapshot) &&
          typeof m.rankTierSnapshot === 'string',
      )
    )
      throw invalid();
  return data;
}
export function registrationUnknown(e) {
  return (
    !!e?.outcomeUnknown || !e?.response || (e.response.status >= 500 && e.response.status !== 503)
  );
}
export function registrationError(e) {
  return (
    {
      400: 'Thông tin đăng ký chưa hợp lệ.',
      401: 'Vui lòng đăng nhập lại.',
      403: 'Bạn không có quyền với đội hoặc giải đấu này.',
      404: 'Không tìm thấy đội, giải hoặc đăng ký.',
      409: 'Dữ liệu hoặc phiên bản đã thay đổi. Tải lại để đối chiếu.',
      503: 'Đăng ký và duyệt đội chưa khả dụng: schema FROZEN/audit và runtime chưa được phê duyệt.',
    }[e?.response?.status] ||
    'Chưa xác định kết quả. Không tự gửi lại; tải lại để đối chiếu trước khi tạo lệnh mới.'
  );
}
