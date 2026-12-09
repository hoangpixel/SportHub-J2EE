const dayTime = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short',
});

export function scheduledMatch(value) {
  if (!value) return 'Chưa xếp lịch';
  const date = new Date(/(?:Z|[+-]\d\d:\d\d)$/.test(value) ? value : value + 'Z');
  return Number.isFinite(date.getTime()) ? dayTime.format(date) : 'Chưa xếp lịch';
}

export function groupTitle(name) {
  return name.replace(/^Group\s+/i, 'Bảng ');
}

export const matchStatus = {
  CREATED: ['Chưa xếp lịch', 'neutral'],
  SCHEDULED: ['Chờ thi đấu', 'warning'],
  WAITING: ['Chờ xác định đội', 'neutral'],
  IN_PROGRESS: ['Đang thi đấu', 'info'],
  COMPLETED: ['Kết thúc', 'success'],
  CANCELLED: ['Đã hủy', 'destructive'],
};

export function orderedMatches(matches) {
  return [...matches].sort((a, b) =>
    (a.scheduledStartAt ?? '\uffff').localeCompare(b.scheduledStartAt ?? '\uffff') ||
    (a.matchNumber ?? 0) - (b.matchNumber ?? 0),
  );
}

export function groupMatches(groups) {
  const byRound = new Map();
  for (const group of groups) {
    for (const match of group.matches) {
      const number = match.roundNumber ?? 1;
      const matches = byRound.get(number) ?? [];
      const label = `Lượt ${number} · Trận ${match.matchNumber}`;
      matches.push({ ...match, label: label + (groups.length > 1 ? ' · ' + groupTitle(group.name) : '') });
      byRound.set(number, matches);
    }
  }
  return [...byRound.entries()].sort(([a], [b]) => a - b);
}

const knockoutStage = ['Chung kết', 'Bán kết', 'Tứ kết', 'Vòng 1/8', 'Vòng 1/16'];

export function knockoutDisplay(rounds) {
  const ordered = [...rounds].sort((a, b) => a.roundNumber - b.roundNumber);
  const matches = ordered.flatMap((r) =>
    [...r.matches].sort((a, b) => a.matchNumber - b.matchNumber)
      .map((m) => ({ ...m, atRound: r.roundNumber })),
  );
  const byId = new Map(matches.map((m) => [m.id, m]));
  const final = matches.find((m) => m.isFinal && !m.isThirdPlace);
  const places = new Map();
  for (const match of matches) {
    if (match.isThirdPlace) continue;
    let node = match;
    let depth = 0;
    let side = null;
    const seen = new Set();
    while (node && node !== final && !seen.has(node.id)) {
      seen.add(node.id);
      side = node.nextMatchSlot;
      node = byId.get(node.nextMatchId);
      depth++;
    }
    if (node && node === final) places.set(match.id, { depth, side });
  }

  const stageCounts = new Map();
  const named = matches.map((match) => {
    const place = places.get(match.id);
    const stage = match.isThirdPlace ? 'Tranh hạng ba'
      : knockoutStage[place?.depth] ?? 'Vòng loại trực tiếp';
    const key = place?.depth ?? match.atRound;
    const number = (stageCounts.get(key + stage) ?? 0) + 1;
    stageCounts.set(key + stage, number);
    const label = place?.depth >= 3 ? stage + ' · Trận ' + number
      : place ? stage + ' ' + number
      : stage + ' ' + match.atRound + ' · Trận ' + number;
    return {
      ...match, stage, side: place?.side, depth: place?.depth,
      label: match.isFinal || match.isThirdPlace ? stage : label,
    };
  });

  const incoming = new Map(named.filter((m) => m.nextMatchId && m.nextMatchSlot)
    .map((m) => [m.nextMatchId + ':' + m.nextMatchSlot, m.label]));
  return named.map((m) => ({
    ...m,
    team1Source: m.team1Source || winnerSource(incoming.get(m.id + ':TEAM1')),
    team2Source: m.team2Source || winnerSource(incoming.get(m.id + ':TEAM2')),
  }));
}

function winnerSource(label) {
  return label ? 'Thắng ' + label.toLocaleLowerCase('vi') : null;
}

function groupPlaceLabel(group, rank) {
  const position = { 1: 'Nhất', 2: 'Nhì', 3: 'Ba' }[rank] ?? 'Hạng ' + rank;
  return position + ' ' + groupTitle(group).replace(/^Bảng\b/, 'bảng');
}

export function confirmedGroupPlaces(group, standings = [], matches, entries) {
  if (!group.matches.length || group.matches.some((match) => match.status !== 'COMPLETED')) return [];
  const members = new Set(group.entryIds);
  const qualified = new Set(matches.flatMap(({ homeEntryId, awayEntryId }) => [homeEntryId, awayEntryId]));
  return standings.flatMap(({ entryId, rank }) => {
    const team = entries.get(entryId);
    return members.has(entryId) && qualified.has(entryId) && team?.name && Number.isSafeInteger(rank) && rank > 0
      ? [{ placement: rank, label: groupPlaceLabel(group.name, rank), teamName: team.name }]
      : [];
  });
}

export function structureSourceLabels(structure, rounds) {
  const matches = new Map(knockoutDisplay(rounds).map((m) => [m.id, m]));
  const fixtureIds = new Map(structure.fixtures.map((f) => [f.number, f.id]));
  const groups = new Map(structure.groups.map((g) => [g.number, groupTitle(g.name)]));
  const qualifiers = new Map(structure.qualifiers.map((q) => [q.number, q]));
  const labels = new Map();
  for (const source of structure.sources) {
    const id = fixtureIds.get(source.fixture);
    if (!matches.has(id)) continue;
    const previous = matches.get(fixtureIds.get(source.sourceFixture));
    const qualifier = qualifiers.get(source.qualifier);
    const group = groups.get(qualifier?.group);
    const side = source.slot === 'TEAM1' ? 'team1' : 'team2';
    const display = { ...labels.get(id) };
    let label;
    if (previous && source.kind === 'Winner') label = winnerSource(previous.label);
    if (previous && source.kind === 'Loser') label = 'Thua ' + previous.label.toLocaleLowerCase('vi');
    if (source.kind === 'Qualification' && qualifier?.kind === 'GROUP_PLACE' && group &&
        Number.isSafeInteger(qualifier.placement) && qualifier.placement > 0) {
      label = groupPlaceLabel(group, qualifier.placement);
      display[side + 'Qualifier'] = { groupId: 'group:' + qualifier.group, placement: qualifier.placement, label };
    } else if (source.kind === 'Qualification') label = 'Chờ xác định đội đi tiếp';
    if (label) labels.set(id, { ...display, [side + 'Source']: label });
  }
  return labels;
}
