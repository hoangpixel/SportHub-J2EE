import api from '@/config/axiosClient';
export function validateTournamentImage(file) {
  if (
    !file ||
    !['image/jpeg', 'image/png', 'image/webp'].includes(file.type) ||
    file.size === 0 ||
    file.size > 5 * 1024 * 1024
  )
    throw Error('Chọn ảnh JPG, PNG hoặc WEBP, tối đa 5 MB.');
}
export function validImageUrl(value) {
  if (!value?.trim()) return true;
  try {
    const u = new URL(value.trim());
    return (
      ['http:', 'https:'].includes(u.protocol) &&
      !!u.hostname &&
      !u.username &&
      !u.password &&
      value.trim().length <= 1000
    );
  } catch {
    return false;
  }
}
export async function uploadTournamentImage(file) {
  validateTournamentImage(file);
  const body = new FormData();
  body.append('file', file);
  const { data } = await api.post('/admin/tournaments/images/upload', body, {
    headers: { 'Content-Type': undefined },
    timeout: 30000,
  });
  if (!validImageUrl(data?.imageUrl) || !data?.imageUrl)
    throw Error('Máy chủ chưa trả ảnh hợp lệ.');
  return data.imageUrl;
}
export async function getTournamentImage(id) {
  return (await api.get('/admin/tournaments/' + id + '/image')).data;
}
export async function saveTournamentImage(id, imageUrl, expectedVersion) {
  return (
    await api.put('/admin/tournaments/' + id + '/image', {
      imageUrl: imageUrl?.trim() || null,
      expectedVersion,
    })
  ).data;
}
export function imageError(error) {
  if (error?.response?.status === 503)
    return 'Kho ảnh chưa sẵn sàng. Bạn có thể dùng link ảnh hoặc thử lại sau.';
  if (error?.response?.status === 409)
    return 'Ảnh đã thay đổi. Đóng form và mở lại để tải thông tin mới nhất.';
  if (error?.response?.status === 403) return 'Bạn không có quyền cập nhật ảnh giải.';
  return error?.response
    ? 'Không thể lưu ảnh. Kiểm tra link hoặc file rồi thử lại.'
    : error?.message || 'Không thể tải ảnh.';
}
