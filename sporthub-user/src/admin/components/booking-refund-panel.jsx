import { useEffect, useRef, useState } from 'react';
import { ArrowLeft, ArrowUpRight, CircleAlert, Download, FileUp, ReceiptText } from 'lucide-react';
import { RefundAmount, RefundBankAccount, RefundDate, refundTimestamp } from '@/components/booking-refund-details';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { apiError } from '@/services/bookingService';
import { bookingRefundApi } from '@/services/bookingRefundService';

const footerStyle =
  'sticky bottom-0 z-10 -mx-4 -mb-4 flex justify-end border-t bg-popover px-4 py-3 sm:-mx-5 sm:px-5';

function RefundTransferForm({ amount, busy, onSubmit }) {
  const [filename, setFilename] = useState('');
  return (
    <form className="space-y-4" onSubmit={onSubmit}>
      <fieldset disabled={busy} className="grid min-w-0 gap-4 rounded-xl border bg-card p-4 min-[520px]:grid-cols-2">
        <label className="grid min-w-0 content-start gap-1.5 font-medium">
          Số tiền đã chuyển (đồng)
          <Input name="amount" type="number" min="1" step="1" required
            placeholder={String(amount)} className="h-10 font-normal tabular-nums" />
        </label>
        <label className="grid min-w-0 content-start gap-1.5 font-medium">
          Thời điểm chuyển
          <Input name="transferredAt" type="datetime-local" required
            className="h-10 min-w-0 max-w-full font-normal" />
          <span className="text-xs font-normal text-muted-foreground">Giờ Việt Nam (UTC+7)</span>
        </label>
        <label className="grid min-w-0 gap-1.5 font-medium min-[520px]:col-span-2">
          Mã giao dịch ngân hàng
          <Input name="transactionCode" autoComplete="off" maxLength={100} required className="h-10 font-normal" />
        </label>
        <label className="relative flex min-w-0 flex-wrap items-center gap-3 rounded-xl border border-dashed bg-muted/30 p-3 transition-colors focus-within:border-ring focus-within:ring-2 focus-within:ring-ring/30 hover:border-primary/50 min-[520px]:col-span-2">
          <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-background text-primary">
            <FileUp aria-hidden="true" className="size-4" />
          </span>
          <span className="min-w-0 flex-1">
            <span className="block font-medium">Chứng từ hoàn tiền</span>
            <span className="mt-0.5 block break-all text-xs text-muted-foreground" aria-live="polite">
              {filename || 'PDF, PNG hoặc JPEG · Tối đa 4 MB'}
            </span>
          </span>
          <span aria-hidden="true" className="rounded-md border bg-background px-2.5 py-1.5 text-xs font-medium">
            {filename ? 'Đổi tệp' : 'Chọn tệp'}
          </span>
          <input name="bill" type="file" accept="application/pdf,image/png,image/jpeg" required
            aria-label="Chứng từ hoàn tiền"
            onChange={(event) => setFilename(event.target.files?.[0]?.name ?? '')}
            className="absolute inset-0 size-full cursor-pointer opacity-0 disabled:cursor-not-allowed" />
        </label>
      </fieldset>
      <div className={footerStyle}>
        <Button type="submit" disabled={busy} className="w-full sm:w-auto">
          <ReceiptText aria-hidden="true" />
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
  const canReconcile = refund.status === 'RECONCILING';
  const view = canProcess || canReconcile ? mode : 'summary';
  const openView = (next) => {
    setError('');
    setMode(next);
  };
  return (
    <section className="space-y-4 text-sm" aria-busy={busy}>
      {view !== 'summary' && (
        <Button type="button" variant="ghost" size="sm" className="-ml-2"
          autoFocus disabled={busy} onClick={() => openView('summary')}>
          <ArrowLeft /> Quay lại yêu cầu
        </Button>
      )}
      <RefundAmount refund={refund} showReference />
      {(view === 'summary' || (view === 'started' && refund.accountNumber)) && (
        <RefundBankAccount refund={refund} reveal={view === 'started'} />
      )}
      {error && (
        <p role="alert" className="rounded-xl border border-destructive/25 bg-destructive/5 p-3 text-destructive">
          {error}
          {view === 'transfer' && ' Nếu đã chuyển khoản, chỉ lưu lại thông tin hoàn tiền; không chuyển tiền thêm lần nữa.'}
        </p>
      )}
      {view === 'summary' && (
        <div className="space-y-4">
          <dl className="grid grid-cols-2 gap-x-4 gap-y-3 rounded-xl border p-4">
            <RefundDate label="Ngày gửi yêu cầu" value={refund.requestedAt} />
            {refund.status !== 'REFUNDED' && (
              <RefundDate label="Hạn xử lý" value={refund.dueAt} />
            )}
            {refund.customerNote && (
              <div className="col-span-2">
                <dt className="text-xs text-muted-foreground">Lý do hủy lượt đặt</dt>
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
            <div className={footerStyle}>
              <Button type="button" disabled={busy} className="w-full sm:w-auto" onClick={() => update('claim')}>Nhận xử lý</Button>
            </div>
          )}
          {refund.status === 'PROCESSING' && !canProcess && <p>Quản trị viên khác đang xử lý yêu cầu này.</p>}
          {canProcess && (
            <>
              <div className="flex flex-wrap gap-2">
                <Button type="button" variant="outline" size="sm" disabled={busy}
                  onClick={() => openView('correction')}>Yêu cầu sửa thông tin</Button>
                <Button type="button" variant="ghost" size="sm" disabled={busy}
                  onClick={() => openView('release')}>Trả về hàng chờ</Button>
              </div>
              <div className={footerStyle}>
                <Button type="button" disabled={busy} className="w-full sm:w-auto" onClick={() => openView('begin')}>
                  Bắt đầu chuyển khoản <ArrowUpRight aria-hidden="true" />
                </Button>
              </div>
            </>
          )}
          {canReconcile && (
            <>
              <p className="rounded-xl border border-warning/30 bg-warning/10 p-3 leading-relaxed">
                {refund.transferStartedAt
                ? `Đã bắt đầu lúc ${refundTimestamp(refund.transferStartedAt)}.`
                : 'Yêu cầu từ quy trình cũ chưa có dấu thời gian bắt đầu.'}{' '}
                Hãy kiểm tra lịch sử ngân hàng trước khi ghi nhận kết quả.</p>
              {refund.handledByMe && refund.accountNumber && (
                <Button type="button" variant="outline" disabled={busy}
                  onClick={() => openView('started')}>Xem tài khoản để đối chiếu</Button>
              )}
              <div className={footerStyle}>
                <Button type="button" disabled={busy} className="w-full sm:w-auto" onClick={() => openView('transfer')}>
                  Đối soát giao dịch
                </Button>
              </div>
            </>
          )}
          {refund.hasBill && (
            <div className="space-y-3 rounded-xl border p-4">
              <dl className="grid grid-cols-2 gap-3">
                <RefundDate label="Đã chuyển tiền" value={refund.transferredAt} />
                {refund.transactionCode && (
                  <div className="min-w-0">
                    <dt className="text-xs text-muted-foreground">Mã đối soát</dt>
                    <dd className="mt-1 break-all font-mono">{refund.transactionCode}</dd>
                  </div>
                )}
              </dl>
              <Button type="button" variant="outline" disabled={busy}
                onClick={() => run(() => bookingRefundApi.saveBill(bookingId, true))}>
                <Download aria-hidden="true" /> Tải chứng từ hoàn tiền
              </Button>
            </div>
          )}
        </div>
      )}
      {view === 'begin' && canProcess && (
        <section className="space-y-4">
          <p className="flex gap-2 rounded-xl border border-warning/30 bg-warning/10 p-3 leading-relaxed">
            <CircleAlert aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
            Bước này lưu ý định chuyển khoản và khóa thông tin tài khoản nhận. Kiểm tra lịch sử ngân hàng trước khi chuyển.
          </p>
          <div className={footerStyle}>
            <Button type="button" disabled={busy} className="w-full sm:w-auto" onClick={() => run(async () => {
              setRefund(await bookingRefundApi.adminUpdate(bookingId, 'begin-transfer'));
              setMode('started');
            })}>Xác nhận bắt đầu</Button>
          </div>
        </section>
      )}
      {view === 'started' && (
        <section className="space-y-3">
          <p className="leading-relaxed text-muted-foreground">Sau khi chuyển khoản, dùng mã giao dịch ngân hàng và chứng từ để đối soát. Nếu chưa rõ kết quả, hãy kiểm tra lịch sử giao dịch trước.</p>
          <div className={footerStyle}>
            <Button type="button" disabled={busy} className="w-full sm:w-auto" onClick={() => openView('transfer')}>Đối soát giao dịch</Button>
          </div>
        </section>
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
          <div className={footerStyle}>
            <Button type="submit" disabled={busy} className="w-full sm:w-auto">Gửi yêu cầu cập nhật</Button>
          </div>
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
