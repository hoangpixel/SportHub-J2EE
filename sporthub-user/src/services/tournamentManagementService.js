import api from '@/config/axiosClient';
import { formatOptions } from './tournamentFormats';
const root = '/admin/tournaments';
const positive = (n) => Number.isSafeInteger(n) && n > 0;
export function tournamentInput(input) {
  const keys = [
    'name',
    'description',
    'sportId',
    'registrationStart',
    'registrationEnd',
    'startDate',
    'endDate',
    'maxTeams',
    'bracketType',
    'options',
    'ranked',
    'minPlayersPerTeam',
    'maxPlayersPerTeam',
    'minRatingPoints',
    'maxRatingPoints',
    'breakDurationMinutes',
    'location',
  ];
  const result = Object.fromEntries(keys.map((k) => [k, input[k]]));
  if (input.location)
    result.location = {
      venueId: input.location.venueId ?? null,
      defaultCourtId: input.location.defaultCourtId ?? null,
    };
  if (input.options) result.options = formatOptions(input.options, Number(input.maxTeams));
  return result;
}
function view(data) {
  if (
    !data ||
    !positive(data.id) ||
    typeof data.name !== 'string' ||
    !positive(data.sportId) ||
    typeof data.status !== 'string' ||
    (data.version != null && !positive(data.version))
  )
    throw new Error('INVALID_SERVER_RESPONSE');
  return data;
}
export async function listTournaments(params, signal) {
  const { data } = await api.get(root, {
    params,
    ...(signal ? { signal } : {}),
  });
  if (
    !data ||
    !Array.isArray(data.content) ||
    !Number.isSafeInteger(data.totalElements) ||
    data.totalElements < 0 ||
    !Number.isSafeInteger(data.totalPages) ||
    !Number.isSafeInteger(data.number)
  )
    throw new Error('INVALID_SERVER_RESPONSE');
  data.content.forEach(view);
  return data;
}
export async function getTournament(id, signal) {
  const result = view((await api.get(root + '/' + id, ...(signal ? [{ signal }] : []))).data);
  if (String(result.id) !== String(id)) throw new Error('INVALID_SERVER_RESPONSE');
  return result;
}
function receipt(data) {
  view(data);
  if (!positive(data.version)) throw new Error('INVALID_SERVER_RESPONSE');
  return data;
}
export async function createTournament(input, commandId) {
  return receipt(
    (
      await api.post(root, {
        commandId,
        tournament: tournamentInput(input),
      })
    ).data,
  );
}
export async function updateTournament(id, input, expectedVersion, commandId) {
  return receipt(
    (
      await api.put(root + '/' + id, {
        commandId,
        expectedVersion,
        tournament: tournamentInput(input),
      })
    ).data,
  );
}
export async function cancelTournament(id, reason, expectedVersion, commandId) {
  return receipt(
    (
      await api.post(root + '/' + id + '/cancel', {
        reason,
        expectedVersion,
        commandId,
      })
    ).data,
  );
}
export async function previewTournament(input, entrants) {
  const { data } = await api.post(root + '/preview', {
    tournamentId: input.id ?? null,
    sportId: input.sportId,
    maxTeams: input.maxTeams,
    startDate: input.startDate,
    endDate: input.endDate,
    breakDurationMinutes: input.breakDurationMinutes,
    options: formatOptions(input.options, Number(input.maxTeams), entrants.length),
    entrants,
  });
  if (
    !data ||
    data.source !== 'HYPOTHETICAL' ||
    !Array.isArray(data.plan?.groups) ||
    !Array.isArray(data.qualificationExample) ||
    !Number.isSafeInteger(data.totalMatches)
  )
    throw new Error('INVALID_SERVER_RESPONSE');
  return data;
}
export function tournamentError(error, mutation = false) {
  if (error?.message === 'UNSUPPORTED_TEAM_COUNT')
    return 'Số đội thực tế chưa được hỗ trợ. Chỉ hỗ trợ 3–12, 16, 24 hoặc 32 đội, không vượt sức chứa.';
  const status = error?.response?.status;
  const reasons = {
    ACTIVE_SEASON_REQUIRED: 'Cần một mùa đang hoạt động cho môn thể thao này.',
    TOURNAMENT_OUTSIDE_SEASON:
      'Ngày thi đấu phải thuộc các ngày hoạt động của mùa; giờ từng trận phải nằm trong thời gian mùa.',
    SPORT_DURATION_NOT_CONFIGURED: 'Môn thể thao chưa được cấu hình thời lượng trận đấu.',
  };
  const reason = error?.response?.data?.message;
  if (status === 400 && reason === 'TOURNAMENT_VENUE_REQUIRED')
    return 'Vui lòng chọn cơ sở tổ chức trong phạm vi của tài khoản.';
  if (status === 403 && reason === 'TOURNAMENT_VENUE_FORBIDDEN')
    return 'Tài khoản không được tổ chức giải tại cơ sở hiện tại hoặc cơ sở đã chọn.';
  if (status === 409 && reasons[reason]) return `${reasons[reason]} (${reason})`;
  if (status === 400 && error.response?.data?.message === 'UNSUPPORTED_TEAM_COUNT')
    return 'Số đội thực tế chưa được hỗ trợ. Chỉ hỗ trợ 3–12, 16, 24 hoặc 32 đội, không vượt sức chứa.';
  if (status === 400) return 'Thông tin chưa hợp lệ. Kiểm tra các trường và định dạng.';
  if (status === 401) return 'Vui lòng đăng nhập lại.';
  if (status === 403) return 'Bạn chưa được cấp quyền quản lý giải đấu.';
  if (status === 404) return 'Không tìm thấy giải đấu hoặc môn thể thao.';
  if (status === 409 && error.response?.data?.message === 'TOURNAMENT_LOCATION_UNAVAILABLE')
    return 'Cơ sở/sân không còn khả dụng hoặc không phù hợp môn thể thao. Tải lại địa điểm để kiểm tra.';
  if (
    status === 503 &&
    error.response?.data?.message === 'DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT'
  )
    return 'Sân mặc định cần V7 được duyệt và triển khai. Bỏ chọn sân để lưu cơ sở và thông tin giải.';
  if (status === 409)
    return 'Dữ liệu đã thay đổi, giải đã có hoạt động hoặc thời lượng môn chưa hợp lệ. Tải lại để kiểm tra.';
  if (status === 503 && error.response?.data?.message === 'TOURNAMENT_SCHEMA_NOT_READY')
    return 'Schema giải đấu chưa sẵn sàng hoặc không khớp phiên bản. Liên hệ quản trị; không tự gửi lại.';
  if (status === 503)
    return 'Chưa triển khai schema V6 được duyệt. Chức năng ghi hiện chưa khả dụng.';
  return mutation
    ? 'Chưa xác định kết quả. Không tự gửi lại. Tải lại và đối chiếu danh sách trước khi thực hiện lệnh mới.'
    : 'Không tải được dữ liệu hợp lệ. Vui lòng thử tải lại.';
}
export function uncertainTournamentWrite(error) {
  return !error?.response || (error.response.status >= 500 && error.response.status !== 503);
}
