import api from '@/config/axiosClient';
const root = '/admin/tournaments';
const integer = (n) => Number.isSafeInteger(n) && n > 0;
const id = (v) => typeof v === 'string' && /^[1-9][0-9]*$/.test(v);
const uuid = (v) =>
  typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(v);
function reject() {
  throw new Error('INVALID_START_RESPONSE');
}
export function validateStructure(v) {
  if (
    !v ||
    v.protocol !== 'TOURNAMENT_START_V2' ||
    !uuid(v.commandId) ||
    !id(v.tournamentId) ||
    !id(v.version) ||
    !/^[0-9A-F]{64}$/.test(v.fingerprint) ||
    !/^[0-9A-F]{64}$/.test(v.generationFingerprint) ||
    !Number.isFinite(Date.parse(v.startedAt))
  )
    reject();
  for (const k of ['entrants', 'groups', 'rounds', 'fixtures', 'qualifiers', 'sources'])
    if (!Array.isArray(v[k])) reject();
  if (v.fixtures.length < 2 || v.fixtures.length > 128 || v.rounds.length < 1) reject();
  if (
    v.entrants.length < 3 ||
    v.entrants.length > 32 ||
    v.entrants.some(
      (e) =>
        !id(e.entryId) ||
        !Number.isSafeInteger(e.seed) ||
        e.seed < 0 ||
        !integer(e.drawLot) ||
        !uuid(e.materializationCommandId) ||
        !/^[0-9A-F]{64}$/.test(e.rosterFingerprint),
    ) ||
    new Set(v.entrants.map((e) => e.entryId)).size !== v.entrants.length
  )
    reject();
  const entrants = new Set(v.entrants.map((e) => e.entryId)),
    groups = new Set(v.groups.map((g) => g.number)),
    fixtures = new Map(v.fixtures.map((f) => [f.number, f])),
    rounds = new Set(v.rounds.map((r) => r.number)),
    qualifiers = new Set(v.qualifiers.map((q) => q.number));
  if (
    groups.size !== v.groups.length ||
    fixtures.size !== v.fixtures.length ||
    rounds.size !== v.rounds.length ||
    qualifiers.size !== v.qualifiers.length ||
    new Set(v.fixtures.map((f) => f.id)).size !== v.fixtures.length
  )
    reject();
  if (
    v.groups.some(
      (g) =>
        !integer(g.number) ||
        typeof g.name !== 'string' ||
        !Array.isArray(g.entries) ||
        g.entries.some((e) => !entrants.has(e)),
    ) ||
    v.rounds.some((r) => !id(r.id) || !integer(r.number))
  )
    reject();
  if (
    v.fixtures.some(
      (f) =>
        !id(f.id) ||
        !integer(f.number) ||
        !integer(f.round) ||
        !integer(f.matchNumber) ||
        !rounds.has(f.round) ||
        (f.group != null && !groups.has(f.group)) ||
        typeof f.thirdPlace !== 'boolean',
    )
  )
    reject();
  if (
    v.qualifiers.some(
      (q) => !integer(q.number) || !['GROUP_PLACE', 'ALGORITHM_SLOT'].includes(q.kind),
    )
  )
    reject();
  const destinations = new Set();
  if (v.sources.length !== 2 * v.fixtures.length) reject();
  for (const s of v.sources) {
    const f = fixtures.get(s.fixture),
      key = s.fixture + ':' + s.slot;
    if (!f || !['TEAM1', 'TEAM2'].includes(s.slot) || destinations.has(key)) reject();
    destinations.add(key);
    if (s.kind === 'Entrant') {
      if (!entrants.has(s.entryId) || s.sourceFixture != null || s.qualifier != null) reject();
    } else if (['Winner', 'Loser'].includes(s.kind)) {
      if (
        !fixtures.has(s.sourceFixture) ||
        fixtures.get(s.sourceFixture).round >= f.round ||
        s.entryId != null ||
        s.qualifier != null
      )
        reject();
    } else if (s.kind === 'Qualification') {
      if (!qualifiers.has(s.qualifier) || s.entryId != null || s.sourceFixture != null) reject();
    } else reject();
  }
  return v;
}
function path(t) {
  if (!(id(t) || integer(t))) throw new Error('INVALID_START_ID');
  return root + '/' + t;
}
export async function competitionCapabilities(t, signal) {
  const { data } = await api.get(path(t) + '/competition-capabilities', ...(signal ? [{ signal }] : []));
  if (!data || typeof data.available !== 'boolean') reject();
  return data;
}
export async function startReadiness(t, signal) {
  const { data } = await api.get(path(t) + '/start-readiness', ...(signal ? [{ signal }] : []));
  if (
    !data ||
    data.tournamentId !== String(t) ||
    typeof data.available !== 'boolean' ||
    typeof data.ready !== 'boolean' ||
    typeof data.alreadyStarted !== 'boolean' ||
    !Array.isArray(data.blockers) ||
    data.blockers.some((v) => typeof v !== 'string' || !/^[A-Z_]{1,64}$/.test(v))
  )
    reject();
  if (
    data.ready &&
    (!data.available ||
      data.alreadyStarted ||
      data.blockers.length ||
      !id(data.expectedVersion) ||
      !integer(data.officialTeams) ||
      data.officialTeams < 3 ||
      !integer(data.initialMatches))
  )
    reject();
  if (data.ready || data.alreadyStarted) {
    const o = data.options;
    if (
      !data.available ||
      !id(data.expectedVersion) ||
      BigInt(data.expectedVersion) > 9223372036854775807n ||
      (data.ready && BigInt(data.expectedVersion) === 9223372036854775807n) ||
      !integer(data.officialTeams) ||
      data.officialTeams < 3 ||
      data.officialTeams > 32 ||
      !integer(data.initialMatches) ||
      data.initialMatches > 128 ||
      !o ||
      !['RoundRobin', 'Knockout'].includes(o.fourTeams) ||
      !['ThreeGroups', 'FourGroups'].includes(o.twelveTeams) ||
      !['H2hFirst', 'GdFirst'].includes(o.tieBreaker) ||
      typeof o.hasFinal !== 'boolean' ||
      typeof o.hasThirdPlace !== 'boolean'
    )
      reject();
  }
  if (!data.ready && !data.blockers.length) reject();
  return data;
}
const blockers = {
  RUNTIME_NOT_READY: 'Chức năng khởi tạo giải chưa được bật.',
  TOURNAMENT_NOT_ELIGIBLE: 'Giải phải sắp diễn ra và môn thể thao đang hoạt động.',
  REGISTRATION_CLOSURE_REQUIRED: 'Cần bằng chứng đóng đăng ký hợp lệ.',
  PENDING_REGISTRATIONS_REMAIN: 'Vẫn còn đăng ký chờ duyệt.',
  SEASON_PROVENANCE_REQUIRED: 'Mùa, thời gian giải hoặc bằng chứng kích hoạt mùa chưa hợp lệ.',
  EXISTING_STRUCTURE_CONFLICT: 'Đã có vòng/trận hoặc cấu trúc cần đối chiếu.',
  OFFICIAL_ROSTER_EVIDENCE_REQUIRED:
    'Chưa xác minh đủ đội chính thức, đội hình đóng băng hoặc bằng chứng thành viên.',
  UNSUPPORTED_OFFICIAL_COUNT: 'Số đội chính thức không phù hợp sức chứa hoặc thể thức.',
  MANAGEMENT_VERSION_CHANGED: 'Phiên bản quản lý giải không hợp lệ hoặc đã thay đổi.',
  FORMAT_OPTIONS_INVALID: 'Cấu hình thể thức chưa hợp lệ.',
  START_CLOCK_OR_DURATION_INVALID: 'Thời điểm bắt đầu hoặc thời lượng trận chưa hợp lệ.',
  ALREADY_STARTED: 'Giải đã được khởi tạo; hãy xem cấu trúc đã lưu.',
};
export function startBlocker(code) {
  return blockers[code] || 'Máy chủ chưa xác nhận đầy đủ điều kiện bắt đầu giải.';
}
export async function getStructure(t, signal) {
  const { data } = await api.get(path(t) + '/structure', { timeout: 120000, ...(signal ? { signal } : {}) });
  const result = validateStructure(data);
  if (result.tournamentId !== String(t)) reject();
  return result;
}
export async function startTournament(t, command) {
  if (
    !uuid(command?.commandId) ||
    !(id(command.expectedVersion) || integer(command.expectedVersion))
  )
    throw new Error('INVALID_START_COMMAND');
  const { data } = await api.post(path(t) + '/start', {
    commandId: command.commandId,
    expectedVersion: command.expectedVersion,
  });
  const result = validateStructure(data);
  if (result.tournamentId !== String(t) || result.commandId !== command.commandId) reject();
  return result;
}
export function unknownStart(e) {
  return !e?.response || (e.response.status >= 500 && e.response.status !== 503);
}
export function startError(e) {
  return (
    {
      400: 'Thông tin bắt đầu giải chưa hợp lệ.',
      401: 'Vui lòng đăng nhập lại.',
      403: 'Bạn không có quyền quản lý giải trong phạm vi này.',
      404: 'Chưa có cấu trúc đã lưu.',
      409: 'Dữ liệu thay đổi hoặc chưa đủ điều kiện. Hãy tải lại.',
      503: 'Chức năng bắt đầu giải hiện chưa khả dụng.',
    }[e?.response?.status] || 'Kết quả chưa rõ. Không gửi lại; tải cấu trúc để đối chiếu lệnh gốc.'
  );
}
