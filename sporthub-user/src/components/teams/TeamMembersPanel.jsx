import TeamInvitationRow from './TeamInvitationRow';
import PrivateTextPreview from '@/components/shared/private-text-preview';
import { Tabs, TabsList, TabsTrigger, TabsContent } from '@/components/ui/tabs';
import AvatarPreview from '@/components/shared/avatar-preview';
import UserAvatar from '@/components/auth/UserAvatar';
import { useEffect, useRef, useState } from 'react';
import TeamMembershipCard from './TeamMembershipCard';
import TeamLogo from './TeamLogo';
import { Users, UserPlus, Trophy, Mail } from 'lucide-react';
import { Link } from 'react-router-dom';
import { showToast } from '@/services/toast';
import { Button, buttonVariants } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import {
  getMembers,
  getInvitations,
  getJoinedTeams,
  lookupInvitee,
  newMembershipIntent,
  executeMembership,
  membershipError,
  membershipUnknown,
} from '@/services/teamMembershipService';

const label = {
  INVITED: 'Đang chờ phản hồi',
  ACTIVE: 'Đang hoạt động',
  DECLINED: 'Đã từ chối',
  CANCELLED: 'Đã hủy',
  LEFT: 'Đã rời đội',
  REMOVED: 'Đã xóa',
};
function MembershipActionDialog({ modal, title, busy, onClose, children }) {
  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open && !busy) onClose();
      }}
    >
      <DialogContent className="max-h-[85dvh] overflow-y-auto sm:max-w-lg" showCloseButton={!busy}>
        <DialogTitle>{title}</DialogTitle>
        <DialogDescription>Kiểm tra thông tin trước khi xác nhận.</DialogDescription>
        {children}
      </DialogContent>
    </Dialog>
  );
}
export default function TeamMembersPanel({
  teamId = null,
  adminView = false,
  unified = false,
  ownedCards = [],
  ownedTotal,
  teamQuery = '',
  onOwnerTeam,
  onLockChange,
  onRegistrationAllowed,
  requestInvite = false,
}) {
  const [category, setCategory] = useState('all'),
    [memberTab, setMemberTab] = useState('ACTIVE');
  const [page, setPage] = useState(0),
    [joinedPage, setJoinedPage] = useState(0),
    [revision, refresh] = useState(0),
    [state, setState] = useState({}),
    [busy, setBusy] = useState(false);
  const [dialog, setDialog] = useState(null),
    [email, setEmail] = useState(''),
    [candidate, setCandidate] = useState(null),
    [reason, setReason] = useState('');
  const [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [unknown, setUnknown] = useState(false),
    [reconciled, setReconciled] = useState(false);
  const lock = useRef(false),
    epoch = useRef(0);
  const key = String(teamId) + ':' + page + ':' + joinedPage + ':' + revision;
  useEffect(() => {
    setPage(0);
    setJoinedPage(0);
    setDialog(null);
    setCandidate(null);
    setError('');
    setNotice('');
  }, [teamId]);
  useEffect(() => {
    let active = true;
    const started = epoch.current;
    (teamId
      ? getMembers(teamId, page)
      : Promise.all([getInvitations(page), getJoinedTeams(joinedPage)]).then(
          ([invitations, joined]) => ({ ...invitations, joined }),
        )
    ).then(
      (data) => {
        if (active) {
          setState({ key, data });
          if (started === epoch.current) setReconciled(true);
        }
      },
      (e) => {
        if (active) {
          setState({ key, error: membershipError(e) });
          setReconciled(false);
        }
      },
    );
    return () => {
      active = false;
    };
  }, [teamId, page, joinedPage, revision]);
  const loaded = state.key === key ? state : null;
  const data = loaded?.data,
    entries = teamId ? data?.members : data;
  const totalPages = Math.max(1, entries?.totalPages || 0);
  const owner =
    !!teamId &&
    !!data &&
    (data.actorUserId === data.ownerUserId || data.canManageMembership === true);
  useEffect(() => {
    if (teamId && data) onOwnerTeam?.(owner ? teamId : null);
  }, [teamId, data, owner, onOwnerTeam]);
  useEffect(() => {
    onLockChange?.(busy || unknown);
    return () => onLockChange?.(false);
  }, [busy, unknown, onLockChange]);
  const available = !!data && !busy && !unknown;
  useEffect(() => {
    onRegistrationAllowed?.(owner && !!data?.teamActive);
    return () => onRegistrationAllowed?.(false);
  }, [owner, data?.teamActive, onRegistrationAllowed]);
  const inviteOpened = useRef(false);
  useEffect(() => {
    if (requestInvite && owner && available && !inviteOpened.current) {
      inviteOpened.current = true;
      open('invite', null);
      setEmail('');
    }
  }, [requestInvite, owner, available]);
  async function search(e) {
    e.preventDefault();
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError('');
    setCandidate(null);
    try {
      setCandidate(await lookupInvitee(teamId, email));
    } catch (e) {
      setError(membershipError(e));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  function open(operation, row) {
    setError('');
    setReason('');
    setCandidate(null);
    setDialog({ operation, row });
  }
  async function submit() {
    if (lock.current || unknown) return;
    const subject = dialog.operation === 'invite' ? candidate : dialog.row;
    if (!subject) return;
    if (dialog.operation === 'remove' && !reason.trim()) {
      setError('Nhập lý do xóa thành viên.');
      return;
    }
    let intent;
    try {
      intent = newMembershipIntent(
        dialog.operation,
        teamId || subject.teamId,
        subject,
        dialog.operation === 'remove' ? reason : null,
      );
    } catch {
      setError('Trình duyệt không thể tạo yêu cầu an toàn.');
      return;
    }
    lock.current = true;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await executeMembership(intent);
      if (teamId && dialog.operation === 'invite') setMemberTab('INVITED');
      showToast(
        dialog.operation === 'accept'
          ? 'Bạn đã tham gia đội.'
          : dialog.operation === 'decline'
            ? 'Đã từ chối lời mời.'
            : 'Đã cập nhật thành viên.',
        'success',
      );
      setNotice('Máy chủ đã xác nhận thao tác. Đang tải lại danh sách.');
      setDialog(null);
      setCandidate(null);
      setPage(0);
      setJoinedPage(0);
      refresh((n) => n + 1);
    } catch (e) {
      setError(membershipError(e));
      if (membershipUnknown(e)) {
        epoch.current += 1;
        setUnknown(true);
        setReconciled(false);
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  function memberList() {
    return (
      <ul className={teamId ? 'divide-y' : 'grid gap-4 sm:grid-cols-2 xl:grid-cols-3'}>
        {(teamId ? entries.content.filter((m) => m.status === memberTab) : entries.content).map(
          (m, index, all) => (
            <li
              key={m.membershipId}
              className={
                teamId
                  ? 'grid min-w-0 items-center gap-3 rounded-xl border bg-card p-3 sm:grid-cols-[minmax(0,1fr)_auto] sm:p-4'
                  : 'min-w-0'
              }
            >
              {!teamId ? (
                <TeamInvitationRow invitation={m}>
                  <Button disabled={!available} onClick={() => open('accept', m)}>
                    Chấp nhận
                  </Button>
                  <Button
                    variant="outline"
                    disabled={!available}
                    onClick={() => open('decline', m)}
                  >
                    Từ chối
                  </Button>
                </TeamInvitationRow>
              ) : (
                <>
                  <div className="flex min-w-0 items-center gap-3">
                    <AvatarPreview
                      pixels={230}
                      src={m.avatarUrl}
                      name={m.displayName}
                      username={m.username}
                      className="size-10 shrink-0"
                    />
                    <div className="min-w-0">
                      <PrivateTextPreview value={m.displayName} label="Thành viên" />
                      <p className="truncate text-xs text-muted-foreground">@{m.username}</p>
                      <p className="text-xs text-muted-foreground">
                        {!teamId && m.teamName + ' · '}
                        {label[m.status]}
                        {adminView &&
                          ' · Vai trò: ' +
                            (m.teamRole === 'MEMBER'
                              ? 'Thành viên'
                              : m.teamRole || 'Chưa có dữ liệu')}
                      </p>
                    </div>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    {owner && m.status === 'INVITED' && (
                      <Button
                        variant="outline"
                        disabled={!available}
                        onClick={() => open('cancel', m)}
                      >
                        Hủy lời mời
                      </Button>
                    )}
                    {owner && m.status === 'ACTIVE' && m.userId !== data.ownerUserId && (
                      <Button
                        variant="outline"
                        disabled={!available || !data.teamActive}
                        onClick={() => open('remove', m)}
                      >
                        Xóa {m.displayName}
                      </Button>
                    )}
                    {m.status === 'ACTIVE' &&
                      m.userId === data.actorUserId &&
                      m.userId !== data.ownerUserId && (
                        <Button
                          variant="outline"
                          disabled={!available || !data.teamActive}
                          onClick={() => open('leave', m)}
                        >
                          Rời đội
                        </Button>
                      )}
                  </div>
                </>
              )}
            </li>
          ),
        )}
      </ul>
    );
  }
  return (
    <Card className="rounded-2xl lg:col-span-2">
      <CardContent className="space-y-4 p-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="font-bold">
            {teamId ? 'Thành viên của đội' : unified ? 'Các đội của bạn' : 'Lời mời tham gia đội'}
          </h2>
          <div className="flex flex-wrap gap-2">
            <Button
              variant="outline"
              disabled={busy}
              onClick={() => {
                setReconciled(false);
                refresh((n) => n + 1);
              }}
            >
              Tải lại thành viên
            </Button>
            {teamId && owner && (
              <Button
                disabled={!available || !data?.teamActive}
                onClick={() => {
                  open('invite', null);
                  setEmail('');
                }}
              >
                <UserPlus aria-hidden="true" />
                Mời thành viên
              </Button>
            )}
          </div>
        </div>
        {notice && <p role="status">{notice}</p>}
        {error && !dialog && (
          <p role="alert" className="text-sm text-destructive">
            {error}
          </p>
        )}
        {unified && (
          <>
            <div className="flex flex-wrap gap-2" role="group" aria-label="Loại đội">
              {[
                ['all', 'Tất cả'],
                ['owned', 'Đội sở hữu'],
                ['joined', 'Đội tham gia'],
                ['invites', 'Lời mời'],
              ].map(([value, title]) => (
                <Button
                  key={value}
                  variant={category === value ? 'default' : 'outline'}
                  aria-pressed={category === value}
                  onClick={() => setCategory(value)}
                >
                  {title}
                  {Number.isSafeInteger(
                    {
                      owned: ownedTotal,
                      joined: data?.joined.totalElements,
                      invites: entries?.totalElements,
                    }[value],
                  ) && (
                    <span className="rounded-full bg-background/20 px-2 text-xs">
                      {
                        {
                          owned: ownedTotal,
                          joined: data?.joined.totalElements,
                          invites: entries?.totalElements,
                        }[value]
                      }
                    </span>
                  )}
                </Button>
              ))}
            </div>
            <div
              className="grid items-stretch gap-6 sm:grid-cols-2 lg:grid-cols-3"
              aria-label="Danh sách đội thống nhất"
            >
              {['all', 'owned'].includes(category) && ownedCards}
              {['all', 'joined'].includes(category) &&
                data?.joined?.content
                  .filter(
                    (t) =>
                      t.name.toLocaleLowerCase('vi').includes(teamQuery.toLocaleLowerCase('vi')) &&
                      (category !== 'all' || !ownedCards.some((card) => card.key === String(t.id))),
                  )
                  .map((t) => <TeamMembershipCard key={'joined-' + t.id} team={t} />)}
              {['all', 'invites'].includes(category) &&
                entries?.content
                  .filter((m) =>
                    m.teamName.toLocaleLowerCase('vi').includes(teamQuery.toLocaleLowerCase('vi')),
                  )
                  .map((m) => (
                    <TeamInvitationRow key={'invite-' + m.membershipId} invitation={m}>
                      <Button disabled={!available} onClick={() => open('accept', m)}>
                        Tham gia
                      </Button>
                      <Button
                        variant="outline"
                        disabled={!available}
                        onClick={() => open('decline', m)}
                      >
                        Từ chối
                      </Button>
                    </TeamInvitationRow>
                  ))}
            </div>
            {category === 'all' &&
              data &&
              !ownedCards.length &&
              !data.joined.content.length &&
              !entries.content.length && (
                <div className="rounded-2xl border border-dashed p-8 text-center">
                  <Users className="mx-auto mb-3 size-9 text-primary" />
                  <p className="font-semibold">Cùng tạo đội đầu tiên của bạn</p>
                  <p className="mt-2 text-sm text-muted-foreground">
                    Tạo đội mới để mời bạn bè, hoặc chờ một lời mời tham gia.
                  </p>
                </div>
              )}
            {category === 'owned' && !ownedCards.length && (
              <p>Chưa có đội phù hợp. Hãy tạo đội mới hoặc thay đổi bộ lọc.</p>
            )}
            {category === 'joined' && data && !data.joined.content.length && (
              <p>Bạn chưa tham gia đội nào.</p>
            )}
            {category === 'invites' && data && !entries.content.length && (
              <p>Không có lời mời đang chờ.</p>
            )}
            {teamQuery && (
              <p className="text-xs text-muted-foreground">
                Nếu chưa có kết quả phù hợp, hãy đổi từ khóa hoặc kiểm tra các trang khác.
              </p>
            )}
            {data?.joined.totalElements > 5 && (
              <nav aria-label="Phân trang đội tham gia" className="flex items-center gap-3">
                <Button
                  variant="outline"
                  disabled={busy || joinedPage === 0}
                  onClick={() => setJoinedPage((n) => n - 1)}
                >
                  Trang trước
                </Button>
                <span>
                  {joinedPage + 1}/{data.joined.totalPages}
                </span>
                <Button
                  variant="outline"
                  disabled={busy || joinedPage + 1 >= data.joined.totalPages}
                  onClick={() => setJoinedPage((n) => n + 1)}
                >
                  Trang sau
                </Button>
              </nav>
            )}
          </>
        )}
        {unknown && (
          <div role="alert" className="space-y-2 text-sm">
            <p>
              Kết quả chưa xác định. Không gửi lại thao tác trước khi đối chiếu danh sách và lời mời
              liên quan.
            </p>
            <Button
              variant="outline"
              disabled={!reconciled || !data || busy}
              onClick={() => {
                setUnknown(false);
                setDialog(null);
                setCandidate(null);
                setError('');
              }}
            >
              Tôi đã kiểm tra, tiếp tục
            </Button>
          </div>
        )}
        {!loaded ? (
          <p role="status">Đang tải thành viên…</p>
        ) : loaded.error ? (
          <p role="alert" className="text-sm text-muted-foreground">
            {loaded.error}
          </p>
        ) : (
          <>
            {!teamId && !entries.content.length && (
              <p className="text-sm text-muted-foreground">
                {teamId
                  ? 'Chưa có thành viên hoặc lời mời đang chờ. Chủ đội không tự động trở thành thành viên.'
                  : 'Không có lời mời đang chờ.'}
              </p>
            )}
            {!teamId && !unified && (
              <section aria-label="Đội đang tham gia" className="space-y-4">
                <h3 className="text-sm font-semibold">Đội đang tham gia</h3>
                {!data.joined.content.length && (
                  <p className="text-sm text-muted-foreground">
                    Chưa có đội tham gia với tư cách thành viên ACTIVE.
                  </p>
                )}
                <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
                  {data.joined.content.map((t) => (
                    <TeamMembershipCard key={t.id} team={t} />
                  ))}
                </div>
                {data.joined.totalElements > 5 && (
                  <nav
                    aria-label="Phân trang đội tham gia"
                    className="flex flex-wrap items-center justify-center gap-3"
                  >
                    <Button
                      variant="outline"
                      disabled={busy || joinedPage === 0}
                      onClick={() => setJoinedPage((n) => n - 1)}
                    >
                      Trang trước
                    </Button>
                    <span>
                      {joinedPage + 1}/{Math.max(1, data.joined.totalPages)}
                    </span>
                    <Button
                      variant="outline"
                      disabled={busy || joinedPage + 1 >= data.joined.totalPages}
                      onClick={() => setJoinedPage((n) => n + 1)}
                    >
                      Trang sau
                    </Button>
                  </nav>
                )}
              </section>
            )}
            {teamId ? (
              <Tabs value={memberTab} onValueChange={setMemberTab}>
                <TabsList aria-label="Danh sách thành viên và lời mời">
                  <TabsTrigger value="ACTIVE">
                    {Number.isSafeInteger(data.activeTotal) && <span>{data.activeTotal} </span>}
                    Thành viên
                  </TabsTrigger>
                  <TabsTrigger value="INVITED">
                    {Number.isSafeInteger(data.invitedTotal) && <span>{data.invitedTotal} </span>}
                    Lời mời
                  </TabsTrigger>
                </TabsList>
                <TabsContent value={memberTab}>
                  {memberList()}
                  {!entries.content.some((m) => m.status === memberTab) && (
                    <div className="rounded-xl border border-dashed p-6 text-center">
                      <Users aria-hidden="true" className="mx-auto mb-3 size-8 text-primary" />
                      <p className="font-semibold">
                        {memberTab === 'ACTIVE'
                          ? 'Chưa có thành viên trên trang này.'
                          : 'Chưa có lời mời trên trang này.'}
                      </p>
                      <p className="mt-2 text-sm text-muted-foreground">
                        {totalPages > 1
                          ? 'Bạn có thể kiểm tra trang khác.'
                          : 'Mời bạn bè để cùng tham gia đội.'}
                      </p>
                    </div>
                  )}
                </TabsContent>
              </Tabs>
            ) : (
              (!unified || teamId) && memberList()
            )}
            {entries.totalElements > 5 && (
              <nav
                aria-label={teamId ? 'Phân trang thành viên' : 'Phân trang lời mời'}
                className="flex items-center gap-3"
              >
                <Button
                  variant="outline"
                  disabled={busy || page === 0}
                  onClick={() => setPage((n) => n - 1)}
                >
                  Trang trước
                </Button>
                <span>
                  {page + 1}/{totalPages}
                </span>
                <Button
                  variant="outline"
                  disabled={busy || page + 1 >= totalPages}
                  onClick={() => setPage((n) => n + 1)}
                >
                  Trang sau
                </Button>
              </nav>
            )}
          </>
        )}
        <div className="flex flex-wrap gap-2">
          {!adminView && owner && data?.teamActive && (
            <Link to="/tournaments" className={buttonVariants()}>
              <Trophy aria-hidden="true" />
              Đăng ký giải
            </Link>
          )}
        </div>
        {!teamId && (
          <p className="text-xs text-muted-foreground">
            Mở chi tiết đội để mời hoặc quản lý thành viên của đội đó.
          </p>
        )}
        {dialog && (
          <MembershipActionDialog
            modal={adminView}
            busy={busy}
            onClose={() => setDialog(null)}
            title={dialog.operation === 'invite' ? 'Mời thành viên vào đội' : 'Xác nhận thành viên'}
          >
            {!teamId && (
              <div className="flex items-center gap-3">
                <TeamLogo team={{ name: dialog.row.teamName, logoUrl: dialog.row.logoUrl }} />
                <div>
                  <p className="font-bold">{dialog.row.teamName}</p>
                  <p>{dialog.row.sportName}</p>
                  <p>
                    {dialog.operation === 'accept'
                      ? 'Bạn muốn trở thành thành viên của đội này?'
                      : 'Bạn muốn từ chối lời mời tham gia đội này?'}
                  </p>
                </div>
              </div>
            )}
            <p className="font-semibold">
              {dialog.operation === 'invite'
                ? 'Mời tài khoản đã đăng ký'
                : 'Xác nhận thao tác với ' + dialog.row.displayName}
            </p>
            {dialog.operation === 'invite' && (
              <form onSubmit={search} className="space-y-3">
                <label className="block text-sm">
                  Email tài khoản
                  <Input
                    type="text"
                    required
                    maxLength={150}
                    value={email}
                    disabled={busy || unknown}
                    onChange={(e) => {
                      setEmail(e.target.value);
                      setCandidate(null);
                    }}
                  />
                </label>
                <Button type="submit" variant="outline" disabled={busy || unknown}>
                  Tìm tài khoản
                </Button>
              </form>
            )}
            {dialog.operation === 'invite' && (
              <p className="text-xs text-muted-foreground">
                Có thể nhập email, username hoặc họ tên chính xác. Người được mời phải tự xác nhận
                tham gia.
              </p>
            )}
            {candidate && (
              <div className="flex items-center gap-3">
                <AvatarPreview
                  pixels={230}
                  src={candidate.avatarUrl}
                  name={candidate.displayName}
                  className="size-12 shrink-0"
                />
                <p>
                  {candidate.displayName} (@{candidate.username}) — chỉ gửi lời mời; người nhận cần
                  chấp nhận.
                </p>
              </div>
            )}
            {dialog.operation === 'remove' && (
              <label className="block text-sm">
                Lý do xóa
                <Input
                  required
                  maxLength={500}
                  value={reason}
                  disabled={busy || unknown}
                  onChange={(e) => setReason(e.target.value)}
                />
              </label>
            )}
            <div className="flex gap-2">
              <Button
                disabled={busy || unknown || (dialog.operation === 'invite' && !candidate)}
                onClick={submit}
              >
                {busy
                  ? 'Đang chờ máy chủ…'
                  : !teamId
                    ? dialog.operation === 'accept'
                      ? 'Xác nhận tham gia'
                      : 'Xác nhận từ chối'
                    : 'Xác nhận'}
              </Button>
              <Button variant="outline" disabled={busy} onClick={() => setDialog(null)}>
                Hủy
              </Button>
            </div>
            {error && (
              <p role="alert" className="text-sm text-destructive">
                {error}
              </p>
            )}
            {unknown && (
              <div className="space-y-2">
                <p>Đối chiếu lệnh trước khi tiếp tục, không gửi lại thao tác.</p>
                <Button
                  variant="outline"
                  disabled={busy}
                  onClick={() => {
                    setReconciled(false);
                    refresh((n) => n + 1);
                  }}
                >
                  Tải lại thành viên
                </Button>
                <Button
                  variant="outline"
                  disabled={!reconciled || !data || busy}
                  onClick={() => {
                    setUnknown(false);
                    setDialog(null);
                    setCandidate(null);
                    setError('');
                  }}
                >
                  Tôi đã kiểm tra, tiếp tục
                </Button>
              </div>
            )}
          </MembershipActionDialog>
        )}
      </CardContent>
    </Card>
  );
}
