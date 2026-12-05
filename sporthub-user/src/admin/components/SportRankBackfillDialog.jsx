import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Loader2 } from 'lucide-react';
import {
  Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle,
} from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { applySportRankBackfill, previewSportRankBackfill } from '@/services/sportRankBackfill';
import { vietnamDate } from '@/services/season-admin-v2';

const copy = {
  SPORT_INACTIVE: 'Môn thể thao đang ngừng hoạt động.',
  ACTIVE_SEASON_REQUIRED: 'Môn đã có lịch sử mùa. Cần kích hoạt một mùa hợp lệ trước khi bổ sung Rank.',
  SEASON_CLOSING: 'Mùa đang đối soát. Hãy chốt hoặc hủy mùa theo quy trình quản trị.',
  SEASON_ENDED: 'Mùa ACTIVE đã hết hạn.',
  SEASON_NOT_STARTED: 'Mùa chưa đến thời điểm bắt đầu hoặc kích hoạt.',
  SEASON_EVIDENCE_INVALID: 'Minh chứng hoặc phiên bản mùa không hợp lệ. Cần kiểm tra dữ liệu mùa.',
  ENROLLMENT_CONFLICT: 'Có Season Enrollment thiếu hoặc không khớp trong môn này. Chưa ghi dữ liệu.',
  NO_MISSING_RANKS: 'Mọi tài khoản đủ điều kiện đã có Rank.',
  PLAN_CHANGED: 'Dữ liệu đã thay đổi. Tải lại kế hoạch trước khi xác nhận.',
  SEASON_WINDOW_CHANGED: 'Khoảng thời gian mùa đã thay đổi. Lượt bổ sung đã được hoàn tác.',
  RANK_BACKFILL_CONSTRAINT: 'Dữ liệu xung đột với ràng buộc. Lượt bổ sung đã được hoàn tác.',
  RANK_BACKFILL_BUSY: 'Hệ thống đang xử lý thao tác khác. Tải lại kế hoạch để kiểm tra.',
  RANK_BACKFILL_UNAVAILABLE: 'Chức năng bổ sung Rank hiện chưa khả dụng.',
};
const seasonReasons = new Set([
  'ACTIVE_SEASON_REQUIRED', 'SEASON_CLOSING', 'SEASON_ENDED', 'SEASON_NOT_STARTED', 'SEASON_EVIDENCE_INVALID',
]);
function errorText(error, write) {
  const status = error.response?.status;
  if (status === 401) return 'Phiên đăng nhập đã hết hạn.';
  if (status === 403) return 'Bạn không có quyền quản lý mùa xếp hạng.';
  if (status === 404) return 'Không tìm thấy môn thể thao.';
  const message = copy[error.response?.data?.message];
  if (message) return message;
  return write
    ? 'Chưa xác định kết quả. Tải lại kế hoạch để đối chiếu trước khi gửi yêu cầu mới.'
    : 'Không tải được kế hoạch bổ sung Rank.';
}

