import api from '@/config/axiosClient';
import { validateResults } from './tournamentResultsService';
import { knownMatchError, matchReadError } from './match-management-copy';
const MAX = 9223372036854775807n;
export function serverId(value) {
  const s = typeof value === 'string' ? value : Number.isSafeInteger(value) ? String(value) : '';
  if (!/^[1-9][0-9]*$/.test(s) || BigInt(s) > MAX) throw Error('INVALID_V2_ID');
  return s;
}
const uuid = (s) =>
  typeof s === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(s);
const hash = (s) => typeof s === 'string' && /^[0-9A-F]{64}$/.test(s);
const nullable = (v) => (v === null ? null : serverId(v));
const reject = () => {
  throw Error('INVALID_V2_RESPONSE');
};
const root = (t, m) => '/admin/tournaments/' + serverId(t) + '/matches/' + serverId(m);
const options = { timeout: 15000 };
export async function fixtures(t, page = 0, signal) {
  if (!Number.isSafeInteger(page) || page < 0) throw Error('INVALID_PAGE');
  const { data } = await api.get('/staff/matches', {
    ...options,
    ...(signal ? { signal } : {}),
    params: { tournamentId: serverId(t), page, size: 20 },
  });
  if (
    !data ||
    !Array.isArray(data.content) ||
    data.content.length > 20 ||
    data.number !== page ||
    data.size !== 20 ||
    !Number.isSafeInteger(data.totalElements) ||
    data.totalElements < 0 ||
    !Number.isSafeInteger(data.totalPages) ||
    data.totalPages < 0 ||
    data.content.length > data.totalElements
  )
    reject();
  const seen = new Set();
  const content = data.content.map((r) => {
    const id = serverId(r.id);
    if (seen.has(id) || serverId(r.tournamentId) !== serverId(t) || typeof r.status !== 'string')
      reject();
    seen.add(id);
    const a = nullable(r.team1TournamentTeamId),
      b = nullable(r.team2TournamentTeamId);
    if (a !== null && a === b) reject();
    return {
      ...r,
      id,
      tournamentId: serverId(t),
      team1TournamentTeamId: a,
      team2TournamentTeamId: b,
      team1Name: typeof r.team1Name === 'string' ? r.team1Name : null,
      team2Name: typeof r.team2Name === 'string' ? r.team2Name : null,
    };
  });
  return { ...data, content };
}
export function validateMatch(data, t, m) {
  if (
    !data ||
    data.tournamentId !== serverId(t) ||
    data.matchId !== serverId(m) ||
    !['CREATED', 'SCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'].includes(data.status) ||
    !['GROUP', 'KNOCKOUT'].includes(data.stage)
  )
    reject();
  serverId(data.version);
  nullable(data.homeEntryId);
  nullable(data.awayEntryId);
  if (
    (data.homeEntryId !== null && data.homeEntryId === data.awayEntryId) ||
    (data.lastCommandId !== null && !uuid(data.lastCommandId)) ||
    (data.attestationCommandId !== null && !uuid(data.attestationCommandId))
  )
    reject();
  return data;
}
export async function readMatch(t, m) {
  return validateMatch((await api.get(root(t, m) + '/result-v2', options)).data, t, m);
}
export async function readCompetition(t, m) {
  const data = validateResults(
    (await api.get(root(t, m) + '/competition-results-v2', { ...options, timeout: 120000 })).data,
  );
  if (data.tournamentId !== serverId(t) || !data.matches.some((row) => row.matchId === serverId(m)))
    reject();
  return data;
}
export async function frozenPlayers(entry) {
  const { data } = await api.get('/staff/matches/roster/' + serverId(entry), options);
  if (!Array.isArray(data) || !data.length || data.length > 100) reject();
  const ids = data.map(serverId);
  if (new Set(ids).size !== ids.length) reject();
  return ids;
}
export async function frozenPlayerDetails(entry) {
  const { data } = await api.get('/staff/matches/roster/' + serverId(entry) + '/players', options);
  if (!Array.isArray(data) || !data.length || data.length > 100) reject();
  const seen = new Set();
  return data.map((p) => {
    const userId = serverId(p.userId);
    if (seen.has(userId) || typeof p.fullName !== 'string' || !p.fullName.trim()) reject();
    seen.add(userId);
    return { userId, fullName: p.fullName.trim() };
  });
}
function command(c) {
  if (!uuid(c?.commandId)) throw Error('INVALID_V2_UUID');
  const v = serverId(c.expectedVersion);
  if (BigInt(v) >= MAX) throw Error('INVALID_V2_VERSION');
  return v;
}
function integer(n, min, max) {
  if (!Number.isInteger(n) || n < min || n > max) throw Error('INVALID_EXPLICIT_INTEGER');
  return n;
}
export function selectedPlayers(first, second, homeRoster, awayRoster) {
  const normalize = (ids, allowed) => {
    if (!Array.isArray(ids) || !ids.length || ids.length > 100)
      throw Error('ACTUAL_PLAYERS_REQUIRED');
    const out = ids.map(serverId);
    if (new Set(out).size !== out.length || out.some((id) => !allowed.includes(id)))
      throw Error('INVALID_ACTUAL_PLAYERS');
    return out.sort((a, b) => (BigInt(a) < BigInt(b) ? -1 : 1));
  };
  const a = normalize(first, homeRoster),
    b = normalize(second, awayRoster);
  if (a.some((id) => b.includes(id))) throw Error('PLAYER_ON_BOTH_SIDES');
  return [a, b];
}
export async function attest(t, m, c) {
  const version = command(c),
    home = integer(c.homeFairPlay, -2147483648, 0),
    away = integer(c.awayFairPlay, -2147483648, 0);
  const { data } = await api.post(
    root(t, m) + '/fair-play-attestation',
    { commandId: c.commandId, expectedVersion: version, homeFairPlay: home, awayFairPlay: away },
    options,
  );
  if (
    !data ||
    data.protocol !== 'FAIR_PLAY_ATTEST_V1' ||
    data.commandId !== c.commandId ||
    data.matchId !== serverId(m) ||
    data.tournamentId !== serverId(t) ||
    data.version !== '1' ||
    !hash(data.fingerprint) ||
    !hash(data.auditFingerprint) ||
    !/^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}[.][0-9]{6}Z$/.test(data.finalizedAt) ||
    !Number.isFinite(Date.parse(data.finalizedAt))
  )
    reject();
  return data;
}
export async function record(t, m, c, view, homeRoster, awayRoster) {
  const version = command(c);
  validateMatch(view, t, m);
  if (
    view.version !== version ||
    view.status !== 'IN_PROGRESS' ||
    !view.attestationCommandId ||
    c.commandId === view.attestationCommandId
  )
    throw Error('ATTESTED_CURRENT_MATCH_REQUIRED');
  const home = integer(c.homeScore, 0, 2147483647),
    away = integer(c.awayScore, 0, 2147483647);
  if (home === away && view.stage !== 'GROUP') throw Error('KNOCKOUT_DRAW_INVALID');
  const [team1Players, team2Players] = selectedPlayers(
    c.team1Players,
    c.team2Players,
    homeRoster,
    awayRoster,
  );
  const { data } = await api.post(
    root(t, m) + '/result-v2',
    {
      commandId: c.commandId,
      expectedVersion: version,
      homeScore: home,
      awayScore: away,
      team1Players,
      team2Players,
    },
    options,
  );
  if (
    !data ||
    data.protocol !== 'TOURNAMENT_MATCH_V2' ||
    data.commandId !== c.commandId ||
    data.tournamentId !== serverId(t) ||
    data.matchId !== serverId(m) ||
    data.version !== (BigInt(version) + 1n).toString() ||
    !hash(data.fingerprint) ||
    !hash(data.generationFingerprint) ||
    !uuid(data.startCommandId)
  )
    reject();
  return data;
}
export function unknownOutcome(e) {
  return !e?.response || e.response.status >= 500;
}
export function errorMessage(e) {
  return (
    knownMatchError(e) ??
    {
      400: 'Dữ liệu chưa hợp lệ. Kiểm tra hai đội và người chơi đã chọn.',
      401: 'Vui lòng đăng nhập lại.',
      403: 'Máy chủ từ chối quyền hoặc phạm vi quản lý trận.',
      404: 'Không tìm thấy trận đấu đã lưu.',
      409: 'Phiên bản, đội hình hoặc bằng chứng đã thay đổi. Hãy tải lại dữ liệu.',
      503: 'Chức năng kết quả trận đấu hiện chưa khả dụng. Không thể ghi dữ liệu.',
    }[e?.response?.status] ?? 'Kết quả chưa rõ. Không gửi lại; tải lại để đối chiếu lệnh gốc.'
  );
}


