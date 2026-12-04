const FACILITY_META_REGEX = /\n?<!--FACILITIES:(.*?)-->/s;

export function cleanVenueDescription(description = '') {
  return String(description || '')
    .replace(FACILITY_META_REGEX, '')
    .trim();
}

export function facilityNamesFromDescription(description = '') {
  const match = String(description || '').match(FACILITY_META_REGEX);
  if (!match?.[1]) return [];
  try {
    const parsed = JSON.parse(match[1]);
    const names = Array.isArray(parsed) ? parsed : parsed?.items;
    return Array.isArray(names) ? names.filter((name) => typeof name === 'string') : [];
  } catch {
    return [];
  }
}

export function packVenueDescriptionWithFacilities(
  description = '',
  facilityNames = [],
  timestamp = Date.now(),
) {
  const clean = cleanVenueDescription(description);
  const metadata = JSON.stringify({ ts: Number(timestamp) || Date.now(), items: facilityNames });
  return `${clean ? `${clean}\n` : ''}<!--FACILITIES:${metadata}-->`;
}
