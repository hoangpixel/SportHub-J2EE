export function sortSportOptions(sports, getId = (sport) => sport.id) {
  return Array.from(sports ?? []).sort((a, b) => Number(getId(b)) - Number(getId(a)));
}
