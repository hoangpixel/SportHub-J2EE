import { useRef, useState } from 'react';
import client from '@/config/axiosClient';
import { hasPermission, getAuthClaims } from '@/services/authz';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import {
  Dialog,
  DialogContent,
  DialogTitle,
  DialogDescription,
  DialogFooter,
} from '@/components/ui/dialog';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { versionText } from '@/services/season-admin-copy';
import { SeasonPager } from '@/components/shared/season-ui';
import { RankBadge } from '@/components/shared/rank-emblem';
import UserAvatar from '@/components/auth/UserAvatar';
import { seasonUiError } from '@/services/season-admin-v2';
import './season-admin.css';

const hash = (value) => typeof value === 'string' && /^[0-9A-F]{64}$/.test(value);

export default function SeasonTerminalPanel({ season, onSaved }) {
  const path = `/workflows/v2/sports/${season.sportId}/seasons/${season.id}`;
  const { userId } = getAuthClaims();

  const key = `season-finalize:${userId}:${season.sportId}:${season.id}`;
  const [pending, setPending] = useState(() => {
    try {
      return JSON.parse(sessionStorage.getItem(key) || 'null');
    } catch {
      return { invalid: true };
    }
  });
  const [review, setReview] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [ack, setAck] = useState(false);
  const [reason, setReason] = useState('');
  const lock = useRef(false);
  const opener = useRef(null);
  const canFinalize = hasPermission('FINALIZE_RANK_SEASONS');
  const canVoid = hasPermission('MANAGE_RANK_SEASONS');
  const canRecover = pending?.operation === 'VOID' ? canVoid : canFinalize;
  const closing = season.status === 'CLOSING' && Date.parse(season.endAt) <= Date.now();
  const isVoid = review?.operation === 'VOID';

  function complete(data, command, operation) {
    const status = operation === 'VOID' ? 'VOIDED' : 'CLOSED';
    if (
      data?.protocol !== 'SEASON_LIFECYCLE_V2' ||
      data.commandId !== command.commandId ||
      data.operation !== operation ||
      data.seasonId !== String(season.id) ||
      data.sportId !== String(season.sportId) ||
      data.version !== command.expectedVersion + 1 ||
      data.status !== status ||
      !hash(data.fingerprint)
    ) {
      throw Error('Biên nhận chưa đủ bằng chứng.');
    }
    sessionStorage.removeItem(key);
    setPending(null);
    setReview(null);
    onSaved({ ...data, actorUserId: userId });
  }

  async function prepare(event, operation) {
    if (lock.current || pending || !closing || !(operation === 'VOID' ? canVoid : canFinalize))
      return;
    opener.current = event.currentTarget;
    lock.current = true;
    setBusy(true);
    setError('');
    try {
      const options = operation === 'VOID' ? { params: { operation } } : { params: { includeProjection: true } };
      const { data } = await client.get(path + '/terminal-preview', options);
      const scope = data?.scope;
      if (
        scope?.status !== 'VERIFIED' ||
        String(scope.seasonId) !== String(season.id) ||
        String(scope.sportId) !== String(season.sportId) ||
        scope.version !== season.version ||
        !hash(data.fingerprint) ||
        (operation === 'VOID' && !['A', 'B'].includes(data.classification))
      ) {
        setError('Máy chủ chưa xác nhận mùa đủ điều kiện cho thao tác này.');
        return;
      }
      setAck(false);
      setReason('');
      setReview({ operation, data });
    } catch (failure) {
      setError(seasonUiError(failure));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  async function projectionPage(page) {
    if (lock.current || !review || isVoid) return;
    lock.current = true;
    setBusy(true);
    setError('');
    try {
      const { data } = await client.get(path + '/terminal-preview', {
        params: { includeProjection: true, page: page - 1 },
      });
      if (data?.scope?.status !== 'VERIFIED' || data.scope.version !== season.version ||
          String(data.scope.seasonId) !== String(season.id) ||
          String(data.scope.sportId) !== String(season.sportId) ||
          data.fingerprint !== review.data.fingerprint) {
        setReview(null);
        setError('Dữ liệu mùa đã thay đổi. Hãy mở lại bản xem trước.');
        return;
      }
      setReview({ operation: 'FINALIZE', data });
    } catch (failure) {
      setError(seasonUiError(failure));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  async function submit(event) {
    event.preventDefault();
    if (
      lock.current ||
      pending ||
      !review ||
      !closing ||
      !(isVoid ? canVoid && reason.trim() : canFinalize && ack)
    )
      return;
    lock.current = true;
    setBusy(true);
    setError('');
    const command = {
      commandId: crypto.randomUUID(),
      expectedVersion: season.version,
      evidenceFingerprint: review.data.fingerprint,
    };
    try {

      const intent = {
        commandId: command.commandId,
        expectedVersion: command.expectedVersion,
        operation: review.operation,
      };
      sessionStorage.setItem(key, JSON.stringify(intent));
      setPending(intent);
      const payload = isVoid
        ? { ...command, reason: reason.trim() }
        : { ...command, confirmation: 'FINALIZE_SEASON_V1' };
      const { data } = await client.post(path + (isVoid ? '/void' : '/finalize'), payload);
      complete(data, command, review.operation);
    } catch {
      setReview(null);
      setError('Kết quả chưa rõ hoặc bị từ chối. Hãy tra cứu biên nhận gốc để đối chiếu.');
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  async function reconcile() {
    if (lock.current || !pending || pending.invalid || !canRecover) return;
    lock.current = true;
    setBusy(true);
    setError('');
    try {
      const { data } = await client.get(path + '/terminal-receipt', {
        params: { commandId: pending.commandId },
      });
      complete(data, pending, pending.operation || 'FINALIZE');
    } catch {
      setError('Chưa xác minh được biên nhận gốc. Yêu cầu vẫn được giữ để đối soát.');
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  if (
    (!canFinalize && !canVoid && !pending) ||
    (['CLOSED', 'VOIDED'].includes(season.status) && !pending)
  )
    return null;

  return (
    <Card role="region" aria-labelledby="season-terminal-title">
      <CardContent className="space-y-3">
        <h2 id="season-terminal-title" className="text-lg font-semibold">
          Điều kiện chốt hoặc hủy mùa
        </h2>
        <p className="text-sm text-muted-foreground">
          Máy chủ kiểm tra lịch sử trận và dữ liệu xếp hạng của mùa trước khi xác nhận thao tác.
        </p>
        {error && (
          <p
            role="alert"
            className="rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive"
          >
            {error}
          </p>
        )}
        {pending ? (
          <div className="space-y-2">
            <Button
              variant="outline"
              disabled={busy || pending.invalid || !canRecover}
              onClick={reconcile}
            >
              Tra cứu kết quả yêu cầu gốc
            </Button>
            {!canRecover && (
              <p className="text-sm text-muted-foreground">
                Cần quyền tương ứng với thao tác gốc để tra cứu biên nhận.
              </p>
            )}
          </div>
        ) : (
          <div className="flex flex-wrap gap-3">
            {canFinalize && (
              <Button
                variant="outline"
                disabled={!closing || busy}
                onClick={(event) => prepare(event, 'FINALIZE')}
              >
                Kiểm tra điều kiện chốt mùa
              </Button>
            )}
            {canVoid && closing && (
              <Button variant="outline" disabled={busy} onClick={(event) => prepare(event, 'VOID')}>
                Kiểm tra điều kiện hủy mùa
              </Button>
            )}
          </div>
        )}
        <Dialog
          open={!!review}
          onOpenChange={(open) => {
            if (!open && !busy) setReview(null);
          }}
        >
          <DialogContent
            className="season-admin-dialog season-finalization-dialog max-h-[90dvh] overflow-hidden p-0 sm:max-w-[min(1050px,calc(100%-2rem))]"
            finalFocus={opener}
            showCloseButton={!busy}
          >
            <header className="border-b bg-card p-5 pr-14 sm:p-6 sm:pr-14">
            <DialogTitle className="text-xl font-bold sm:text-2xl">{isVoid ? 'Xác nhận hủy mùa' : 'Xác nhận chốt mùa'}</DialogTitle>
            <DialogDescription className="mt-3 leading-relaxed">
              {season.name} · {versionText(season.version)}{". "}
              {isVoid
                ? 'Máy chủ đã xác nhận điều kiện hủy mùa rỗng. Điểm Elo được giữ nguyên.'
                : 'Máy chủ đã xác nhận điều kiện chốt mùa. Thành tích cuối mùa được lưu trước khi áp dụng Elo mới theo chính sách giảm 50% và làm tròn xuống.'}
            </DialogDescription>
            {!isVoid && review?.data.projection && (
              <div className="mt-4 flex flex-wrap gap-3 text-sm">
                <span className="rounded-lg border bg-muted/40 px-3 py-2 font-semibold">Người chơi bị ảnh hưởng: {review.data.projection.total}</span>
                <span className="rounded-lg border bg-primary/10 px-3 py-2 font-semibold text-primary">Elo sau reset: 50%</span>
              </div>
            )}
            </header>
            <form id="season-finalization-form" onSubmit={submit} className="max-h-[calc(90dvh-220px)] overflow-y-auto p-5 sm:p-6">
              {isVoid ? (
                <div className="space-y-2">
                  <Label htmlFor="season-void-reason">Lý do hủy mùa (1–500 ký tự)</Label>
                  <Textarea
                    id="season-void-reason"
                    required
                    maxLength={500}
                    value={reason}
                    disabled={busy}
                    onChange={(event) => setReason(event.target.value)}
                  />
                </div>
              ) : (
                <label className="flex items-start gap-2 text-sm">
                  <input
                    type="checkbox"
                    className="mt-1"
                    checked={ack}
                    onChange={(event) => setAck(event.target.checked)}
                    disabled={busy}
                  />
                  Tôi xác nhận chốt mùa và tính lại điểm Elo theo chính sách hiện hành.
                </label>
              )}
              {!isVoid && review?.data.projection && (
            <div className="mt-5 space-y-2 text-sm">
              <p className="font-semibold">Người chơi bị ảnh hưởng: {review.data.projection.total}</p>
              <div className="overflow-x-auto rounded-xl border">
                <table className="w-full min-w-[680px] text-left">
                  <thead className="bg-muted/60 text-xs uppercase tracking-wide text-muted-foreground"><tr className="border-b"><th className="w-16 px-4 py-3">STT</th><th className="min-w-56 px-4 py-3">Người chơi</th><th className="min-w-48 px-4 py-3">Elo cuối mùa</th><th className="min-w-48 px-4 py-3">Elo sau reset</th></tr></thead>
                  <tbody>{review.data.projection.items.map((row) => (
                    <tr key={row.userId} className="border-t">
                            <td className="px-4 py-3 tabular-nums">{row.position}</td>
                            <td className="px-4 py-3">
                              <div className="flex min-w-0 items-center gap-3">
                                <UserAvatar
                                  src={row.avatarUrl}
                                  name={row.fullName || row.username || 'Người chơi #' + row.userId}
                                  className="size-10 shrink-0"
                                />
                                <div className="min-w-0">
                                  <p className="truncate font-medium" title={row.fullName || undefined}>
                                    {row.fullName || 'Người chơi #' + row.userId}
                                  </p>
                                  {row.username ? (
                                    <p className="truncate text-xs text-muted-foreground" title={'@' + row.username}>
                                      @{row.username}
                                    </p>
                                  ) : (
                                    <p className="truncate text-xs text-muted-foreground">ID #{row.userId}</p>
                                  )}
                                </div>
                              </div>
                            </td>
                      <td className="px-4 py-3"><RankBadge tier={row.finalTier} size="sm" elo={row.finalRating} /></td>
                      <td className="px-4 py-3"><RankBadge tier={row.nextTier} size="sm" elo={row.nextRating} /></td>
                    </tr>
                  ))}</tbody>
                </table>
              </div>
              <SeasonPager total={review.data.projection.total} page={review.data.projection.page + 1}
                size={review.data.projection.size} onPage={projectionPage} disabled={busy} label="Phân trang bản xem trước" />
            </div>
          )}
          <DialogFooter className="shrink-0">
                <Button
                  type="button"
                  variant="outline"
                  disabled={busy}
                  onClick={() => setReview(null)}
                >
                  Hủy
                </Button>
                <Button
                  type="submit"
                  form="season-finalization-form"
                  variant={isVoid ? 'destructive' : 'default'}
                  disabled={busy || !!pending || (isVoid ? !reason.trim() : !ack)}
                >
                  {busy ? 'Đang xử lý…' : isVoid ? 'Hủy mùa rỗng' : 'Chốt mùa và reset điểm'}
                </Button>
              </DialogFooter>
            </form>
          </DialogContent>
        </Dialog>
      </CardContent>
    </Card>
  );
}
