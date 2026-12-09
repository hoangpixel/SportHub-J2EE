import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup, within } from '@testing-library/react';
import api from '@/config/axiosClient';
import { adaptCompetition, getCompetition } from '@/services/tournamentCompetitionService';
import Results, { championOf } from './TournamentResultsView';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/authz', () => ({ getAuthClaims: () => ({ userId: '9007199254740999' }) }));
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  vi.stubGlobal('matchMedia', () => ({ matches: true }));
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});
const T = '9007199254740993';
it('unsafe numeric Tournament prop is rejected before any GET', async () => {
  render(<Results tournament={{ id: 9007199254740992 }} />);
  await screen.findByRole('alert');
  expect(api.get).not.toHaveBeenCalled();
  expect(api.post).not.toHaveBeenCalled();
});
function dto(complete = false) {
  const entries = Array.from({ length: 4 }, (_, i) => ({
    entryId: String(101 + i),
    teamId: String(9007199254741000n + BigInt(i)),
    name: 'Đội ' + (i + 1),
    logoUrl: null,
  }));
  const match = (id, fixture, a, b, next, slot, isFinal = false) => ({
    id,
    fixture,
    order: fixture,
    group: null,
    homeEntryId: a,
    awayEntryId: b,
    status: complete ? 'COMPLETED' : 'CREATED',
    homeScore: complete ? 11 : null,
    awayScore: complete ? 7 : null,
    winnerEntryId: complete ? a : null,
    thirdPlace: false,
    isFinal,
    nextMatchId: next,
    nextMatchSlot: slot,
    courtId: null,
    courtName: null,
    scheduledStartAt: null,
    scheduledEndAt: null,
  });
  return {
    protocol: 'TOURNAMENT_COMPETITION_V1',
    tournamentId: T,
    status: complete ? 'COMPLETED' : 'ONGOING',
    format: 'KNOCKOUT',
    dataStatus: 'VERIFIED',
    championshipStatus: complete ? 'CONFIRMED' : 'PENDING',
    finalMatchId: '203',
    entries,
    groups: [],
    rounds: [
      {
        id: '301',
        number: 1,
        name: 'Round 1',
        kind: 'KNOCKOUT',
        matches: [
          match('201', 1, '101', '104', '203', 'TEAM1'),
          match('202', 2, '102', '103', '203', 'TEAM2'),
        ],
      },
      {
        id: '302',
        number: 2,
        name: 'Round 2',
        kind: 'KNOCKOUT',
        matches: [
          match('203', 3, complete ? '101' : null, complete ? '102' : null, null, null, true),
        ],
      },
    ],
  };
}
it('GET uses the User endpoint and maps canonical entries, Teams and big IDs separately', async () => {
  api.get.mockResolvedValue({ data: dto() });
  const view = await getCompetition(T);
  expect(api.get).toHaveBeenCalledExactlyOnceWith('/tournaments/' + T + '/competition', {
    timeout: 15000,
  });
  const m = view.rounds[0].matches[0];
  expect(m.id).toBe('201');
  expect(m.matchNumber).toBe(1);
  expect(m.homeEntryId).toBe('101');
  expect(m.team1Id).toBe('9007199254741000');
  expect(m.team1Name).toBe('Đội 1');
  expect(api.post).not.toHaveBeenCalled();
});
it('renders the linked four-team bracket from a real DTO shape without manufacturing matches', async () => {
  api.get.mockResolvedValue({ data: dto() });
  render(<Results tournament={{ id: T }} />);
  await screen.findByRole('region', { name: 'Sơ đồ nhánh đấu' });
  expect(document.querySelectorAll('[data-bracket-match]')).toHaveLength(3);
  expect(screen.queryByRole('button', { name: 'Xem lại màn ăn mừng' })).toBeNull();
  expect(api.post).not.toHaveBeenCalled();
});
it('authoritative official final completion celebrates, Escape dismisses, replay remains', async () => {
  api.get.mockResolvedValue({ data: dto(true) });
  render(<Results tournament={{ id: T }} />);
  await screen.findByRole('button', { name: 'Xem lại màn ăn mừng' });
  expect(document.querySelector('.champion-stage')).toBeTruthy();
  fireEvent.keyDown(window, { key: 'Escape' });
  await waitFor(() => expect(document.querySelector('.champion-stage')).toBeNull());
  fireEvent.click(screen.getByRole('button', { name: 'Xem lại màn ăn mừng' }));
  expect(document.querySelector('.champion-stage')).toBeTruthy();
  expect(api.post).not.toHaveBeenCalled();
});
it.each(['CANCELLED', 'ONGOING'])(
  'completed final does not celebrate before official completion or when %s',
  async (status) => {
    const value = dto(true);
    value.status = status;
    value.championshipStatus =
      status === 'CANCELLED' ? 'CANCELLED' : 'AWAITING_OFFICIAL_COMPLETION';
    api.get.mockResolvedValue({ data: value });
    render(<Results tournament={{ id: T }} />);
    await screen.findByRole('region', { name: 'Sơ đồ nhánh đấu' });
    expect(screen.queryByRole('button', { name: 'Xem lại màn ăn mừng' })).toBeNull();
    expect(
      championOf(adaptCompetition(value, T).tournament, adaptCompetition(value, T).rounds),
    ).toBeNull();
  },
);
it('invalid evidence, unsafe IDs, wrong scope, broken linkage or forged winner rejects', () => {
  for (const change of [
    (v) => (v.tournamentId = '7'),
    (v) => (v.entries[0].teamId = 9007199254741000),
    (v) => (v.rounds[0].matches[0].nextMatchId = '999'),
    (v) => (v.rounds[1].matches[0].winnerEntryId = '999'),
    (v) => (v.finalMatchId = '201'),
    (v) => (v.rounds[1].matches[0].homeScore = null),
  ]) {
    const value = dto(true);
    change(value);
    expect(() => adaptCompetition(value, T)).toThrow('INVALID_COMPETITION_EVIDENCE');
  }
});
it('round-robin grouping uses group identities instead of converting all rounds to knockout', () => {
  const value = dto();
  value.format = 'ROUND_ROBIN';
  value.finalMatchId = null;
  value.championshipStatus = 'NOT_APPLICABLE';
  value.groups = [{ number: 1, name: 'Bảng A', entryIds: value.entries.map((e) => e.entryId) }];
  value.rounds = value.rounds
    .slice(0, 1)
    .map((r) => ({
      ...r,
      kind: 'GROUP',
      matches: r.matches.map((m) => ({ ...m, group: 1, nextMatchId: null, nextMatchSlot: null })),
    }));
  const view = adaptCompetition(value, T);
  expect(view.rounds).toHaveLength(1);
  expect(view.rounds[0].kind).toBe('GROUP');
  expect(view.rounds[0].matches[0].roundId).toBe('301');
  expect(championOf(view.tournament, view.rounds)).toBeNull();
});
it('group stages and bronze retain their own identities beside the knockout bracket', async () => {
  const value = dto();
  value.format = 'GROUPS_THEN_KNOCKOUT';
  value.entries.push(
    { entryId: '105', teamId: '9007199254741004', name: 'Đội 5', logoUrl: null },
    { entryId: '106', teamId: '9007199254741005', name: 'Đội 6', logoUrl: null },
  );
  value.groups = [
    { number: 1, name: 'Bảng A', entryIds: ['101', '103', '105'] },
    { number: 2, name: 'Bảng B', entryIds: ['102', '104', '106'] },
  ];
  value.rounds[0].number = 2;
  value.rounds[1].number = 3;
  const base = value.rounds[0].matches[0];
  value.rounds.unshift({
    id: '300',
    number: 1,
    name: 'Round 1',
    kind: 'GROUP',
    matches: [
      {
        ...base,
        id: '211',
        fixture: 11,
        group: 1,
        homeEntryId: '101',
        awayEntryId: '103',
        nextMatchId: null,
        nextMatchSlot: null,
      },
      {
        ...base,
        id: '212',
        fixture: 12,
        group: 2,
        homeEntryId: '102',
        awayEntryId: '104',
        nextMatchId: null,
        nextMatchSlot: null,
      },
    ],
  });
  value.rounds[2].matches.push({
    ...base,
    id: '204',
    fixture: 4,
    order: 4,
    group: null,
    homeEntryId: null,
    awayEntryId: null,
    thirdPlace: true,
    isFinal: false,
    nextMatchId: null,
    nextMatchSlot: null,
  });
  api.get.mockResolvedValue({ data: value });
  render(<Results tournament={{ id: T }} />);
  expect(await screen.findByRole('heading', { name: 'Bảng A' })).toBeTruthy();
  fireEvent.click(screen.getByRole('tab', { name: 'Bảng B' }));
  expect(await screen.findByRole('heading', { name: 'Bảng B' })).toBeTruthy();
  fireEvent.click(screen.getByRole('tab', { name: 'Nhánh đấu' }));
  await screen.findByRole('region', { name: 'Sơ đồ nhánh đấu' });
  const groupA = screen.getByRole('region', { name: 'Vòng bảng · Bảng A' });
  const groupB = screen.getByRole('region', { name: 'Vòng bảng · Bảng B' });
  expect(within(groupA).getByRole('article', { name: 'Đội 1 – Đội 3' })).toBeTruthy();
  expect(within(groupB).getByRole('article', { name: 'Đội 2 – Đội 4' })).toBeTruthy();
  expect(within(groupB).getByRole('heading', { name: 'Lượt trận 1' })).toBeTruthy();
  expect(within(groupB).getByText('Chờ xác định suất đi tiếp')).toBeTruthy();
  expect(screen.getByRole('region', { name: 'Tranh hạng ba' })).toBeTruthy();
  fireEvent.click(screen.getByRole('tab', { name: 'Lịch & kết quả' }));
  await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(6));
  expect(api.post).not.toHaveBeenCalled();
});
it('pending read is empty, not a projected knockout based on team count', async () => {
  const value = {
    ...dto(),
    status: 'UPCOMING',
    dataStatus: 'PENDING',
    format: 'UNGENERATED',
    entries: [],
    groups: [],
    rounds: [],
    championshipStatus: 'NOT_APPLICABLE',
    finalMatchId: null,
  };
  api.get.mockResolvedValue({ data: value });
  render(<Results tournament={{ id: T, maxTeams: 4 }} />);
  await screen.findByText('Chưa có lịch thi đấu.');
  expect(document.querySelector('[data-bracket-match]')).toBeNull();
});
it.each([401, 403, 409, 503])('HTTP %s is truthful and retry remains GET only', async (status) => {
  api.get.mockRejectedValue({ response: { status } });
  render(<Results tournament={{ id: T }} />);
  await screen.findByRole('alert');
  expect(document.querySelector('[data-bracket-match]')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Thử tải lại' }));
  await waitFor(() => expect(api.get).toHaveBeenCalledTimes(2));
  expect(api.get.mock.calls.every(([url]) => !url.includes('/admin/'))).toBe(true);
  expect(api.post).not.toHaveBeenCalled();
});

it('accepts safe numeric IDs from the admin management DTO without changing strict evidence validation', async () => {
  const value = { ...dto(), tournamentId: '7' };
  api.get.mockResolvedValue({ data: value });
  render(<Results tournament={{ id: 7 }} />);
  await screen.findByRole('region', { name: 'Sơ đồ nhánh đấu' });
  expect(api.get).toHaveBeenCalledExactlyOnceWith('/tournaments/7/competition', { timeout: 15000 });
  expect(api.post).not.toHaveBeenCalled();
});
it('keeps unsafe numeric, fractional and negative admin IDs out of requests', async () => {
  const { rerender } = render(<Results tournament={{ id: 1.5 }} />);
  await screen.findByRole('alert');
  expect(api.get).not.toHaveBeenCalled();
  rerender(<Results tournament={{ id: -7 }} />);
  await screen.findByRole('alert');
  expect(api.get).not.toHaveBeenCalled();
});
