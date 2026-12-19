import api from '@/config/axiosClient';
const base = '/workflows/v2',
  options = { timeout: 15000 };
const uuid = (value) =>
  typeof value === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(value);
export function workflowId(value) {
  const text = typeof value === 'number' && Number.isSafeInteger(value) ? String(value) : value;
  if (
    typeof text !== 'string' ||
    !/^[1-9][0-9]*$/.test(text) ||
    BigInt(text) > 9223372036854775807n
  )
    throw Error('INVALID_WORKFLOW_ID');
  return text;
}
const count = (value) =>
  typeof value === 'string' &&
  /^(0|[1-9][0-9]*)$/.test(value) &&
  BigInt(value) <= 9223372036854775807n;
function invalid() {
  return Object.assign(Error('INVALID_WORKFLOW_RESPONSE'), { outcomeUnknown: true });
}
export const workflowUnknown = (error) =>
  !!error?.outcomeUnknown ||
  !error?.response ||
  (error.response.status >= 500 && error.response.status !== 503);
export function workflowError(error) {
  if (error?.response?.data?.message === 'PLAYER_OUTSIDE_RATING_BOUNDS')
    return 'Điểm Rank của một hoặc nhiều cầu thủ nằm ngoài giới hạn của giải.';
  return (
    {
      400: 'Thông tin không hợp lệ.',
      401: 'Vui lòng đăng nhập lại.',
      403: 'Bạn không có quyền thực hiện thao tác này.',
      404: 'Không tìm thấy dữ liệu.',
      409: 'Dữ liệu đã thay đổi. Hãy tải lại để đối chiếu.',
      503: 'Schema và runtime Season/đăng ký chưa được phê duyệt; thao tác chưa khả dụng.',
    }[error?.response?.status] ||
    'Chưa xác định kết quả. Không gửi lại tự động; tải lại và kiểm tra trước khi tiếp tục.'
  );
}
export async function capabilities(signal) {
  const { data } = await api.get(base + '/capabilities', signal ? { ...options, signal } : options);
  if (
    data?.protocol !== 'SEASON_REGISTRATION_V2' ||
    typeof data.available !== 'boolean' ||
    typeof data.reason !== 'string'
  )
    throw invalid();
  return data;
}
function version(value, zero = false) {
  const text = String(value);
  if (!count(text) || (!zero && text === '0')) throw Error('INVALID_VERSION');
  return text;
}
function command(value) {
  if (!uuid(value)) throw Error('INVALID_COMMAND');
  return value;
}
function receipt(data, id, operation) {
  if (
    !data ||
    data.protocol !== 'SEASON_REGISTRATION_V2' ||
    data.commandId !== id ||
    data.operation !== operation ||
    !uuid(data.auditId) ||
    data.auditId !== id ||
    !/^[0-9A-F]{64}$/.test(data.fingerprint) ||
    ![data.registrationId, data.tournamentId, data.teamId, data.seasonId].every((value) => {
      try {
        return workflowId(value) === value;
      } catch {
        return false;
      }
    }) ||
    ![data.expectedVersion, data.version, data.nominationVersion].every(count) ||
    BigInt(data.version) !== BigInt(data.expectedVersion) + 1n ||
    !Number.isFinite(Date.parse(data.occurredAt)) ||
    !Array.isArray(data.frozenPlayers)
  )
    throw invalid();
  if (operation === 'APPROVE') {
    if (
      data.status !== 'APPROVED' ||
      !data.frozenPlayers.length ||
      !/^[0-9A-F]{64}$/.test(data.rosterFingerprint)
    )
      throw invalid();
    for (const player of data.frozenPlayers) {
      workflowId(player.userId);
      workflowId(player.membershipId);
      workflowId(player.generation);
      if (typeof player.ranked !== 'boolean') throw invalid();
      if (player.ranked) {
        workflowId(player.rankId);
        workflowId(player.enrollmentId);
        if (!Number.isInteger(player.rating) || typeof player.tier !== 'string') throw invalid();
      } else if (
        [player.rankId, player.enrollmentId, player.rating, player.tier].some((v) => v !== null)
      )
        throw invalid();
    }
  } else if (
    data.frozenPlayers.length ||
    data.rosterFingerprint !== null ||
    data.status !== (operation === 'REJECT' ? 'REJECTED' : 'PENDING')
  )
    throw invalid();
  return data;
}

