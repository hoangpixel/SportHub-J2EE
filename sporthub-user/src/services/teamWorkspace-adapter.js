const blocked = () =>
  Promise.reject(
    Object.assign(
      new Error(
        'Java chưa có global Team inventory, members, invitations, upload hay status API được duyệt.',
      ),
      { response: { status: 503 } },
    ),
  );
export const saveTeamWithLogo = blocked;
export default Object.freeze(
  Object.fromEntries(
    [
      'list',
      'mine',
      'details',
      'create',
      'update',
      'setStatus',
      'invite',
      'removeMember',
      'invitations',
      'pendingInvitations',
      'myInvitations',
      'cancelInvitation',
      'acceptInvitation',
      'declineInvitation',
    ].map((name) => [name, blocked]),
  ),
);
