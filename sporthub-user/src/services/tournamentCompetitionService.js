import api from '@/config/axiosClient';
const id = (v) =>
  typeof v === 'string' && /^[1-9][0-9]*$/.test(v) && BigInt(v) <= 9223372036854775807n;
const integer = (v) => Number.isSafeInteger(v) && v > 0;
const score = (v) => Number.isSafeInteger(v) && v >= 0;
const fail = () => {
  throw Error('INVALID_COMPETITION_EVIDENCE');
};
export function adaptCompetition(data, tournamentId) {
  if (
    !data ||
    data.protocol !== 'TOURNAMENT_COMPETITION_V1' ||
    !id(data.tournamentId) ||
    data.tournamentId !== tournamentId ||
    !['UPCOMING', 'ONGOING', 'COMPLETED', 'CANCELLED'].includes(data.status) ||
    !['PENDING', 'VERIFIED'].includes(data.dataStatus) ||
    ![
      'CONFIRMED',
      'PENDING',
      'NOT_APPLICABLE',
      'CANCELLED',
      'AWAITING_OFFICIAL_COMPLETION',
    ].includes(data.championshipStatus) ||
    ![data.entries, data.rounds, data.groups].every(Array.isArray) ||
    data.entries.length > 32 ||
    data.rounds.length > 128 ||
    data.groups.length > 8
  )
    fail();
  const entries = new Map(),
    teams = new Set(),
    roundIds = new Set(),
    roundNumbers = new Set(),
    matches = new Map(),
    groups = new Map();
  for (const e of data.entries) {
    if (
      !id(e.entryId) ||
      !id(e.teamId) ||
      entries.has(e.entryId) ||
      teams.has(e.teamId) ||
      typeof e.name !== 'string' ||
      !e.name.trim() ||
      (e.logoUrl !== null && typeof e.logoUrl !== 'string')
    )
      fail();
    entries.set(e.entryId, e);
    teams.add(e.teamId);
  }
  for (const g of data.groups) {
    if (
      !integer(g.number) ||
      groups.has(g.number) ||
      typeof g.name !== 'string' ||
      !Array.isArray(g.entryIds) ||
      new Set(g.entryIds).size !== g.entryIds.length ||
      g.entryIds.some((id) => !entries.has(id))
    )
      fail();
    groups.set(g.number, g);
  }
  const fixtures = new Set();
  for (const r of data.rounds) {
    if (
      !id(r.id) ||
      !integer(r.number) ||
      roundIds.has(r.id) ||
      roundNumbers.has(r.number) ||
      typeof r.name !== 'string' ||
      !['GROUP', 'KNOCKOUT'].includes(r.kind) ||
      !Array.isArray(r.matches) ||
      !r.matches.length
    )
      fail();
    roundIds.add(r.id);
    roundNumbers.add(r.number);
    for (const m of r.matches) {
      if (
        !id(m.id) ||
        matches.has(m.id) ||
        !integer(m.fixture) ||
        fixtures.has(m.fixture) ||
        !integer(m.order) ||
        typeof m.thirdPlace !== 'boolean' ||
        typeof m.isFinal !== 'boolean' ||
        !['CREATED', 'SCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'].includes(m.status) ||
        ![m.homeEntryId, m.awayEntryId, m.winnerEntryId].every(
          (x) => x === null || entries.has(x),
        ) ||
        (m.homeEntryId !== null && m.homeEntryId === m.awayEntryId) ||
        (r.kind === 'GROUP' ? !groups.has(m.group) || m.thirdPlace || m.isFinal : m.group !== null)
      )
        fail();
      const scored = m.homeScore !== null || m.awayScore !== null;
      if (
        scored
          ? !score(m.homeScore) ||
            !score(m.awayScore) ||
            m.status !== 'COMPLETED' ||
            !m.homeEntryId ||
            !m.awayEntryId
          : m.status === 'COMPLETED' || m.winnerEntryId !== null
      )
        fail();
      if (
        scored &&
        (m.homeScore === m.awayScore
          ? r.kind !== 'GROUP' || m.winnerEntryId !== null
          : m.winnerEntryId !== m.homeEntryId && m.winnerEntryId !== m.awayEntryId)
      )
        fail();
      if (
        scored &&
        m.homeScore !== m.awayScore &&
        m.winnerEntryId !== (m.homeScore > m.awayScore ? m.homeEntryId : m.awayEntryId)
      )
        fail();
      if (
        (m.nextMatchId === null) !== (m.nextMatchSlot === null) ||
        (m.nextMatchId !== null &&
          (!id(m.nextMatchId) || !['TEAM1', 'TEAM2'].includes(m.nextMatchSlot)))
      )
        fail();
      if (
        m.courtId !== null &&
        (!id(m.courtId) ||
          typeof m.courtName !== 'string' ||
          ![m.scheduledStartAt, m.scheduledEndAt].every(
            (t) =>
              typeof t === 'string' &&
              /^\d{4}-\d\d-\d\dT.*\.\d{6}Z$/.test(t) &&
              Number.isFinite(Date.parse(t)),
          ) ||
          m.scheduledStartAt >= m.scheduledEndAt)
      )
        fail();
      if (
        m.courtId === null &&
        [m.courtName, m.scheduledStartAt, m.scheduledEndAt].some((x) => x !== null)
      )
        fail();
      fixtures.add(m.fixture);
      matches.set(m.id, { ...m, roundNumber: r.number, roundId: r.id, kind: r.kind });
    }
  }
  if (matches.size > 128) fail();
  const incoming = new Set();
  for (const m of matches.values())
    if (m.nextMatchId !== null) {
      const dest = matches.get(m.nextMatchId),
        key = m.nextMatchId + ':' + m.nextMatchSlot;
      if (
        !dest ||
        dest.roundNumber <= m.roundNumber ||
        incoming.has(key) ||
        dest.kind !== 'KNOCKOUT'
      )
        fail();
      incoming.add(key);
    }
  const finals = [...matches.values()].filter((m) => m.isFinal);
  if (
    data.finalMatchId === null
      ? finals.length !== 0
      : !id(data.finalMatchId) ||
        finals.length !== 1 ||
        finals[0].id !== data.finalMatchId ||
        finals[0].thirdPlace ||
        finals[0].kind !== 'KNOCKOUT' ||
        finals[0].nextMatchId !== null
  )
    fail();
  if (data.dataStatus === 'PENDING') {
    if (
      data.entries.length ||
      data.rounds.length ||
      data.groups.length ||
      data.finalMatchId !== null ||
      data.format !== 'UNGENERATED'
    )
      fail();
  } else if (
    !['ROUND_ROBIN', 'KNOCKOUT', 'ROUND_ROBIN_WITH_PLAYOFFS', 'GROUPS_THEN_KNOCKOUT'].includes(
      data.format,
    ) ||
    !matches.size ||
    entries.size < 3 ||
    (data.format === 'ROUND_ROBIN' ? finals.length !== 0 : finals.length !== 1)
  )
    fail();
  if (data.dataStatus === 'VERIFIED') {
    const expected = data.rounds.some((r) => r.kind === 'KNOCKOUT')
      ? data.groups.length === 0
        ? 'KNOCKOUT'
        : data.groups.length === 1
          ? 'ROUND_ROBIN_WITH_PLAYOFFS'
          : 'GROUPS_THEN_KNOCKOUT'
      : 'ROUND_ROBIN';
    if (data.format !== expected) fail();
  }
  if (
    data.championshipStatus === 'CONFIRMED' &&
    (data.status !== 'COMPLETED' ||
      finals.length !== 1 ||
      !finals[0].winnerEntryId ||
      [...matches.values()].some((m) => m.status !== 'COMPLETED'))
  )
    fail();
  const mapMatch = (m) => {
    const a = entries.get(m.homeEntryId),
      b = entries.get(m.awayEntryId);
    return {
      ...m,
      matchNumber: m.order,
      team1Id: a?.teamId ?? null,
      team2Id: b?.teamId ?? null,
      team1Name: a?.name ?? null,
      team2Name: b?.name ?? null,
      team1LogoUrl: a?.logoUrl ?? null,
      team2LogoUrl: b?.logoUrl ?? null,
      team1Score: m.homeScore,
      team2Score: m.awayScore,
      winnerTeamId: entries.get(m.winnerEntryId)?.teamId ?? null,
      isThirdPlace: m.thirdPlace,
    };
  };
  const rounds = data.rounds
    .filter((r) => r.kind === 'KNOCKOUT')
    .map((r) => ({
      ...r,
      roundNumber: r.number,
      matches: r.matches.map((m) => mapMatch(matches.get(m.id))),
    }));

  for (const g of data.groups)
    rounds.push({
      id: 'group:' + g.number,
      kind: 'GROUP',
      name: g.name,
      entryIds: g.entryIds,
      matches: [...matches.values()]
        .filter((m) => m.group === g.number)
        .sort((a, b) => a.roundNumber - b.roundNumber || a.order - b.order)
        .map(mapMatch),
    });
  return {
    tournament: {
      id: data.tournamentId,
      status: data.status,
      format: data.format,
      championshipStatus: data.championshipStatus,
      finalMatchId: data.finalMatchId,
    },
    entries: data.entries,
    rounds,
  };
}
export async function getCompetition(tournamentId, signal) {
  if (!id(tournamentId)) fail();
  const { data } = await api.get('/tournaments/' + tournamentId + '/competition', {
    timeout: 15000,
    ...(signal ? { signal } : {}),
  });
  return adaptCompetition(data, tournamentId);
}
export async function getGroupStandings(tournamentId, signal) {
  if (!id(tournamentId)) fail();
  const { data } = await api.get('/tournaments/' + tournamentId + '/standings', { timeout: 15000, ...(signal ? { signal } : {}) });
  if (!Array.isArray(data)) fail();
  return data.filter((row) => (
    (id(row?.teamId) || integer(row?.teamId)) && typeof row.group === 'string' &&
    ['played', 'wins', 'draws', 'losses', 'goalDifference', 'points', 'rank'].every(
      (key) => Number.isSafeInteger(row[key]),
    )
  ));
}
export function competitionError(e) {
  return (
    {
      400: 'Mã giải đấu không hợp lệ.',
      401: 'Vui lòng đăng nhập để xem lịch và kết quả.',
      403: 'Bạn không có quyền xem giải đấu này.',
      404: 'Không tìm thấy giải đấu.',
      409: 'Chưa xác minh được đầy đủ lịch và kết quả đã lưu.',
      503: 'Máy chủ chưa sẵn sàng đọc lịch và kết quả.',
    }[e?.response?.status] ||
    'Không thể xác minh lịch và kết quả. Vui lòng tải lại; không có kết quả suy đoán.'
  );
}
