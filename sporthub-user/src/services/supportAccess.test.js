import { describe, it, expect } from 'vitest';
import { canOpenSupport, canReplySupport } from './supportAccess';
const generic = { status: 'OPEN', venueId: null, tournamentId: null };
const scoped = { status: 'OPEN', venueId: 1, tournamentId: null };
describe('Policy B presentation permissions', () => {
  it.each([
    [['STAFF'], ['VIEW_GENERAL_SUPPORT'], true, false, false],
    [['STAFF'], ['MANAGE_GENERAL_SUPPORT'], true, true, false],
    [['STAFF'], [], false, false, false],
    [['OWNER'], [], false, false, false],
    [['OWNER'], ['MANAGE_SUPPORT'], true, false, true],
    [['OWNER'], ['MANAGE_GENERAL_SUPPORT'], false, false, false],
    [['OWNER', 'STAFF'], ['MANAGE_GENERAL_SUPPORT'], true, true, false],
    [['ADMIN'], [], true, true, true],
    [['USER'], ['MANAGE_GENERAL_SUPPORT'], false, false, false],
  ])(
    '%j %j menu=%s generalReply=%s scopedReply=%s',
    (roles, permissions, menu, generalReply, scopedReply) => {
      const u = { roles, permissions };
      expect(canOpenSupport(u)).toBe(menu);
      expect(canReplySupport(u, generic)).toBe(generalReply);
      expect(canReplySupport(u, scoped)).toBe(scopedReply);
      expect(canReplySupport(u, { ...generic, status: 'CLOSED' })).toBe(false);
    },
  );
});
