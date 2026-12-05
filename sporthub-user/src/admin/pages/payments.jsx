import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useState, useSyncExternalStore } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { Banknote, RotateCcw, Search, Wallet, Receipt } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet';
import { PageHeader, StatCard, StatusBadge } from '@/components/shared';
import {
  adminPaymentApi,
  mapPaymentPage,
  paymentAccess,
  paymentError,
  paymentMethods,
  paymentMoney,
  paymentState,
  paymentStates,
  paymentTimestamp,
  paymentTotals,
  paymentSessionToken,
  subscribePaymentSession,
} from '@/services/adminPaymentService';

function PaymentBadge({ status }) {
  const meta = paymentState(status);
  return (
    <StatusBadge tone={meta.tone}>
      {meta.label} · {status}
    </StatusBadge>
  );
}

function PaymentDetail({ payment, onClose }) {
  const fields = [
    ['Payment ID', '#' + payment.id],
    [
      payment.bookingGroupId ? 'Nhóm đặt sân' : 'Booking ID',
      '#' + (payment.bookingGroupId ?? payment.bookingId),
    ],
    ['Phương thức', (paymentMethods[payment.method] || payment.method) + ' · ' + payment.method],
    ['Mã giao dịch', payment.transactionCode || '—'],
    ['Thời điểm thanh toán', paymentTimestamp(payment.paidAt)],
    ['Số tiền giao dịch gốc', paymentMoney(payment.amount)],
    ['Đã hoàn', paymentMoney(payment.refunded)],
    ['Giá trị ròng', paymentMoney(payment.net)],
    ['Thời điểm hoàn', paymentTimestamp(payment.refundedAt)],
    ['Mã hoàn tiền', payment.refundTransactionCode || '—'],
    ['Mã đơn payOS', payment.orderCode || '—'],
    ['Tiền đã nhận qua webhook', payment.received == null ? '—' : paymentMoney(payment.received)],
    [
      'Yêu cầu hoàn chờ xử lý',
      payment.refundRequested == null ? '—' : paymentMoney(payment.refundRequested),
    ],
    ['Đối soát', payment.reconciliationReason || 'Không có cảnh báo'],
  ];
  return (
    <Sheet
      open
      onOpenChange={(open) => {
        if (!open) onClose();
      }}
    >
      <SheetContent className="flex flex-col overflow-y-auto data-[side=right]:w-full sm:max-w-md">
        <SheetHeader>
          <SheetTitle>Chi tiết thanh toán #{payment.id}</SheetTitle>
          <SheetDescription>
            Dữ liệu từ danh sách vừa tải · giờ Asia/Ho_Chi_Minh (UTC+07)
          </SheetDescription>
        </SheetHeader>
        <div className="min-w-0 space-y-5 px-4 pb-6">
          <PaymentBadge status={payment.status} />
          <p className="text-sm">
            {payment.mock
              ? 'Giao dịch MOCK · mô phỏng, không phải chuyển tiền thật.'
              : 'Giao dịch không được API đánh dấu MOCK.'}
          </p>
          <dl className="divide-y rounded-lg border px-3">
            {fields.map(([label, value]) => (
              <div key={label} className="space-y-1 py-2.5">
                <dt className="text-xs text-muted-foreground">{label}</dt>
                <dd className="break-all font-mono text-sm">{value}</dd>
              </div>
            ))}
          </dl>
          <p className="text-xs text-muted-foreground">
            Tiền ròng = tiền gốc − tiền đã hoàn. Với PENDING/FAILED, giá trị giao dịch không được
            tính là tiền đã thu.
          </p>
          <p className="text-xs text-muted-foreground">
            API chưa cung cấp User ID, thông tin khách, tên sân hoặc chi tiết booking trong dữ liệu
            thanh toán. Chưa có API chi tiết giao dịch riêng; dùng “Tải lại dữ liệu” để lấy trạng
            thái mới.
          </p>
          <p className="text-sm text-muted-foreground">
            Khoản hoàn phát sinh từ hủy Booking và được hiển thị theo kết quả đã lưu. Trang này chỉ
            xem, không hoàn tiền hoặc xác nhận thủ công.
          </p>
        </div>
      </SheetContent>
    </Sheet>
  );
}

