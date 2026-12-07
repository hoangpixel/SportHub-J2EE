import { useEffect, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { BookingPanel, BookingCard } from '@/user/components/booking-ui';
import { userPaymentApi } from '@/services/userPaymentService';
import {
  mapPaymentPage,
  paymentState,
  paymentMethods,
  paymentMoney,
  paymentTimestamp,
  paymentError,
  paymentSessionToken,
  subscribePaymentSession,
} from '@/services/adminPaymentService';
function PaymentHistory({ token }) {
  const [page, setPage] = useState(0),
    [revision, setRevision] = useState(0),
    [state, setState] = useState({ loading: true });
  useEffect(() => {
    let active = true;
    setState({ loading: true });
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
  return (
    <BookingPanel title="Lịch sử thanh toán của tôi">
      <p className="text-sm text-muted-foreground">
        Giao dịch và khoản hoàn đã lưu của tài khoản hiện tại. Nhãn MOCK là mô phỏng, không chuyển
        tiền thật.
      </p>
      <Button variant="outline" disabled={state.loading} onClick={() => setRevision((v) => v + 1)}>
        Tải lại thanh toán
      </Button>
      {state.loading ? (
        <p role="status">Đang tải lịch sử thanh toán...</p>
      ) : state.error ? (
        <>
          <p role="alert" className="text-destructive">
            {paymentError(state.error)}
          </p>
          {state.error.response?.status === 401 && <Link to="/login">Đăng nhập lại</Link>}
        </>
      ) : !state.result.content.length ? (
        <p>Chưa có giao dịch thanh toán.</p>
      ) : (
        state.result.rows.map((p) => (
          <BookingCard key={p.id}>
            <h2 className="font-bold">
              Payment #{p.id}{" · "}
              {p.bookingGroupId ? 'Nhóm #' + p.bookingGroupId : 'Booking #' + p.bookingId}
            </h2>
            <p>
              {paymentState(p.status).label} · {p.status}
            </p>
            <p>
              {paymentMethods[p.method] || p.method}{" · "}
              {p.mock ? 'MOCK' : 'Không có nhãn MOCK từ API'}
            </p>
            <p className="break-all text-sm">{p.transactionCode || '—'}</p>
            <p>
              Tiền gốc: {paymentMoney(p.amount)} · Đã hoàn: {paymentMoney(p.refunded)}{" · Ròng: "}
              {paymentMoney(p.net)}
            </p>
            <p className="text-sm">Thanh toán lúc {paymentTimestamp(p.paidAt)} (giờ Việt Nam)</p>
            {p.refundedAt && (
              <p className="break-all text-sm">
                Hoàn lúc {paymentTimestamp(p.refundedAt)} · Mã đối soát {p.refundTransactionCode}
              </p>
            )}
            <Link
              to={
                '/payment?' +
                (p.bookingGroupId
                  ? 'bookingGroupId=' + p.bookingGroupId
                  : 'bookingId=' + p.bookingId)
              }
              className="text-primary"
            >
              {p.bookingGroupId ? 'Xem lịch đặt cố định' : 'Xem booking ' + p.bookingId}
            </Link>
          </BookingCard>
        ))
      )}
      <div className="flex flex-wrap items-center gap-3">
        <Button
          variant="outline"
          disabled={state.loading || page === 0}
          onClick={() => setPage(page - 1)}
        >
          Trang trước
        </Button>
        <span>
          Trang {page + 1}/{Math.max(state.result?.totalPages || 0, 1)}{" · "}
          {state.result?.totalElements ?? '—'} giao dịch
        </span>
        <Button
          variant="outline"
          disabled={state.loading || !state.result || state.result.last}
          onClick={() => setPage(page + 1)}
        >
          Trang sau
        </Button>
      </div>
      <Link to="/my-bookings" className="text-primary">
        Lịch đặt của tôi
      </Link>
    </BookingPanel>
  );
}
export default function UserPaymentHistoryPage() {
  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  return <PaymentHistory key={token} token={token} />;
}
