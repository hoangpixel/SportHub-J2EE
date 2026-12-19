import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { StatusBadge } from '@/components/shared';
import { useContext, useEffect, useRef, useState } from 'react';
import { TournamentDetailReads } from '@/services/tournamentDetailReads';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import * as api from '@/services/seasonRegistrationV2';
import { getAuthClaims, hasPermission } from '@/services/authz';
import { TriangleAlert } from 'lucide-react';
import UserAvatar from '@/components/auth/UserAvatar';
import TeamLogo from '@/components/teams/TeamLogo';
import { rankTierLabel } from '@/services/rank-appearance';
import { RankEmblem } from '@/components/shared/rank-emblem';
import PrivateTextPreview from '@/components/shared/private-text-preview';

function PlayerProfile({ person, frozenPlayer, sportName }) {
  const name = frozenPlayer?.fullName || person?.fullName || 'Chưa tải được tên cầu thủ';
  const tier = frozenPlayer ? frozenPlayer.tier : person?.currentRankTier;
  const elo = frozenPlayer ? frozenPlayer.rating : person?.currentElo;
  return (
    <PrivateTextPreview
      label={name}
      value="Hồ sơ cầu thủ"
      displayValue={name}
      triggerClassName="max-w-full truncate rounded-lg border bg-card px-2.5 py-1.5 text-xs font-semibold hover:bg-muted focus-visible:outline-2 focus-visible:outline-ring"
      content={
        <div className="space-y-3 p-4">
          <div className="grid grid-cols-[auto_minmax(0,1fr)] items-center gap-3">
            <UserAvatar src={person?.avatarUrl} name={name} className="size-12" />
            <dl className="min-w-0 space-y-1 text-xs">
              {[['Tên người dùng', person?.username], ['Email', person?.email]].map(([label, value]) => (
                <div key={label} className="min-w-0">
                  <dt className="text-muted-foreground">{label}</dt>
                  <dd className="truncate font-medium" title={value || undefined}>{value || 'Chưa có thông tin'}</dd>
                </div>
              ))}
            </dl>
          </div>
          <div className="rounded-lg border bg-muted/30 p-3">
            <p className="break-words text-xs text-muted-foreground">
              {frozenPlayer ? 'Xếp hạng lúc duyệt' : 'Xếp hạng hiện tại'}
              {sportName && ` · ${sportName}`}
            </p>
            <div className="mt-1 flex flex-wrap items-center gap-2">
              {tier ? (
                <>
                  <RankEmblem tier={tier} size="sm" decorative enablePreview={false} />
                  <span className="font-semibold">{rankTierLabel(tier)}</span>
                </>
              ) : <span>Chưa có thông tin</span>}
              <span className="text-xs tabular-nums text-muted-foreground">
                {Number.isInteger(elo) ? `${elo} Elo` : 'Elo: Chưa có thông tin'}
              </span>
            </div>
          </div>
        </div>
      }
    />
  );
}

