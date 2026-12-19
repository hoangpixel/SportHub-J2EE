import { getMyMatchHistory } from './matchHistoryService';
import { formatVietnamTimestamp } from './vietnam-time';

export const seasonReadUnavailable =
  'J2EE chưa có API danh sách mùa và kết quả lịch sử theo mùa. Không dùng Rank hiện tại thay cho thành tích cuối mùa.';
export function historyError(error) {
  return (
    {
      400: 'Bộ lọc lịch sử chưa hợp lệ.',
      401: 'Vui lòng đăng nhập lại để xem lịch sử cá nhân.',
      403: 'Bạn không có quyền xem dữ liệu này.',
      404: 'Không tìm thấy lịch sử được yêu cầu.',
      409: 'Dữ liệu lịch sử đang cần đối soát.',
      503: 'Dịch vụ lịch sử hiện chưa khả dụng.',
    }[error?.response?.status] || 'Không thể tải lịch sử. Bạn có thể chủ động tải lại.'
  );
}

export async function personalHistory(page = 0, result = '', filters = {}) {
  if (!Number.isSafeInteger(page) || page < 0 || !['', 'WIN', 'LOSS', 'DRAW'].includes(result))
    throw new Error('Bộ lọc không hợp lệ.');
  const { data } = await getMyMatchHistory(page, 10, { result: result || undefined, ...filters });
  if (
    !Array.isArray(data?.content) ||
    !Number.isSafeInteger(data.totalPages) ||
    data.totalPages < 0 ||
    !Number.isSafeInteger(data.totalElements) ||
    data.totalElements < 0 ||
    data.content.some((row) => row == null || row.matchId == null)
  )
    throw new Error('Dữ liệu lịch sử không hợp lệ.');
  return data;
}


export function recordedTime(value) {
  const time = formatVietnamTimestamp(value, 'timeSeconds', '');
  if (!time) return 'Chưa rõ thời gian';
  const fraction = value.match(/\.\d+/)?.[0] ?? '';
  return `${formatVietnamTimestamp(value, 'date')} · ${time}${fraction}`;
}
