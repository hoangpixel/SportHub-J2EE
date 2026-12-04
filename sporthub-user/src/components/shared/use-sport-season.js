import { seasonService } from '@/services/seasonService';
import { useSeasonRead } from './season-ui';
import { useState } from 'react';
export function useSportSeason(sportId) {
  const [choice, setChoice] = useState(null);
  const state = useSeasonRead(async () => {
    if (!sportId) return null;
    const current = await seasonService.current(sportId);
    if (current.dataStatus === 'AMBIGUOUS_CURRENT_SEASON') throw Error('AMBIGUOUS_CURRENT_SEASON');
    if (current.season) return current.season;
    const latest = await seasonService.seasons(sportId, { page: 1, size: 1 });
    return latest.items[0] ?? null;
  }, [sportId]);
  const explicit = choice?.sportId === String(sportId);
  return {
    ...state,
    loading: explicit ? false : state.loading,
    error: explicit ? null : state.error,
    selected: explicit ? choice.season : state.data,
    choose: (season) => setChoice(season ? { sportId: String(sportId), season } : null),
  };
}
