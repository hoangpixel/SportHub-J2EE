import { Landmark } from 'lucide-react';
import { StatusBadge } from '@/components/shared';
import { money } from '@/services/bookingService';
import { refundLabels } from '@/services/bookingRefundService';

const refundTones = {
  PENDING: 'warning',
  PROCESSING: 'info',
  NEEDS_DETAILS: 'warning',
  RECONCILING: 'warning',
  REFUNDED: 'success',
};

export function RefundAmount({ refund, showReference = false }) {
  return (
    <section className="space-y-3 rounded-xl border border-primary/15 bg-primary/5 p-4 sm:p-5">
      <div className="flex flex-wrap items-start justify-between gap-x-5 gap-y-3">
        <div className="min-w-0">
          <p className="text-sm font-medium text-muted-foreground">Số tiền hoàn</p>
          <p className="mt-1 break-words text-3xl leading-tight font-semibold tracking-tight tabular-nums">
            {money(refund.amount)}
          </p>
        </div>
        <div className="flex max-w-full flex-wrap gap-1.5">
          <StatusBadge tone={refundTones[refund.status] ?? 'neutral'} className="h-auto py-1 whitespace-normal">
            {refundLabels[refund.status]}
          </StatusBadge>
          {refund.overdue && <StatusBadge tone="destructive">Quá hạn</StatusBadge>}
        </div>
      </div>
      {showReference && refund.refundReference && (
        <p className="break-words border-t border-primary/15 pt-3 text-xs text-muted-foreground">
          Mã yêu cầu <span className="font-mono font-medium text-foreground">{refund.refundReference}</span>
        </p>
      )}
    </section>
  );
}

export function RefundBankAccount({ refund, reveal = false }) {
  const number = reveal ? refund.accountNumber : refund.accountLastFour && `•••• ${refund.accountLastFour}`;
  return (
    <section className="rounded-xl border bg-card p-4" aria-label="Tài khoản nhận hoàn">
      <h4 className="flex items-center gap-2 text-sm font-semibold">
        <Landmark aria-hidden="true" className="size-4 text-muted-foreground" />
        Tài khoản nhận hoàn
      </h4>
      {number ? (
        <dl className="mt-3 grid grid-cols-2 gap-x-4 gap-y-3">
          <div className="min-w-0">
            <dt className="text-xs text-muted-foreground">Ngân hàng</dt>
            <dd className="mt-1 break-words font-medium">{refund.bankName}</dd>
          </div>
          <div className="min-w-0">
            <dt className="text-xs text-muted-foreground">Số tài khoản</dt>
            <dd className="mt-1 font-mono font-semibold [overflow-wrap:anywhere]">{number}</dd>
          </div>
          {reveal && refund.accountHolder && (
            <div className="col-span-2 min-w-0">
              <dt className="text-xs text-muted-foreground">Tên chủ tài khoản</dt>
              <dd className="mt-1 break-words font-medium">{refund.accountHolder}</dd>
            </div>
          )}
        </dl>
      ) : <p className="mt-2 leading-relaxed text-muted-foreground">Chưa có thông tin tài khoản nhận tiền.</p>}
    </section>
  );
}

export function refundTimestamp(value) {
  if (!value) return '—';
  const [year, month, day] = value.slice(0, 10).split('-');
  return `${value.slice(11, 16)} · ${day}/${month}/${year}`;
}

export function RefundDate({ label, value }) {
  if (!value) return null;
  return (
    <div className="min-w-0">
      <dt className="text-xs text-muted-foreground">{label}</dt>
      <dd className="mt-1 font-medium tabular-nums">
        <time dateTime={value}>{refundTimestamp(value)}</time>
      </dd>
    </div>
  );
}
