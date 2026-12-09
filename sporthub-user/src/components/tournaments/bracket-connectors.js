const slots = ['team1', 'team2'];

export function qualificationRoutes(matches, groups) {
  const groupIds = new Set(groups.map((group) => group.id));
  return matches.flatMap((match) => slots.flatMap((slot) => {
    const qualification = match[slot + 'Qualifier'];
    return qualification && groupIds.has(qualification.groupId) ? [{
      ...qualification, matchId: match.id, slot, side: match.side,
    }] : [];
  }));
}

const xEdge = (box, direction) => direction > 0 ? box.right : box.left;

export function bracketPaths({ anchors, matches, groups, routes }) {
  const paths = [];
  for (const match of matches) {
    const from = anchors.get('match:' + match.id);
    const to = anchors.get('match:' + match.nextMatchId);
    if (!from || !to || from.left === to.left) continue;
    const direction = from.left < to.left ? 1 : -1;
    const start = xEdge(from, direction);
    const end = xEdge(to, -direction);
    paths.push({ key: 'winner:' + match.id, kind: 'winner', d: `M ${start} ${from.y} H ${(start + end) / 2} V ${to.y} H ${end}` });
  }

  const directions = new Map();
  for (const group of groups) {
    const rank = anchors.get('rank:' + group.id);
    const fixtures = group.matches.map(({ id }) => anchors.get('group-match:' + id)).filter(Boolean);
    if (!rank || !fixtures.length) continue;
    const direction = fixtures[0].left < rank.left ? 1 : -1;
    directions.set(group.id, direction);
    const rankEdge = xEdge(rank, -direction);
    const rail = (xEdge(fixtures[0], direction) + rankEdge) / 2;
    const ys = [rank.y, ...fixtures.map(({ y }) => y)];
    paths.push({ key: 'group:' + group.id, kind: 'group', d: [
      `M ${rail} ${Math.min(...ys)} V ${Math.max(...ys)}`,
      `M ${rail} ${rank.y} H ${rankEdge}`,
      ...fixtures.map((fixture) => `M ${xEdge(fixture, direction)} ${fixture.y} H ${rail}`),
    ].join(' ') });
  }

  let lane = Math.max(0, ...matches.map(({ id }) => anchors.get('match:' + id)?.bottom ?? 0));
  const bronze = anchors.get('bronze');
  for (const route of routes) {
    const { groupId, placement, matchId, slot, side } = route;
    const direction = directions.get(groupId);
    const from = anchors.get(`rank:${groupId}:${placement}`);
    const to = anchors.get(`slot:${matchId}:${slot}`);
    if (!from || !direction || !to) continue;
    const targetDirection = side === 'TEAM1' ? 1 : side === 'TEAM2' ? -1 : direction;
    // Keep the source label, but omit the line to the opposite half of the bracket.
    if (direction !== targetDirection) continue;
    const start = xEdge(from, direction);
    const end = xEdge(to, -targetDirection);
    const gap = (end - start) * direction;
    if (gap > 0 && gap <= 24) {
      const elbow = start + (end - start) * (slot === 'team1' ? 0.4 : 0.6);
      paths.push({ key: `qualifier:${matchId}:${slot}`, kind: 'qualifier',
        d: `M ${start} ${from.y} H ${elbow} V ${to.y} H ${end}` });
      continue;
    }
    lane += 8;
    if (bronze && lane > bronze.top - 4 && lane <= bronze.bottom + 4) lane = bronze.bottom + 8;
    const sourceRail = start + direction * (slot === 'team2' ? 8 : 4);
    const targetRail = end - targetDirection * (slot === 'team2' ? 5 : 10);
    paths.push({ key: `qualifier:${matchId}:${slot}`, kind: 'qualifier',
      d: `M ${start} ${from.y} H ${sourceRail} V ${lane} H ${targetRail} V ${to.y} H ${end}` });
  }
  return paths;
}
