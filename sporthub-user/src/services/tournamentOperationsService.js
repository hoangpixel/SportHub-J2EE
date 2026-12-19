import api from '@/config/axiosClient';
const root = (id) => `/admin/tournaments/${id}/operations`;
function checked(data) {
  if (
    !data ||
    !Number.isSafeInteger(data.revision) ||
    data.revision < 0 ||
    !Array.isArray(data.history) ||
    typeof data.status !== 'string'
  )
    throw Error('INVALID_SERVER_RESPONSE');
  return data;
}
export async function getTournamentOperations(id, signal) {
  return checked((await api.get(root(id), ...(signal ? [{ signal }] : []))).data);
}
export async function operateTournament(id, operation, input) {
  return checked((await api.post(`${root(id)}/${operation}`, input)).data);
}
export function operationError(error) {
  const code = error?.response?.data?.message;
  const reasons = {
    LIVE_MATCHES_MUST_FINISH: 'Còn trận đang thi đấu. Hoàn tất trận trước khi thay đổi giải.',
    STALE_TOURNAMENT_OPERATION: 'Giải đã có thao tác mới. Cập nhật thông tin trước khi tiếp tục.',
    TOURNAMENT_NOT_ONGOING: 'Chỉ giải đang diễn ra mới được gia hạn hoặc dừng.',
    END_DATE_MUST_EXTEND_TO_TODAY_OR_LATER:
      'Ngày kết thúc mới phải sau ngày cũ và không trước hôm nay.',
    TOURNAMENT_OUTSIDE_SEASON: 'Ngày mới nằm ngoài thời gian mùa xếp hạng của giải.',
    ACTIVE_SEASON_REQUIRED: 'mùa xếp hạng của giải phải đang hoạt động.',
    SEASON_WINDOW_EXPIRED:
      'mùa xếp hạng đã hết thời gian. Không thể gia hạn giải trong mùa xếp hạng này.',
    IMMUTABLE_SEASON_BINDING: 'Không thể chuyển giải sang mùa xếp hạng khác.',
    COMMAND_ID_PAYLOAD_CONFLICT: 'Mã thao tác đã được sử dụng với dữ liệu khác.',
  };
  if (reasons[code]) return reasons[code];
  const status = error?.response?.status;
  if (status === 403) return 'Bạn không có quyền quản lý giải đấu.';
  if (status === 503) return 'Cần cập nhật backend và migration V18 để dùng chức năng này.';
  if (status === 400) return 'Kiểm tra ngày kết thúc và lý do (tối đa 500 ký tự).';
  if (status === 409)
    return 'Trạng thái giải hoặc mùa xếp hạng không cho phép thao tác này. Cập nhật thông tin để kiểm tra.';
  return 'Chưa xác định kết quả thao tác. Cập nhật thông tin để đối chiếu lịch sử; không gửi lại lệnh.';
}
