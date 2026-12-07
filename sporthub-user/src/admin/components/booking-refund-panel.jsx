import { useEffect, useRef, useState } from 'react';
import { ArrowLeft, ArrowUpRight, Download, FileUp, Landmark } from 'lucide-react';
import { StatusBadge } from '@/components/shared';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { apiError, money } from '@/services/bookingService';
import { bookingRefundApi, refundLabels } from '@/services/bookingRefundService';

const dateTime = (value) => value
  ? value.slice(11, 16) + ' · ' + value.slice(0, 10).split('-').reverse().join('/')
  : '—';

const refundTones = {
  PENDING: 'warning',
  PROCESSING: 'info',
  NEEDS_DETAILS: 'warning',
  REFUNDED: 'success',
};

function RefundTransferForm({ amount, busy, onSubmit }) {
  return (
    <form className="space-y-4" onSubmit={onSubmit}>
      <fieldset disabled={busy} className="grid min-w-0 gap-4 min-[480px]:grid-cols-2">
        <label className="grid min-w-0 gap-1.5 font-medium min-[480px]:col-span-2">
          Số tiền đã chuyển (đồng)
          <Input name="amount" type="number" min="1" step="1" required
            placeholder={String(amount)} className="h-10 font-normal tabular-nums" />
        </label>
        <label className="grid min-w-0 gap-1.5 font-medium min-[480px]:col-span-2">
          Thời điểm chuyển (giờ Việt Nam)
          <Input name="transferredAt" type="datetime-local" required
            className="h-10 min-w-0 max-w-full font-normal" />
        </label>
        <p className="min-[480px]:col-span-2 text-xs text-muted-foreground">
          Hệ thống tự tạo mã đối soát hoàn tiền. Mã giao dịch ngân hàng đầy đủ nằm trên chứng từ tải lên.
        </p>
        <label className="grid min-w-0 gap-1.5 rounded-xl border border-dashed bg-muted/25 p-3 min-[480px]:col-span-2">
          <span className="flex items-center gap-2 font-medium"><FileUp size={16} /> Chứng từ hoàn tiền</span>
          <span className="text-xs text-muted-foreground">PDF, PNG hoặc JPEG · Tối đa 4 MB</span>
          <Input name="bill" type="file" accept="application/pdf,image/png,image/jpeg" required
            className="h-auto min-h-10 min-w-0 max-w-full border-0 bg-transparent px-0 py-0 text-sm font-normal text-muted-foreground file:mr-3 file:h-10 file:cursor-pointer file:rounded-lg file:bg-primary file:px-4 file:text-primary-foreground file:font-semibold hover:file:bg-primary/90" />
        </label>
      </fieldset>
      <div className="flex justify-end border-t pt-4">
        <Button type="submit" disabled={busy} className="w-full sm:w-auto">
          {busy ? 'Đang lưu…' : 'Xác nhận đã chuyển'}
        </Button>
      </div>
    </form>
  );
}

