import { useEffect, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import { BarChart, Bar, XAxis, YAxis, Tooltip, ResponsiveContainer, Legend } from 'recharts';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { PageHeader } from '@/components/shared';
import { dashboardApi, dashboardAccess } from '@/services/bookingRevenueService';
import {
  paymentError,
  paymentSessionToken,
  subscribePaymentSession,
} from '@/services/adminPaymentService';
const money = (value) => Number(value).toLocaleString('vi-VN', { maximumFractionDigits: 2 }) + 'đ';
function Dashboard({ token }) {
  const [revision, setRevision] = useState(0),
    [state, setState] = useState({ loading: true });
  const [filters, setFilters] = useState({}),
    [draft, setDraft] = useState({ from: '', to: '', venueId: '' });
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    async function load() {
      try {
        const profile = await dashboardApi.profile(token),
          scope = dashboardAccess(profile);
        if (!active || token !== paymentSessionToken()) return;
        if (!scope) {
          setState({ denied: true });
          return;
        }
        const [data, top, courts] = await Promise.all([
          dashboardApi.live(scope, token, filters),
          dashboardApi.liveTop(scope, token, filters),
          dashboardApi.liveCourts(scope, token, filters),
        ]);
        if (!Array.isArray(courts)) throw new Error('CourtRevenueResponse không đúng contract.');
        if (
          !Array.isArray(data?.monthlyRevenue) ||
          !Array.isArray(top) ||
          !['bookingCount', 'completedBookingCount', 'reviewCount'].every(
            (key) => Number.isSafeInteger(data[key]) && data[key] >= 0,
          ) ||
          !['revenue', 'grossRevenue', 'refundedAmount'].every(
            (key) => data[key] != null && Number.isFinite(Number(data[key])),
          )
        )
          throw new Error('DashboardResponse không đúng contract.');
        if (active && token === paymentSessionToken()) setState({ data, top, courts, scope });
      } catch (error) {
        if (active && token === paymentSessionToken()) setState({ error });
      }
    }
    load();
    return () => {
      active = false;
    };
  }, [token, revision, filters]);
  const d = state.data;
  return (
    <main className="flex min-w-0 flex-col gap-6">
      <PageHeader title="Tổng quan" description="Booking, doanh thu và đánh giá từ API">
        <Button
          variant="outline"
          disabled={state.loading}
          onClick={() => setRevision((n) => n + 1)}
        >
          Tải lại tổng quan
        </Button>
      </PageHeader>
      <form
        className="flex flex-wrap items-end gap-3"
        onSubmit={(e) => {
          e.preventDefault();
          setFilters(Object.fromEntries(Object.entries(draft).filter(([, v]) => v)));
        }}
      >
        <label>
          Từ ngày
          <input
            className="block border rounded p-2"
            type="date"
            value={draft.from}
            onChange={(e) => setDraft({ ...draft, from: e.target.value })}
          />
        </label>
        <label>
          Đến ngày
          <input
            className="block border rounded p-2"
            type="date"
            value={draft.to}
            onChange={(e) => setDraft({ ...draft, to: e.target.value })}
          />
        </label>
        <label>
          Mã cơ sở
          <input
            className="block border rounded p-2 w-32"
            type="number"
            min="1"
            value={draft.venueId}
            onChange={(e) => setDraft({ ...draft, venueId: e.target.value })}
          />
        </label>
        <Button type="submit" disabled={state.loading}>
          Áp dụng bộ lọc
        </Button>
      </form>
      {state.loading ? (
        <p role="status">Đang tải tổng quan...</p>
      ) : state.denied ? (
        <p role="alert">Tài khoản chưa có quyền xem Dashboard hoặc phạm vi không hợp lệ.</p>
      ) : state.error ? (
        <>
          <p role="alert">{paymentError(state.error)}</p>
          {state.error.response?.status === 401 && <Link to="/login">Đăng nhập lại</Link>}
        </>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">
            {state.scope === 'admin'
              ? 'Toàn hệ thống'
              : state.scope === 'staff'
                ? 'Cơ sở được phân công'
                : 'Phạm vi Owner'}{" · Chỉ doanh thu payOS đã xác nhận. Đây là doanh thu ghi nhận, không phải số dư có thể rút. Ngày thanh toán và lịch đặt theo giờ Việt Nam."}
          </p>
          <section
            className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4"
            aria-label="Chỉ số tổng quan"
          >
            {[
              ['Tổng booking', d.bookingCount],
              ['Đã hoàn thành', d.completedBookingCount],
              ['Doanh thu gốc', money(d.grossRevenue)],
              ['Đã hoàn tiền', money(d.refundedAmount)],
              ['Doanh thu ròng', money(d.revenue)],
              ['Lượt đánh giá', d.reviewCount],
              [
                'Rating trung bình',
                d.averageRating == null ? 'Chưa có' : Number(d.averageRating).toFixed(2) + '/5',
              ],
            ].map(([name, value]) => (
              <Card key={name}>
                <CardHeader>
                  <CardTitle className="text-sm text-muted-foreground">{name}</CardTitle>
                </CardHeader>
                <CardContent className="break-words text-2xl font-bold text-primary">
                  {value}
                </CardContent>
              </Card>
            ))}
          </section>
          <Card>
            <CardHeader>
              <CardTitle>Doanh thu theo sân</CardTitle>
            </CardHeader>
            <CardContent className="overflow-x-auto">
              <p className="mb-3 text-sm text-muted-foreground">
                Tối đa 100 nhóm sân/cơ sở trong bộ lọc ngày thanh toán. Đơn nhiều slot chỉ tính tiền
                một lần. Khoản chưa xác định được sân được ghi riêng, không phân bổ giả.
              </p>
              {state.courts.length === 0 ? (
                <p>Chưa có doanh thu theo sân.</p>
              ) : (
                <table className="w-full text-sm">
                  <thead>
                    <tr>
                      {['Sân / Cơ sở', 'Đơn đã trả', 'Gốc', 'Đã hoàn', 'Ròng'].map((label) => (
                        <th className="p-2 text-left" key={label}>
                          {label}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {state.courts.map((c) => (
                      <tr className="border-t" key={c.venueId + ':' + c.courtId}>
                        <td className="p-2">
                          {c.courtName || 'Chưa phân bổ'} · {c.venueName || 'Cơ sở chưa xác định'}
                        </td>
                        <td className="p-2">{c.paidBookingCount}</td>
                        <td className="p-2">{money(c.grossRevenue)}</td>
                        <td className="p-2">{money(c.refundedAmount)}</td>
                        <td className="p-2">{money(c.revenue)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </CardContent>
          </Card>
          <section className="grid min-w-0 gap-4 xl:grid-cols-3">
            <Card className="min-w-0 xl:col-span-2">
              <CardHeader>
                <CardTitle>Doanh thu theo tháng</CardTitle>
              </CardHeader>
              <CardContent>
                <p className="mb-4 text-xs text-muted-foreground">
                  Tối đa 12 tháng có payment; khoản hoàn được trừ vào tháng thanh toán gốc. Đơn vị
                  VND. Tháng không có dữ liệu không được tự thêm.
                </p>
                {d.monthlyRevenue.length === 0 ? (
                  <p>Chưa có doanh thu.</p>
                ) : (
                  <div className="h-72 min-w-0" aria-label="Biểu đồ doanh thu">
                    <ResponsiveContainer width="100%" height="100%">
                      <BarChart
                        data={[...d.monthlyRevenue]
                          .reverse()
                          .map((m) => ({ ...m, label: m.month + '/' + m.year }))}
                      >
                        <XAxis dataKey="label" />
                        <YAxis
                          tickFormatter={(v) =>
                            new Intl.NumberFormat('vi', { notation: 'compact' }).format(v)
                          }
                        />
                        <Tooltip formatter={(v) => money(v)} />
                        <Legend />
                        <Bar
                          isAnimationActive={false}
                          dataKey="grossRevenue"
                          name="Gốc"
                          fill="var(--color-primary, #d97706)"
                        />
                        <Bar
                          isAnimationActive={false}
                          dataKey="refundedAmount"
                          name="Hoàn"
                          fill="#ef4444"
                        />
                        <Bar
                          isAnimationActive={false}
                          dataKey="revenue"
                          name="Ròng"
                          fill="#22c55e"
                        />
                      </BarChart>
                    </ResponsiveContainer>
                  </div>
                )}
              </CardContent>
            </Card>
            <Card>
              <CardHeader>
                <CardTitle>Top sân đã hoàn thành</CardTitle>
              </CardHeader>
              <CardContent className="space-y-3 text-sm">
                <p>
                  Top sân và doanh thu lọc theo ngày thanh toán. Số booking lọc theo ngày chơi;
                  review theo ngày tạo. Khoản hoàn chờ đối soát chưa tính là đã hoàn.
                </p>
                {state.top.length === 0 ? (
                  <p>Chưa có booking payOS hoàn thành trong bộ lọc.</p>
                ) : (
                  state.top.map((c) => (
                    <div key={c.courtId} className="border rounded p-3">
                      <strong>{c.courtName}</strong>
                      <p>
                        {c.venueName} · {c.completedBookingCount} booking
                      </p>
                    </div>
                  ))
                )}
              </CardContent>
            </Card>
          </section>
          <nav className="flex flex-wrap gap-4 text-sm text-primary" aria-label="Quản lý nghiệp vụ">
            <Link to="/admin/bookings">Quản lý Booking</Link>
            <Link to="/admin/payments">Lịch sử Payment / Refund</Link>
            <Link to="/admin/reviews">Quản lý Review</Link>
          </nav>
          <p className="text-xs text-muted-foreground">
            Match live, giải đấu, tin nhắn, theo dõi và export chưa có contract dữ liệu trong
            Dashboard này.
          </p>
        </>
      )}
    </main>
  );
}
export default function DashboardPage() {
  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  return <Dashboard key={token} token={token} />;
}
