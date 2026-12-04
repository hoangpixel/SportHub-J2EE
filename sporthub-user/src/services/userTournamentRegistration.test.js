import { expect, it, vi } from 'vitest';
import client from '@/config/axiosClient';
import { reconcileNomination, recoverNominationReceipt } from './userTournamentRegistration';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const commandId = '20d08858-a0a9-4d8c-bd0c-8beecf88fa4a';
const receipt = {
  protocol: 'SEASON_REGISTRATION_V2',
  commandId,
  operation: 'AMEND',
  fingerprint: 'A'.repeat(64),
  auditId: commandId,
  registrationId: '90',
  tournamentId: '3',
  teamId: '1',
  seasonId: '1',
  previousStatus: 'PENDING',
  status: 'PENDING',
  expectedVersion: '2',
  version: '3',
  nominationVersion: '3',
  occurredAt: '2026-11-30T00:00:00Z',
  reason: null,
  rosterFingerprint: null,
  frozenPlayers: [],
};
const intent = {
  teamId: '1',
  commandId,
  players: ['8', '9'],
  version: '2',
  operation: 'AMEND',
  registrationId: '90',
  receipt,
};
const row = {
  id: '90',
  teamId: '1',
  status: 'PENDING',
  version: '3',
  nominationVersion: '3',
  nominatedUserIds: ['9', '8'],
};
const data = { tournamentId: '3', teamId: '1', seasonId: '1', content: [row] };
it('matches the original receipt, registration identity and unordered explicit nominees', () => {
  expect(reconcileNomination('3', intent, data)).toBe(row);
});
it.each([
  ['APPROVED', '4', '3'],
  ['REJECTED', '4', '3'],
  ['PENDING', '4', '4'],
  ['APPROVED', '5', '4'],
])(
  'accepts a legitimate later %s head v%s/revision%s while preserving the historical receipt',
  (status, version, nominationVersion) => {
    const latest = { ...row, status, version, nominationVersion };
    expect(reconcileNomination('3', intent, { ...data, content: [latest] })).toBe(latest);
  },
);
it.each([
  { id: '91' },
  { teamId: '2' },
  { nominatedUserIds: ['8'] },
  { nominatedUserIds: ['8', '8'] },
  { version: '2', nominationVersion: '2' },
  { version: '4', nominationVersion: '3' },
  { status: 'APPROVED', version: '3', nominationVersion: '3' },
  { nominationVersion: '0' },
  { version: 9007199254740993 },
  { status: 'UNKNOWN' },
])('rejects mismatched request/nominees or impossible version semantics %j', (change) => {
  expect(() =>
    reconcileNomination('3', intent, { ...data, content: [{ ...row, ...change }] }),
  ).toThrow();
});
it.each([
  { tournamentId: '4' },
  { teamId: '2' },
  { seasonId: '2' },
  { content: [] },
  { content: [row, row] },
])('rejects wrong readback scope or inventory %j', (change) => {
  expect(() => reconcileNomination('3', intent, { ...data, ...change })).toThrow();
});
it('a matching PENDING head after timeout cannot authenticate the command UUID', () => {
  expect(() => reconcileNomination('3', { ...intent, receipt: undefined }, data)).toThrow();
});
it.each([
  { commandId: '30d08858-a0a9-4d8c-bd0c-8beecf88fa4a' },
  { operation: 'SUBMIT' },
  { expectedVersion: '1' },
  { registrationId: '91' },
  { teamId: '2' },
  { auditId: 'bad' },
  { fingerprint: 'bad' },
  { nominationVersion: '2' },
])('rejects a corrupt or conflicting saved receipt %j', (change) => {
  expect(() =>
    reconcileNomination('3', { ...intent, receipt: { ...receipt, ...change } }, data),
  ).toThrow();
});
it('accepts authentic SUBMIT v1 only with expectedVersion zero', () => {
  const submit = {
    ...intent,
    version: '0',
    operation: 'SUBMIT',
    registrationId: null,
    receipt: {
      ...receipt,
      operation: 'SUBMIT',
      previousStatus: null,
      expectedVersion: '0',
      version: '1',
      nominationVersion: '1',
    },
  };
  expect(
    reconcileNomination('3', submit, {
      ...data,
      content: [{ ...row, version: '1', nominationVersion: '1' }],
    }).status,
  ).toBe('PENDING');
  expect(() =>
    reconcileNomination(
      '3',
      {
        ...submit,
        receipt: { ...submit.receipt, expectedVersion: '2', version: '3', nominationVersion: '3' },
      },
      data,
    ),
  ).toThrow();
});
it('authenticates a legacy AMEND marker through GET and original historical nominees, preserving server receipt', async () => {
  client.get.mockResolvedValue({ data: { receipt, memberUserIds: ['9', '8'] } });
  const old = { ...intent, registrationId: undefined, receipt: undefined };
  const recovered = await recoverNominationReceipt('3', old);
  expect(recovered.registrationId).toBe('90');
  expect(recovered.receipt).toBe(receipt);
  expect(client.get).toHaveBeenLastCalledWith(
    '/workflows/v2/tournaments/3/registration-commands/' + commandId,
    { timeout: 15000, params: { teamId: '1' } },
  );
  expect(client.post).not.toHaveBeenCalled();
});
it.each([
  { memberUserIds: ['8'] },
  { memberUserIds: ['8', '8'] },
  { receipt: { ...receipt, commandId: '30d08858-a0a9-4d8c-bd0c-8beecf88fa4a' } },
  { receipt: { ...receipt, teamId: '2' } },
  { receipt: { ...receipt, expectedVersion: '1' } },
  { receipt: null },
])('rejects corrupt recovery envelope or a different historical command %j', async (change) => {
  client.get.mockResolvedValue({ data: { receipt, memberUserIds: ['8', '9'], ...change } });
  await expect(recoverNominationReceipt('3', intent)).rejects.toThrow();
  expect(client.post).not.toHaveBeenCalled();
});
