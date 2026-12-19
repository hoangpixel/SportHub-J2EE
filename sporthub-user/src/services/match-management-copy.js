const matchStatuses = {
  CREATED: 'Chờ xếp lịch',
  SCHEDULED: 'Chờ thi đấu',
  IN_PROGRESS: 'Đang thi đấu',
  COMPLETED: 'Đã kết thúc',
  CANCELLED: 'Đã hủy',
  PENDING: 'Chờ xếp lịch',
  BYE: 'Miễn đấu',
};

const tournamentStatuses = {
  UPCOMING: 'Sắp diễn ra',
  REGISTRATION_OPEN: 'Đang mở đăng ký',
  REGISTRATION_CLOSED: 'Đã đóng đăng ký',
  ONGOING: 'Đang diễn ra',
  COMPLETED: 'Đã kết thúc',
  CANCELLED: 'Đã hủy',
};

const lookup = (labels, code) => (Object.hasOwn(labels, code) ? labels[code] : undefined);
export const matchStatusLabel = (code) => lookup(matchStatuses, code) ?? 'Chưa xác định trạng thái trận';
export const tournamentStatusLabel = (code) =>
  lookup(tournamentStatuses, code) ?? 'Chưa xác định trạng thái giải';
export const matchRoundLabel = (name) => name?.replace(/^Round\s+(\d+)\b/i, 'Vòng $1');
export const matchGroupLabel = (name) => name?.replace(/^Group ([A-Z])$/, 'Bảng $1');

