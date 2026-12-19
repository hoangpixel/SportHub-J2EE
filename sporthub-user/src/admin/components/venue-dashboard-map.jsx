import SweetNotice from '@/components/shared/sweet-notice';
import { Component, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { VenueLocationsMap } from '@/components/shared/venue-map';
import { Button } from '@/components/ui/button';
import { getAuthClaims } from '@/services/authz';
import { getManagedVenueMapData, venueError } from '@/services/venueService';
import { isActiveVenue } from '@/services/venue-map.mjs';

class MapBoundary extends Component {
  state = { failed: false };
  static getDerivedStateFromError() {
    return { failed: true };
  }
  render() {
    return this.state.failed ? (
      <SweetNotice>Không mở được bản đồ. Bạn vẫn có thể xem danh sách cơ sở bên dưới.</SweetNotice>
    ) : (
      this.props.children
    );
  }
}

export function VenueDashboardMap() {
  const [venues, setVenues] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const roleKey = getAuthClaims()
    .roles.map((role) => role.replace(/^ROLE_/, ''))
    .sort()
    .join(',');
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getManagedVenueMapData(roleKey.split(','), controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) setVenues(data.filter(isActiveVenue));
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(venueError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [roleKey, revision]);

  if (loading) return <p role="status">Đang tải cơ sở trên bản đồ...</p>;
  if (error)
    return (
      <SweetNotice>
        <p>{error}</p>
        <Button variant="outline" onClick={() => setRevision((value) => value + 1)}>
          Thử lại
        </Button>
      </SweetNotice>
    );
  return (
    <>
      <MapBoundary>
        <VenueLocationsMap
          venues={venues}
          renderAction={(venue) => <Link to={`/admin/venues/${venue.id}`}>Xem chi tiết</Link>}
        />
      </MapBoundary>
      <div className="grid gap-3 sm:grid-cols-2">
        {venues.map((venue) => (
          <Link
            to={`/admin/venues/${venue.id}`}
            key={venue.id}
            className="flex min-w-0 items-center gap-3 rounded-xl border bg-card p-3"
          >
            {venue.imageUrl && (
              <img
                src={venue.imageUrl}
                alt={venue.name}
                className="size-14 rounded-lg object-cover"
              />
            )}
            <div className="flex min-w-0 flex-col gap-0.5">
              <span className="text-sm font-semibold">{venue.name}</span>
              <span className="text-xs text-muted-foreground">
                {[venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(', ')}
              </span>
              <span className="text-[11px] font-medium text-primary">
                Mở {venue.openTime?.slice(0, 5) || '—'} - {venue.closeTime?.slice(0, 5) || '—'}
              </span>
            </div>
          </Link>
        ))}
      </div>
    </>
  );
}
