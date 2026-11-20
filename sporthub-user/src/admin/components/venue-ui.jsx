import { useState } from 'react';
import { ImageOff } from 'lucide-react';

export function VenueImage({ src, name, className = '' }) {
  const [failedSource, setFailedSource] = useState(null);
  return src && failedSource !== src
    ? <img src={src} alt={name} className={className} onError={() => setFailedSource(src)} />
    : <div className={`venue-image-empty ${className}`}><ImageOff size={28} /><span>Chưa có hình ảnh</span></div>;
}

const statuses = {
  ACTIVE: ['Hoạt động', 'active'], AVAILABLE: ['Hoạt động', 'active'],
  INACTIVE: ['Tạm ngưng', 'inactive'], MAINTENANCE: ['Bảo trì', 'maintenance'], PENDING: ['Chờ duyệt', 'maintenance'],
};

export function VenueStatus({ status }) {
  const [label, tone] = statuses[status] || [status || 'Chưa cập nhật', 'inactive'];
  return <span className={`venue-status venue-status-${tone}`}><span />{label}</span>;
}

export const venueAddress = (venue) => [venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(', ');
export const venueMoney = (value) => value == null ? '—' : `${Number(value).toLocaleString('vi-VN')} đ`;

export function VenuePagination({ page, totalPages, loading, onChange }) {
  if (totalPages <= 1) return null;
  return <nav className="venue-pagination" aria-label="Phân trang">
    <button type="button" disabled={loading || page === 0} onClick={() => onChange(page - 1)}>Trước</button>
    <span>Trang {page + 1} / {totalPages}</span>
    <button type="button" disabled={loading || page + 1 >= totalPages} onClick={() => onChange(page + 1)}>Sau</button>
  </nav>;
}