const errors = {
  INVALID_MATCH_STATUS: 'Trạng thái trận trong bộ lọc không hợp lệ.',
  INVALID_MATCH_SEARCH: 'Tên đội tìm kiếm quá dài.',
  INVALID_MATCH_SCOPE: 'Trận đấu hoặc giải đấu được chọn không hợp lệ.',
  STALE_MATCH_VERSION: 'Trận đã thay đổi. Hãy tải lại trước khi thực hiện thao tác mới.',
  STALE_OR_COMPLETED_RESULT: 'Trận đã thay đổi hoặc kết quả đã được lưu. Hãy tải lại trận để kiểm tra.',
  MATCH_NOT_RECORDABLE: 'Trận không ở trạng thái cho phép ghi kết quả. Hãy tải lại trận để kiểm tra.',
  TOURNAMENT_NOT_ONGOING: 'Giải chưa ở trạng thái thi đấu. Hãy kiểm tra lại trạng thái giải.',
  UNRESOLVED_PARTICIPANTS: 'Chưa xác định đủ hai đội thi đấu.',
  EXPLICIT_SCORES_REQUIRED: 'Nhập tỷ số cho cả hai đội, kể cả khi tỷ số là 0.',
  INVALID_RESULT_COMMAND: 'Yêu cầu lưu kết quả không hợp lệ. Hãy tải lại trận và kiểm tra tỷ số.',
  KNOCKOUT_TIE_UNRESOLVED: 'Trận loại trực tiếp không được hòa. Hãy kiểm tra lại tỷ số.',
  KNOCKOUT_DRAW_INVALID: 'Trận loại trực tiếp không được hòa. Hãy kiểm tra lại tỷ số.',
  UNIQUE_ACTUAL_PLAYERS_REQUIRED: 'Chọn cầu thủ thực tế cho cả hai đội. Mỗi cầu thủ chỉ được chọn một lần.',
  PLAYER_ON_BOTH_SIDES: 'Một cầu thủ không thể thi đấu cho cả hai đội.',
  'Player is outside approved tournament roster': 'Có cầu thủ nằm ngoài đội hình đã được duyệt.',
  'Actual player count is outside tournament limits': 'Số cầu thủ đã chọn nằm ngoài giới hạn của giải.',
  EXPLICIT_FINAL_TOTALS_REQUIRED: 'Nhập tổng điểm tinh thần thể thao của cả hai đội. Điểm phải là số nguyên từ 0 trở xuống.',
  AUTHORITATIVE_FAIR_PLAY_REQUIRED: 'Chưa xác minh được điểm tinh thần thể thao. Hãy tải lại trận và kiểm tra xác nhận của hai đội.',
  ATTESTED_CURRENT_MATCH_REQUIRED: 'Hãy tải lại trận và kiểm tra xác nhận tinh thần thể thao trước khi lưu kết quả.',
  FINAL_REPORT_ALREADY_EXISTS: 'Trận đã có bản xác nhận tinh thần thể thao. Hãy tải lại trận để kiểm tra.',
  FAIR_PLAY_ATTESTATION_AFTER_RESULT: 'Kết quả đã được ghi nhận. Không thể xác nhận lại tinh thần thể thao.',
  PERSISTED_MANAGE_MATCHES_REQUIRED: 'Bạn không có quyền quản lý trận đấu này.',
  PERSISTED_MATCH_PERMISSION_REQUIRED: 'Bạn không có quyền ghi kết quả cho trận này.',
  PERSISTED_LIFECYCLE_PERMISSION_REQUIRED: 'Bạn không có quyền xếp lịch hoặc bắt đầu trận này.',
  RESULT_COMMAND_CONFLICT: 'Yêu cầu lưu kết quả xung đột với dữ liệu đã ghi. Hãy tải lại trận để kiểm tra.',
  ATTESTATION_COMMAND_CONFLICT: 'Yêu cầu xác nhận xung đột với dữ liệu đã ghi. Hãy tải lại trận để kiểm tra.',
  LIFECYCLE_COMMAND_CONFLICT: 'Yêu cầu xếp lịch hoặc bắt đầu trận xung đột với dữ liệu đã ghi. Hãy kiểm tra trạng thái trận.',
  LIFECYCLE_CONTEXT_CHANGED: 'Nguồn dữ liệu đã thay đổi. Hãy tải lại trận và đối chiếu trong đúng môi trường.',
  'Match must be SCHEDULED': 'Cần xếp lịch cho trận trước khi bắt đầu.',
  'Match is not scheduled completely': 'Lịch thi đấu chưa đầy đủ. Hãy kiểm tra sân và giờ thi đấu.',
  MATCH_LIFECYCLE_NOT_READY: 'Máy chủ hiện chưa hỗ trợ xếp lịch hoặc bắt đầu trận.',
  COURT_DAY_UNAVAILABLE: 'Sân chưa có đúng một lịch hoạt động đang bật cho ngày thi đấu (giờ Việt Nam). Hãy lưu lịch đúng thứ, bật hoạt động/khả dụng rồi thử lại.',
  COURT_HOURS_CONFLICT: 'Giờ thi đấu và khoảng nghỉ vượt giờ hoạt động sân. Hãy chọn giờ phù hợp.',
  VENUE_HOURS_CONFLICT: 'Giờ thi đấu và khoảng nghỉ vượt giờ mở cửa cơ sở.',
  COURT_BOOKING_CONFLICT: 'Sân đã có lượt đặt trong khoảng thời gian này. Hãy chọn giờ hoặc sân khác.',
  COURT_MATCH_OR_BREAK_CONFLICT: 'Sân trùng lịch trận khác hoặc khoảng nghỉ giữa các trận.',
  SEASON_SCHEDULE_CONFLICT: 'Lịch thi đấu phải nằm trong thời gian mùa xếp hạng đang diễn ra.',
  OUTSIDE_TOURNAMENT_DATES: 'Lịch thi đấu phải nằm trong thời gian diễn ra giải.',
  OUTSIDE_SEASON_WINDOW: 'Không xác minh được khoảng thời gian của mùa xếp hạng cho trận này.',
  COMPETITION_EVIDENCE_UNAVAILABLE: 'Chưa xác minh được dữ liệu thi đấu để hiển thị kết quả.',
};

export function knownMatchError(error) {
  const response = error?.response?.data;
  return lookup(errors, response?.message) ?? lookup(errors, response?.code) ??
    (!error?.response ? lookup(errors, error?.message) : undefined);
}

export function matchReadError(error, fallback) {
  const status = error?.response?.status;
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (status === 403) return 'Bạn không có quyền xem dữ liệu này.';
  return knownMatchError(error) ?? fallback;
}
