import { it, expect, vi, beforeEach } from 'vitest';
import api from '@/config/axiosClient';
import * as service from './tournamentMatchLifecycleService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const A = '00000000-0000-4000-8000-000000000001',
  S = '00000000-0000-4000-8000-000000000002';
const view = { status: 'CREATED', version: '1' };
const command = {
  commandId: A,
  expectedVersion: '1',
  courtId: '8',
  start: '2026-12-01T13:00:00.000Z',
  end: '2026-12-01T13:15:00.000Z',
};
beforeEach(() => vi.resetAllMocks());
it('posts the existing schedule route with exact authoritative version and no client authority', async () => {
  api.post.mockResolvedValue({
    data: {
      protocol: 'TOURNAMENT_MATCH_V2',
      commandId: A,
      tournamentId: '1',
      matchId: '2',
      version: '2',
      fingerprint: 'A'.repeat(64),
      generationFingerprint: 'B'.repeat(64),
      startCommandId: S,
    },
  });
  await service.submit('1', '2', 'schedule', view, { ...command, actor: 99 });
  expect(api.post.mock.calls[0][0]).toBe('/admin/tournaments/1/matches/2/schedule-v2');
  expect(api.post.mock.calls[0][1]).toEqual(command);
});
it('start requires a scheduled read and sends neither court nor timestamps', () => {
  expect(() => service.prepare('start', view, command)).toThrow();
  expect(
    service.prepare(
      'start',
      { status: 'SCHEDULED', version: '2' },
      { ...command, expectedVersion: '2' },
    ),
  ).toEqual({ commandId: A, expectedVersion: '2' });
});
it('rejects stale versions, invalid range and corrupt response without inventing success', async () => {
  expect(() => service.prepare('schedule', view, { ...command, expectedVersion: '2' })).toThrow();
  expect(() => service.prepare('schedule', view, { ...command, end: command.start })).toThrow();
  expect(api.post).not.toHaveBeenCalled();
  api.post.mockResolvedValue({ data: {} });
  await expect(service.submit('1', '2', 'schedule', view, command)).rejects.toThrow(
    'INVALID_LIFECYCLE_RECEIPT',
  );
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('unknown intent is reconciled only against its exact command version and transition', () => {
  const marker = { kind: 'schedule', commandId: A, version: '1' },
    next = { status: 'SCHEDULED', version: '2', lastCommandId: A };
  expect(service.reconciled(marker, next)).toBe(true);
  expect(service.reconciled(marker, { ...next, lastCommandId: S })).toBe(false);
  expect(service.reconciled(marker, { ...next, version: '3' })).toBe(false);
});
const scope = {
  identity: 'C'.repeat(64),
  tournamentId: '1',
  matchId: '2',
  version: '1',
  status: 'CREATED',
  lastCommandId: null,
};
it('capability requires authoritative environment context and lookup is GET only', async () => {
  api.get.mockResolvedValueOnce({ data: { available: true, context: scope } });
  expect((await service.capabilities('1', '2')).context).toEqual(scope);
  const marker = { kind: 'schedule', commandId: A, version: '1' };
  api.get.mockResolvedValueOnce({
    data: {
      context: scope,
      commandId: A,
      operation: 'schedule',
      expectedVersion: '1',
      outcome: 'NOT_APPLIED',
      receipt: null,
    },
  });
  expect((await service.inspectCommand('1', '2', marker, scope)).outcome).toBe('NOT_APPLIED');
  expect(api.get.mock.calls[1][1].params).toEqual({
    operation: 'schedule',
    expectedVersion: '1',
    context: scope.identity,
  });
  expect(api.post).not.toHaveBeenCalled();
});
it('wrong environment, lower/inconsistent version or mismatched command cannot claim NOT_APPLIED', async () => {
  const marker = { kind: 'schedule', commandId: A, version: '1' },
    base = {
      context: scope,
      commandId: A,
      operation: 'schedule',
      expectedVersion: '1',
      outcome: 'NOT_APPLIED',
      receipt: null,
    };
  for (const data of [
    { ...base, context: { ...scope, identity: 'D'.repeat(64) } },
    { ...base, context: { ...scope, status: 'IN_PROGRESS' } },
    { ...base, commandId: S },
    { ...base, context: { ...scope, tournamentId: '99' } },
  ]) {
    api.get.mockResolvedValueOnce({ data });
    await expect(service.inspectCommand('1', '2', marker, scope)).rejects.toThrow();
  }
  expect(api.post).not.toHaveBeenCalled();
  api.get.mockResolvedValueOnce({
    data: { ...base, context: { ...scope, status: 'SCHEDULED', version: '2' } },
  });
  expect((await service.inspectCommand('1', '2', marker, scope)).outcome).toBe('NOT_APPLIED');
});
it('APPLIED requires a genuine shaped original receipt, not just current status', async () => {
  const marker = { kind: 'schedule', commandId: A, version: '1' },
    base = {
      context: scope,
      commandId: A,
      operation: 'schedule',
      expectedVersion: '1',
      outcome: 'APPLIED',
      receipt: null,
    };
  api.get.mockResolvedValueOnce({ data: base });
  await expect(service.inspectCommand('1', '2', marker, scope)).rejects.toThrow(
    'INVALID_LIFECYCLE_RECEIPT',
  );
  const receipt = {
    protocol: 'TOURNAMENT_MATCH_V2',
    commandId: A,
    tournamentId: '1',
    matchId: '2',
    version: '2',
    fingerprint: 'A'.repeat(64),
    generationFingerprint: 'B'.repeat(64),
    startCommandId: S,
  };
  api.get.mockResolvedValueOnce({ data: { ...base, receipt } });
  expect((await service.inspectCommand('1', '2', marker, scope)).receipt).toEqual(receipt);
});
it('business rejection is distinct from network, timeout, 500 and malformed receipt', () => {
  expect(service.definitelyRejected({ response: { status: 409 } })).toBe(true);
  expect(
    service.failureMessage({
      response: { status: 409, data: { message: 'COURT_DAY_UNAVAILABLE' } },
    }),
  ).toContain('lịch hoạt động');
  for (const e of [
    Error('timeout'),
    Error('INVALID_LIFECYCLE_RECEIPT'),
    { response: { status: 500 } },
    { response: { status: 503 } },
  ])
    expect(service.definitelyRejected(e)).toBe(false);
});
