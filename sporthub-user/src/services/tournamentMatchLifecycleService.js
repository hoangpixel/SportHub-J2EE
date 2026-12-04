import api from '@/config/axiosClient';
import { serverId } from './tournamentResultV2Service';
const root = (t, m) => `/admin/tournaments/${serverId(t)}/matches/${serverId(m)}`;
const uuid = (s) =>
  typeof s === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(s);
const hash = (s) => typeof s === 'string' && /^[0-9A-F]{64}$/.test(s);
const options = { timeout: 15000 };
function context(c, t, m) {
  if (
    !c ||
    !hash(c.identity) ||
    c.tournamentId !== serverId(t) ||
    c.matchId !== serverId(m) ||
    !['CREATED', 'SCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'].includes(c.status) ||
    (c.lastCommandId !== null && !uuid(c.lastCommandId))
  )
    throw Error('INVALID_LIFECYCLE_CONTEXT');
  serverId(c.version);
  return c;
}
export async function capabilities(t, m) {
  const { data } = await api.get(root(t, m) + '/lifecycle-capabilities', options);
  if (typeof data?.available !== 'boolean') throw Error('INVALID_LIFECYCLE_RESPONSE');
  if (data.available) context(data.context, t, m);
  return data;
}
export async function inspectCommand(t, m, marker, scope) {
  context(scope, t, m);
  if (!uuid(marker?.commandId) || !['schedule', 'start'].includes(marker.kind))
    throw Error('INVALID_LIFECYCLE_INTENT');
  serverId(marker.version);
  const { data } = await api.get(root(t, m) + '/lifecycle-commands/' + marker.commandId, {
    ...options,
    params: { operation: marker.kind, expectedVersion: marker.version, context: scope.identity },
  });
  const current = context(data?.context, t, m);
  if (
    current.identity !== scope.identity ||
    data.commandId !== marker.commandId ||
    data.operation !== marker.kind ||
    data.expectedVersion !== marker.version ||
    !['APPLIED', 'NOT_APPLIED', 'UNRESOLVED'].includes(data.outcome)
  )
    throw Error('INVALID_LIFECYCLE_INSPECTION');
  if (data.outcome === 'APPLIED')
    validateReceipt(data.receipt, t, m, marker.commandId, marker.version);
  else if (
    data.receipt !== null ||
    (data.outcome === 'NOT_APPLIED' &&
      !(
        BigInt(current.version) > BigInt(marker.version) ||
        (current.version === marker.version &&
          current.status === (marker.kind === 'schedule' ? 'CREATED' : 'SCHEDULED'))
      ))
  )
    throw Error('INVALID_LIFECYCLE_INSPECTION');
  return data;
}
export function prepare(kind, view, c) {
  if (
    !uuid(c.commandId) ||
    serverId(c.expectedVersion) !== view.version ||
    BigInt(c.expectedVersion) >= 9223372036854775807n
  )
    throw Error('INVALID_LIFECYCLE_COMMAND');
  if (kind === 'schedule') {
    if (
      view.status !== 'CREATED' ||
      !c.start ||
      !c.end ||
      !Number.isFinite(Date.parse(c.start)) ||
      !Number.isFinite(Date.parse(c.end)) ||
      Date.parse(c.end) <= Date.parse(c.start)
    )
      throw Error('INVALID_SCHEDULE');
    return {
      commandId: c.commandId,
      expectedVersion: c.expectedVersion,
      courtId: serverId(c.courtId),
      start: c.start,
      end: c.end,
    };
  }
  if (kind !== 'start' || view.status !== 'SCHEDULED') throw Error('SCHEDULE_REQUIRED');
  return { commandId: c.commandId, expectedVersion: c.expectedVersion };
}
export async function submit(t, m, kind, view, c) {
  const body = prepare(kind, view, c);
  const { data } = await api.post(
    root(t, m) + '/' + (kind === 'schedule' ? 'schedule-v2' : 'start-v2'),
    body,
    options,
  );
  validateReceipt(data, t, m, body.commandId, body.expectedVersion);
  return data;
}
function validateReceipt(data, t, m, commandId, version) {
  if (
    data?.protocol !== 'TOURNAMENT_MATCH_V2' ||
    data.commandId !== commandId ||
    data.tournamentId !== serverId(t) ||
    data.matchId !== serverId(m) ||
    data.version !== (BigInt(version) + 1n).toString() ||
    !hash(data.fingerprint) ||
    !hash(data.generationFingerprint) ||
    !uuid(data.startCommandId)
  )
    throw Error('INVALID_LIFECYCLE_RECEIPT');
}
export function definitelyRejected(e) {
  return [400, 401, 403, 404, 409, 422].includes(e?.response?.status);
}
export function reconciled(marker, view) {
  return (
    marker &&
    uuid(marker.commandId) &&
    /^[1-9][0-9]*$/.test(marker.version) &&
    ['schedule', 'start'].includes(marker.kind) &&
    view.lastCommandId === marker.commandId &&
    view.version === (BigInt(marker.version) + 1n).toString() &&
    view.status === (marker.kind === 'schedule' ? 'SCHEDULED' : 'IN_PROGRESS')
  );
}
export function failureMessage(e) {
  const reason = e?.response?.data?.message;
  if (e?.response?.status === 409) {
    const messages = {
      COURT_DAY_UNAVAILABLE:
        'Sân chưa có đúng một lịch hoạt động đang bật cho ngày thi đấu (giờ Việt Nam). Hãy lưu lịch đúng thứ, bật hoạt động/khả dụng rồi thử lại.',
      COURT_HOURS_CONFLICT:
        'Giờ thi đấu và khoảng nghỉ vượt giờ hoạt động sân. Hãy chọn giờ phù hợp.',
      VENUE_HOURS_CONFLICT: 'Giờ thi đấu và khoảng nghỉ vượt giờ mở cửa cơ sở.',
      COURT_BOOKING_CONFLICT:
        'Sân đã có lượt đặt trong khoảng thời gian này. Hãy chọn giờ hoặc sân khác.',
      COURT_MATCH_OR_BREAK_CONFLICT: 'Sân trùng lịch trận khác hoặc khoảng nghỉ giữa các trận.',
      SEASON_SCHEDULE_CONFLICT:
        'Lịch thi đấu phải nằm trong khoảng thời gian của Season đang hoạt động.',
      STALE_MATCH_VERSION: 'Trận đã thay đổi. Hãy tải lại trước khi thực hiện thao tác mới.',
      LIFECYCLE_CONTEXT_CHANGED:
        'Nguồn dữ liệu đã thay đổi. Hãy tải lại trận và đối chiếu trong đúng môi trường.',
    };
    if (messages[reason]) return messages[reason];
  }
  if (
    e?.response?.status === 409 &&
    typeof reason === 'string' &&
    /^[A-Z][A-Z0-9_]{1,100}$/.test(reason)
  )
    return `Máy chủ từ chối lịch/bắt đầu trận: ${reason}. Kiểm tra sân, giờ và dữ liệu mới nhất.`;
  if (e?.response?.status === 503) return 'Workflow lịch/bắt đầu trận chưa sẵn sàng trên máy chủ.';
  return null;
}
