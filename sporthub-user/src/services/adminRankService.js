import axiosClient from '@/config/axiosClient';

export const RANK_TIERS = [
  'IRON',
  'BRONZE',
  'SILVER',
  'GOLD',
  'PLATINUM',
  'EMERALD',
  'DIAMOND',
  'MASTER',
  'GRANDMASTER',
  'CHALLENGER',
];
const root = '/admin/user-sport-ranks';
const id = (value) =>
  typeof value === 'string' && /^[1-9][0-9]*$/.test(value) && BigInt(value) <= 9223372036854775807n;
const text = (value) => typeof value === 'string' && value.length > 0;
export function validateRank(row) {
  if (
    !row ||
    !id(row.id) ||
    !id(row.userId) ||
    !id(row.sportId) ||
    !text(row.username) ||
    !text(row.email) ||
    !text(row.sportName) ||
    !text(row.rankTier) ||
    (row.fullName != null && typeof row.fullName !== 'string') ||
    ['createdAt', 'updatedAt'].some((key) => row[key] != null && typeof row[key] !== 'string') ||
    !Number.isInteger(row.ratingPoints) ||
    row.ratingPoints < -2147483648 ||
    row.ratingPoints > 2147483647 ||
    !['wins', 'losses', 'draws', 'rankedMatches'].every(
      (key) => Number.isSafeInteger(row[key]) && row[key] >= 0,
    )
  )
    throw new Error('INVALID_RANK_RESPONSE');
  return row;
}
export async function getAdminRanks({
  keyword = '',
  sportId = '',
  tier = '',
  page = 0,
  size = 20,
} = {}) {
  const { data } = await axiosClient.get(root, {
    params: { keyword, sportId: sportId || undefined, tier: tier || undefined, page, size },
  });
  if (
    !data ||
    !Array.isArray(data.content) ||
    data.number !== page ||
    data.size !== size ||
    !Number.isSafeInteger(data.totalElements) ||
    data.totalElements < 0 ||
    !Number.isSafeInteger(data.totalPages) ||
    data.totalPages < 0 ||
    data.totalPages !== Math.ceil(data.totalElements / size) ||
    data.content.length > size ||
    data.totalElements < data.content.length
  )
    throw new Error('INVALID_RANK_PAGE');
  data.content.forEach(validateRank);
  return data;
}
export async function getAdminRank(rankId) {
  if (!id(rankId)) throw new Error('INVALID_RANK_ID');
  const { data } = await axiosClient.get(root + '/' + rankId);
  const row = validateRank(data);
  if (row.id !== rankId) throw new Error('RANK_ID_MISMATCH');
  return row;
}
export function rankReadError(error) {
  switch (error.response?.status) {
    case 400:
      return 'Bộ lọc hoặc mã Rank không hợp lệ.';
    case 401:
      return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
    case 403:
      return 'Bạn chưa được cấp quyền xem Rank người dùng hoặc quyền đã bị thu hồi.';
    case 404:
      return 'Không tìm thấy Rank đã lưu. Không tự tạo Rank thay thế.';
    case 503:
      return 'Dịch vụ đọc Rank tạm thời chưa khả dụng.';
    default:
      return 'Không tải được dữ liệu Rank hợp lệ. Vui lòng thử tải lại.';
  }
}
