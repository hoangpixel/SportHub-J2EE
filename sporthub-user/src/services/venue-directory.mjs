import { fetchVenueMapPages } from './venue-map-api.mjs';

export async function fetchActiveSports(load, signal) {
  const sports = await fetchVenueMapPages(load, {}, signal);
  return sports.filter((sport) => sport.status === 'ACTIVE');
}

export function venueSummary(venues) {
  const active = venues.filter((venue) => venue.status === 'ACTIVE');
  return {
    active: active.length,
    cities: new Set(active.map((venue) => venue.city?.trim()).filter(Boolean)).size,
  };
}
