import { useState } from 'react';
import { MapPin, Navigation, Copy, Check, ExternalLink } from 'lucide-react';
import { Button } from '@/components/ui/button';

export function venueLocation(venue) {
  const address = [venue.address, venue.ward, venue.district, venue.city]
    .filter((value) => typeof value === 'string' && value.trim())
    .map((value) => value.trim())
    .join(', ');
  const valid = (value) =>
    value !== null &&
    value !== undefined &&
    String(value).trim() !== '' &&
    Number.isFinite(Number(value));
  const coordinates =
    valid(venue.latitude) &&
    valid(venue.longitude) &&
    Math.abs(Number(venue.latitude)) <= 90 &&
    Math.abs(Number(venue.longitude)) <= 180;
  const destination = coordinates
    ? `${Number(venue.latitude)},${Number(venue.longitude)}`
    : address;
  return {
    address,
    destination,
    searchUrl: destination
      ? 'https://www.google.com/maps/search/?' +
        new URLSearchParams({ api: '1', query: destination })
      : null,
    directionsUrl: destination
      ? 'https://www.google.com/maps/dir/?' + new URLSearchParams({ api: '1', destination })
      : null,
  };
}
export default function VenueLocation({ venue }) {
  const [copied, setCopied] = useState(''),
    [error, setError] = useState('');
  const location = venueLocation(venue);
  async function copy() {
    setError('');
    setCopied('');
    try {
      await navigator.clipboard.writeText(location.address || location.destination);
      setCopied('Đã sao chép địa chỉ.');
    } catch {
      setError('Không sao chép được. Bạn có thể chọn và sao chép địa chỉ phía trên.');
    }
  }
  return (
    <div className="user-venue-location">
      <div className="venue-location-heading">
        <span className="venue-location-icon" aria-hidden="true">
          <MapPin size={21} strokeWidth={1.7} />
        </span>
        <div>
          <span className="venue-location-eyebrow">HẸN BẠN TẠI ĐÂY</span>
          <h2>Vị trí & chỉ đường</h2>
        </div>
        <span className="venue-location-dot" aria-hidden="true" />
      </div>
      <div className="venue-location-address-box">
        <span className="venue-location-address-label">ĐỊA CHỈ CƠ SỞ</span>
        <p>
          {location.searchUrl ? (
            <a
              href={location.searchUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="user-venue-address"
              title="Xem vị trí trên Google Maps (mở tab mới)"
            >
              {location.address || 'Xem vị trí cơ sở trên bản đồ'}
              <ExternalLink size={12} aria-hidden="true" />
            </a>
          ) : (
            'Chưa cập nhật địa chỉ'
          )}
        </p>
      </div>
      {location.destination && (
        <div className="user-venue-location-actions">
          <a
            className="venue-location-directions"
            href={location.directionsUrl}
            target="_blank"
            rel="noopener noreferrer"
          >
            <Navigation size={16} strokeWidth={1.8} aria-hidden="true" />
            <span>Chỉ đường</span>
          </a>
          <Button
            type="button"
            variant="outline"
            size="sm"
            className={'venue-location-copy' + (copied ? ' is-copied' : '')}
            onClick={copy}
          >
            {copied ? (
              <Check size={14} aria-hidden="true" />
            ) : (
              <Copy size={14} aria-hidden="true" />
            )}
            Sao chép địa chỉ
          </Button>
        </div>
      )}
      {location.destination && (
        <span className="user-venue-map-hint">Chọn phương tiện và lộ trình trên Google Maps.</span>
      )}
      {copied && (
        <span role="status" className="user-venue-location-feedback">
          {copied}
        </span>
      )}
      {error && (
        <span role="alert" className="user-venue-location-feedback text-destructive">
          {error}
        </span>
      )}
    </div>
  );
}