export default function RegistrationWorkflowV2({ tournamentId, sportName, onInventory, onBusyChange, onMutation }) {
  const reads = useContext(TournamentDetailReads);
  const permitted = hasPermission('MANAGE_TOURNAMENTS');
  const pendingKey =
    'registration.review.' + String(getAuthClaims().userId || 'anonymous') + '.' + tournamentId;
  const [cap, setCap] = useState(null),
    [data, setData] = useState(null),
    [status, setStatus] = useState(''),
    [page, setPage] = useState(0),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [review, setReview] = useState(null),
    [reason, setReason] = useState(''),
    [preview, setPreview] = useState(null),
    [unknown, setUnknown] = useState(() => {
      try {
        return sessionStorage.getItem(pendingKey) !== null;
      } catch {
        return true;
      }
    }),
    [reconciled, setReconciled] = useState(false);
  const inventoryCallback = useRef(onInventory);
  inventoryCallback.current = onInventory;
  useEffect(() => {
    onBusyChange?.(busy && lock.current);
  }, [busy, onBusyChange]);
  const lock = useRef(false),
    ticket = useRef(0),
    epoch = useRef(0),
    alive = useRef(true),
    previewTicket = useRef(0);
  useEffect(() => {
    alive.current = true;
    const controller = new AbortController();
    const { signal } = controller;
    Promise.resolve()
      .then(() => { if (!signal.aborted) return api.capabilities(signal); })
      .then((value) => {
        if (!signal.aborted) setCap(value);
      })
      .catch((e) => {
        if (!signal.aborted) setError(api.workflowError(e));
      });
    return () => {
      alive.current = false;
      controller.abort();
      ticket.current++;
      previewTicket.current++;
    };
  }, [tournamentId]);
  function confirmsPending(value) {
    try {
      const saved = JSON.parse(sessionStorage.getItem(pendingKey) || 'null');
      if (!saved) return false;
      if (saved.operation === 'CLOSE') return value.closed && String(value.closeVersion) === '2';
      return value.content.some(
        (row) =>
          row.id === saved.id &&
          row.status === { APPROVE: 'APPROVED', REJECT: 'REJECTED' }[saved.operation] &&
          BigInt(row.version) === BigInt(saved.version) + 1n,
      );
    } catch {
      return false;
    }
  }
  async function reload() {
    const current = ++ticket.current,
      startedEpoch = epoch.current;
    setBusy(true);
    setError('');
    setData(null);
    setReconciled(false);
    try {
      const next = await api.registrationInventory(tournamentId, status, page, reads?.signal());
      if (alive.current && current === ticket.current) {
        setData(next);
        inventoryCallback.current?.(next);
        setReconciled(startedEpoch === epoch.current && confirmsPending(next));
      }
    } catch (e) {
      if (alive.current && current === ticket.current) setError(api.workflowError(e));
    } finally {
      if (alive.current && current === ticket.current) setBusy(false);
    }
  }
  useEffect(() => {
    if (cap?.available && permitted) reload();
    else setData(null);
  }, [cap, tournamentId, status, page, permitted]);
  function dismissReview() {
    previewTicket.current++;
    setPreview(null);
    setReason('');
    setReview(null);
  }
  async function open(entry, operation) {
    if (operation === 'CLOSE' && !data) return;
    const current = ++previewTicket.current;
    setReview({
      entry,
      operation,
      closure:
        operation === 'CLOSE'
          ? {
              approved: data.approved,
              maximum: data.maximum,
              pending: data.pending,
              closed: data.closed,
            }
          : null,
    });
    setReason('');
    setError('');
    setPreview(null);
    if (operation !== 'APPROVE') return;
    setBusy(true);
    try {
      const next = await api.approvalPreview(tournamentId, entry);
      if (alive.current && current === previewTicket.current) setPreview(next);
    } catch (e) {
      if (alive.current && current === previewTicket.current) setError(api.workflowError(e));
    } finally {
      if (alive.current && current === previewTicket.current) setBusy(false);
    }
  }
  async function submit(e) {
    e.preventDefault();
    if (lock.current || unknown || !permitted || !cap?.available || !review) return;
    lock.current = true;
    setBusy(true);
    setError('');
    let accepted = false;
    try {
      const commandId = crypto.randomUUID();
      sessionStorage.setItem(
        pendingKey,
        JSON.stringify({
          commandId,
          operation: review.operation,
          id: review.entry.id,
          version: review.entry.version,
        }),
      );
      if (review.operation === 'CLOSE')
        await api.closeTournamentRegistration(tournamentId, review.entry.version, commandId);
      else
        await api.reviewRegistration(
          tournamentId,
          review.entry,
          review.operation,
          commandId,
          reason,
        );
      accepted = true;
      const first = await api.registrationInventory(tournamentId, '', 0);
      if (review.operation === 'CLOSE') {
        if (!first.closed || String(first.closeVersion) !== '2')
          throw Error('CLOSURE_READBACK_REQUIRED');
      } else {
        let row = first.content.find((r) => r.id === review.entry.id),
          p = 0;
        while (!row && BigInt((p + 1) * 20) < BigInt(first.total) && p < 99) {
          const next = await api.registrationInventory(tournamentId, '', ++p);
          row = next.content.find((r) => r.id === review.entry.id);
        }
        if (
          !row ||
          row.status !== { APPROVE: 'APPROVED', REJECT: 'REJECTED' }[review.operation] ||
          BigInt(row.version) !== BigInt(review.entry.version) + 1n
        )
          throw Error('REGISTRATION_READBACK_REQUIRED');
      }
      sessionStorage.removeItem(pendingKey);
      ticket.current++;
      setData(first);
      inventoryCallback.current?.(first);
      onMutation?.();
      setStatus('');
      setPage(0);
      dismissReview();
    } catch (e) {
      setError(api.workflowError(e));
      if (!accepted && !api.workflowUnknown(e)) sessionStorage.removeItem(pendingKey);
      if (accepted || api.workflowUnknown(e)) {
        epoch.current++;
        ticket.current++;
        setData(null);
        setUnknown(true);
        setReconciled(false);
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <section
      className="tmd-registration grid gap-3 rounded-xl border p-4"
      aria-label="Đăng ký và duyệt đội"
    >
      <h3 className="font-semibold">Đăng ký và duyệt đội</h3>
      <p className="text-sm text-muted-foreground">
        Chờ duyệt là đề cử, chưa giữ chỗ. Chỉ đội đã duyệt chiếm sức chứa; đội hình được kiểm tra và
        đóng băng khi duyệt.
      </p>
      {!permitted && <p role="status">Bạn không có quyền quản lý đăng ký giải.</p>}
      {!cap?.available && <p role="status">Chức năng đăng ký và duyệt đội hiện chưa khả dụng.</p>}
      {error && <p role="alert">{error}</p>}
      <div className="tmd-registration-toolbar">
        <label>
          Trạng thái
          <NativeSearchableSelect
            aria-label="Lọc trạng thái đăng ký"
            value={status}
            onChange={(e) => {
              setStatus(e.target.value);
              setPage(0);
            }}
          >
            <option value="">Tất cả</option>
            {['PENDING', 'APPROVED', 'REJECTED'].map((s) => (
              <option key={s} value={s}>
                {{ PENDING: 'Chờ duyệt', APPROVED: 'Đã duyệt', REJECTED: 'Bị từ chối' }[s]}
              </option>
            ))}
          </NativeSearchableSelect>
        </label>
        <Button variant="outline" disabled={!cap?.available || !permitted || busy} onClick={reload}>
          Tải lại đăng ký
        </Button>
      </div>
      {unknown && (
        <div role="status">
          <p>
            Kết quả ghi chưa rõ. Không tự gửi lại. Tải lại dữ liệu rồi đối chiếu trước khi thực hiện
            lệnh mới.
          </p>
          <Button
            disabled={!reconciled || busy || !!error}
            onClick={() => {
              sessionStorage.removeItem(pendingKey);
              setUnknown(false);
              setReconciled(false);
              dismissReview();
            }}
          >
            Tôi đã đối chiếu dữ liệu mới
          </Button>
        </div>
      )}
      {busy && <p role="status">Đang tải…</p>}
      {data && (
        <>
          <dl className="tmd-registration-stats">
            <div>
              <dt>Chờ duyệt</dt>
              <dd>{data.pending}</dd>
            </div>
            <div>
              <dt>Đã duyệt / Sức chứa</dt>
              <dd>
                {data.approved}
                <small> / {data.maximum}</small>
              </dd>
            </div>
            <div>
              <dt>Bị từ chối</dt>
              <dd>{data.rejected}</dd>
            </div>
          </dl>
          <div className="tmd-registration-closure">
            <strong>{data.closed ? 'Đã đóng đăng ký' : 'Đăng ký chưa đóng'}</strong>
            <p>Khởi tạo lịch đấu có điều kiện sẵn sàng riêng.</p>
          </div>
          {!data.closed && (
            <Button
              variant="outline"
              disabled={unknown || busy || !permitted}
              onClick={() => open({ version: data.closeVersion }, 'CLOSE')}
            >
              Đóng đăng ký mới
            </Button>
          )}
          {!data.content.length && <p>Chưa có đăng ký trong bộ lọc này.</p>}
          {data.content.map((entry) => (
            <article key={entry.id} className="tmd-registration-card">
              <div className="tmd-registration-card-heading">
                <h4>{entry.teamName || 'Chưa cập nhật tên đội'}</h4>
                <StatusBadge
                  tone={
                    entry.status === 'APPROVED'
                      ? 'success'
                      : entry.status === 'PENDING'
                        ? 'warning'
                        : 'destructive'
                  }
                >
                  {
                    { PENDING: 'Chờ duyệt', APPROVED: 'Đã duyệt', REJECTED: 'Bị từ chối' }[
                      entry.status
                    ]
                  }
                </StatusBadge>
              </div>
              <div className="tmd-nomination">
                <strong>Đề cử {entry.nominatedUserIds.length} vận động viên</strong>
                <div className="tmd-registration-people">
                  {entry.nominatedUserIds.map((id) => (
                    <PlayerProfile
                      key={id}
                      person={entry.nominatedPlayers?.find((p) => p.userId === id)}
                      sportName={sportName}
                    />
                  ))}
                </div>
              </div>
              {entry.rejectionReason && <p>Lý do từ chối: {entry.rejectionReason}</p>}
              {entry.status === 'APPROVED' && (
                <div className="tmd-frozen-roster">
                  <strong>Đội hình đã chốt</strong>
                  <div className="tmd-registration-people">
                    {entry.frozenPlayers.map((p) => (
                      <PlayerProfile
                        key={p.userId}
                        person={entry.nominatedPlayers?.find((n) => n.userId === p.userId)}
                        frozenPlayer={p}
                        sportName={sportName}
                      />
                    ))}
                  </div>
                </div>
              )}
              {entry.status === 'PENDING' && (
                <div className="tmd-registration-actions">
                  <Button
                    disabled={unknown || busy || !permitted}
                    onClick={() => open(entry, 'APPROVE')}
                  >
                    Xem và duyệt
                  </Button>
                  <Button
                    variant="outline"
                    disabled={unknown || busy || !permitted}
                    onClick={() => open(entry, 'REJECT')}
                  >
                    Từ chối
                  </Button>
                </div>
              )}
            </article>
          ))}
          {BigInt(data.total) > 20n && (
            <nav aria-label="Phân trang đăng ký">
              <Button disabled={page === 0 || busy} onClick={() => setPage((n) => n - 1)}>
                Trước
              </Button>
              <span>Trang {page + 1}</span>
              <Button
                disabled={BigInt((page + 1) * 20) >= BigInt(data.total) || busy}
                onClick={() => setPage((n) => n + 1)}
              >
                Sau
              </Button>
            </nav>
          )}
        </>
      )}
      <Dialog
        open={!!review}
        onOpenChange={(value) => {
          if (!value && !busy) dismissReview();
        }}
      >
        <DialogContent
          className="tmd-review-dialog flex max-h-[85dvh] flex-col gap-0 overflow-hidden p-0 sm:max-w-2xl"
          showCloseButton={false}
        >
          <header className="shrink-0 border-b p-5 pr-12">
            <Button
              type="button"
              variant="ghost"
              className="absolute right-3 top-3"
              aria-label="Đóng xác nhận đăng ký"
              disabled={busy}
              onClick={dismissReview}
            >
              ×
            </Button>
            <DialogTitle>
              {review?.operation === 'REJECT'
                ? 'Từ chối đăng ký'
                : review?.operation === 'CLOSE'
                  ? 'Đóng đăng ký mới'
                  : 'Duyệt đội tham gia giải'}
            </DialogTitle>
            <DialogDescription>
              {review?.operation === 'CLOSE'
                ? 'Xác nhận chỉ đóng nhận đăng ký và sửa đề cử mới. Máy chủ kiểm tra quyền và phiên bản đóng đăng ký.'
                : review?.operation === 'APPROVE'
                  ? 'Kiểm tra đội hình trước khi chấp nhận đăng ký.'
                  : 'Xác nhận lý do từ chối đăng ký của đội.'}
            </DialogDescription>
          </header>
          <form onSubmit={submit} className="flex min-h-0 flex-col">
            <div className="grid min-h-0 gap-3 overflow-y-auto p-5">
              {review?.operation === 'APPROVE' && (
                <section className="flex min-w-0 items-center gap-3 rounded-xl border bg-muted/30 p-3">
                  <div className="shrink-0">
                    <TeamLogo preview={false} team={{ name: review.entry.teamName || 'Đội thi đấu', logoUrl: review.entry.teamLogoUrl }} />
                  </div>
                  <div className="min-w-0">
                    <p className="truncate font-semibold" title={review.entry.teamName}>{review.entry.teamName || 'Chưa tải được tên đội'}</p>
                    {sportName && <p className="truncate text-xs text-muted-foreground" title={sportName}>{sportName}</p>}
                    {preview && data && (
                      <p className="mt-1 text-sm tabular-nums">
                        Đã duyệt {data.approved}/{data.maximum} đội · Còn {String(BigInt(data.maximum) - BigInt(data.approved))} suất
                      </p>
                    )}
                  </div>
                </section>
              )}
              {review?.operation !== 'APPROVE' && review?.entry?.teamId && (
                <p className="font-semibold">{review.entry.teamName || 'Chưa tải được tên đội'}</p>
              )}
              {review?.operation === 'CLOSE' && (
                <section
                  aria-label="Thông tin đóng đăng ký"
                  className="grid gap-2 rounded-lg border bg-muted/25 p-3 text-sm"
                >
                  <p>
                    Đã duyệt: {review.closure.approved}/{review.closure.maximum} đội
                  </p>
                  <p>Chờ duyệt: {review.closure.pending} đội</p>
                  <p>
                    Trạng thái: {review.closure.closed ? 'Đã đóng đăng ký' : 'Chưa đóng đăng ký'}
                  </p>
                  <p>Phiên bản đóng đăng ký: {review.entry.version}</p>
                  <p>
                    Đóng nhận đăng ký và sửa đề cử mới. Không bắt đầu giải hay tự xử lý các đội chờ
                    duyệt.
                  </p>
                </section>
              )}
              {review?.operation === 'REJECT' && (
                <label>
                  Lý do từ chối
                  <textarea
                    required
                    maxLength={500}
                    value={reason}
                    onChange={(e) => setReason(e.target.value)}
                  />
                </label>
              )}
              {review?.operation === 'APPROVE' && preview && (
                <>
                  <div className="flex items-start gap-2 rounded-lg border border-amber-500/40 bg-amber-500/10 p-3 text-sm">
                    <TriangleAlert aria-hidden="true" className="mt-0.5 size-4 shrink-0 text-amber-700 dark:text-amber-400" />
                    <p>Đội hình sẽ được khóa và đội sẽ giữ một suất sau khi duyệt.</p>
                  </div>
                  <h3 className="font-semibold">Cầu thủ trong đội hình</h3>
                  <ul aria-label="Cầu thủ trong đội hình" className="grid gap-2 sm:grid-cols-2">
                    {preview.proposedPlayers.map((p) => {
                      const person = review.entry.nominatedPlayers?.find((n) => n.userId === p.userId);
                      const name = person?.fullName || 'Chưa tải được tên cầu thủ';
                      const tier = p.ranked ? rankTierLabel(p.tier) : null;
                      return (
                        <li key={p.userId} className="flex min-w-0 items-center gap-3 rounded-lg border p-2.5">
                          <UserAvatar src={p.avatarUrl} name={name} className="size-9 shrink-0" />
                          <div className="min-w-0 flex-1">
                            <p className="truncate font-semibold" title={name}>{name}</p>
                            {tier && <p className="truncate text-xs text-muted-foreground" title={tier}>{tier}</p>}
                          </div>
                          {p.ranked && <span className="shrink-0 rounded-md bg-muted px-2 py-1 text-xs tabular-nums">{p.rating} Elo</span>}
                        </li>
                      );
                    })}
                  </ul>
                </>
              )}
              {error && <p role="alert">{error}</p>}
            </div>
            <footer className="flex shrink-0 flex-wrap justify-end gap-2 border-t bg-popover p-4">
              <Button type="button" variant="outline" disabled={busy} onClick={dismissReview}>
                Hủy
              </Button>
              <Button
                type="submit"
                className={review?.operation === 'APPROVE' ? 'bg-primary text-primary-foreground hover:bg-primary/90' : undefined}
                disabled={
                  busy ||
                  unknown ||
                  !permitted ||
                  !cap?.available ||
                  (review?.operation === 'APPROVE'
                    ? !preview
                    : review?.operation === 'REJECT'
                      ? !reason.trim()
                      : false)
                }
              >
                {review?.operation === 'APPROVE' ? 'Duyệt đội' : 'Xác nhận'}
              </Button>
            </footer>
          </form>
        </DialogContent>
      </Dialog>
    </section>
  );
}
