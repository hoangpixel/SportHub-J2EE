import './admin-modules.css';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { Banknote, ChevronDown, FileText, RotateCcw, Search, Wallet, Receipt } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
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
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { PageHeader, StatCard, StatusBadge } from '@/components/shared';
import { refundTimestamp } from '@/components/booking-refund-details';
import { AdminBookingRefund } from '@/admin/components/booking-refund-panel';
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
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

const settledPaymentStatuses = new Set(['COMPLETED', 'PARTIALLY_REFUNDED', 'REFUNDED']);

function TransactionOverview({ payment }) {
  const settled = settledPaymentStatuses.has(payment.status);
  const fields = [
    ['Phương thức', paymentMethods[payment.method] || payment.method],
    ['Thanh toán lúc', paymentTimestamp(payment.paidAt)],
    ['Mã giao dịch', payment.transactionCode],
    ['Hoàn tiền lúc', payment.refundedAt && refundTimestamp(payment.refundedAt)],
    ['Mã đối soát hoàn tiền', payment.refundTransactionCode],
  ];
  const reconciliation = [
    ['Mã đơn payOS', payment.orderCode],
    ['Tiền nhận qua payOS', payment.received == null ? null : paymentMoney(payment.received)],
    ['Số tiền yêu cầu hoàn', payment.refundRequested == null ? null : paymentMoney(payment.refundRequested)],
    ['Trạng thái đối soát', payment.reconciliationReason],
  ].filter(([, value]) => value != null && value !== '');
  return (
    <div className="space-y-5">
      <section className="space-y-4 rounded-xl border bg-muted/45 p-4">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h3 className="text-xs font-medium text-muted-foreground">Số tiền giao dịch</h3>
            <p className="mt-1 text-2xl font-semibold tracking-tight tabular-nums">{paymentMoney(payment.amount)}</p>
          </div>
          <div className="flex flex-wrap gap-2">
            <PaymentBadge status={payment.status} />
            {payment.mock && <StatusBadge tone="neutral" dot={false}>Mô phỏng</StatusBadge>}
          </div>
        </div>
        {settled && (
          <dl className="grid grid-cols-2 gap-3 border-t pt-3">
            <div>
              <dt className="text-xs text-muted-foreground">Đã hoàn</dt>
              <dd className="mt-1 font-medium tabular-nums">{paymentMoney(payment.refunded)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Thực thu sau hoàn</dt>
              <dd className="mt-1 font-medium tabular-nums">{paymentMoney(payment.net)}</dd>
            </div>
          </dl>
        )}
      </section>
      <section className="space-y-3">
        <h3 className="flex items-center gap-2 font-semibold"><FileText size={16} /> Thông tin giao dịch</h3>
        <dl className="grid grid-cols-2 gap-4 rounded-xl border p-4">
          {fields.filter(([, value]) => value).map(([label, value]) => (
            <div key={label} className="min-w-0">
              <dt className="text-xs text-muted-foreground">{label}</dt>
              <dd className="mt-1 font-medium [overflow-wrap:anywhere]">{value}</dd>
            </div>
          ))}
        </dl>
      </section>
      {reconciliation.length > 0 && (
        <details className="group rounded-xl border">
          <summary className="flex cursor-pointer list-none items-center justify-between gap-3 px-4 py-3 font-medium">
            Thông tin đối soát
            <ChevronDown size={16} className="text-muted-foreground transition-transform group-open:rotate-180" />
          </summary>
          <dl className="grid grid-cols-2 gap-4 border-t p-4">
            {reconciliation.map(([label, value]) => (
              <div key={label} className="min-w-0">
                <dt className="text-xs text-muted-foreground">{label}</dt>
                <dd className="mt-1 font-medium [overflow-wrap:anywhere]">{value}</dd>
              </div>
            ))}
          </dl>
        </details>
      )}
    </div>
  );
}

function PaymentDetail({ payment, canRefund, startInRefundQueue, finalFocus, onConfirmed, onClose }) {
  const showRefund = Boolean(canRefund && payment.bookingId && payment.refundRequested > 0);
  const [tab, setTab] = useState(showRefund && startInRefundQueue ? 'refund' : 'transaction');
  const [busy, setBusy] = useState(false);
  const target = payment.bookingGroupId ? 'Lịch đặt cố định #' + payment.bookingGroupId
    : 'Lượt đặt sân #' + payment.bookingId;
  const overview = <TransactionOverview payment={payment} />;
  return (
    <Sheet
      open
      onOpenChange={(open, details) => {
        if (open) return;
        if (busy) details?.cancel?.();
        else onClose();
      }}
    >
      <SheetContent
        scrollBody={false}
        showCloseButton={!busy}
        finalFocus={finalFocus}
        className="min-h-0 gap-0 data-[side=right]:w-full data-[side=right]:sm:max-w-[36rem]"
      >
        <SheetHeader className="border-b px-4 py-4 pr-14 sm:px-5">
          <SheetTitle className="text-lg font-semibold">Chi tiết thanh toán #{payment.id}</SheetTitle>
          <SheetDescription>{target}</SheetDescription>
        </SheetHeader>
        {showRefund ? (
          <Tabs
            value={tab}
            onValueChange={setTab}
            className="min-h-0 min-w-0 flex-1 gap-0"
          >
            <div className="shrink-0 border-b px-4 py-2.5 sm:px-5">
              <TabsList aria-label="Chi tiết thanh toán" className="h-9 gap-1">
                <TabsTrigger value="transaction" disabled={busy} className="px-3">Giao dịch</TabsTrigger>
                <TabsTrigger value="refund" disabled={busy} className="gap-1.5 px-3">
                  <Receipt aria-hidden="true" className="size-3.5" /> Hoàn tiền
                </TabsTrigger>
              </TabsList>
            </div>
            <TabsContent value="transaction" className="min-h-0 overflow-y-auto px-4 py-4 sm:px-5">
              {overview}
            </TabsContent>
            <TabsContent value="refund" keepMounted className="min-h-0 overflow-y-auto px-4 py-4 sm:px-5">
              <AdminBookingRefund bookingId={payment.bookingId} onConfirmed={onConfirmed} onBusyChange={setBusy} />
            </TabsContent>
          </Tabs>
        ) : (
          <div className="min-h-0 flex-1 overflow-y-auto px-4 py-4 sm:px-5">
            {overview}
          </div>
        )}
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
  const [requestedTab, setRequestedTab] = useState('transactions');
  const [selected, setSelected] = useState(null);
  const [notice, setNotice] = useState('');
  const detailTrigger = useRef(null);
  useEffect(() => {
    let active = true;
    setState((current) => ({ loading: true, access: current.access }));
    setSelected(null);
    async function load() {
      let access;
      try {
        access = paymentAccess(await adminPaymentApi.profile(token));
        if (!active || token !== paymentSessionToken()) return;
        if (!access.scope) {
          setState({ access });
          return;
        }
        let response;
        if (access.canRefund && requestedTab === 'refunds') {
          response = await adminPaymentApi.refundQueue(page, token);
        } else if (access.canRefund && requestedTab === 'reconciliation') {
          response = await adminPaymentApi.reconciliationQueue(page, token);
        } else {
          response = await adminPaymentApi.list(access.scope, page, token);
        }
        const result = mapPaymentPage(response);
        if (active && token === paymentSessionToken()) setState({ access, result });
      } catch (error) {
        if (active && token === paymentSessionToken()) {
          setState({ error, access });
        }
      }
    }
    load();
    return () => {
      active = false;
    };
  }, [page, revision, token, requestedTab]);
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
  const listTab = state.access?.canRefund ? requestedTab : 'transactions';
  const queueSelected = listTab === 'refunds';
  const reconciliationSelected = listTab === 'reconciliation';
  const refresh = () => {
    setSelected(null);
    setNotice('');
    setRevision((value) => value + 1);
  };
  const changePage = (value) => {
    setSelected(null);
    setNotice('');
    setPage(value);
  };
  const changeListTab = (value) => {
    setSelected(null);
    setPage(0);
    setFilter('all');
    setQuery('');
    setNotice('');
    setRequestedTab(value);
  };
  const openDetails = (id, trigger) => {
    detailTrigger.current = trigger;
    setSelected(id);
  };
  const refundConfirmed = () => {
    setSelected(null);
    setNotice('Đã ghi nhận hoàn tiền.');
    setRevision((value) => value + 1);
  };
  return (
    <div className="admin-module admin-payments min-w-0 space-y-4">
      <PageHeader title="Thanh toán">
        <Button variant="outline" className="bg-card" disabled={state.loading} onClick={refresh}>
          <RotateCcw /> Tải lại dữ liệu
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
          {!queueSelected && !reconciliationSelected && (
            <section className="grid grid-cols-2 gap-3 xl:grid-cols-4" aria-label="Tổng tiền trang hiện tại">
              <StatCard label="Đã thu" value={state.result ? paymentMoney(totals.amount) : '—'} icon={Wallet} />
              <StatCard label="Giao dịch đã thu" value={state.result ? String(totals.count) : '—'} icon={Banknote} />
              <StatCard label="Đã hoàn" value={state.result ? paymentMoney(totals.refunded) : '—'} icon={RotateCcw} />
              <StatCard label="Thực thu" value={state.result ? paymentMoney(totals.net) : '—'} icon={Receipt} />
            </section>
          )}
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
          {notice && <p role="status" className="rounded-lg border bg-card px-4 py-2 text-sm">{notice}</p>}
          <Tabs value={listTab} onValueChange={changeListTab} className="min-w-0 gap-3">
            {state.access?.canRefund && (
              <TabsList className="h-auto max-w-full flex-wrap gap-1 border" aria-label="Danh sách thanh toán">
                <TabsTrigger value="transactions" className="px-3">Giao dịch</TabsTrigger>
                <TabsTrigger value="refunds" className="px-3">Hàng chờ hoàn tiền</TabsTrigger>
                <TabsTrigger value="reconciliation" className="px-3">Khoản cần đối soát</TabsTrigger>
              </TabsList>
            )}
            <TabsContent value={listTab} className="min-w-0">
              <Card className="min-w-0 gap-0 py-0">
                <CardHeader className="gap-3 border-b py-4">
                  <div className="flex flex-wrap items-baseline justify-between gap-2">
                    <CardTitle>{reconciliationSelected ? 'Khoản cần đối soát' : queueSelected ? 'Yêu cầu hoàn tiền' : 'Danh sách giao dịch'}</CardTitle>
                    {state.result && (
                      <span className="text-sm text-muted-foreground">
                        {state.result.totalElements} {queueSelected ? 'yêu cầu' : 'giao dịch'}
                      </span>
                    )}
                  </div>
                  <div className="flex min-w-0 flex-wrap gap-2">
                    <div className="relative min-w-0 flex-1">
                      <Search className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
                      <Input
                        aria-label="Tìm giao dịch"
                        placeholder="Mã giao dịch hoặc mã đặt sân"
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
                </CardHeader>
                <CardContent className="min-w-0 p-0">
                  <Table>
                    <TableHeader>
                      <TableRow>
                        <TableHead className="pl-4">Giao dịch</TableHead>
                        <TableHead className="hidden lg:table-cell">Phương thức</TableHead>
                        <TableHead className="text-right">Số tiền</TableHead>
                        <TableHead className="hidden text-right sm:table-cell">Đã hoàn</TableHead>
                        <TableHead className="hidden text-right xl:table-cell">Thực thu</TableHead>
                        <TableHead>Trạng thái</TableHead>
                        <TableHead className="hidden pr-4 text-right lg:table-cell">Thanh toán lúc</TableHead>
                      </TableRow>
                    </TableHeader>
                    <TableBody>
                      {state.loading ? (
                        <TableRow>
                          <TableCell colSpan={7} className="p-8 text-center">
                            <p role="status">Đang tải thanh toán...</p>
                          </TableCell>
                        </TableRow>
                      ) : state.error ? (
                        <TableRow>
                          <TableCell colSpan={7} className="p-8 text-center">
                            Không tải được giao dịch.
                          </TableCell>
                        </TableRow>
                      ) : (
                        visible.map((payment) => (
                          <TableRow
                            key={payment.id}
                            className="cursor-pointer"
                            onClick={(event) => openDetails(payment.id, event.currentTarget.querySelector('button'))}
                          >
                            <TableCell className="pl-4">
                              <button
                                type="button"
                                className="font-semibold tabular-nums hover:underline"
                                aria-label={'Xem thanh toán ' + payment.id}
                                onClick={(event) => {
                                  event.stopPropagation();
                                  openDetails(payment.id, event.currentTarget);
                                }}
                              >
                                #{payment.id}
                              </button>
                              <p className="text-xs text-muted-foreground">
                                {payment.bookingGroupId
                                  ? 'Lịch cố định #' + payment.bookingGroupId
                                  : 'Lượt đặt #' + payment.bookingId}
                              </p>
                              {payment.transactionCode && (
                                <p className="hidden max-w-44 truncate text-xs text-muted-foreground sm:block"
                                  title={payment.transactionCode}>
                                  {payment.transactionCode}
                                </p>
                              )}
                            </TableCell>
                            <TableCell className="hidden lg:table-cell">
                              {paymentMethods[payment.method] || payment.method}
                              {payment.mock && <p className="text-xs text-muted-foreground">Mô phỏng</p>}
                            </TableCell>
                            <TableCell className="text-right font-medium tabular-nums">
                              {paymentMoney(payment.amount)}
                            </TableCell>
                            <TableCell className="hidden text-right tabular-nums sm:table-cell">
                              {paymentMoney(payment.refunded)}
                            </TableCell>
                            <TableCell className="hidden text-right tabular-nums xl:table-cell">
                              {settledPaymentStatuses.has(payment.status) ? paymentMoney(payment.net) : '—'}
                            </TableCell>
                            <TableCell className="space-y-1">
                              <PaymentBadge status={payment.status} />
                              {payment.refundRequested > payment.refunded && (
                                <p className="text-xs text-muted-foreground">Có yêu cầu hoàn</p>
                              )}
                            </TableCell>
                            <TableCell className="hidden pr-4 text-right text-xs text-muted-foreground tabular-nums lg:table-cell">
                              {paymentTimestamp(payment.paidAt)}
                            </TableCell>
                          </TableRow>
                        ))
                      )}
                      {!state.loading && !state.error && visible.length === 0 && (
                        <TableRow>
                          <TableCell colSpan={7} className="p-8 text-center text-muted-foreground">
                            {rows.length
                              ? 'Không có giao dịch phù hợp trong trang này.'
                              : listTab !== 'transactions' ? 'Hàng chờ đang trống.' : 'Chưa có giao dịch trong phạm vi này.'}
                          </TableCell>
                        </TableRow>
                      )}
                    </TableBody>
                  </Table>
                </CardContent>
                <div className="flex flex-wrap items-center justify-between gap-3 border-t px-4 py-3 text-sm">
                  <p className="text-xs text-muted-foreground">
                    {reconciliationSelected
                      ? 'Mở giao dịch để xem tiền đã nhận và lý do. Đối chiếu sao kê trước khi xử lý.'
                      : queueSelected ? 'Yêu cầu được sắp theo hạn xử lý.' : 'Tìm kiếm, bộ lọc và số liệu theo trang hiện tại.'}
                  </p>
                  <div className="flex flex-wrap items-center gap-2">
                    <Button
                      variant="outline"
                      disabled={state.loading || page === 0}
                      onClick={() => changePage(page - 1)}
                    >
                      Trang trước
                    </Button>
                    <span className="tabular-nums">Trang {page + 1}/{Math.max(state.result?.totalPages || 0, 1)}</span>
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
                </div>
              </Card>
            </TabsContent>
          </Tabs>
          {selection && <PaymentDetail key={selection.id} payment={selection} canRefund={state.access?.canRefund && !reconciliationSelected}
            startInRefundQueue={queueSelected} finalFocus={detailTrigger}
            onConfirmed={refundConfirmed} onClose={() => setSelected(null)} />}
        </>
      )}
    </div>
  );
}

export default function PaymentsPage() {
  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  return <PaymentManagement key={token} token={token} />;
}
