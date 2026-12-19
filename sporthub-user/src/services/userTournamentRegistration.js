import client from '@/config/axiosClient';
import { workflowId, workflowError, nominationReceipt } from './seasonRegistrationV2';
const registrationTimes = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh',
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

export function registrationTimeLabel(date, end = false) {
  if (typeof date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return '';
  const utc = Date.parse(date + 'T00:00:00Z');
  if (!Number.isFinite(utc)) return '';
  return registrationTimes.format(utc + (end ? 86_400_000 : 0)) + ' (giờ Việt Nam)';
}

const registrationConflicts = {
  SPORT_INACTIVE: 'Môn thể thao của giải đã ngừng hoạt động và không nhận đăng ký mới.',
  REGISTRATION_CLOSED: 'Giải đã đóng đăng ký hoặc không còn ở trạng thái nhận đăng ký.',
  INVALID_REGISTRATION_WINDOW: 'Lịch đăng ký của giải chưa hợp lệ. Hãy liên hệ ban tổ chức.',
  ACTIVE_SEASON_REQUIRED: 'Môn này chưa có mùa giải đang hoạt động để nhận đăng ký.',
  BOUND_SEASON_NOT_ACTIVE: 'Mùa gắn với giải hiện không còn hoạt động.',
  TOURNAMENT_OUTSIDE_SEASON: 'Thời gian thi đấu nằm ngoài mùa của giải. Hãy liên hệ ban tổ chức.',
  TEAM_SPORT_INACTIVE: 'Đội hoặc môn thể thao hiện không hoạt động.',
  TEAM_SPORT_MISMATCH: 'Môn thể thao của đội không khớp với giải.',
  TEAM_OWNER_INACTIVE: 'Đội hoặc tài khoản chủ đội hiện không hoạt động.',
  PAYMENT_UNSUPPORTED: 'Đăng ký qua trang này chưa hỗ trợ giải có phí.',
  MEMBERSHIP_INVENTORY_CHANGED: 'Danh sách thành viên vừa thay đổi. Hãy tải lại đội.',
  NOMINEE_INACTIVE: 'Một hoặc nhiều cầu thủ đã chọn có tài khoản ngừng hoạt động.',
  NOMINEE_MEMBERSHIP_NOT_ACTIVE:
    'Một hoặc nhiều cầu thủ chưa có tư cách thành viên đang hoạt động. Người được mời cần tự chấp nhận lời mời trước khi được chọn.',
  INCOMPLETE_MEMBERSHIP:
    'Một hoặc nhiều cầu thủ đã chọn không còn là thành viên hợp lệ. Hãy tải lại đội.',
  EXISTING_RANK_REQUIRED: 'Một hoặc nhiều cầu thủ chưa có Rank của môn này.',
  EXACT_SEASON_ENROLLMENT_REQUIRED: 'Một hoặc nhiều cầu thủ chưa có ghi danh hợp lệ trong mùa này.',
  EXISTING_RANK_ENROLLMENT_REQUIRED:
    'Một hoặc nhiều cầu thủ chưa có Rank và ghi danh hợp lệ trong mùa này.',
  PLAYER_OUTSIDE_RATING_BOUNDS: 'Điểm Rank của một hoặc nhiều cầu thủ nằm ngoài giới hạn của giải.',
  DUPLICATE_REGISTRATION: 'Đội đã có đăng ký cho giải này. Hãy tải lại trạng thái.',
};

export function userTournamentError(e, tournament) {
  const status = e?.response?.status,
    code = e?.response?.data?.message;
  if (status === 409) {
    if (code === 'REGISTRATION_NOT_OPEN_YET') {
      const opens = registrationTimeLabel(tournament?.registrationStart);
      return opens
        ? 'Giải chưa mở đăng ký. Giờ mở: ' + opens + '.'
        : 'Giải chưa đến giờ mở đăng ký.';
    }
    if (code === 'REGISTRATION_WINDOW_ENDED') {
      const closes = registrationTimeLabel(tournament?.registrationEnd, true);
      return closes ? 'Giải đã hết hạn đăng ký lúc ' + closes + '.' : 'Giải đã hết hạn đăng ký.';
    }
    if (Object.hasOwn(registrationConflicts, code)) return registrationConflicts[code];
  }
  return (
    {
      409: 'Điều kiện đăng ký chưa được xác nhận. Hãy tải lại dữ liệu hoặc liên hệ ban tổ chức.',
      422: 'Đội hoặc danh sách người chơi không đáp ứng điều kiện giải.',
      503: 'Đăng ký hiện chưa khả dụng trên máy chủ.',
    }[status] || workflowError(e)
  );
}
export async function registrationPreparation(tournamentId, teamId) {
  const tournament = workflowId(tournamentId),
    team = workflowId(teamId);
  const { data } = await client.get(
    '/workflows/v2/tournaments/' + tournament + '/registration-preparation',
    { timeout: 15000, params: { teamId: team } },
  );
  if (
    data?.tournamentId !== tournament ||
    data.teamId !== team ||
    !Number.isInteger(data.minimum) ||
    data.minimum < 1 ||
    !Number.isInteger(data.maximum) ||
    data.maximum < data.minimum ||
    data.maximum > 100 ||
    !Array.isArray(data.players) ||
    !Number.isFinite(Date.parse(data.observedAt))
  )
    throw Error('INVALID_REGISTRATION_PREPARATION');
  workflowId(data.seasonId);
  for (const p of data.players) {
    workflowId(p.userId);
    workflowId(p.membershipId);
    workflowId(p.generation);
  }
  if (new Set(data.players.map((p) => p.userId)).size !== data.players.length)
    throw Error('INVALID_REGISTRATION_PREPARATION');
  return data;
}



export function reconcileNomination(tournamentId, intent, data) {
  const receipt = nominationReceipt(intent?.receipt, tournamentId, intent);
  const sameSet = (a, b) =>
    Array.isArray(a) &&
    Array.isArray(b) &&
    a.length > 0 &&
    a.length === b.length &&
    new Set(a).size === a.length &&
    new Set(b).size === b.length &&
    JSON.stringify(a.map(workflowId).sort()) === JSON.stringify(b.map(workflowId).sort());
  const row = data?.content?.[0];
  if (
    data?.tournamentId !== workflowId(tournamentId) ||
    data?.teamId !== workflowId(intent.teamId) ||
    data?.seasonId !== receipt.seasonId ||
    data?.content?.length !== 1 ||
    !row ||
    row.id !== receipt.registrationId ||
    row.teamId !== receipt.teamId ||
    !sameSet(row.nominatedUserIds, intent.players)
  )
    throw Error('UNCONFIRMED_REGISTRATION_IDENTITY');
  const version = BigInt(workflowId(row.version)),
    revision = BigInt(workflowId(row.nominationVersion));

  if (
    !['PENDING', 'APPROVED', 'REJECTED'].includes(row.status) ||
    version < BigInt(receipt.version) ||
    revision < BigInt(receipt.nominationVersion) ||
    (row.status === 'PENDING' ? version !== revision : version !== revision + 1n)
  )
    throw Error('UNCONFIRMED_REGISTRATION_VERSION');
  return row;
}

export async function recoverNominationReceipt(tournamentId, intent) {
  if (
    !intent ||
    !['SUBMIT', 'AMEND'].includes(intent.operation) ||
    typeof intent.commandId !== 'string' ||
    !/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(intent.commandId)
  )
    throw Error('INVALID_RECOVERY_INTENT');
  const { data } = await client.get(
    '/workflows/v2/tournaments/' +
      workflowId(tournamentId) +
      '/registration-commands/' +
      intent.commandId,
    { timeout: 15000, params: { teamId: workflowId(intent.teamId) } },
  );
  const recovered = {
    ...intent,
    registrationId:
      intent.registrationId ??
      (intent.operation === 'AMEND' ? data?.receipt?.registrationId : null),
    receipt: data?.receipt,
  };
  nominationReceipt(recovered.receipt, tournamentId, recovered);
  const ids = data?.memberUserIds;
  if (
    !Array.isArray(ids) ||
    !Array.isArray(intent.players) ||
    !ids.length ||
    ids.length !== intent.players.length ||
    new Set(ids).size !== ids.length ||
    new Set(intent.players).size !== intent.players.length ||
    JSON.stringify(ids.map(workflowId).sort()) !==
      JSON.stringify(intent.players.map(workflowId).sort())
  )
    throw Error('RECOVERY_NOMINATIONS_CHANGED');
  return recovered;
}
