import { useCallback, useEffect, useState } from 'react';
import { getAuthClaims } from './authz';
import { getManagedVenueMapData, getVenueMapData, venueError } from './venueService';
import { getSports } from './sportService';
import { fetchActiveSports } from './venue-directory.mjs';

function useDirectory(load, enabled = true) {
  const [state, setState] = useState({ data: [], loading: true, error: '' });
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    setState({ data: [], loading: true, error: '' });
    load(controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) setState({ data, loading: false, error: '' });
      })
      .catch((error) => {
        if (!controller.signal.aborted)
          setState({ data: [], loading: false, error: venueError(error) });
      });
    return () => controller.abort();
  }, [load, revision, enabled]);
  return { ...state, retry: () => setRevision((value) => value + 1) };
}

export function useVenueDirectory(managed = false, enabled = true) {
  const roleKey = managed
    ? getAuthClaims({ mergeStoredUser: false })
        .roles.map((role) => role.replace(/^ROLE_/, ''))
        .sort()
        .join(',')
    : '';
  const load = useCallback(
    (signal) =>
      managed ? getManagedVenueMapData(roleKey.split(','), signal) : getVenueMapData({}, signal),
    [managed, roleKey],
  );
  return useDirectory(load, enabled);
}

const loadSports = (signal) =>
  fetchActiveSports(
    (params, requestSignal) => getSports('', params.page, params.size, requestSignal, true),
    signal,
  );

export function useSportDirectory() {
  return useDirectory(loadSports);
}
