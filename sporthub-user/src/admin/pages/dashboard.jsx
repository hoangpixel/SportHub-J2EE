import { useEffect, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import { BarChart, Bar, XAxis, YAxis, Tooltip, ResponsiveContainer, Legend } from 'recharts';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { PageHeader } from '@/components/shared';
import { dashboardApi, dashboardAccess } from '@/services/dashboardService';
import { paymentError, paymentSessionToken, subscribePaymentSession } from '@/services/adminPaymentService';
const money = (value) => Number(value).toLocaleString('vi-VN', { maximumFractionDigits: 2 }) + 'đ';
function Dashboard({ token }) {
  const [revision, setRevision] = useState(0), [state, setState] = useState({ loading: true });
  useEffect(() => { let active = true; setState({ loading: true });
    async function load() { try {
      const profile = await dashboardApi.profile(token), scope = dashboardAccess(profile);
      if (!active || token !== paymentSessionToken()) return;
      if (!scope) { setState({ denied: true }); return; }
      const [data, top] = await Promise.all([dashboardApi.summary(scope, token), dashboardApi.top(scope, token)]);
      if (!Array.isArray(data?.monthlyRevenue) || !Array.isArray(top) || !['bookingCount', 'completedBookingCount', 'reviewCount'].every((key) => Number.isSafeInteger(data[key]) && data[key] >= 0) || !['revenue', 'grossRevenue', 'refundedAmount'].every((key) => data[key] != null && Number.isFinite(Number(data[key])))) throw new Error('DashboardResponse không đúng contract.');
      if (active && token === paymentSessionToken()) setState({ data, top, scope });
    } catch (error) { if (active && token === paymentSessionToken()) setState({ error }); } }
    load(); return () => { active = false; };
  }, [token, revision]);
  const d = state.data;
  return <main className="flex min-w-0 flex-col gap-6"><PageHeader title="Tổng quan" description="Booking, doanh thu và đánh giá từ API"><Button variant="outline" disabled={state.loading} onClick={() => setRevision((n) => n + 1)}>Tải lại tổng quan</Button></PageHeader>
    {state.loading ? <p role="status">Đang tải tổng quan...</p> : state.denied ? <p role="alert">Chưa hỗ trợ Dashboard theo phạm vi Staff hoặc tài khoản chưa có quyền xem. Không gọi API Admin thay thế.</p> : state.error ? <><p role="alert">{paymentError(state.error)}</p>{state.error.response?.status === 401 && <Link to="/login">Đăng nhập lại</Link>}</> : <>
      <p className="text-sm text-muted-foreground">{state.scope === 'admin' ? 'Toàn hệ thống' : 'Phạm vi sân của Owner hiện tại'} · số liệu tổng hợp từ server, không phải riêng trang danh sách.</p>
      <section className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Chỉ số tổng quan">{[['Tổng booking', d.bookingCount], ['Đã hoàn thành', d.completedBookingCount], ['Doanh thu gốc', money(d.grossRevenue)], ['Đã hoàn tiền', money(d.refundedAmount)], ['Doanh thu ròng', money(d.revenue)], ['Review hiển thị', d.reviewCount], ['Rating trung bình', d.averageRating == null ? 'Chưa có' : Number(d.averageRating).toFixed(2) + '/5']].map(([name, value]) => <Card key={name}><CardHeader><CardTitle className="text-sm text-muted-foreground">{name}</CardTitle></CardHeader><CardContent className="break-words text-2xl font-bold text-primary">{value}</CardContent></Card>)}</section>
      <section className="grid min-w-0 gap-4 xl:grid-cols-3"><Card className="min-w-0 xl:col-span-2"><CardHeader><CardTitle>Doanh thu theo tháng</CardTitle></CardHeader><CardContent><p className="mb-4 text-xs text-muted-foreground">Tối đa 12 tháng có payment; khoản hoàn được trừ vào tháng thanh toán gốc. Đơn vị VND. Tháng không có dữ liệu không được tự thêm.</p>{d.monthlyRevenue.length === 0 ? <p>Chưa có doanh thu.</p> : <div className="h-72 min-w-0" aria-label="Biểu đồ doanh thu"><ResponsiveContainer width="100%" height="100%"><BarChart data={[...d.monthlyRevenue].reverse().map((m) => ({ ...m, label: m.month + '/' + m.year }))}><XAxis dataKey="label" /><YAxis tickFormatter={(v) => new Intl.NumberFormat('vi', { notation: 'compact' }).format(v)} /><Tooltip formatter={(v) => money(v)} /><Legend /><Bar isAnimationActive={false} dataKey="grossRevenue" name="Gốc" fill="var(--color-primary, #d97706)" /><Bar isAnimationActive={false} dataKey="refundedAmount" name="Hoàn" fill="#ef4444" /><Bar isAnimationActive={false} dataKey="revenue" name="Ròng" fill="#22c55e" /></BarChart></ResponsiveContainer></div>}</CardContent></Card>
      <Card><CardHeader><CardTitle>Top sân đã hoàn thành</CardTitle></CardHeader><CardContent className="space-y-3">{state.top.length === 0 ? <p>Chưa có booking hoàn thành.</p> : state.top.map((c) => <div key={c.courtId} className="rounded-lg border p-3 text-sm"><strong>{c.courtName}</strong><p>{c.venueName}</p><p className="text-primary">{c.completedBookingCount} booking COMPLETED</p></div>)}</CardContent></Card></section>
      <nav className="flex flex-wrap gap-4 text-sm text-primary" aria-label="Quản lý nghiệp vụ"><Link to="/admin/bookings">Quản lý Booking</Link><Link to="/admin/payments">Lịch sử Payment / Refund</Link><Link to="/admin/reviews">Quản lý Review</Link></nav>
      <p className="text-xs text-muted-foreground">Match live, giải đấu, tin nhắn, theo dõi và export chưa có contract dữ liệu trong Dashboard này.</p>
    </>}
  </main>;
}
export default function DashboardPage() { const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken); return <Dashboard key={token} token={token} />; }