function PaymentManagement({ token }) {
  const location = useLocation();
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true });
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('all');
  const [selected, setSelected] = useState(null);
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    setSelected(null);
    async function load() {
      try {
        const access = paymentAccess(await adminPaymentApi.profile(token));
        if (!active || token !== paymentSessionToken()) return;
        if (!access.scope) {
          setState({ access });
          return;
        }
        const result = mapPaymentPage(await adminPaymentApi.list(access.scope, page, token));
        if (active && token === paymentSessionToken()) setState({ access, result });
      } catch (error) {
        if (active && token === paymentSessionToken()) setState({ error });
      }
    }
    load();
    return () => {
      active = false;
    };
  }, [page, revision, token]);
  const rows = state.result?.rows || [];
  const totals = paymentTotals(rows);
  const normalized = query.trim().toLocaleLowerCase('vi-VN');
  const visible = rows.filter(
    (payment) =>
      (filter === 'all' || payment.status === filter) &&
      [
        payment.id,
        payment.bookingId,
        payment.bookingGroupId,
        payment.transactionCode,
        payment.refundTransactionCode,
        payment.method,
      ].some((value) =>
        String(value ?? '')
          .toLocaleLowerCase('vi-VN')
          .includes(normalized),
      ),
  );
  const selection = rows.find((payment) => payment.id === selected);
  const refresh = () => {
    setSelected(null);
    setState({ loading: true });
    setRevision((value) => value + 1);
  };
  const changePage = (value) => {
    setSelected(null);
    setState({ loading: true });
    setPage(value);
  };
  return (
    <>
      <PageHeader
        title="Thanh toán"
        description="Giao dịch payOS và doanh thu theo phạm vi được cấp quyền"
      >
        <Button variant="outline" className="bg-card" disabled={state.loading} onClick={refresh}>
          Tải lại dữ liệu
        </Button>
      </PageHeader>
      {state.access?.unsupported ? (
        <p role="status" className="rounded-lg border bg-card p-5">
          Thanh toán cho Staff chưa được hỗ trợ: backend chưa có API theo phạm vi nhân viên. Không
          thể xem danh sách Owner/Admin.
        </p>
      ) : state.access?.denied ? (
        <p role="alert" className="text-sm text-destructive">
          Tài khoản chưa có vai trò và quyền VIEW_PAYMENTS phù hợp.
        </p>
      ) : (
        <>
          <section
            className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4"
            aria-label="Tổng tiền trang hiện tại"
          >
            <StatCard
              label="Tiền đã thu gốc"
              value={state.result ? paymentMoney(totals.amount) : '—'}
              hint="Chỉ giao dịch đã thu, trong trang này"
              icon={Wallet}
            />
            <StatCard
              label="Giao dịch đã thu"
              value={state.result ? String(totals.count) : '—'}
              hint="Gồm đã hoàn toàn phần/một phần"
              icon={Banknote}
            />
            <StatCard
              label="Tiền đã hoàn"
              value={state.result ? paymentMoney(totals.refunded) : '—'}
              hint="Trong trang dữ liệu hiện tại"
              icon={RotateCcw}
            />
            <StatCard
              label="Tiền ròng"
              value={state.result ? paymentMoney(totals.net) : '—'}
              hint="Tiền đã thu gốc trừ tiền hoàn, trong trang"
              icon={Receipt}
            />
          </section>
          {state.error && (
            <div className="space-y-2">
              <p role="alert" className="text-sm text-destructive">
                {paymentError(state.error)}
              </p>
              {state.error.response?.status === 401 && (
                <Link to="/login" state={{ from: location }} className="text-sm text-primary">
                  Đăng nhập lại
                </Link>
              )}
            </div>
          )}
          <section className="min-w-0">
            <Card className="min-w-0">
              <CardHeader>
                <CardTitle>Danh sách giao dịch</CardTitle>
                <CardDescription>
                  {state.access?.scope === 'owner'
                    ? 'Booking có tất cả sân thuộc bạn'
                    : 'Giao dịch trong phạm vi API quản trị'}{" · dữ liệu chỉ đọc"}
                </CardDescription>
                <div className="flex min-w-0 flex-wrap gap-2 pt-2">
                  <div className="relative min-w-0 flex-1">
                    <Search className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
                    <Input
                      aria-label="Tìm giao dịch"
                      placeholder="ID, booking, mã giao dịch/hoàn..."
                      value={query}
                      onChange={(event) => setQuery(event.target.value)}
                      className="min-w-0 pl-8"
                    />
                  </div>
                  <NativeSearchableSelect
                    aria-label="Lọc trạng thái thanh toán"
                    value={filter}
                    onChange={(event) => setFilter(event.target.value)}
                    className="h-9 max-w-full rounded-md border bg-background px-2 text-sm"
                  >
                    <option value="all">Tất cả trạng thái</option>
                    {Object.entries(paymentStates).map(([value, meta]) => (
                      <option key={value} value={value}>
                        {meta.label}
                      </option>
                    ))}
                  </NativeSearchableSelect>
                </div>
                <p className="text-xs text-muted-foreground">
                  Tìm kiếm, bộ lọc và tổng tiền áp dụng cho trang đang xem.
                </p>
              </CardHeader>
              <CardContent className="min-w-0 p-0">
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead className="pl-4">Mã GD</TableHead>
                      <TableHead>Booking ID</TableHead>
                      <TableHead>Phương thức</TableHead>
                      <TableHead className="text-right">Tiền gốc</TableHead>
                      <TableHead className="text-right">Đã hoàn</TableHead>
                      <TableHead className="text-right">Tiền ròng</TableHead>
                      <TableHead>Trạng thái</TableHead>
                      <TableHead className="pr-4 text-right">Thanh toán lúc</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {state.loading ? (
                      <TableRow>
                        <TableCell colSpan={8} className="p-8 text-center">
                          <p role="status">Đang tải thanh toán...</p>
                        </TableCell>
                      </TableRow>
                    ) : state.error ? (
                      <TableRow>
                        <TableCell colSpan={8} className="p-8 text-center">
                          Không tải được thanh toán. Dùng “Tải lại dữ liệu” để thử lại.
                        </TableCell>
                      </TableRow>
                    ) : (
                      visible.map((payment) => (
                        <TableRow
                          key={payment.id}
                          className="cursor-pointer"
                          onClick={() => setSelected(payment.id)}
                        >
                          <TableCell className="pl-4 font-mono">
                            <button
                              className="font-semibold hover:underline"
                              aria-label={'Xem thanh toán ' + payment.id}
                              onClick={(event) => {
                                event.stopPropagation();
                                setSelected(payment.id);
                              }}
                            >
                              #{payment.id}
                            </button>
                            <p
                              className="max-w-44 truncate text-[11px] text-muted-foreground"
                              title={payment.transactionCode}
                            >
                              {payment.transactionCode || '—'}
                            </p>
                            {payment.mock && (
                              <span className="text-[10px] text-muted-foreground">MOCK</span>
                            )}
                          </TableCell>
                          <TableCell className="font-mono">
                            {payment.bookingGroupId
                              ? 'Nhóm #' + payment.bookingGroupId
                              : '#' + payment.bookingId}
                          </TableCell>
                          <TableCell>{paymentMethods[payment.method] || payment.method}</TableCell>
                          <TableCell className="text-right font-mono">
                            {paymentMoney(payment.amount)}
                          </TableCell>
                          <TableCell className="text-right font-mono">
                            {paymentMoney(payment.refunded)}
                          </TableCell>
                          <TableCell className="text-right font-mono font-semibold">
                            {paymentMoney(payment.net)}
                          </TableCell>
                          <TableCell>
                            <PaymentBadge status={payment.status} />
                          </TableCell>
                          <TableCell className="pr-4 text-right font-mono text-xs text-muted-foreground">
                            {paymentTimestamp(payment.paidAt)}
                          </TableCell>
                        </TableRow>
                      ))
                    )}
                    {!state.loading && !state.error && visible.length === 0 && (
                      <TableRow>
                        <TableCell colSpan={8} className="p-8 text-center text-muted-foreground">
                          {rows.length
                            ? 'Không có giao dịch phù hợp trong trang này.'
                            : 'Chưa có thanh toán trong trang/phạm vi này.'}
                        </TableCell>
                      </TableRow>
                    )}
                  </TableBody>
                </Table>
              </CardContent>
            </Card>
          </section>
          <div className="flex flex-wrap items-center gap-3 text-sm">
            <Button
              variant="outline"
              disabled={state.loading || page === 0}
              onClick={() => changePage(page - 1)}
            >
              Trang trước
            </Button>
            <span>
              Trang {page + 1}/{Math.max(state.result?.totalPages || 0, 1)}{" · "}
              {state.result
                ? state.result.totalElements + ' giao dịch trong phạm vi'
                : 'Chưa có dữ liệu tổng'}
            </span>
            <Button
              variant="outline"
              disabled={
                state.loading ||
                !state.result ||
                state.result.last ||
                page + 1 >= state.result.totalPages
              }
              onClick={() => changePage(page + 1)}
            >
              Trang sau
            </Button>
          </div>
          {selection && <PaymentDetail payment={selection} onClose={() => setSelected(null)} />}
        </>
      )}
    </>
  );
}

export default function PaymentsPage() {
  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  return <PaymentManagement key={token} token={token} />;
}