export function AdminBookingRefund({ bookingId, onConfirmed, onBusyChange }) {
  const [refund, setRefund] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [mode, setMode] = useState('summary');
  const pending = useRef(false);

  useEffect(() => {
    let active = true;
    bookingRefundApi.adminGet(bookingId)
      .then((data) => { if (active) setRefund(data); })
      .catch((failure) => {
        if (active && failure.response?.status !== 404) setError(apiError(failure));
      })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [bookingId]);

  const run = async (action) => {
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    onBusyChange?.(true);
    setError('');
    try {
      await action();
    } catch (failure) {
      setError(apiError(failure));
      if (failure.response?.status === 409 || failure.response?.status === 403) {
        try { setRefund(await bookingRefundApi.adminGet(bookingId)); }
        catch { /* Keep the displayed error if the request cannot be reloaded. */ }
      }
    } finally {
      pending.current = false;
      setBusy(false);
      onBusyChange?.(false);
    }
  };
  const update = (action, body) => run(async () => {
    setRefund(await bookingRefundApi.adminUpdate(bookingId, action, body));
    setMode('summary');
  });
  if (loading) return <p role="status" className="py-5 text-muted-foreground">Đang tải yêu cầu hoàn tiền…</p>;
  if (!refund) return error
    ? <p role="alert" className="py-5 text-destructive">{error}</p>
    : <p className="py-5 text-muted-foreground">Giao dịch này chưa có yêu cầu hoàn tiền để xử lý.</p>;

  const canProcess = refund.status === 'PROCESSING' && refund.handledByMe;
  const view = canProcess ? mode : 'summary';
  const openView = (next) => {
    setError('');
    setMode(next);
  };
  return (
    <section className="space-y-4 text-sm">
      {view !== 'summary' && (
        <Button type="button" variant="ghost" size="sm" className="-ml-2"
          autoFocus disabled={busy} onClick={() => openView('summary')}>
          <ArrowLeft /> Quay lại yêu cầu
        </Button>
      )}
      <div className="space-y-3 rounded-xl border bg-muted/45 p-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="space-y-1">
            <h3 className="text-xs font-medium text-muted-foreground">Số tiền hoàn</h3>
            <p className="text-2xl font-semibold tracking-tight tabular-nums">{money(refund.amount)}</p>
          </div>
          <div className="flex flex-wrap gap-2">
            <StatusBadge tone={refundTones[refund.status]}>{refundLabels[refund.status]}</StatusBadge>
            {refund.overdue && <StatusBadge tone="destructive">Quá hạn</StatusBadge>}
          </div>
        </div>
        {view === 'transfer' && (
          <div className="space-y-1 border-t pt-2.5">
            <p className="text-xs text-muted-foreground">Chuyển đến</p>
            <p className="break-words font-medium">{refund.bankName} · <span className="tabular-nums">{refund.accountNumber}</span></p>
            <p className="break-words text-muted-foreground">{refund.accountHolder}</p>
          </div>
        )}
      </div>
      {error && (
        <p role="alert" className="rounded-xl border border-destructive/25 bg-destructive/5 p-3 text-destructive">
          {error}
          {view === 'transfer' && ' Nếu đã chuyển khoản, chỉ lưu lại thông tin hoàn tiền; không chuyển tiền thêm lần nữa.'}
        </p>
      )}
      {view === 'summary' && (
        <section className="rounded-xl border p-4" aria-label="Tài khoản nhận hoàn">
          <h4 className="mb-3 flex items-center gap-2 font-semibold"><Landmark size={16} /> Tài khoản nhận hoàn</h4>
          <dl className="grid grid-cols-2 gap-x-4 gap-y-3">
            <div className="min-w-0">
              <dt className="text-xs text-muted-foreground">Ngân hàng</dt>
              <dd className="mt-1 break-words font-medium">{refund.bankName}</dd>
            </div>
            <div className="min-w-0">
              <dt className="text-xs text-muted-foreground">Số tài khoản</dt>
              <dd className="mt-1 break-all font-semibold tabular-nums">{refund.accountNumber}</dd>
            </div>
            <div className="col-span-2 min-w-0">
              <dt className="text-xs text-muted-foreground">Chủ tài khoản</dt>
              <dd className="mt-1 break-words font-medium">{refund.accountHolder}</dd>
            </div>
          </dl>
        </section>
      )}
      {view === 'summary' && (
        <div className="space-y-4">
          <dl className="grid grid-cols-2 gap-3">
            <div>
              <dt className="text-xs text-muted-foreground">Gửi yêu cầu</dt>
              <dd className="mt-1">{dateTime(refund.requestedAt)}</dd>
            </div>
            {refund.status !== 'REFUNDED' && (
              <div>
                <dt className="text-xs text-muted-foreground">Hạn xử lý</dt>
                <dd className="mt-1">{dateTime(refund.dueAt)}</dd>
              </div>
            )}
            {refund.customerNote && (
              <div className="col-span-2">
                <dt className="text-xs text-muted-foreground">Lý do khách hủy sân</dt>
                <dd className="mt-1 whitespace-pre-wrap [overflow-wrap:anywhere]">{refund.customerNote}</dd>
              </div>
            )}
            {refund.correctionNote && (
              <div className="col-span-2">
                <dt className="text-xs text-muted-foreground">Thông tin cần bổ sung</dt>
                <dd className="mt-1 whitespace-pre-wrap [overflow-wrap:anywhere]">{refund.correctionNote}</dd>
              </div>
            )}
          </dl>
          {refund.status === 'PENDING' && (
            <Button type="button" disabled={busy} onClick={() => update('claim')}>Nhận xử lý</Button>
          )}
          {refund.status === 'PROCESSING' && !canProcess && <p>Quản trị viên khác đang xử lý yêu cầu này.</p>}
          {canProcess && (
            <div className="space-y-3 border-t pt-4">
              <Button type="button" disabled={busy} className="w-full sm:w-auto" onClick={() => openView('transfer')}>
                Ghi nhận chuyển khoản <ArrowUpRight />
              </Button>
              <div className="flex flex-wrap gap-2">
                <Button type="button" variant="outline" size="sm" disabled={busy}
                  onClick={() => openView('correction')}>Yêu cầu sửa thông tin</Button>
                <Button type="button" variant="ghost" size="sm" disabled={busy}
                  onClick={() => openView('release')}>Trả về hàng chờ</Button>
              </div>
            </div>
          )}
          {refund.hasBill && (
            <div className="space-y-2 border-t pt-4">
              <p className="break-words">Đã chuyển {dateTime(refund.transferredAt)} · Mã đối soát {refund.transactionCode}</p>
              <Button type="button" variant="outline" disabled={busy}
                onClick={() => run(() => bookingRefundApi.saveBill(bookingId, true))}>
                <Download /> Tải chứng từ
              </Button>
            </div>
          )}
        </div>
      )}
      {view === 'transfer' && (
        <section className="space-y-4">
          <h4 className="text-base font-semibold">Ghi nhận chuyển khoản</h4>
          <RefundTransferForm amount={refund.amount} busy={busy} onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            run(async () => {
              const result = await bookingRefundApi.confirm(bookingId, form);
              setRefund(result);
              setMode('summary');
              onConfirmed?.();
            });
          }} />
        </section>
      )}
      {view === 'correction' && (
        <form className="space-y-4" onSubmit={(event) => {
          event.preventDefault();
          const reason = String(new FormData(event.currentTarget).get('reason') ?? '').trim();
          if (!reason) {
            setError('Nhập nội dung khách cần sửa.');
            return;
          }
          update('correction', { reason });
        }}>
          <label className="grid gap-2 font-medium">
            Thông tin ngân hàng cần sửa
            <textarea name="reason" required maxLength={500} rows={3} disabled={busy}
              className="resize-y rounded-lg border bg-background p-3 font-normal focus-visible:outline-ring" />
          </label>
          <Button type="submit" disabled={busy}>Gửi yêu cầu cập nhật</Button>
        </form>
      )}
      {view === 'release' && (
        <section className="space-y-3">
          <h4 className="text-base font-semibold">Trả về hàng chờ</h4>
          <p className="text-muted-foreground">Chỉ trả yêu cầu về hàng chờ khi bạn chưa chuyển khoản.</p>
          <Button type="button" variant="outline" disabled={busy} onClick={() => update('release')}>
            Xác nhận chưa chuyển tiền
          </Button>
        </section>
      )}
    </section>
  );
}
