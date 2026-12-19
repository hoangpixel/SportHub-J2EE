
export const batchPresentations = {
  VENUE: {
    title: 'Nhập / Xuất cơ sở',
    description: 'Nhập cơ sở mới từ CSV và xuất dữ liệu trong phạm vi quản lý.',
    fields: {
      id: 'Mã cơ sở',
      ownerId: 'Mã chủ cơ sở',
      ownerUsername: 'Tài khoản chủ cơ sở',
      name: 'Tên cơ sở',
      address: 'Địa chỉ',
      ward: 'Phường / xã',
      district: 'Quận / huyện',
      city: 'Tỉnh / thành',
      phone: 'Số điện thoại',
      openTime: 'Giờ mở cửa',
      closeTime: 'Giờ đóng cửa',
      description: 'Mô tả',
      status: 'Trạng thái',
    },
    filterLabels: { keyword: 'Tìm kiếm', status: 'Trạng thái', sportId: 'Môn thể thao' },
    filterValues: { status: { ACTIVE: 'Hoạt động', INACTIVE: 'Tạm ngưng', PENDING: 'Chờ duyệt' } },
    policyTitles: ['Chính sách tạo cơ sở', 'Định dạng CSV', 'Phạm vi và dữ liệu trùng'],
  },
  COURT: {
    title: 'Nhập / Xuất sân',
    description: 'Nhập sân mới cùng lịch và bảng giá; xuất các sân bạn được phép quản lý.',
    fields: {
      id: 'Mã sân',
      venueId: 'Mã cơ sở',
      venueName: 'Cơ sở',
      sportId: 'Mã môn thể thao',
      sportName: 'Môn thể thao',
      name: 'Tên sân',
      courtType: 'Loại sân',
      capacity: 'Sức chứa',
      pricePerHour: 'Giá thường (VND)',
      peakPricePerHour: 'Giá cao điểm (VND)',
      peakStartTime: 'Bắt đầu cao điểm',
      peakEndTime: 'Kết thúc cao điểm',
      description: 'Mô tả',
      status: 'Trạng thái',
    },
    filterLabels: {
      keyword: 'Tìm kiếm',
      status: 'Trạng thái',
      sportId: 'Môn thể thao',
      venueId: 'Cơ sở',
    },
    filterValues: {
      status: { AVAILABLE: 'Hoạt động', MAINTENANCE: 'Bảo trì', INACTIVE: 'Ngừng hoạt động' },
    },
    policyTitles: ['Chính sách tạo sân', 'Cơ sở và bảng giá', 'Phạm vi dữ liệu'],
  },
  SPORT: {
    exportScope: 'all',
    exportDescription: 'Xu\u1ea5t to\u00e0n b\u1ed9 danh m\u1ee5c m\u00f4n th\u1ec3 thao',
    title: 'Nhập / Xuất môn thể thao',
    description: 'Tạo môn thể thao mới từ CSV, xuất danh mục và theo dõi tác vụ.',
    fields: {
      name: 'Tên môn thể thao',
      description: 'Mô tả',
      defaultMatchDurationMinutes: 'Thời lượng trận mặc định (phút)',
      status: 'Trạng thái',
      iconUrl: 'URL biểu tượng',
      createdAt: 'Ngày tạo',
      updatedAt: 'Ngày cập nhật',
    },
    filterLabels: { keyword: 'Tìm kiếm' },
    policyTitles: ['Chính sách nhập môn thể thao', 'Định dạng dữ liệu'],
  },
  ACCOUNT: {
    title: 'Nhập / Xuất tài khoản',
    description: 'Nhập tài khoản từ CSV, xuất dữ liệu và theo dõi lịch sử xử lý.',
    fields: {
      username: 'Tên đăng nhập',
      email: 'Email',
      fullName: 'Họ và tên',
      roles: 'Vai trò',
      status: 'Trạng thái',
    },
    filterLabels: {
      keyword: 'Tìm kiếm',
      status: 'Trạng thái',
      role: 'Vai trò',
      sortBy: 'Sắp xếp',
      direction: 'Thứ tự',
    },
    filterValues: {
      status: {
        ACTIVE: 'Đang hoạt động',
        INACTIVE: 'Ngừng hoạt động',
        BANNED: 'Bị khóa',
        SUSPENDED: 'Tạm khóa',
        DELETED: 'Đã xóa',
      },
      role: {
        USER: 'Người dùng',
        ADMIN: 'Quản trị viên',
        OWNER: 'Chủ cơ sở',
        STAFF: 'Nhân viên',
        ROLE_USER: 'Người dùng',
        ROLE_ADMIN: 'Quản trị viên',
        ROLE_OWNER: 'Chủ cơ sở',
        ROLE_STAFF: 'Nhân viên',
      },
    },
    policyTitles: ['Chính sách nhập tài khoản', 'Tự động khởi tạo Rank', 'Bảo mật mật khẩu'],
    catchUp: {
      title: 'Bổ sung Rank còn thiếu',
      targetLabel: 'ID tài khoản',
      placeholder: 'Nhập ID tài khoản USER',
      description:
        'Bổ sung Rank theo điều kiện môn thể thao và mùa giải. Elo hiện có không bị reset.',
    },
  },
};
const nonFilteringKeys = new Set([
  'sortBy',
  'direction',
  'sort',
  'order',
  'orderBy',
  'ascending',
  'page',
  'size',
  'pageSize',
]);
export function batchFilterChips(filters = {}, presentation = {}) {
  return Object.entries(filters)
    .filter(([key, value]) => !nonFilteringKeys.has(key) && value !== '' && value != null)
    .map(([key, value]) => {
      const raw = String(value),
        translated = presentation.filterValues?.[key]?.[raw];

      const fallback =
        /^(?:id|asc|desc)$/i.test(raw) || /^\d+$/.test(raw) || /^[A-Z][A-Z_]+$/.test(raw)
          ? 'Đã chọn'
          : raw;
      return {
        key,
        label: presentation.filterLabels?.[key] ?? presentation.fields?.[key] ?? 'Điều kiện',
        value: translated ?? fallback,
      };
    });
}
export const jobStatus = {
  COMPLETED: 'Hoàn tất',
  FAILED: 'Thất bại',
  STARTING: 'Đang chuẩn bị',
  STARTED: 'Đang xử lý',
  STOPPING: 'Đang dừng',
  STOPPED: 'Đã dừng',
  ABANDONED: 'Đã ngừng',
  UNKNOWN: 'Chưa xác định',
};
export const operationName = (operation) =>
  operation === 'IMPORT' ? 'Nhập dữ liệu' : operation === 'EXPORT' ? 'Xuất dữ liệu' : operation;
