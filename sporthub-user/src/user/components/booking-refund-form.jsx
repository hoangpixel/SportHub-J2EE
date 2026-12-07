import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { apiError, money } from '@/services/bookingService';
import { bookingRefundApi, refundLabels } from '@/services/bookingRefundService';

export const emptyBank = { bankName: '', accountNumber: '', accountHolder: '' };

export function RefundBankFields({ bank, onChange, disabled }) {
  const fields = [
    { key: 'bankName', label: 'Ngân hàng', maxLength: 100 },
    { key: 'accountNumber', label: 'Số tài khoản', maxLength: 34, pattern: '[A-Za-z0-9]{4,34}' },
    { key: 'accountHolder', label: 'Tên chủ tài khoản', maxLength: 120 },
  ];
  return (
    <fieldset disabled={disabled} className="space-y-3">
      {fields.map(({ key, label, ...rules }) => (
        <label key={key} className="block text-sm">
          {label}
          <Input
            {...rules}
            required
            autoComplete="off"
            value={bank[key]}
            onChange={(event) => onChange({ ...bank, [key]: event.target.value })}
          />
        </label>
      ))}
    </fieldset>
  );
}

export function CustomerRefund({ refund, onUpdate }) {
  const [bank, setBank] = useState(emptyBank);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const run = async (action) => {
    if (busy) return;
    setBusy(true);
    setError('');
    try {
      await action();
    } catch (failure) {
      setError(apiError(failure));
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="space-y-2 text-sm">
      <strong>{refundLabels[refund.status]} · {money(refund.amount)}</strong>
      <p>{refund.bankName} · tài khoản •••• {refund.accountLastFour}</p>
      <p>Đã yêu cầu lúc {String(refund.requestedAt).replace('T', ' ').slice(0, 16)}</p>
      {['PENDING', 'PROCESSING'].includes(refund.status) && (
        <p>Hạn xử lý {String(refund.dueAt).replace('T', ' ').slice(0, 16)}{refund.overdue ? ' · Quá hạn' : ''}</p>
      )}
      {refund.status === 'NEEDS_DETAILS' && (
        <form className="space-y-3" onSubmit={(event) => {
          event.preventDefault();
          run(async () => {
            onUpdate(await bookingRefundApi.correct(refund.bookingId, bank));
            setBank(emptyBank);
          });
        }}>
          <p>{refund.correctionNote}</p>
          <RefundBankFields bank={bank} onChange={setBank} disabled={busy} />
          <Button type="submit" disabled={busy}>Gửi lại thông tin</Button>
        </form>
      )}
      {refund.hasBill && (
        <Button type="button" variant="outline" disabled={busy}
          onClick={() => run(() => bookingRefundApi.saveBill(refund.bookingId))}>
          Tải bill hoàn tiền
        </Button>
      )}
      {error && <p role="alert">{error}</p>}
    </div>
  );
}
