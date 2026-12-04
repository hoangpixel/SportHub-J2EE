import { useEffect, useState } from 'react';
import { getVenueMapData, venueError } from '@/services/venueService';
import { VenueAreaMap } from './venue-area-map';

export function VenueAreaMapResource({ sportId, area, userPosition = null, revision = 0 }) {
  const [venues, setVenues] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getVenueMapData({ sportId: sportId || undefined }, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) setVenues(data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(venueError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [sportId, revision]);
  return (
    <VenueAreaMap
      userPosition={userPosition}
      venues={venues}
      loading={loading}
      error={error}
      area={area}
    />
  );
}
