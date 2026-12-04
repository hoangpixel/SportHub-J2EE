import { ScrollReveal } from '@/components/shared/ScrollReveal';
import { ArrowUpRight, MapPin, Clock3 } from 'lucide-react';
import { SportImage } from '@/components/shared/sport-image';
import './open-play.css';
import { useOpenPlayClock } from '@/user/components/use-open-play-clock';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  displayOpenPlayTime,
  openPlayApi,
  openPlayAvailability,
  openPlayLevels,
} from '@/services/open-play';

export function OpenPlayMarquee() {
  const now = useOpenPlayClock();
  const [sessions, setSessions] = useState([]);

  useEffect(() => {
    const request = new AbortController();
    openPlayApi
      .list(request.signal)
      .then((items) => {
        if (!request.signal.aborted) setSessions(items.slice(0, 6));
      })
      .catch(() => {});
    return () => request.abort();
  }, []);

  return (
    <section
      className="mx-auto max-w-7xl px-4 sm:px-6 lg:px-8"
      aria-labelledby="home-open-play-title"
    >
      <div>
        <ScrollReveal animation="fade-up" duration={650}>
          <div className="mb-6 flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
            <div>
              <h2
                id="home-open-play-title"
                className="text-2xl sm:text-3xl font-extrabold tracking-tight text-foreground"
              >
                Khám phá kèo Open Play
              </h2>
              <p className="mt-1 text-xs text-muted-foreground sm:text-sm">
                Tìm buổi chơi hợp trình độ, kết nối đồng đội tại SportHub
              </p>
            </div>
            <Link className="op-view-all self-start sm:self-auto" to="/open-play">
              <span>Xem tất cả kèo</span>
              <span className="op-view-all-icon" aria-hidden="true">
                <ArrowUpRight size={17} strokeWidth={1.8} />
              </span>
            </Link>
          </div>
        </ScrollReveal>
        {sessions.length > 0 && (
          <div className="op-discover-marquee">
            <div className="op-discover-track" data-count={sessions.length}>
              <OpenPlayRow sessions={sessions} now={now} />
              {sessions.length > 1 && <OpenPlayRow sessions={sessions} now={now} repeat />}
            </div>
          </div>
        )}
      </div>
    </section>
  );
}

function OpenPlayRow({ sessions, now, repeat = false }) {
  return (
    <ul
      className={repeat ? 'op-discover-row op-discover-repeat' : 'op-discover-row'}
      aria-hidden={repeat || undefined}
    >
      {sessions.map((session) => {
        const availability = openPlayAvailability(session, now);
        const state =
          session.status === 'CANCELLED' ? 'cancelled' : availability.canJoin ? 'open' : 'closed';
        const fee = Number(session.feePerPersonVnd ?? 0);
        return (
          <li key={session.id} className="min-w-0">
            <article className="op-teaser" aria-label={session.title}>
              <Link
                tabIndex={repeat ? -1 : undefined}
                to={'/open-play/' + session.id}
                className="op-teaser-image"
                aria-label={'Xem kèo ' + session.title}
              >
                <SportImage
                  src={session.venueImageUrl}
                  alt={'Cơ sở ' + session.venueName}
                  className="op-venue-photo"
                />
                <span className="op-teaser-shade" aria-hidden="true" />
                <span className="op-teaser-sport">{session.sportName}</span>
                <span className={'op-teaser-seats op-seat-' + state}>{availability.label}</span>
                <span className="op-teaser-date">
                  <strong>{session.startAt.slice(8, 10)}</strong>
                  <span>THÁNG {session.startAt.slice(5, 7)}</span>
                </span>
              </Link>
              <div className="op-teaser-body">
                <span className="op-teaser-level">
                  <i aria-hidden="true" />
                  {openPlayLevels[session.level] || 'Mọi trình độ'}
                </span>
                <h3>
                  <Link tabIndex={repeat ? -1 : undefined} to={'/open-play/' + session.id}>
                    {session.title}
                  </Link>
                </h3>
                <div className="op-teaser-meta">
                  <p>
                    <MapPin size={15} aria-hidden="true" />
                    <span>{session.venueName}</span>
                  </p>
                  <p>
                    <Clock3 size={15} aria-hidden="true" />
                    <span>{displayOpenPlayTime(session)}</span>
                  </p>
                </div>
                <div className="op-teaser-footer">
                  <div className="op-teaser-fee">
                    <strong>
                      {fee === 0 ? 'Miễn phí' : fee.toLocaleString('vi-VN') + 'đ'}
                      {fee > 0 && <small>/người</small>}
                    </strong>
                    <span>{fee > 0 ? 'Thu tại sân' : 'Cùng ra sân, cùng kết nối'}</span>
                  </div>
                  <Link
                    tabIndex={repeat ? -1 : undefined}
                    className="op-teaser-cta"
                    to={'/open-play/' + session.id}
                    aria-label={'Xem chi tiết ' + session.title}
                  >
                    Xem kèo
                  </Link>
                </div>
              </div>
            </article>
          </li>
        );
      })}
    </ul>
  );
}
