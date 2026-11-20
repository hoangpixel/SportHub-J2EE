// Presentation only: backend reauthorizes every operation against current DB state.
const roles = u => (u?.roles || []).map(r => r.replace(/^ROLE_/, ''));
export const supportPermissions = ['VIEW_SUPPORT', 'MANAGE_SUPPORT', 'VIEW_GENERAL_SUPPORT', 'MANAGE_GENERAL_SUPPORT'];
export function canOpenSupport(u) {
  const rs = roles(u);
  return rs.includes('ADMIN') || (rs.some(r => ['OWNER', 'STAFF'].includes(r)) &&
    (u?.permissions || []).some(p => ['VIEW_SUPPORT', 'MANAGE_SUPPORT'].includes(p) ||
      (rs.includes('STAFF') && ['VIEW_GENERAL_SUPPORT', 'MANAGE_GENERAL_SUPPORT'].includes(p))));
}
export function canReplySupport(u, c) {
  const rs = roles(u);
  if (!c || c.status === 'CLOSED') return false;
  if (rs.includes('ADMIN')) return true;
  const general = c.venueId == null && c.tournamentId == null;
  return general ? rs.includes('STAFF') && u?.permissions?.includes('MANAGE_GENERAL_SUPPORT')
    : rs.some(r => ['OWNER', 'STAFF'].includes(r)) && u?.permissions?.includes('MANAGE_SUPPORT');
}
