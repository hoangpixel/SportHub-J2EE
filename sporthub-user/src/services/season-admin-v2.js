import * as workflow from './seasonRegistrationV2';

export function vietnamTimeToUtc(value) {
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(value || ''))
    throw Error('Chọn ngày giờ Việt Nam hợp lệ.');
  const date = new Date(value + '+07:00');
  if (
    !Number.isFinite(date.getTime()) ||
    new Date(date.getTime() + 7 * 3600000).toISOString().slice(0, 16) !== value
  )
    throw Error('Chọn ngày giờ Việt Nam hợp lệ.');
  return date.toISOString();
}
export const vietnamDate = (value) =>
  value
    ? new Intl.DateTimeFormat('vi-VN', {
        timeZone: 'Asia/Ho_Chi_Minh',
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hourCycle: 'h23',
      }).format(new Date(value))
    : '—';
export const seasonRow = (row) => ({
  ...row,
  seasonNumber: row.number,
  enrollmentCount: row.enrolledUsers,
});
export function seasonUiError(error) {
  if (error?.response?.status === 503)
    return 'Chức năng quản lý mùa hiện chưa khả dụng. Vui lòng thử lại sau.';
  return workflow.workflowError(error);
}

export async function findSeason(sportId, predicate) {
  let page = 0;
  for (;;) {
    const result = await workflow.seasonList(sportId, page);
    const row = result.content.find(predicate);
    if (row) return seasonRow(row);
    if (BigInt((page + 1) * 20) >= BigInt(result.total))
      throw Object.assign(Error('SEASON_NOT_FOUND'), { response: { status: 404 } });
    if (!result.content.length) throw Error('INCONSISTENT_SEASON_INVENTORY');
    page++;
  }
}
export const readSeason = (sportId, id) => findSeason(sportId, (row) => row.id === String(id));
