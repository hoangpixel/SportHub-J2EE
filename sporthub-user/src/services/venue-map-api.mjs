import { venueAddressParts } from './venue-location-search.mjs';
import { venuePosition } from './venue-map.mjs';

export async function fetchVenueMapPages(load, params = {}, signal) {
  const venues = new Map();
  let page = 0;
  let totalPages;
  do {
    signal?.throwIfAborted();
    const { data } = await load({ ...params, page, size: 100 }, signal);
    if (
      !Array.isArray(data?.content) ||
      !Number.isInteger(data.totalPages) ||
      data.totalPages < 0 ||
      (data.totalPages === 0 && data.content.length > 0)
    ) {
      throw new Error('Dữ liệu cơ sở trên bản đồ không hợp lệ.');
    }
    totalPages = data.totalPages;
    for (const venue of data.content) venues.set(venue.id, venue);
    page++;
  } while (page < totalPages);
  return [...venues.values()];
}

export async function lookupVenueAddress(post, address, { signal } = {}) {
  const { data } = await post('/owner/venues/geocode', venueAddressParts(address), { signal });
  if (
    !data ||
    !Object.hasOwn(data, 'location') ||
    (data.location !== null && !venuePosition(data.location))
  ) {
    throw new Error('Dữ liệu tìm địa chỉ không hợp lệ.');
  }
  return data.location;
}
