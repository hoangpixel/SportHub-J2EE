const kinds = {
  ROUND_ROBIN: 'Vòng tròn',
  KNOCKOUT: 'Loại trực tiếp',
  GROUPS_THEN_KNOCKOUT: 'Vòng bảng và loại trực tiếp',
  ROUND_ROBIN_WITH_PLAYOFFS: 'Vòng tròn và vòng tranh hạng',
};
function summary(value) {
  if (
    !value ||
    !Object.hasOwn(kinds, value.kind) ||
    !Number.isInteger(value.teamCount) ||
    value.teamCount < 3 ||
    !Number.isInteger(value.groups) ||
    value.groups < 0 ||
    !Number.isInteger(value.initialMatches) ||
    value.initialMatches < 1
  )
    return null;
  return `${kinds[value.kind]} · ${value.teamCount} đội${value.groups ? ' · ' + value.groups + ' bảng' : ''} · ${value.initialMatches} trận ban đầu`;
}
export function tournamentFormatCopy(tournament) {
  const format = tournament.competitionFormat;
  if (
    !format ||
    format.atCapacity?.teamCount !== tournament.maxTeams ||
    (format.withApprovedTeams && format.withApprovedTeams.teamCount !== tournament.registeredTeams)
  )
    return {
      configured: 'Chưa có cấu hình thể thức được xác minh.',
      current: 'Ban tổ chức cần xác minh cấu hình trước khi công bố thể thức.',
    };
  const configured = summary(format.atCapacity),
    current = summary(format.withApprovedTeams);
  return {
    configured: configured
      ? `Dự kiến khi đủ số đội tối đa: ${configured}.`
      : 'Chưa có cấu hình thể thức được xác minh.',
    current: current
      ? `Theo số đội đã duyệt hiện tại: ${current}. Cấu trúc chỉ được chốt khi bắt đầu giải.`
      : 'Số đội đã duyệt hiện tại chưa đủ hoặc chưa được engine hỗ trợ. Chưa có thể thức thực tế được chốt.',
  };
}