export default function SportRankBackfillDialog({ sport, onClose }) {
  const [preview, setPreview] = useState(null);
  const [receipt, setReceipt] = useState(null);
  const [loading, setLoading] = useState(true);
  const [applying, setApplying] = useState(false);
  const [confirmed, setConfirmed] = useState(false);
  const [error, setError] = useState('');
  const [revision, refresh] = useState(0);
  const pending = useRef(false);

  useEffect(() => {
    let current = true;
    setLoading(true);
    setPreview(null);
    setConfirmed(false);
    previewSportRankBackfill(sport.id)
      .then((plan) => { if (current) setPreview(plan); })
      .catch((failure) => { if (current) setError(errorText(failure, false)); })
      .finally(() => { if (current) setLoading(false); });
    return () => { current = false; };
  }, [sport.id, revision]);

  async function apply(event) {
    event.preventDefault();
    if (pending.current || !preview?.canApply || !confirmed || loading) return;
    pending.current = true;
    setApplying(true);
    setError('');
    try {
      const result = await applySportRankBackfill(sport.id, preview.fingerprint);
      if (result.createdRanks !== preview.plannedRanks
          || result.createdEnrollments !== preview.plannedEnrollments
          || result.conflicts !== 0 || result.failed !== 0) throw new Error('Invalid result');
      setReceipt(result);
      setPreview(null);
      refresh((version) => version + 1);
    } catch (failure) {
      setError(errorText(failure, true));
      setPreview(null);
    } finally {
      setApplying(false);
      pending.current = false;
    }
  }

  return (
    <Dialog open onOpenChange={(open) => { if (!open && !pending.current) onClose(); }}>
      <DialogContent showCloseButton={!applying} className="sm:max-w-xl max-h-[90dvh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>Bổ sung Rank</DialogTitle>
          <DialogDescription>{sport.name}</DialogDescription>
        </DialogHeader>
        <form onSubmit={apply} className="space-y-4">
          {loading && <p role="status" className="flex items-center gap-2"><Loader2 className="size-4 animate-spin" /> Đang tải kế hoạch…</p>}
          {error && <p role="alert" className="rounded-lg border border-destructive p-3 text-sm">{error}</p>}
          {receipt && (
            <p role="status" className="rounded-lg border bg-muted p-3 text-sm">
              Đã tạo {receipt.createdRanks} Rank và {receipt.createdEnrollments} Enrollment.
              {' '}{receipt.alreadyRanked} tài khoản đã có Rank, {receipt.skipped} tài khoản không đủ điều kiện.
            </p>
          )}
          {preview && (
            <>
              <p className="text-sm">
                {preview.season
                  ? <>Mùa #{preview.season.id} · {preview.season.status} · phiên bản {preview.season.version}
                    <br />{vietnamDate(preview.season.startAt)} – {vietnamDate(preview.season.endAt)}</>
                  : preview.reason === 'ACTIVE_SEASON_REQUIRED' || preview.reason === 'SEASON_EVIDENCE_INVALID'
                    ? 'Chưa xác định mùa ACTIVE hợp lệ.'
                    : 'Chưa có mùa. Nếu tạo Rank, Enrollment sẽ được ghi nhận theo luồng kích hoạt mùa.'}
              </p>
              <dl className="grid grid-cols-2 gap-2 sm:grid-cols-3">
                {[
                  ['Đủ điều kiện', preview.eligible], ['Đã có Rank', preview.alreadyRanked],
                  ['Còn thiếu Rank', preview.missingRanks], ['Không đủ điều kiện', preview.ineligible],
                  ['Xung đột', preview.conflicts], ['Rank dự kiến tạo', preview.plannedRanks],
                  ['Enrollment dự kiến tạo', preview.plannedEnrollments],
                ].map(([label, count]) => {
                  const tone = label.includes('Đủ') ? 'border-emerald-300 bg-emerald-50 text-emerald-900' : label.includes('Đã') ? 'border-blue-300 bg-blue-50 text-blue-900' : label.includes('thiếu') || label.includes('Enrollment') ? 'border-amber-300 bg-amber-50 text-amber-900' : label.includes('Xung') ? 'border-red-300 bg-red-50 text-red-900' : 'border-muted bg-muted/30';
                  return (
                  <div key={label} className={`rounded-lg border p-2.5 ${tone}`}>
                    <dt className="text-xs text-muted-foreground">{label}</dt>
                    <dd className="text-lg font-semibold tabular-nums">{count}</dd>
                  </div>
                  );
                })}
              </dl>
              <p className="text-sm text-muted-foreground">Rank mới bắt đầu ở IRON, Elo 0 và 0 trận xếp hạng.</p>
              {preview.reason && <p className="text-sm">{copy[preview.reason] || 'Kế hoạch chưa đủ điều kiện.'}</p>}
              {seasonReasons.has(preview.reason) && <Link className="text-sm text-primary underline" to="/admin/rank-seasons">Quản lý mùa xếp hạng</Link>}
              {preview.canApply && (
                <label className="flex items-start gap-2 text-sm">
                  <input type="checkbox" className="mt-0.5 accent-primary" checked={confirmed}
                    onChange={(event) => setConfirmed(event.target.checked)} disabled={applying} />
                  Tôi xác nhận bổ sung Rank cho các tài khoản đủ điều kiện của môn này.
                </label>
              )}
            </>
          )}
          <DialogFooter>
            {error && !preview && <Button type="button" variant="outline" disabled={loading || applying}
              onClick={() => { setError(''); refresh((version) => version + 1); }}>Tải lại kế hoạch</Button>}
            <Button type="button" variant="outline" onClick={onClose} disabled={applying}>Đóng</Button>
            <Button type="submit" disabled={applying || loading || !preview?.canApply || !confirmed}>
              {applying ? 'Đang bổ sung…' : preview?.plannedRanks ? `Bổ sung ${preview.plannedRanks} Rank` : 'Bổ sung Rank'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
