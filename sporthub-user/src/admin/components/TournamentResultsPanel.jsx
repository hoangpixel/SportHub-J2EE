import { useEffect, useRef, useState } from 'react';
import * as api from '@/services/tournamentResultsService';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
const label = {
  title: 'K\u1ebft qu\u1ea3 v\u00e0 b\u1ea3ng x\u1ebfp h\u1ea1ng',
  reload: 'T\u1ea3i l\u1ea1i',
  score: 'Nh\u1eadp t\u1ef7 s\u1ed1',
  blocked:
    'Ch\u01b0a c\u00f3 storage/settlement \u0111\u01b0\u1ee3c duy\u1ec7t. Ch\u1ec9 \u0111\u1ecdc; kh\u00f4ng ghi k\u1ebft qu\u1ea3.',
  pending:
    'Ch\u01b0a x\u00e1c \u0111\u1ecbnh k\u1ebft qu\u1ea3. Kh\u00f4ng g\u1eedi l\u1ea1i; t\u1ea3i \u0111\u1ec3 \u0111\u1ed1i chi\u1ebfu command.',
  save: 'L\u01b0u k\u1ebft qu\u1ea3',
  close: '\u0110\u00f3ng',
};
export default function TournamentResultsPanel({ tournamentId }) {
  const key = 'sporthub.result.intent.' + tournamentId;
  const [cap, setCap] = useState(null),
    [value, setValue] = useState(null),
    [error, setError] = useState(''),
    [loading, setLoading] = useState(true),
    [busy, setBusy] = useState(false),
    [selected, setSelected] = useState(null),
    [home, setHome] = useState(''),
    [away, setAway] = useState('');
  const [pending, setPending] = useState(() => {
    try {
      return sessionStorage.getItem(key) !== null;
    } catch {
      return true;
    }
  });
  const ticket = useRef(0),
    alive = useRef(true),
    lock = useRef(false);
  function reconcile(v) {
    setValue(v);
    try {
      const old = JSON.parse(sessionStorage.getItem(key) || 'null');
      if (
        old &&
        v.matches.some((m) => m.matchId === old.matchId && m.lastCommandId === old.commandId)
      ) {
        sessionStorage.removeItem(key);
        setPending(false);
      }
    } catch {
      setPending(true);
    }
  }
  async function reload() {
    const n = ++ticket.current;
    setLoading(true);
    setError('');
    try {
      const c = await api.capabilities(tournamentId);
      if (!alive.current || n !== ticket.current) return;
      setCap(c);
      const v = await api.readResults(tournamentId);
      if (alive.current && n === ticket.current) reconcile(v);
    } catch (e) {
      if (alive.current && n === ticket.current) {
        setValue(null);
        setError(api.resultError(e));
      }
    } finally {
      if (alive.current && n === ticket.current) setLoading(false);
    }
  }
  useEffect(() => {
    alive.current = true;
    reload();
    return () => {
      alive.current = false;
      ticket.current++;
    };
  }, [tournamentId]);
  async function submit(e) {
    e.preventDefault();
    if (lock.current || !selected || pending || !cap?.writable) return;
    if (
      !/^[0-9]+$/.test(home) ||
      !/^[0-9]+$/.test(away) ||
      !Number.isSafeInteger(Number(home)) ||
      !Number.isSafeInteger(Number(away))
    )
      return;
    lock.current = true;
    setBusy(true);
    setError('');
    let returned = false;
    try {
      const command = {
        commandId: crypto.randomUUID(),
        expectedVersion: selected.version,
        homeScore: Number(home),
        awayScore: Number(away),
      };
      sessionStorage.setItem(
        key,
        JSON.stringify({ commandId: command.commandId, matchId: selected.matchId }),
      );
      setPending(true);
      await api.recordResult(tournamentId, selected.matchId, command);
      returned = true;
      const v = await api.readResults(tournamentId);
      if (
        !v.matches.some(
          (m) => m.matchId === selected.matchId && m.lastCommandId === command.commandId,
        )
      )
        throw Error('RESULT_RECONCILIATION_REQUIRED');
      if (alive.current) {
        reconcile(v);
        setSelected(null);
      }
    } catch (e) {
      if (alive.current) {
        setError(api.resultError(e));
        if (!returned && !api.uncertain(e)) {
          sessionStorage.removeItem(key);
          setPending(false);
        }
      }
    } finally {
      lock.current = false;
      if (alive.current) setBusy(false);
    }
  }
  return (
    <section className="grid min-w-0 gap-3 rounded-xl border p-4" aria-label={label.title}>
      <h3 className="font-semibold">{label.title}</h3>
      {!cap?.writable && <p>{label.blocked}</p>}
      {pending && <p role="status">{label.pending}</p>}
      {error && !selected && <p role="alert">{error}</p>}
      <div className="flex flex-wrap gap-2">
        <Button variant="outline" disabled={busy || loading} onClick={reload}>
          {label.reload}
        </Button>
        {!value && <Button disabled>{label.score}</Button>}
      </div>
      {value?.groups.map((g) => (
        <section key={g.number}>
          <h4>
            {g.name} - {g.complete ? 'Complete' : 'Incomplete: no qualification yet'}
          </h4>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead>
                <tr>
                  <th>Entry</th>
                  <th>P</th>
                  <th>W</th>
                  <th>D</th>
                  <th>L</th>
                  <th>GF</th>
                  <th>GA</th>
                  <th>GD</th>
                  <th>Pts</th>
                </tr>
              </thead>
              <tbody>
                {g.rows.map((r) => (
                  <tr key={r.entryId}>
                    <td>#{r.entryId}</td>
                    {[
                      'played',
                      'wins',
                      'draws',
                      'losses',
                      'goalsFor',
                      'goalsAgainst',
                      'goalDifference',
                      'points',
                    ].map((k) => (
                      <td key={k}>{r[k]}</td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      ))}
      {value && (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead>
              <tr>
                <th>Match / Round</th>
                <th>Entries</th>
                <th>Score</th>
                <th>Status / Winner</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              {value.matches.map((m) => (
                <tr key={m.matchId}>
                  <td>
                    #{m.matchId} / {m.round}
                    {m.bronze ? ' (bronze)' : ''}
                  </td>
                  <td>
                    {m.homeEntryId ?? '?'} - {m.awayEntryId ?? '?'}
                  </td>
                  <td>{m.homeScore === null ? '-' : m.homeScore + ' : ' + m.awayScore}</td>
                  <td>
                    {m.matchStatus}
                    {m.winnerEntryId ? ' / #' + m.winnerEntryId : ''}
                  </td>
                  <td>
                    <Button
                      disabled={!cap?.writable || !m.canRecord || pending || busy || loading}
                      onClick={() => {
                        setSelected(m);
                        setHome('');
                        setAway('');
                        setError('');
                      }}
                    >
                      {label.score}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Dialog
        open={!!selected}
        onOpenChange={(v) => {
          if (!v && !busy) setSelected(null);
        }}
      >
        <DialogContent>
          <DialogTitle>{label.score}</DialogTitle>
          <DialogDescription>
            Match #{selected?.matchId}. Only server-authorized matches can be recorded. No Elo is
            calculated in this view.
          </DialogDescription>
          <form onSubmit={submit} className="grid gap-3">
            <label>
              Home score
              <input
                required
                type="number"
                min="0"
                step="1"
                value={home}
                onChange={(e) => setHome(e.target.value)}
                disabled={busy || pending}
              />
            </label>
            <label>
              Away score
              <input
                required
                type="number"
                min="0"
                step="1"
                value={away}
                onChange={(e) => setAway(e.target.value)}
                disabled={busy || pending}
              />
            </label>
            {error && <p role="alert">{error}</p>}
            {pending && <p>{label.pending}</p>}
            <Button type="submit" disabled={busy || pending}>
              {label.save}
            </Button>
            <Button
              type="button"
              variant="outline"
              disabled={busy}
              onClick={() => setSelected(null)}
            >
              {label.close}
            </Button>
          </form>
        </DialogContent>
      </Dialog>
    </section>
  );
}