export function nominationReceipt(data, tournamentId, intent) {
  if (!intent || !['SUBMIT', 'AMEND'].includes(intent.operation)) throw invalid();
  command(intent.commandId);
  const value = receipt(data, intent.commandId, intent.operation);
  if (
    value.tournamentId !== workflowId(tournamentId) ||
    value.teamId !== workflowId(intent.teamId) ||
    value.expectedVersion !== version(intent.version, true) ||
    value.status !== 'PENDING' ||
    value.nominationVersion !== value.version ||
    (intent.operation === 'SUBMIT'
      ? value.expectedVersion !== '0' || value.version !== '1'
      : value.expectedVersion === '0' || value.registrationId !== workflowId(intent.registrationId))
  )
    throw invalid();
  return value;
}
export async function registrationInventory(tournamentId, status = '', page = 0, signal) {
  if (
    !['', 'PENDING', 'APPROVED', 'REJECTED'].includes(status) ||
    !Number.isSafeInteger(page) ||
    page < 0
  )
    throw Error('INVALID_FILTER');
  const { data } = await api.get(
    base + '/tournaments/' + workflowId(tournamentId) + '/registrations',
    { ...options, ...(signal ? { signal } : {}), params: { status: status || undefined, page, size: 20 } },
  );
  if (
    !data ||
    data.tournamentId !== workflowId(tournamentId) ||
    !['pending', 'approved', 'rejected', 'maximum', 'total', 'closeVersion'].every((k) =>
      count(data[k]),
    ) ||
    !Array.isArray(data.content) ||
    data.content.length > 20 ||
    data.page !== page ||
    data.size !== 20 ||
    typeof data.closed !== 'boolean' ||
    typeof data.readyForStart !== 'boolean'
  )
    throw invalid();
  workflowId(data.seasonId);
  for (const row of data.content) {
    workflowId(row.id);
    workflowId(row.teamId);
    if (
      !['PENDING', 'APPROVED', 'REJECTED'].includes(row.status) ||
      !count(row.version) ||
      !count(row.nominationVersion) ||
      !Array.isArray(row.nominatedUserIds) ||
      !Array.isArray(row.frozenPlayers)
    )
      throw invalid();
    row.nominatedUserIds.forEach(workflowId);
  }
  return data;
}
export async function submitNomination(tournamentId, { commandId, teamId, memberUserIds }) {
  command(commandId);
  if (!Array.isArray(memberUserIds) || !memberUserIds.length || memberUserIds.length > 100)
    throw Error('INVALID_NOMINATIONS');
  const members = memberUserIds.map(workflowId);
  if (new Set(members).size !== members.length) throw Error('INVALID_NOMINATIONS');
  const { data } = await api.post(
    base + '/tournaments/' + workflowId(tournamentId) + '/registrations',
    { commandId, teamId: workflowId(teamId), memberUserIds: members },
    options,
  );
  const value = receipt(data, commandId, 'SUBMIT');
  if (value.teamId !== workflowId(teamId) || value.tournamentId !== workflowId(tournamentId))
    throw invalid();
  return value;
}
export async function reviewRegistration(tournamentId, entry, operation, commandId, reason) {
  if (!['APPROVE', 'REJECT'].includes(operation)) throw Error('INVALID_OPERATION');
  command(commandId);
  const body = { commandId, expectedVersion: version(entry.version) };
  if (operation === 'REJECT') {
    if (
      typeof reason !== 'string' ||
      !reason.trim() ||
      reason.trim().length > 500 ||
      /[\x00-\x1f\x7f]/.test(reason)
    )
      throw Error('REJECTION_REASON_REQUIRED');
    body.reason = reason.trim();
  }
  const { data } = await api.post(
    base +
      '/tournaments/' +
      workflowId(tournamentId) +
      '/registrations/' +
      workflowId(entry.id) +
      '/' +
      operation.toLowerCase(),
    body,
    options,
  );
  const value = receipt(data, commandId, operation);
  if (
    value.registrationId !== workflowId(entry.id) ||
    value.tournamentId !== workflowId(tournamentId) ||
    value.expectedVersion !== body.expectedVersion
  )
    throw invalid();
  return value;
}
export async function seasonList(sportId, page = 0, { keyword = '', status = '' } = {}) {
  const { data } = await api.get(base + '/sports/' + workflowId(sportId) + '/seasons', {
    ...options,
    params: { page, size: 20, keyword: keyword || undefined, status: status || undefined },
  });
  if (
    !data ||
    data.page !== page ||
    data.size !== 20 ||
    !count(data.total) ||
    !Array.isArray(data.content) ||
    data.content.length > 20
  )
    throw invalid();
  for (const row of data.content) {
    workflowId(row.id);
    if (
      row.sportId !== workflowId(sportId) ||
      !Number.isInteger(row.version) ||
      row.version < 1 ||
      !['UPCOMING', 'ACTIVE', 'CLOSING', 'CLOSED', 'VOIDED'].includes(row.status) ||
      typeof row.name !== 'string' ||
      !count(row.enrolledUsers) ||
      !Number.isFinite(Date.parse(row.startAt)) ||
      !Number.isFinite(Date.parse(row.endAt))
    )
      throw invalid();
  }
  return data;
}
export async function seasonMutation(sportId, action, input) {
  if (!['CREATE', 'ACTIVATE', 'CLOSE'].includes(action)) throw Error('INVALID_OPERATION');
  const commandId = command(input.commandId);
  const body =
    action === 'CREATE'
      ? {
          commandId,
          number: input.number,
          name: input.name,
          startAt: input.startAt,
          endAt: input.endAt,
        }
      : { commandId, expectedVersion: version(input.expectedVersion) };
  const path =
    base +
    '/sports/' +
    workflowId(sportId) +
    '/seasons' +
    (action === 'CREATE' ? '' : '/' + workflowId(input.seasonId) + '/' + action.toLowerCase());
  const { data } = await api.post(path, body, options);
  if (
    data?.protocol !== 'SEASON_LIFECYCLE_V2' ||
    data.commandId !== commandId ||
    data.operation !== action ||
    data.sportId !== workflowId(sportId) ||
    !Number.isInteger(data.version) ||
    data.version < 1 ||
    !Number.isFinite(Date.parse(data.occurredAt))
  )
    throw invalid();
  workflowId(data.auditId);
  workflowId(data.seasonId);
  return data;
}

