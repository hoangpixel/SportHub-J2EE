import api from '@/config/axiosClient';
export function validateTeamLogo(file) {
  if (
    !file ||
    !['image/png', 'image/jpeg', 'image/webp'].includes(file.type) ||
    !file.size ||
    file.size > 5 * 1024 * 1024
  )
    throw Error('Chọn ảnh JPG, PNG hoặc WEBP, tối đa 5MB.');
}
export async function uploadTeamLogo(file, teamId) {
  validateTeamLogo(file);
  const body = new FormData();
  body.append('file', file);
  const { data } = await api.post('/teams/logo', body, {
    params: teamId ? { teamId } : undefined,
    headers: { 'Content-Type': undefined },
    timeout: 30000,
  });
  let url;
  try {
    url = new URL(data?.url);
  } catch {
    throw Error('Chưa xác minh được ảnh tải lên. Vui lòng thử lại.');
  }
  if (url.protocol !== 'https:' || url.username || url.password || url.href.length > 500)
    throw Error('Đường dẫn ảnh máy chủ không hợp lệ.');
  return data.url;
}
