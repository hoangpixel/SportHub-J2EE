import { useEffect, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import {
  ArrowDownToLine, ArrowLeft, ArrowRight, Banknote, CreditCard, Landmark,
  ReceiptText, RefreshCw, Wallet,
} from 'lucide-react';
import { StatusBadge } from '@/components/shared';
import { RefundDate } from '@/components/booking-refund-details';
import { Button, buttonVariants } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { BookingError } from '@/user/components/booking-ui';
import { bookingRefundApi } from '@/services/bookingRefundService';
import { userPaymentApi } from '@/services/userPaymentService';
import {
  mapPaymentPage, paymentState, paymentMethods, paymentMoney, paymentTotals,
  paymentError, paymentSessionToken, subscribePaymentSession,
} from '@/services/adminPaymentService';

const filters = [
  { id: 'all', label: 'Tất cả' },
  { id: 'paid', label: 'Đã thanh toán', statuses: ['COMPLETED'] },
  { id: 'refunded', label: 'Đã hoàn tiền', statuses: ['REFUNDED', 'PARTIALLY_REFUNDED'] },
];
const methodIcons = { CASH: Banknote, BANK_TRANSFER: Landmark, MOMO: Wallet, VNPAY: CreditCard };
const moneyLabels = [
  ['amount', 'Tổng thanh toán', CreditCard],
  ['refunded', 'Đã hoàn tiền', ArrowDownToLine],
  ['net', 'Chi tiêu thực tế', Wallet],
];

function RefundReceipt({ bookingId, paymentId }) {
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const download = async () => {
    setBusy(true);
    setMessage('');
    try {
      const refund = await bookingRefundApi.get(bookingId);
      if (refund.paymentId === paymentId && refund.hasBill) await bookingRefundApi.saveBill(bookingId);
      else setMessage('Khoản hoàn này chưa có chứng từ để tải.');
    } catch (error) {
      setMessage(error.response?.status === 404
        ? 'Khoản hoàn này chưa có chứng từ để tải.'
        : 'Chưa thể tải chứng từ. Vui lòng thử lại.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-1">
      <Button type="button" variant="ghost" size="sm" onClick={download} disabled={busy}>
        <ArrowDownToLine /> {busy ? 'Đang kiểm tra chứng từ…' : 'Tải chứng từ hoàn tiền'}
      </Button>
      {message && <p role="status" className="text-xs text-muted-foreground">{message}</p>}
    </div>
  );
}

function PaymentCard({ payment }) {
  const { id, bookingId, bookingGroupId, method, status, mock, paidAt, refundedAt,
    transactionCode, refundTransactionCode, refunded, net, amount } = payment;
  const Icon = methodIcons[method] || CreditCard;
  const meta = paymentState(status);
  const settled = ['COMPLETED', 'PARTIALLY_REFUNDED', 'REFUNDED'].includes(status);
  const detail = bookingGroupId ? '/payment?bookingGroupId=' + bookingGroupId : '/payment?bookingId=' + bookingId;

  return (
    <Card role="listitem" aria-label={'Giao dịch #' + id}>
      <CardContent className="space-y-3.5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="flex min-w-0 items-start gap-3">
            <span className="grid size-10 shrink-0 place-items-center rounded-lg bg-muted text-muted-foreground">
              <Icon aria-hidden="true" className="size-5" />
            </span>
            <div>
              <h3 className="font-semibold leading-tight">
                {bookingGroupId ? 'Thanh toán lịch đặt cố định' : 'Thanh toán đặt sân'}
              </h3>
              <p className="mt-1 text-xs text-muted-foreground">
                {bookingGroupId ? 'Lịch cố định #' + bookingGroupId : 'Lượt đặt #' + bookingId}
                {' · Giao dịch #'}{id}
              </p>
            </div>
          </div>
          <div className="flex flex-wrap gap-1.5">
            <StatusBadge tone={status === 'PENDING' ? 'warning' : meta.tone}>
              {meta.label === status ? 'Trạng thái chưa xác định' : meta.label}
            </StatusBadge>
            {mock && <StatusBadge tone="warning" dot={false}>Mô phỏng</StatusBadge>}
          </div>
        </div>
        <dl className="grid grid-cols-3 gap-2 rounded-lg bg-muted/50 p-3 sm:gap-4">
          {[
            [settled ? 'Đã thanh toán' : 'Số tiền giao dịch', amount],
            ['Đã hoàn tiền', settled ? refunded : null],
            ['Chi phí thực tế', settled ? net : null],
          ].map(([label, value]) => (
            <div key={label} className="min-w-0">
              <dt className="text-xs text-muted-foreground">{label}</dt>
              <dd className="mt-1 font-semibold tabular-nums [overflow-wrap:anywhere] sm:text-base">
                {value == null ? '—' : paymentMoney(value)}
              </dd>
            </div>
          ))}
        </dl>
        <dl className="grid grid-cols-2 gap-x-3 gap-y-3 sm:grid-cols-3">
          <div>
            <dt className="text-xs text-muted-foreground">Phương thức</dt>
            <dd className="mt-1 font-medium">{paymentMethods[method] || 'Chưa xác định'}</dd>
          </div>
          <RefundDate label="Thời gian thanh toán" value={paidAt} />
          <RefundDate label="Thời gian hoàn tiền" value={refundedAt} />
          {transactionCode && <div className="min-w-0">
            <dt className="text-xs text-muted-foreground">Mã giao dịch</dt>
            <dd className="mt-1 font-mono text-xs [overflow-wrap:anywhere]">{transactionCode}</dd>
          </div>}
          {refundTransactionCode && <div className="min-w-0">
            <dt className="text-xs text-muted-foreground">Mã đối soát hoàn tiền</dt>
            <dd className="mt-1 font-mono text-xs [overflow-wrap:anywhere]">{refundTransactionCode}</dd>
          </div>}
        </dl>
        <div className="flex flex-wrap items-start gap-2 border-t pt-3">
          <Link to={detail} className={buttonVariants({ variant: 'outline', size: 'sm' })}>
            {bookingGroupId ? 'Xem lịch đặt cố định' : 'Xem chi tiết lượt đặt'} <ArrowRight />
          </Link>
          {bookingId && refunded > 0 && settled && <RefundReceipt bookingId={bookingId} paymentId={id} />}
        </div>
      </CardContent>
    </Card>
  );
}

function PaymentHistory({ token }) {
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [filter, setFilter] = useState('all');
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    let active = true;
    userPaymentApi
      .mine(page, token)
      .then((data) => {
        const result = mapPaymentPage(data);
        if (active && token === paymentSessionToken()) setState({ result });
      })
      .catch((error) => {
        if (active && token === paymentSessionToken()) setState({ error });
      });
    return () => {
      active = false;
    };
  }, [page, revision, token]);

  const reload = () => {
    setState({ loading: true });
    setRevision((value) => value + 1);
  };
  const changePage = (number) => {
    setState({ loading: true });
    setPage(number);
  };
  const { result, loading, error } = state;
  const statuses = filters.find(({ id }) => id === filter)?.statuses;
  const rows = result?.rows ?? [];
  const visible = statuses ? rows.filter(({ status }) => statuses.includes(status)) : rows;
  const totals = paymentTotals(rows.filter(({ mock }) => !mock));

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-7 sm:px-6 sm:py-9">
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="space-y-1.5">
          <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">Lịch sử thanh toán của tôi</h1>
          <p className="text-sm text-muted-foreground">Theo dõi các khoản thanh toán và hoàn tiền cho lượt đặt sân của bạn.</p>
        </div>
        <Button type="button" variant="outline" disabled={loading} onClick={reload}>
          <RefreshCw className={loading ? 'animate-spin' : undefined} /> Tải lại dữ liệu
        </Button>
      </header>

      {!!rows.length && (
        <section className="space-y-3" aria-labelledby="payment-summary">
          <div>
            <h2 id="payment-summary" className="text-base font-semibold">Tổng quan trang {page + 1}</h2>
            <p className="mt-1 text-xs text-muted-foreground">Chỉ tính giao dịch đã thanh toán trên trang này. Các giao dịch mô phỏng được loại khỏi tổng.</p>
          </div>
          <dl className="grid grid-cols-1 gap-2 sm:grid-cols-3 sm:gap-3">
            {moneyLabels.map(([key, label, Icon]) => (
              <Card key={key} size="sm">
                <CardContent className="flex items-center gap-3">
                  <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-primary/15">
                    <Icon aria-hidden="true" className="size-4" />
                  </span>
                  <div className="min-w-0">
                    <dt className="text-xs text-muted-foreground">{label}</dt>
                    <dd className="font-semibold tracking-tight tabular-nums [overflow-wrap:anywhere] sm:text-xl">{paymentMoney(totals[key])}</dd>
                  </div>
                </CardContent>
              </Card>
            ))}
          </dl>
        </section>
      )}

      <section className="space-y-3" aria-labelledby="payment-transactions" aria-busy={!!loading}>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 id="payment-transactions" className="text-base font-semibold">Giao dịch</h2>
          {!!rows.length && (
            <div role="group" aria-label="Lọc giao dịch trên trang" className="flex flex-wrap gap-1 rounded-lg bg-muted p-1">
              {filters.map(({ id, label }) => (
                <Button key={id} type="button" size="sm" variant={id === filter ? 'outline' : 'ghost'}
                  aria-pressed={id === filter} onClick={() => setFilter(id)}>
                  {label}
                </Button>
              ))}
            </div>
          )}
        </div>
        {loading ? (
          <Card><CardContent><p role="status" className="text-muted-foreground">Đang tải lịch sử thanh toán…</p></CardContent></Card>
        ) : error ? (
          <div className="space-y-2">
            <BookingError message={error.response || error.isAxiosError ? paymentError(error) : 'Chưa thể hiển thị lịch sử thanh toán. Vui lòng thử lại.'} />
            {error.response?.status === 401 && (
              <Link to="/login" className={buttonVariants({ variant: 'outline' })}>Đăng nhập lại</Link>
            )}
          </div>
        ) : !visible.length ? (
          <Card>
            <CardContent className="flex items-center gap-3 text-muted-foreground">
              <ReceiptText aria-hidden="true" className="size-5 shrink-0" />
              <p>{rows.length ? 'Trang này không có giao dịch phù hợp với bộ lọc.' : 'Chưa có giao dịch thanh toán.'}</p>
            </CardContent>
          </Card>
        ) : (
          <div role="list" className="space-y-3">
            {visible.map((payment) => <PaymentCard key={payment.id} payment={payment} />)}
          </div>
        )}
      </section>

      <footer className="flex flex-wrap items-center justify-between gap-3">
        <Link to="/my-bookings" className={buttonVariants({ variant: 'ghost', size: 'sm' })}>
          <ArrowLeft /> Lịch đặt của tôi
        </Link>
        {(result?.totalPages > 1 || (error && page > 0)) && (
          <nav aria-label="Phân trang giao dịch" className="flex flex-wrap items-center gap-2">
            <Button variant="outline" size="sm" disabled={page === 0} onClick={() => changePage(page - 1)}>Trang trước</Button>
            <span className="text-sm text-muted-foreground">
              Trang {page + 1}{result && `/${result.totalPages} · ${result.totalElements} giao dịch`}
            </span>
            <Button variant="outline" size="sm" disabled={!result || result.last} onClick={() => changePage(page + 1)}>Trang sau</Button>
          </nav>
        )}
      </footer>
    </div>
  );
}

export default function UserPaymentHistoryPage() {
  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  return <PaymentHistory key={token} token={token} />;
}
