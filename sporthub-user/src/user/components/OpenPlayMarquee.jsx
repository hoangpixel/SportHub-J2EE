import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { displayOpenPlayTime, openPlayApi } from '@/services/open-play';

export function OpenPlayMarquee() {
  const [sessions, setSessions] = useState([]);

  useEffect(() => {
    const request = new AbortController();
    openPlayApi.list(request.signal).then((items) => {
      if (!request.signal.aborted) setSessions(items.slice(0, 6));
    }).catch(() => {});
    return () => request.abort();
  }, []);

  return <section className="border-y bg-muted/40 py-10">
    <div className="mx-auto max-w-7xl space-y-4 px-4 sm:px-6">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-2xl font-bold">Open Play</h2>
        <Link className="underline" to="/open-play">Xem tất cả kèo</Link>
      </div>
      {sessions.length > 0 && <ul className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {sessions.map((session) => <li key={session.id} className="rounded-xl border bg-card p-4">
          <p className="font-semibold">{session.title}</p>
          <p>{session.sportName} · {session.venueName}</p>
          <p>{displayOpenPlayTime(session)} · {session.participants}/{session.capacity} người</p>
        </li>)}
      </ul>}
    </div>
  </section>;
}
