import { venueLocation } from './venue-location';
import { useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import {
  MapPin,
  Clock3,
  Users,
  Copy,
  ArrowUpRight,
  Check,
  CalendarDays,
  Navigation,
  ExternalLink,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { SportImage } from '@/components/shared/sport-image';
import { isAuthenticated } from '@/services/authz';
import {
  displayOpenPlayTime,
  openPlayApi,
  openPlayLevels,
  openPlayAvailability,
  openPlayFee,
} from '@/services/open-play';
import { useOpenPlayClock } from './use-open-play-clock';
import './open-play.css';

export default function OpenPlayCard({ session, onChanged, detail = false, distance = null }) {
  const now = useOpenPlayClock();
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState('');
  const location = useLocation();
  const availability = openPlayAvailability(session, now),
    path = '/open-play/' + session.id;
  const map = venueLocation({
    address: session.address,
    latitude: session.venueLatitude,
    longitude: session.venueLongitude,
  });
  const day = session.startAt.slice(8, 10),
    month = session.startAt.slice(5, 7);
  const occupied = Math.min(100, Math.max(0, (session.participants / session.capacity) * 100));
  const state =
    session.status === 'CANCELLED' ? 'cancelled' : availability.canJoin ? 'open' : 'closed';
  async function participate() {
    if (busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      onChanged?.(
        await (session.joined ? openPlayApi.leave(session.id) : openPlayApi.join(session.id)),
      );
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không thể cập nhật kèo. Vui lòng thử lại.');
      try {
        onChanged?.(await openPlayApi.get(session.id));
      } catch {

      }
    } finally {
      setBusy(false);
    }
  }
  async function copy() {
    try {
      await navigator.clipboard.writeText(new URL(path, window.location.origin).href);
      setNotice('Đã sao chép liên kết.');
    } catch {
      setError('Không sao chép được. Bạn có thể sao chép địa chỉ trang trên trình duyệt.');
    }
  }
  if (!detail)
    return (
      <article className="op-card op-card-summary" aria-label={session.title}>
        <Link
          className="op-card-media op-summary-photo"
          to={path}
          aria-label={'Xem kèo ' + session.title}
        >
          <SportImage
            src={session.venueImageUrl}
            alt={'Cơ sở ' + session.venueName}
            className="op-venue-photo"
          />
          <div className="op-photo-shade" />
          <div className="op-photo-top">
            <span className="op-sport-tag">{session.sportName}</span>
            <span role="status" className={'op-seat-tag op-seat-' + state}>
              {availability.label}
            </span>
          </div>
        </Link>
        <div className="op-card-body">
          <div className="op-card-eyebrow">
            <span>
              <span className="op-level-dot" />
              {openPlayLevels[session.level]}
            </span>
            {session.joined && (
              <span className="op-joined">
                <Check size={13} aria-hidden="true" />
                Đã tham gia
              </span>
            )}
          </div>
          <h2>
            <Link to={path}>{session.title}</Link>
          </h2>
          {distance && (
            <p className="op-nearby-distance">
              <MapPin size={12} aria-hidden="true" />
              {distance}
            </p>
          )}
          <div className="op-card-meta">
            <p>
              <MapPin size={15} aria-hidden="true" />
              <span>{session.venueName}</span>
            </p>
            <p>
              <Clock3 size={15} aria-hidden="true" />
              <span>{displayOpenPlayTime(session)}</span>
            </p>
          </div>
          <div className="op-summary-footer">
            <p>
              {Number(session.feePerPersonVnd ?? 0) === 0
                ? 'Miễn phí'
                : Number(session.feePerPersonVnd).toLocaleString('vi-VN') + ' VND'}
              {Number(session.feePerPersonVnd ?? 0) > 0 && <small>/người</small>}
            </p>
            <Link className="op-summary-details" to={path}>
              Xem chi tiết
            </Link>
          </div>
        </div>
      </article>
    );
  return (
    <article className={'op-card' + (detail ? ' op-card-detail' : '')} aria-label={session.title}>
      <div className="op-card-media">
        <SportImage
          src={session.venueImageUrl}
          alt={'Cơ sở ' + session.venueName}
          className="op-venue-photo"
        />
        <div className="op-photo-shade" />
        <div className="op-photo-top">
          <span className="op-sport-tag">{session.sportName}</span>
          <span role="status" className={'op-seat-tag op-seat-' + state}>
            {availability.canJoin && <span className="op-live-dot" />}
            {availability.label}
          </span>
        </div>
        <div className="op-photo-bottom">
          <div className="op-date-stamp">
            <strong>{day}</strong>
            <span>THÁNG {month}</span>
          </div>
          <span className="op-photo-venue">
            <MapPin size={14} aria-hidden="true" />
            {session.venueName}
          </span>
        </div>
        {!detail && (
          <Link to={path} className="op-photo-link" aria-label={'Xem kèo ' + session.title} />
        )}
      </div>
      <div className="op-card-body">
        <div className="op-card-eyebrow">
          <span>
            <span className="op-level-dot" />
            {openPlayLevels[session.level]}
          </span>
          {session.joined && (
            <span className="op-joined">
              <Check size={13} aria-hidden="true" />
              Đã tham gia
            </span>
          )}
        </div>
        {detail ? (
          <h1>{session.title}</h1>
        ) : (
          <h2>
            <Link to={path}>
              {session.title}
              <ArrowUpRight size={19} aria-hidden="true" />
            </Link>
          </h2>
        )}
        <div className="op-detail-facts">
          <div className="op-detail-sport">
            <span className="op-fact-label">MÔN THỂ THAO</span>
            <strong>{session.sportName}</strong>
            <span>{openPlayLevels[session.level]}</span>
          </div>
          <div className="op-detail-time">
            <span className="op-fact-icon">
              <Clock3 size={19} aria-hidden="true" />
            </span>
            <div>
              <span className="op-fact-label">KHUNG GIỜ ĐÃ ĐẶT</span>
              <strong>{displayOpenPlayTime(session)}</strong>
              <small>Giờ Việt Nam (UTC+7)</small>
            </div>
          </div>
          <div className="op-detail-location">
            <span className="op-fact-icon">
              <MapPin size={19} aria-hidden="true" />
            </span>
            <div>
              <span className="op-fact-label">ĐỊA ĐIỂM CHƠI</span>
              <strong>
                {session.venueName} · {session.courtName}
              </strong>
              <div className="op-detail-address-row">
                {map.searchUrl ? (
                  <a
                    className="op-detail-address"
                    href={map.searchUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                  >
                    {session.address || 'Xem vị trí cơ sở'}
                    <ExternalLink size={12} aria-hidden="true" />
                  </a>
                ) : (
                  <p className="op-detail-address">Chưa cập nhật địa chỉ</p>
                )}
                {map.directionsUrl && (
                  <a
                    className="op-detail-directions"
                    href={map.directionsUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    aria-label="Chỉ đường"
                    title="Chỉ đường trên Google Maps"
                  >
                    <Navigation size={17} aria-hidden="true" />
                  </a>
                )}
              </div>
            </div>
          </div>
        </div>
        {detail && session.closedAt && (
          <div className="op-feedback op-feedback-error" role="status">
            <strong>Kèo đã đóng</strong>
            <p>{session.closedReason}</p>
            <small>
              {session.closedBy} · {session.closedAt.replace('T', ' ').slice(0, 16)} (giờ Việt Nam)
            </small>
          </div>
        )}
        {detail && session.description && <p className="op-description">{session.description}</p>}
        <div className="op-occupancy">
          <div>
            <span>
              <Users size={15} aria-hidden="true" />
              {session.participants}/{session.capacity} người
            </span>
            <span>
              Nhóm có sẵn {session.existingGroupSize ?? 1} <small>(gồm chủ kèo)</small>
            </span>
          </div>
          <div className="op-occupancy-track" aria-hidden="true">
            <span style={{ width: occupied + '%' }} />
          </div>
        </div>
        <div className="op-host-row">
          <span className="op-host-avatar" aria-hidden="true">
            {(session.host || 'S').slice(0, 1).toLocaleUpperCase('vi')}
          </span>
          <span>
            Chủ kèo<strong>{session.host}</strong>
          </span>
          <span className="op-host-caption">Hẹn nhau trên sân</span>
        </div>
        <div className="op-card-footer">
          <div className="op-fee">
            <span>Phí dự kiến</span>
            <p>{openPlayFee(session)}</p>
          </div>
          <div className="op-card-actions">
            <Button
              variant="outline"
              className="op-copy-button"
              aria-label="Sao chép liên kết"
              title="Sao chép liên kết"
              onClick={copy}
            >
              <Copy size={16} aria-hidden="true" />
            </Button>
            {session.hostViewer ? (
              <Button asChild className="op-join-button">
                <Link to={path}>
                  Kèo của bạn
                  <ArrowUpRight size={16} aria-hidden="true" />
                </Link>
              </Button>
            ) : isAuthenticated() ? (
              <Button
                className={'op-join-button' + (session.joined ? ' op-leave-button' : '')}
                disabled={busy || !(session.joined ? availability.canLeave : availability.canJoin)}
                variant={session.joined ? 'outline' : 'default'}
                onClick={participate}
              >
                {busy ? 'Đang cập nhật…' : session.joined ? 'Rời kèo' : 'Tham gia'}
              </Button>
            ) : availability.canJoin ? (
              <Button asChild className="op-join-button">
                <Link to="/login" state={{ from: { pathname: path, search: location.search } }}>
                  Tham gia
                </Link>
              </Button>
            ) : (
              <Button className="op-join-button" disabled>
                Tham gia
              </Button>
            )}
          </div>
        </div>
        <p className="op-deadline">
          <CalendarDays size={13} aria-hidden="true" />
          Hạn tham gia: {session.joinDeadline.replace('T', ' ').slice(0, 16)} (giờ Việt Nam)
        </p>
        {session.hostViewer && <p className="op-feedback">Bạn là chủ kèo</p>}
        {session.joined && <p className="op-feedback">Bạn đã tham gia kèo này.</p>}
        {error && (
          <p role="alert" className="op-feedback op-feedback-error">
            {error}
          </p>
        )}
        {notice && (
          <p role="status" className="op-feedback op-feedback-success">
            {notice}
          </p>
        )}
      </div>
    </article>
  );
}
