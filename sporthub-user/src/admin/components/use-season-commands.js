import { useRef, useState } from 'react';
import { getAuthClaims } from '@/services/authz';
import * as api from '@/services/seasonRegistrationV2';
import { findSeason, readSeason, seasonUiError } from '@/services/season-admin-v2';


export function useSeasonCommands(available, permitted) {
  const key = 'season-management:pending:' + String(getAuthClaims().userId || 'anonymous');
  const [pending, setPending] = useState(() => {
    try {
      const value = sessionStorage.getItem(key);
      return value ? JSON.parse(value) : null;
    } catch {
      return { unreadable: true };
    }
  });
  const [busy, setBusy] = useState(false),
    [error, setError] = useState('');
  const lock = useRef(false);
  function remember(value) {
    if (value) sessionStorage.setItem(key, JSON.stringify(value));
    else sessionStorage.removeItem(key);
    setPending(value);
  }
  async function execute(sport, action, input) {
    if (lock.current || pending || !available || !permitted) return false;
    lock.current = true;
    setBusy(true);
    setError('');
    let sent = false,
      accepted = false;
    try {
      const command = { ...input, commandId: crypto.randomUUID() };
      remember({ sport: String(sport), action, command });
      sent = true;
      const receipt = await api.seasonMutation(sport, action, command);
      accepted = true;
      if (
        (action !== 'CREATE' &&
          (receipt.seasonId !== String(command.seasonId) ||
            receipt.version !== Number(command.expectedVersion) + 1)) ||
        (action === 'CREATE' && receipt.version !== 1)
      )
        throw Object.assign(Error('RECEIPT_SCOPE_MISMATCH'), { outcomeUnknown: true });
      const row = await readSeason(sport, receipt.seasonId);
      const target = { CREATE: 'UPCOMING', ACTIVATE: 'ACTIVE', CLOSE: 'CLOSING' }[action];
      if (
        row.version < receipt.version ||
        (row.version === receipt.version && row.status !== target)
      )
        throw Object.assign(Error('READBACK_MISMATCH'), { outcomeUnknown: true });
      if (
        action === 'CREATE' &&
        (row.seasonNumber !== command.number ||
          row.name !== command.name ||
          Date.parse(row.startAt) !== Date.parse(command.startAt) ||
          Date.parse(row.endAt) !== Date.parse(command.endAt))
      )
        throw Object.assign(Error('READBACK_IDENTITY_MISMATCH'), { outcomeUnknown: true });
      remember(null);
      return row;
    } catch (e) {

      if (
        !accepted &&
        (!sent || (e.response && [400, 401, 403, 404, 409, 503].includes(e.response.status)))
      )
        remember(null);
      setError(seasonUiError(e));
      throw e;
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function reconcile() {
    if (lock.current || !pending || pending.unreadable || !available || !permitted) return;
    lock.current = true;
    setBusy(true);
    setError('');
    try {
      const { sport, action, command } = pending;
      const row =
        action === 'CREATE'
          ? await findSeason(sport, (s) => s.number === command.number)
          : await readSeason(sport, command.seasonId);
      const matches =
        action === 'CREATE'
          ? row.name === command.name &&
            Date.parse(row.startAt) === Date.parse(command.startAt) &&
            Date.parse(row.endAt) === Date.parse(command.endAt)
          : row.version >= Number(command.expectedVersion) + 1 &&
            (action === 'ACTIVATE'
              ? ['ACTIVE', 'CLOSING', 'CLOSED', 'VOIDED']
              : ['CLOSING', 'CLOSED', 'VOIDED']
            ).includes(row.status);
      if (!matches) throw Error('UNCONFIRMED_COMMAND');
      remember(null);
      return row;
    } catch {
      setError(
        'Chưa đối chiếu được kết quả với dữ liệu máy chủ. Không gửi lại thao tác; hãy kiểm tra với quản trị viên.',
      );
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return { execute, reconcile, pending, busy, error, clearError: () => setError('') };
}
