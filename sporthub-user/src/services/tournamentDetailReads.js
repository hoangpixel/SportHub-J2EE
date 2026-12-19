import { createContext } from 'react';

export const TournamentDetailReads = createContext(null);

export function createTournamentDetailReads() {
  let controller = new AbortController();
  const reads = new Map();

  function invalidate() {
    controller.abort();
    controller = new AbortController();
    reads.clear();
  }

  return {
    invalidate,
    invalidateCompetition() {
      reads.delete('structure');
      reads.delete('competition');
    },
    signal: () => controller.signal,
    read(key, load, fresh = false) {
      const existing = reads.get(key);
      if (!fresh && existing && Date.now() < existing.until) return existing.promise;
      const signal = controller.signal;
      const entry = { until: Infinity };
      entry.promise = Promise.resolve()
        .then(() => {
          signal.throwIfAborted();
          return load(signal);
        })
        .then((result) => {
          entry.until = Date.now() + 10_000;
          return result;
        }, (error) => {
          if (reads.get(key) === entry) reads.delete(key);
          throw error;
        });
      reads.set(key, entry);
      return entry.promise;
    },
  };
}