export async function approvalPreview(tournamentId, entry) {
  const { data } = await api.get(
    base +
      '/tournaments/' +
      workflowId(tournamentId) +
      '/registrations/' +
      workflowId(entry.id) +
      '/approval-preview',
    options,
  );
  if (
    !data ||
    data.registrationId !== workflowId(entry.id) ||
    data.expectedVersion !== String(entry.version) ||
    data.frozen !== false ||
    !Array.isArray(data.proposedPlayers) ||
    !data.proposedPlayers.length ||
    typeof data.ranked !== 'boolean' ||
    !Number.isFinite(Date.parse(data.observedAt))
  )
    throw invalid();
  workflowId(data.seasonId);
  for (const row of data.proposedPlayers) {
    workflowId(row.userId);
    workflowId(row.membershipId);
    workflowId(row.generation);
    if (row.ranked !== data.ranked) throw invalid();
    if (row.ranked) {
      workflowId(row.rankId);
      workflowId(row.enrollmentId);
      if (!Number.isInteger(row.rating) || typeof row.tier !== 'string' || !row.tier)
        throw invalid();
    } else if ([row.rankId, row.enrollmentId, row.rating, row.tier].some((v) => v !== null))
      throw invalid();
  }
  if (
    new Set(data.proposedPlayers.map((p) => p.userId)).size !== data.proposedPlayers.length ||
    JSON.stringify(data.proposedPlayers.map((p) => p.userId).sort()) !==
      JSON.stringify([...entry.nominatedUserIds].sort())
  )
    throw invalid();
  return data;
}

export async function ownRegistration(tournamentId, teamId) {
  const { data } = await api.get(
    base + '/tournaments/' + workflowId(tournamentId) + '/registrations/own',
    { ...options, params: { teamId: workflowId(teamId) } },
  );
  if (
    !data ||
    data.tournamentId !== workflowId(tournamentId) ||
    data.teamId !== workflowId(teamId) ||
    !Array.isArray(data.content) ||
    data.content.length > 1
  )
    throw invalid();
  workflowId(data.seasonId);
  for (const row of data.content) {
    workflowId(row.id);
    if (
      row.teamId !== workflowId(teamId) ||
      !['PENDING', 'APPROVED', 'REJECTED'].includes(row.status) ||
      !count(row.version) ||
      !Array.isArray(row.nominatedUserIds)
    )
      throw invalid();
  }
  return data;
}

export async function closeTournamentRegistration(tournamentId, expectedVersion, commandId) {
  command(commandId);
  const { data } = await api.post(
    base + '/tournaments/' + workflowId(tournamentId) + '/registration-close',
    { commandId, expectedVersion: version(expectedVersion) },
    options,
  );
  if (
    !data ||
    data.protocol !== 'SEASON_REGISTRATION_V2' ||
    data.commandId !== commandId ||
    data.tournamentId !== workflowId(tournamentId) ||
    data.version !== '2' ||
    !/^[0-9A-F]{64}$/.test(data.fingerprint) ||
    !Number.isFinite(Date.parse(data.occurredAt))
  )
    throw invalid();
  workflowId(data.seasonId);
  return data;
}

export async function amendNomination(tournamentId, entry, { commandId, memberUserIds }) {
  command(commandId);
  if (!Array.isArray(memberUserIds) || !memberUserIds.length || memberUserIds.length > 100)
    throw Error('INVALID_NOMINATIONS');
  const members = memberUserIds.map(workflowId);
  if (new Set(members).size !== members.length) throw Error('INVALID_NOMINATIONS');
  const { data } = await api.post(
    base +
      '/tournaments/' +
      workflowId(tournamentId) +
      '/registrations/' +
      workflowId(entry.id) +
      '/amend',
    { commandId, expectedVersion: version(entry.version), memberUserIds: members },
    options,
  );
  const value = receipt(data, commandId, 'AMEND');
  if (
    value.registrationId !== workflowId(entry.id) ||
    value.teamId !== workflowId(entry.teamId) ||
    value.tournamentId !== workflowId(tournamentId) ||
    value.expectedVersion !== String(entry.version) ||
    value.nominationVersion !== value.version
  )
    throw invalid();
  return value;
}