const codes = {
  VENUE_EXISTS: 'Cơ sở đã tồn tại trong cùng chủ sở hữu',
  COURT_EXISTS: 'Tên sân đã có tại cơ sở',
  VENUE_OUT_OF_SCOPE: 'Cơ sở nằm ngoài quyền quản lý',
  OWNER_INVALID: 'Chủ cơ sở phải là Owner đang hoạt động',
  VENUE_INVALID: 'Cơ sở chưa hoạt động hoặc chưa có giờ mở / đóng hợp lệ',
  SPORT_INVALID: 'Môn thể thao không tồn tại hoặc đã ngừng hoạt động',
  VENUE_FORMAT_INVALID: 'Kiểm tra mã Owner, tên, địa chỉ và giờ HH:mm',
  COURT_FORMAT_INVALID: 'Kiểm tra mã cơ sở, môn, sức chứa, giá và giờ HH:mm',
  SPORT_NAME_EXISTS: 'T\u00ean m\u00f4n th\u1ec3 thao \u0111\u00e3 t\u1ed3n t\u1ea1i',
  INVALID_NAME:
    'T\u00ean m\u00f4n th\u1ec3 thao b\u1eaft bu\u1ed9c, t\u1ed1i \u0111a 100 k\u00fd t\u1ef1',
  INVALID_DESCRIPTION: 'M\u00f4 t\u1ea3 t\u1ed1i \u0111a 500 k\u00fd t\u1ef1',
  INVALID_DEFAULTMATCHDURATIONMINUTES:
    'Th\u1eddi l\u01b0\u1ee3ng ph\u1ea3i l\u00e0 s\u1ed1 nguy\u00ean d\u01b0\u01a1ng h\u1ee3p l\u1ec7',
  SPORT_ROW_INVALID: 'D\u00f2ng m\u00f4n th\u1ec3 thao kh\u00f4ng c\u00f2n h\u1ee3p l\u1ec7',
  DUPLICATE_IN_FILE: 'Trùng dữ liệu trong tệp',
  USERNAME_EXISTS: 'Tên đăng nhập đã tồn tại',
  EMAIL_EXISTS: 'Email đã tồn tại',
  INVALID_USERNAME: 'Tên đăng nhập không hợp lệ',
  INVALID_EMAIL: 'Email không hợp lệ',
  INVALID_FULLNAME: 'Họ và tên không hợp lệ',
  INVALID_PASSWORD: 'Mật khẩu không hợp lệ',
  COLUMN_COUNT: 'Sai số cột',
  CREATED: 'Đã tạo',
  ROW_COMMITTED: 'Đã lưu',
  ROW_REJECTED: 'Dòng bị từ chối',
  ROW_STOPPED_RECONCILE: 'Cần đối chiếu dòng đã lưu',
  JOB_FAILED_REVIEW_COMMITTED_COUNTS_NO_AUTO_RETRY:
    'Tác vụ thất bại. Kiểm tra các dòng đã lưu; không tự gửi lại.',
  FAILED: 'Th\u1ea5t b\u1ea1i',
  SUCCESS: 'Thành công',
  REJECTED: 'Bị từ chối',
  UNRESOLVED: 'Cần đối chiếu',
};
export function errorLabel(code) {
  return codes[code] ?? `Mã kiểm tra: ${String(code)}`;
}
export function rowErrorLabels(codes = []) {
  return [...new Set(codes.map(errorLabel))];
}
export function jobTime(value) {
  if (!value) return 'Chưa có thời gian';

  const plain = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?$/.exec(value);
  if (plain)
    return `${plain[3]}/${plain[2]}/${plain[1]} ${plain[4]}:${plain[5]}:${plain[6] ?? '00'} (giờ máy chủ)`;
  if (/(?:Z|[+-]\d{2}:\d{2})$/i.test(value)) {
    const d = new Date(value);
    if (!Number.isNaN(d.getTime()))
      return `${new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'medium', timeZone: 'Asia/Ho_Chi_Minh' }).format(d)} (giờ Việt Nam)`;
  }
  return 'Thời gian chưa xác định';
}