export function operatorError(e, phase = 'read') {
  const status = e?.response?.status;
  if (phase === 'roster') {
    if (status === 400)
      return 'Không tải được đội hình hoặc họ tên cầu thủ do máy chủ từ chối yêu cầu. Bạn chưa nhập sai tỷ số. Hãy tải lại trận đấu; nếu vẫn lỗi, kiểm tra phiên bản backend.';
    if (['OVERLAPPING_FROZEN_ROSTERS', 'ROSTER_NAMES_CHANGED'].includes(e?.message))
      return 'Đội hình hai đội chưa khớp dữ liệu đã chốt. Không thể ghi kết quả; hãy kiểm tra đội hình trong giải đấu.';
    return matchReadError(e, 'Không tải được đội hình đã chốt. Hãy tải lại trận để kiểm tra.');
  }
  if (phase === 'read') {
    const known = knownMatchError(e);
    if (known) return known;
    if (status === 400)
      return 'Không tải được thông tin trận đấu: máy chủ từ chối yêu cầu đọc. Hãy đóng và mở lại đúng trận; đây chưa phải lỗi nhập tỷ số.';
    if (status === 409)
      return 'Trạng thái hoặc bằng chứng trận vừa thay đổi. Bấm Tải lại trận đấu để lấy dữ liệu mới; chưa gửi thao tác ghi nào.';
    if (status === 503) return 'Thông tin trận đấu hiện chưa khả dụng. Hãy thử tải lại sau.';
    return matchReadError(e, 'Chưa tải được dữ liệu trận đấu. Hãy thử tải lại.');
  }
  if (phase === 'standings')
    return matchReadError(e, 'Chưa tải được bảng xếp hạng. Hãy thử tải lại.');
  if (unknownOutcome(e))
    return phase === 'attest'
      ? 'Chưa xác định được xác nhận tinh thần thể thao đã được lưu hay chưa. Hãy tải lại trận để kiểm tra trước khi thao tác tiếp.'
      : 'Chưa xác định được tỷ số đã được lưu hay chưa. Hãy tải lại trận để kiểm tra trước khi thao tác tiếp.';
  const known = knownMatchError(e);
  if (known) return known;
  if (status === 400)
    return phase === 'attest'
      ? 'Chưa lưu được xác nhận tinh thần thể thao. Nhập số nguyên từ 0 trở xuống cho cả hai đội và đánh dấu xác nhận.'
      : 'Chưa lưu được tỷ số. Kiểm tra số nguyên không âm, cầu thủ thực tế của cả hai đội và kết quả thắng/thua nếu là loại trực tiếp.';
  if ([401, 403, 404].includes(status)) return errorMessage(e);
  return phase === 'attest'
    ? 'Máy chủ từ chối xác nhận tinh thần thể thao. Hãy tải lại trận để kiểm tra.'
    : 'Máy chủ từ chối lưu tỷ số. Hãy tải lại trận để kiểm tra.';
}
