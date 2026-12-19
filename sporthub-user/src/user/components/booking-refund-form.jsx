import { useRef, useState } from 'react';
import { Download, Info } from 'lucide-react';
import { RefundAmount, RefundBankAccount, RefundDate } from '@/components/booking-refund-details';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import BankSelect from '@/components/shared/bank-select';
import { apiError } from '@/services/bookingService';
import { bookingRefundApi } from '@/services/bookingRefundService';

export const emptyBank = { bankName: '', accountNumber: '', accountHolder: '' };

export function RefundBankFields({ bank, onChange, disabled }) {
  const fields = [
    { key: 'accountNumber', label: 'Số tài khoản', maxLength: 34, pattern: '[A-Za-z0-9]{4,34}' },
    { key: 'accountHolder', label: 'Tên chủ tài khoản', maxLength: 120 },
  ];
  return (
    <fieldset disabled={disabled} className="space-y-3">
      <label className="grid gap-1.5 text-sm font-medium">
        Ngân hàng
        <BankSelect
          aria-label="Ngân hàng"
          required
          disabled={disabled}
          valueType="name"
          className="h-10 font-normal"
          value={bank.bankName}
          onChange={(event) => onChange({ ...bank, bankName: event.target.value })}
        />
      </label>
      {fields.map(({ key, label, ...rules }) => (
        <label key={key} className="grid gap-1.5 text-sm font-medium">
          {label}
          <Input
            {...rules}
            required
            autoComplete="off"
            className="h-10 font-normal"
            value={bank[key]}
            onChange={(event) => onChange({ ...bank, [key]: event.target.value })}
          />
        </label>
      ))}
    </fieldset>
  );
}

export function CustomerRefund({ refund, onUpdate }) {
  const [bank, setBank] = useState(() => ({ ...emptyBank, bankName: refund.bankName || '' }));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const pending = useRef(false);
  const run = async (action) => {
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    setError('');
    try {
      await action();
    } catch (failure) {
      setError(apiError(failure));
    } finally {
      pending.current = false;
      setBusy(false);
    }
  };
  return (
    <div className="space-y-4 text-sm" aria-busy={busy}>
      <RefundAmount refund={refund} />
      <RefundBankAccount refund={refund} />
      <dl className="grid grid-cols-2 gap-x-4 gap-y-3 rounded-xl border border-border p-4">
        <RefundDate label="Ngày gửi yêu cầu" value={refund.requestedAt} />
        {['PENDING', 'PROCESSING', 'RECONCILING'].includes(refund.status) && (
          <RefundDate label="Hạn xử lý" value={refund.dueAt} />
        )}
        {refund.status === 'REFUNDED' && (
          <RefundDate label="Đã chuyển tiền" value={refund.transferredAt || refund.confirmedAt} />
        )}
      </dl>
      {refund.status === 'NEEDS_DETAILS' && (
        <form className="space-y-4 rounded-xl border p-4" onSubmit={(event) => {
          event.preventDefault();
          run(async () => {
            onUpdate(await bookingRefundApi.correct(refund.bookingId, bank));
            setBank(emptyBank);
          });
        }}>
          <div className="space-y-1">
            <h4 className="font-semibold">Bổ sung thông tin nhận tiền</h4>
            {refund.correctionNote && (
              <p className="flex gap-2 leading-relaxed text-muted-foreground">
                <Info aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
                <span className="whitespace-pre-wrap [overflow-wrap:anywhere]">{refund.correctionNote}</span>
              </p>
            )}
          </div>
          <RefundBankFields bank={bank} onChange={setBank} disabled={busy} />
          <Button type="submit" disabled={busy} className="w-full sm:w-auto">
            {busy ? 'Đang gửi…' : refund.accountLastFour ? 'Gửi lại thông tin' : 'Gửi thông tin nhận tiền'}
          </Button>
        </form>
      )}
      {refund.hasBill && (
        <Button type="button" variant="outline" disabled={busy} className="w-full sm:w-auto"
          onClick={() => run(() => bookingRefundApi.saveBill(refund.bookingId))}>
          <Download aria-hidden="true" />
          {busy ? 'Đang tải…' : 'Tải chứng từ hoàn tiền'}
        </Button>
      )}
      {error && <p role="alert" className="rounded-lg border border-destructive/20 bg-destructive/5 p-3 leading-relaxed text-destructive">{error}</p>}
    </div>
  );
}
