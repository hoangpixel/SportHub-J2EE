import api from '@/config/axiosClient';
const id = (n) => typeof n === 'string' && /^[1-9][0-9]*$/.test(n);
const uuid = (n) =>
  typeof n === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(n);
const nonnegative = (n) => Number.isSafeInteger(n) && n >= 0;
const positive = (n) => nonnegative(n) && n > 0;
const nullableId = (n) => n === null || id(n);
const hash = (n) => typeof n === 'string' && /^[0-9A-F]{64}$/.test(n);
function reject() {
  throw Error('INVALID_RESULT_RESPONSE');
}
function path(t) {
  if (!(id(t) || positive(t))) throw Error('INVALID_TOURNAMENT');
  return '/admin/tournaments/' + t;
}
export function validateResults(v) {
  if (
    !v ||
    v.protocol !== 'TOURNAMENT_RESULT_V1' ||
    !id(v.tournamentId) ||
    !uuid(v.startCommandId) ||
    !hash(v.generationFingerprint) ||
    !Array.isArray(v.groups) ||
    !Array.isArray(v.matches) ||
    v.matches.length < 2 ||
    v.matches.length > 128 ||
    v.groups.length > 8
  )
    reject();
  const entries = new Set(),
    groupIds = new Set();
  for (const g of v.groups) {
    if (
      !positive(g.number) ||
      groupIds.has(g.number) ||
      typeof g.name !== 'string' ||
      typeof g.complete !== 'boolean' ||
      !Array.isArray(g.rows) ||
      g.rows.length > 32
    )
      reject();
    groupIds.add(g.number);
    for (const r of g.rows) {
      if (
        !id(r.entryId) ||
        entries.has(r.entryId) ||
        !['played', 'wins', 'draws', 'losses', 'points', 'goalsFor', 'goalsAgainst'].every((k) =>
          nonnegative(r[k]),
        ) ||
        !Number.isSafeInteger(r.goalDifference) ||
        !Number.isSafeInteger(r.fairPlay) ||
        r.fairPlay > 0 ||
        r.played !== r.wins + r.draws + r.losses ||
        r.points !== 3 * r.wins + r.draws ||
        r.goalDifference !== r.goalsFor - r.goalsAgainst
      )
        reject();
      entries.add(r.entryId);
    }
  }
  const matches = new Set(),
    fixtures = new Set();
  for (const m of v.matches) {
    if (
      !id(m.matchId) ||
      matches.has(m.matchId) ||
      !positive(m.fixture) ||
      fixtures.has(m.fixture) ||
      !positive(m.round) ||
      (m.group !== null && !groupIds.has(m.group)) ||
      typeof m.bronze !== 'boolean' ||
      !nullableId(m.homeEntryId) ||
      !nullableId(m.awayEntryId) ||
      !nullableId(m.winnerEntryId) ||
      !nullableId(m.loserEntryId) ||
      !id(m.version) ||
      (m.lastCommandId !== null && !uuid(m.lastCommandId)) ||
      typeof m.matchStatus !== 'string' ||
      typeof m.canRecord !== 'boolean'
    )
      reject();
    matches.add(m.matchId);
    fixtures.add(m.fixture);
    if (m.homeEntryId !== null && m.homeEntryId === m.awayEntryId) reject();
    const scored = m.homeScore !== null || m.awayScore !== null;
    if (scored) {
      if (
        !nonnegative(m.homeScore) ||
        !nonnegative(m.awayScore) ||
        m.homeEntryId === null ||
        m.awayEntryId === null ||
        m.matchStatus !== 'COMPLETED'
      )
        reject();
      if (m.homeScore === m.awayScore) {
        if (m.group === null || m.winnerEntryId !== null || m.loserEntryId !== null) reject();
      } else if (
        m.winnerEntryId !== (m.homeScore > m.awayScore ? m.homeEntryId : m.awayEntryId) ||
        m.loserEntryId !== (m.homeScore > m.awayScore ? m.awayEntryId : m.homeEntryId)
      )
        reject();
    } else if (m.winnerEntryId !== null || m.loserEntryId !== null || m.matchStatus === 'COMPLETED')
      reject();
    if (
      m.canRecord &&
      (scored ||
        m.homeEntryId === null ||
        m.awayEntryId === null ||
        m.matchStatus !== 'IN_PROGRESS')
    )
      reject();
  }
  return v;
}
export async function capabilities(t) {
  const { data } = await api.get(path(t) + '/results-capabilities');
  if (!data || typeof data.writable !== 'boolean') reject();
  return data;
}
export async function readResults(t) {
  const { data } = await api.get(path(t) + '/results');
  const v = validateResults(data);
  if (v.tournamentId !== String(t)) reject();
  return v;
}
export async function recordResult(t, m, c) {
  if (
    !id(String(m)) ||
    !uuid(c?.commandId) ||
    !id(c.expectedVersion) ||
    !nonnegative(c.homeScore) ||
    !nonnegative(c.awayScore)
  )
    throw Error('INVALID_RESULT_COMMAND');
  const { data } = await api.post(path(t) + '/matches/' + m + '/result', {
    commandId: c.commandId,
    expectedVersion: c.expectedVersion,
    homeScore: c.homeScore,
    awayScore: c.awayScore,
  });
  if (
    !data ||
    data.protocol !== 'TOURNAMENT_RESULT_V1' ||
    data.commandId !== c.commandId ||
    data.tournamentId !== String(t) ||
    data.matchId !== String(m) ||
    data.version !== (BigInt(c.expectedVersion) + 1n).toString() ||
    !hash(data.fingerprint) ||
    !hash(data.generationFingerprint) ||
    !uuid(data.startCommandId)
  )
    reject();
  return data;
}
export function uncertain(e) {
  return !e?.response || e.response.status >= 500;
}
export function resultError(e) {
  return (
    {
      400: 'Invalid score command.',
      401: 'Please sign in again.',
      403: 'No permission to record this match.',
      404: 'Persisted match results unavailable.',
      409: 'Result/version/participant conflict. Reload authoritative data.',
      503: 'Result storage and settlement are not approved.',
    }[e?.response?.status] ||
    'Outcome unknown. Do not resend; reload and reconcile the original command.'
  );
}
