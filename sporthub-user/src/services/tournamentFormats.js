// Existing five-field API contract: fixed plans plus supported shared engine settings.
export const supportedCounts = [3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 16, 24, 32];
export const defaultOptions = {
  fourTeams: 'Knockout',
  twelveTeams: 'ThreeGroups',
  hasFinal: false,
  hasThirdPlace: false,
  tieBreaker: 'H2hFirst'
};
export function formatOptions(options, capacity, actualCount = null) {
  if (!supportedCounts.includes(Number(capacity))) throw new Error('UNSUPPORTED_TEAM_COUNT');
  if (actualCount !== null && (!supportedCounts.includes(Number(actualCount)) || actualCount > capacity)) throw new Error('UNSUPPORTED_TEAM_COUNT');
  const value = {
    ...defaultOptions,
    ...options
  };
  const four = actualCount === null ? capacity >= 4 : actualCount === 4;
  const five = actualCount === null ? capacity >= 5 : actualCount === 5;
  const twelve = actualCount === null ? capacity >= 12 : actualCount === 12;
  // Required legacy enum fields retain neutral defaults; stale hidden values never travel.
  return {
    fourTeams: four ? value.fourTeams : defaultOptions.fourTeams,
    twelveTeams: twelve ? value.twelveTeams : defaultOptions.twelveTeams,
    hasFinal: five && value.hasFinal,
    hasThirdPlace: (five || four && value.fourTeams === 'Knockout') && value.hasThirdPlace,
    tieBreaker: actualCount === 4 && value.fourTeams === 'Knockout' ? defaultOptions.tieBreaker : value.tieBreaker
  };
}
export function formatDescription(count, options) {
  if (count === 3) return 'Một bảng vòng tròn, đúng 3 trận, mỗi đội thi đấu 2 trận.';
  if (count === 4) return options.fourTeams === 'Knockout' ? '2 bán kết + chung kết; có thể thêm trận hạng ba.' : 'Một bảng vòng tròn, 6 trận.';
  if (count === 5) return 'Một bảng vòng tròn, 10 trận; có thể thêm chung kết và trận hạng ba.';
  if (count <= 8) return '2 bảng vòng tròn; 2 đội đầu mỗi bảng vào bán kết, chung kết và trận hạng ba theo engine.';
  if (count <= 12 && !(count === 12 && options.twelveTeams === 'FourGroups')) return '3 bảng vòng tròn; 3 đội đầu bảng và 1 nhì bảng tốt nhất vào bán kết, chung kết.';
  if (count === 12) return '4 bảng vòng tròn; 2 đội đầu mỗi bảng vào nhánh loại trực tiếp 8 đội.';
  if (count === 24) return '6 bảng vòng tròn; các đội đầu, nhì bảng và 4 đội hạng ba tốt nhất vào nhánh 16 đội theo engine.';
  return count / 4 + ' bảng vòng tròn; 2 đội đầu mỗi bảng vào nhánh loại trực tiếp.';
}
