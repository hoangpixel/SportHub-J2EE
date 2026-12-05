import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState } from 'react';
import Swal from 'sweetalert2';
import { showConfirmAlert, showErrorAlert } from '@/services/toast';
import api from '@/config/axiosClient';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import CrudFormDialog, { ContractFormGroup } from '@/admin/components/contract-dialog';
import SweetNotice from '@/components/shared/sweet-notice';
import { StatusBadge } from '@/components/shared';
import { contractDate } from './contract-forms';
import { banks, bankName, bankSearchText } from '@/services/banks';

export const contractMoney = (amount, currency = 'VND') =>
  Number(amount ?? 0).toLocaleString('vi-VN', { style: 'currency', currency });
export function PayrollState({ period }) {
  return (
    <div className="flex flex-wrap gap-2">
      <StatusBadge
        tone={
          period.payment_status === 'PAID'
            ? 'success'
            : period.payment_status === 'PARTIAL'
              ? 'info'
              : 'warning'
        }
      >
        {{ PAID: 'Đã trả đủ', PARTIAL: 'Trả một phần', UNPAID: 'Chưa trả' }[
          period.payment_status
        ] || 'Chưa trả'}
      </StatusBadge>
      {period.overdue && <StatusBadge tone="destructive">Quá hạn</StatusBadge>}
    </div>
  );
}
function ReceivingBankFields({ account }) {
  const [bin, setBin] = useState(account?.bank_bin || '');
  const [query, setQuery] = useState('');
  const selected = banks.find((bank) => bank.bin === bin);
  const search = bankSearchText(query.trim());
  const matches = banks.filter(
    (bank) =>
      bank.bin === bin ||
      bankSearchText([bank.name, bank.fullName, bank.code, bank.bin].join(' ')).includes(search),
  );
  return (
    <>
      <ContractFormGroup
        title="Ngân hàng nhận tiền"
        description="Chọn ngân hàng để hệ thống tự điền đúng mã BIN."
      />
      <label>
        Tìm ngân hàng
        <input
          type="search"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          placeholder="Tên ngân hàng, tên viết tắt hoặc BIN…"
          autoComplete="off"
        />
      </label>
      <label>
        Ngân hàng
        <NativeSearchableSelect
          name="bankBin"
          required
          value={bin}
          onChange={(event) => setBin(event.target.value)}
        >
          <option value="" disabled>
            Chọn ngân hàng nhận tiền
          </option>
          {bin && !selected && <option value={bin}>{bankName(bin)} · Đang lưu</option>}
          {matches.map((bank) => (
            <option key={bank.bin} value={bank.bin}>
              {bank.name} — {bank.fullName}
            </option>
          ))}
        </NativeSearchableSelect>
      </label>
      {query &&
        !matches.some((bank) =>
          bankSearchText([bank.name, bank.fullName, bank.code, bank.bin].join(' ')).includes(
            search,
          ),
        ) && (
          <p role="status" className="text-xs text-muted-foreground">
            Không tìm thấy ngân hàng phù hợp. Thử tên viết tắt hoặc từ khóa khác.
          </p>
        )}
      <label>
        Mã BIN ngân hàng
        <input value={bin} readOnly placeholder="Tự điền khi chọn ngân hàng" />
      </label>
      <ContractFormGroup
        title="Thông tin tài khoản"
        description="Nhập đúng tài khoản thuộc ngân hàng đã chọn."
      />
      <label>
        Số tài khoản
        <input
          name="accountNumber"
          required
          inputMode="numeric"
          pattern="[0-9]{1,34}"
          maxLength={34}
          defaultValue={account?.account_number || ''}
        />
      </label>
      <label>
        Tên chủ tài khoản
        <input
          name="accountHolder"
          required
          maxLength={150}
          placeholder="Ví dụ: LE MINH HUY (in hoa, không dấu)"
          defaultValue={account?.account_holder || ''}
        />
      </label>
    </>
  );
}
export function ReceivingAccount() {
  const [data, setData] = useState(null),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false);
  const sending = useRef(false);
  useEffect(() => {
    const c = new AbortController();
    api
      .get('/contracts/receiving-account', { signal: c.signal })
      .then((r) => setData(r.data))
      .catch((e) => {
        if (!c.signal.aborted)
          setError(e.response?.data?.message || 'Không tải được tài khoản nhận tiền.');
      });
    return () => c.abort();
  }, []);
  async function save(e) {
    e.preventDefault();
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    setError('');
    const v = Object.fromEntries(new FormData(e.currentTarget));
    if (!banks.some((bank) => bank.bin === v.bankBin)) {
      sending.current = false;
      setBusy(false);
      setError('Vui lòng chọn ngân hàng hợp lệ trong danh sách.');
      return;
    }
    try {
      await api.put('/contracts/receiving-account', v);
      setData({
        bank_bin: v.bankBin,
        account_number: v.accountNumber,
        account_holder: v.accountHolder,
      });
    } catch (e) {
      setError(e.response?.data?.message || 'Không lưu được tài khoản.');
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  return (
    <section className="contract-bank-panel flex flex-wrap items-center justify-between gap-3 rounded-xl border bg-card p-4">
      <div>
        <h2 className="font-semibold">Tài khoản nhận chuyển khoản</h2>
        <p className="text-sm text-muted-foreground">
          {data?.account_number
            ? `${data.account_holder} · ${bankName(data.bank_bin)} · ${data.account_number}`
            : 'Chưa cấu hình tài khoản nhận tiền'}
        </p>
      </div>
      <CrudFormDialog
        description="Chọn ngân hàng và kiểm tra đúng số tài khoản, tên chủ tài khoản trước khi lưu."
        title="Cấu hình tài khoản nhận"
        busy={busy}
        error={error}
        onSubmit={save}
        className="grid gap-3"
      >
        <ReceivingBankFields key={data?.bank_bin || 'new-account'} account={data} />
        <p className="text-xs text-muted-foreground">
          Hóa đơn đã cấp QR giữ nguyên thông tin nhận tiền ban đầu.
        </p>
        <Button disabled={busy} type="submit">
          Lưu tài khoản
        </Button>
      </CrudFormDialog>
    </section>
  );
}

export function InvoiceDetails({ id, owner, revision, label }) {
  return <PaymentDetails id={id} owner={owner} revision={revision} label={label} kind="invoice" />;
}
export function SalaryReceiptBadge({ status = 'PENDING' }) {
  return (
    <StatusBadge
      tone={status === 'CONFIRMED' ? 'success' : status === 'DISPUTED' ? 'destructive' : 'warning'}
    >
      {{ PENDING: 'Chờ Staff xác nhận', CONFIRMED: 'Staff đã nhận', DISPUTED: 'Có vấn đề' }[
        status
      ] || 'Chờ Staff xác nhận'}
    </StatusBadge>
  );
}
function SalaryReceiptActions({ payment, currency, onSaved }) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState('');
  const sending = useRef(false);
  async function respond(event, status) {
    event.preventDefault();
    if (sending.current) return;
    const note = new FormData(event.currentTarget).get('note') || '';
    sending.current = true;
    setBusy(true);
    setError('');
    try {
      await api.post(`/staff/salary-payments/${payment.id}/receipt`, { status, note });
      await onSaved();
      window.dispatchEvent(new Event('salary-receipt-changed'));
    } catch (failure) {
      setError(
        failure.response?.data?.message || 'Không cập nhật được phản hồi. Vui lòng thử lại.',
      );
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function confirmReceived() {
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    setError('');
    const content = document.createElement('div');
    content.className = 'space-y-3 text-sm';
    const amount = document.createElement('strong');
    amount.className = 'block text-3xl font-bold text-emerald-600';
    amount.textContent = contractMoney(payment.amount, currency);
    const reference = document.createElement('p');
    reference.className = 'break-all rounded-lg bg-slate-50 px-3 py-2 font-semibold text-slate-700';
    reference.textContent = 'Mã giao dịch: ' + payment.external_ref;
    const guidance = document.createElement('p');
    guidance.className = 'text-sm leading-relaxed text-slate-500';
    guidance.textContent =
      'Chỉ xác nhận khi bạn đã kiểm tra và nhận đủ số tiền trên. Lịch sử xác nhận sẽ được lưu lại.';
    content.append(amount, reference, guidance);
    try {
      const confirmed = await showConfirmAlert(undefined, undefined, {
        title: 'Xác nhận đã nhận lương?',
        icon: 'question',
        html: content,
        confirmButtonText: 'Xác nhận đã nhận đủ tiền',
        cancelButtonText: 'Hủy',
        confirmButtonColor: '#059669',
        cancelButtonColor: '#64748b',
        reverseButtons: true,
        focusCancel: true,
        showLoaderOnConfirm: true,
        allowOutsideClick: () => !Swal.isLoading(),
        allowEscapeKey: () => !Swal.isLoading(),
        customClass: {
          popup: 'font-sans rounded-2xl',
          confirmButton: 'rounded-lg',
          cancelButton: 'rounded-lg',
        },
        preConfirm: async () => {
          try {
            await api.post(`/staff/salary-payments/${payment.id}/receipt`, {
              status: 'CONFIRMED',
              note: '',
            });
            return true;
          } catch (failure) {
            Swal.showValidationMessage(
              failure.response?.data?.message || 'Không xác nhận được. Vui lòng thử lại.',
            );
            return false;
          }
        },
      });
      if (confirmed) {
        window.dispatchEvent(new Event('salary-receipt-changed'));
        try {
          await onSaved();
        } catch {
          await showErrorAlert(
            'Đã lưu xác nhận',
            'Chưa tải lại được phiếu lương. Vui lòng đóng và mở lại để xem trạng thái mới.',
          );
        }
      }
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  if (payment.receipt_status === 'CONFIRMED') return null;
  return (
    <div className="flex flex-wrap gap-2 pt-2">
      <Button type="button" disabled={busy} onClick={confirmReceived}>
        Xác nhận đã nhận
      </Button>
      {payment.receipt_status !== 'DISPUTED' && (
        <CrudFormDialog
          description="Chủ sân sẽ xem phản hồi này để cùng bạn đối chiếu khoản đã ghi nhận."
          title="Báo vấn đề nhận lương"
          triggerContent="Chưa nhận / Sai số tiền"
          busy={busy}
          error={error}
          onSubmit={(e) => respond(e, 'DISPUTED')}
        >
          <label className="block space-y-2">
            Mô tả vấn đề
            <textarea
              name="note"
              required
              maxLength={500}
              rows={4}
              className="block w-full rounded-lg border bg-background p-3"
              placeholder="Ví dụ: Chưa nhận được tiền, hoặc nhận thiếu so với khoản đã ghi…"
            />
          </label>
          <Button type="submit" variant="destructive" disabled={busy}>
            Gửi phản hồi cho chủ sân
          </Button>
        </CrudFormDialog>
      )}
    </div>
  );
}
export function PayrollDetails({ id, revision, label }) {
  return <PaymentDetails id={id} revision={revision} label={label} kind="payroll" />;
}
function PaymentDetails({ id, owner, revision, kind, label }) {
  const [open, setOpen] = useState(false),
    [data, setData] = useState(null),
    [qr, setQr] = useState(null),
    [qrFailed, setQrFailed] = useState(false),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false),
    [loading, setLoading] = useState(false);
  const sending = useRef(false);
  useEffect(() => {
    if (!open) return;
    const c = new AbortController();
    setLoading(true);
    setError('');
    api
      .get(
        kind === 'invoice'
          ? `/contracts/platform-invoices/${id}`
          : `/contracts/payroll/${id}/payments`,
        { signal: c.signal },
      )
      .then((r) => {
        if (!c.signal.aborted) setData(r.data);
      })
      .catch((e) => {
        if (!c.signal.aborted)
          setError(e.response?.data?.message || 'Không tải được chi tiết thanh toán.');
      })
      .finally(() => {
        if (!c.signal.aborted) setLoading(false);
      });
    return () => c.abort();
  }, [open, id, kind, revision]);
  async function refreshPayroll() {
    const response = await api.get(`/contracts/payroll/${id}/payments`);
    setData(response.data);
  }
  async function getQr() {
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    setError('');
    setQr(null);
    setQrFailed(false);
    try {
      setQr((await api.post(`/owner/platform-invoices/${id}/vietqr`)).data);
    } catch (e) {
      setError(
        e.response?.data?.message ||
          'Không tạo được QR. Vui lòng liên hệ Admin kiểm tra tài khoản nhận tiền.',
      );
    } finally {
      setBusy(false);
      sending.current = false;
    }
  }
  return (
    <>
      <Button size="sm" variant="outline" onClick={() => setOpen(true)}>
        {kind === 'invoice' ? 'Chi tiết hóa đơn' : 'Lịch sử trả lương'}
      </Button>
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="contract-detail-dialog max-h-[90dvh] overflow-y-auto sm:max-w-2xl">
          <DialogHeader>
            <DialogTitle>
              {kind === 'invoice'
                ? data?.plan_name || label
                  ? `Hóa đơn phí nền tảng · ${data?.plan_name || label}`
                  : 'Hóa đơn phí nền tảng'
                : label
                  ? `Phiếu lương · ${label}`
                  : 'Chi tiết phiếu lương'}
            </DialogTitle>
            <DialogDescription>
              {data
                ? `${kind === 'invoice' && data.owner_username ? 'Chủ sân: ' + data.owner_username + ' · ' : ''}${kind === 'invoice' ? 'Kỳ phí' : 'Kỳ lương'}: ${contractDate(data.period_start_at)} – ${contractDate(data.period_end_at)}`
                : 'Đang tải thông tin thanh toán…'}
            </DialogDescription>
          </DialogHeader>
          {error && <SweetNotice>{error}</SweetNotice>}
          {loading && <p role="status">Đang tải…</p>}
          {data && (
            <div className="space-y-4">
              <dl className="contract-detail-facts grid gap-3 rounded-xl border bg-muted/30 p-4 sm:grid-cols-2">
                <div>
                  Kỳ phí: {contractDate(data.period_start_at)} – {contractDate(data.period_end_at)}
                </div>
                <div>Hạn thanh toán: {contractDate(data.due_at)}</div>
                {kind === 'invoice' ? (
                  <>
                    <div className="contract-invoice-amount">
                      <span>Số tiền thanh toán</span>
                      <strong>{contractMoney(data.amount_due, data.currency)}</strong>
                    </div>
                    <div>
                      Mã chuyển khoản: <strong>{data.transfer_reference}</strong>
                    </div>
                    <div>
                      <StatusBadge tone={data.status === 'PAID' ? 'success' : 'warning'}>
                        {data.status === 'PAID' ? 'Đã thanh toán' : 'Chưa thanh toán'}
                      </StatusBadge>
                      {data.overdue && <StatusBadge tone="destructive">Quá hạn</StatusBadge>}
                    </div>
                  </>
                ) : (
                  <>
                    <div>Lương gộp: {contractMoney(data.gross_amount, data.currency)}</div>
                    <div>Điều chỉnh: {contractMoney(data.adjustment_amount, data.currency)}</div>
                    <div>
                      Thực nhận: <strong>{contractMoney(data.net_amount, data.currency)}</strong>
                    </div>
                    <div>
                      {"Owner ghi nhận trả: "}
                      <strong>{contractMoney(data.paid_amount, data.currency)}</strong>
                    </div>
                    <div>
                      {"Staff xác nhận đã nhận: "}
                      <strong className="text-emerald-700">
                        {contractMoney(data.confirmed_received_amount, data.currency)}
                      </strong>
                    </div>
                    <div>
                      {"Đang chờ xác nhận: "}
                      <strong>{contractMoney(data.pending_receipt_amount, data.currency)}</strong>
                    </div>
                    <div>
                      {"Có vấn đề: "}
                      <strong className="text-destructive">
                        {contractMoney(data.disputed_receipt_amount, data.currency)}
                      </strong>
                    </div>
                    <div className="font-bold">
                      Còn lại: {contractMoney(data.remaining_amount, data.currency)}
                    </div>
                    <PayrollState period={data} />
                  </>
                )}
              </dl>
              {kind === 'invoice' ? (
                <>
                  {data.verified_at && (
                    <p>
                      Đối soát lúc {contractDate(data.verified_at)} · {data.verified_by_username} ·
                      Mã giao dịch: {data.provider_ref}
                    </p>
                  )}
                  {owner && data.status === 'UNPAID' && (
                    <Button disabled={busy} onClick={getQr}>
                      {busy ? 'Đang tạo QR…' : 'Xem hướng dẫn chuyển khoản / VietQR'}
                    </Button>
                  )}
                  {qr && data.status === 'UNPAID' && (
                    <div className="grid items-center gap-4 rounded-xl border p-4 sm:grid-cols-2">
                      {qrFailed ? (
                        <div
                          role="alert"
                          className="space-y-3 rounded-xl border border-dashed p-5 text-center text-sm"
                        >
                          <p>
                            Không tải được ảnh VietQR. Vui lòng kiểm tra ngân hàng nhận tiền hoặc
                            thử tải lại.
                          </p>
                          <Button type="button" variant="outline" disabled={busy} onClick={getQr}>
                            Tải lại mã QR
                          </Button>
                        </div>
                      ) : (
                        <img
                          src={qr.qrUrl}
                          alt="VietQR thanh toán phí nền tảng"
                          className="mx-auto w-64 max-w-full rounded-lg"
                          onError={() => setQrFailed(true)}
                        />
                      )}
                      <div className="space-y-2 text-sm">
                        <p>
                          Ngân hàng: <strong>{bankName(qr.bankBin)}</strong>
                        </p>
                        <p>
                          Số tài khoản: <strong>{qr.accountNumber}</strong>
                        </p>
                        <p>
                          Chủ tài khoản: <strong>{qr.accountHolder}</strong>
                        </p>
                        <div className="contract-qr-amount">
                          <span>Số tiền cần chuyển</span>
                          <strong>{contractMoney(qr.amount)}</strong>
                        </div>
                        <p>
                          Nội dung: <strong>{qr.transferContent}</strong>
                        </p>
                        <p className="text-muted-foreground">
                          Chuyển đúng số tiền và nội dung. Admin xác nhận sau khi nhận được giao
                          dịch ngân hàng; mở QR không đánh dấu đã thanh toán.
                        </p>
                      </div>
                    </div>
                  )}
                </>
              ) : (
                <>
                  {data.receiving_account?.account_number && (
                    <p className="rounded-lg border p-3 text-sm">
                      Tài khoản nhân viên: {data.receiving_account.account_holder}{" · "}
                      {bankName(data.receiving_account.bank_bin)}{" · "}
                      {data.receiving_account.account_number}
                    </p>
                  )}
                  <h3 className="font-semibold">Các lần thanh toán & xác nhận nhận tiền</h3>
                  <p className="text-xs text-muted-foreground">
                    Số tiền Owner ghi nhận trả và số tiền Staff xác nhận nhận được theo dõi riêng.
                    Báo vấn đề không xóa giao dịch chuyển tiền.
                  </p>
                  {!data.payments.length ? (
                    <p className="text-sm text-muted-foreground">
                      Chưa có khoản thanh toán được ghi nhận.
                    </p>
                  ) : (
                    <div className="divide-y rounded-xl border">
                      {data.payments.map((p) => (
                        <div key={p.id} className="space-y-1 p-3 text-sm">
                          <p className="font-semibold">{contractMoney(p.amount, data.currency)}</p>
                          <p>
                            {contractDate(p.verified_at)} · {p.verified_by_username}
                          </p>
                          <p className="break-all text-muted-foreground">
                            Mã đối soát: {p.external_ref}
                          </p>
                          <SalaryReceiptBadge status={p.receipt_status} />
                          {p.receipt_events?.length > 0 && (
                            <ol
                              aria-label="Lịch sử phản hồi nhận tiền"
                              className="mt-2 space-y-2 rounded-lg bg-muted/40 p-3"
                            >
                              {p.receipt_events.map((e) => (
                                <li key={e.id}>
                                  <span className="font-medium">
                                    {e.status === 'CONFIRMED'
                                      ? 'Đã xác nhận nhận đủ'
                                      : 'Đã báo vấn đề'}
                                  </span>{" · "}{e.staff_username} · {contractDate(e.occurred_at)}
                                  {e.note && (
                                    <p className="whitespace-pre-wrap break-words text-muted-foreground">
                                      {e.note}
                                    </p>
                                  )}
                                </li>
                              ))}
                            </ol>
                          )}
                          {data.can_acknowledge && (
                            <SalaryReceiptActions
                              payment={p}
                              currency={data.currency}
                              onSaved={refreshPayroll}
                            />
                          )}
                        </div>
                      ))}
                    </div>
                  )}
                </>
              )}
            </div>
          )}
        </DialogContent>
      </Dialog>
    </>
  );
}
