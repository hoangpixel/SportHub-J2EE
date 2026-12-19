import { useEffect, useRef, useState } from 'react';
import { CalendarCheck, CalendarClock, CalendarPlus, CheckCircle2, Hourglass, MapPin, Repeat2, XCircle } from 'lucide-react';
import { Link } from 'react-router-dom';
import { PageHeader, StatCard } from '@/components/shared';
import { BookingsTable } from '@/admin/components/bookings/bookings-table';
import { adminBookingApi, bookingAccess, mapManagedBooking } from '@/services/adminBookingService';
import CreateForCustomer from '@/admin/components/bookings/create-for-customer';
import { Button } from '@/components/ui/button';
import { RecurringGroups } from '@/components/shared/recurring-groups';
import './bookings.css';

const counters = [
  ['PENDING', 'Đang giữ chỗ', Hourglass, 'warning'],
  ['CONFIRMED', 'Đã xác nhận', CalendarClock, 'info'],
  ['COMPLETED', 'Hoàn thành', CheckCircle2, 'success'],
  ['CANCELLED', 'Đã hủy', XCircle, 'destructive'],
];

function BookingManagement() {
  const [recurring, setRecurring] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [access, setAccess] = useState(null);
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true });
  const createOpener = useRef(null);

  useEffect(() => {
    let active = true;
    setState({ loading: true });
    async function load() {
      try {
        const profile = await adminBookingApi.profile();
        if (!active) return;
        const next = bookingAccess(profile);
        next.canCreateForCustomer =
          next.scope === 'admin' && (profile.permissions || []).includes('CREATE_BOOKING');
        setAccess(next);
        if (!next.canCreateForCustomer) setCreateOpen(false);
        if (!next.scope) {
          setState({});
          return;
        }
        const result = await adminBookingApi.list(next.scope, page);
        if (active) setState({ result, rows: result.content.map(mapManagedBooking) });
      } catch (error) {
        if (active) setState({ error });
      }
    }
    load();
    return () => {
      active = false;
    };
  }, [page, revision]);

  const refresh = () => setRevision((value) => value + 1);
  const rows = state.rows || [];
  return (
    <div className="booking-ops">
      <PageHeader
        title="Quản lý đặt sân"
        description="Theo dõi lượt đặt, giữ chỗ và trạng thái sử dụng sân."
      >
        {access?.scope && (
          <div className="booking-ops-actions">
            <Button variant="outline" nativeButton={false} render={<Link to="/admin/bookings" />}>
              <MapPin /> Lượt đặt theo cơ sở
            </Button>
            {access.scope === 'admin' && (
              <Button variant={recurring ? 'secondary' : 'outline'} aria-expanded={recurring}
                onClick={() => setRecurring((value) => !value)}>
                <Repeat2 /> Nhóm đặt sân cố định
              </Button>
            )}
            {access.canCreateForCustomer && (
              <Button ref={createOpener} aria-haspopup="dialog" onClick={() => setCreateOpen(true)}>
                <CalendarPlus /> Đặt sân hộ khách
              </Button>
            )}
          </div>
        )}
      </PageHeader>

      {access?.canCreateForCustomer && (
        <CreateForCustomer open={createOpen} onOpenChange={setCreateOpen} openerRef={createOpener} onCreated={refresh} />
      )}

      {recurring && access?.scope === 'admin' ? <RecurringGroups scope="admin" /> : access?.denied ? (
        <p role="alert" className="rounded-xl border bg-card p-5 text-destructive">
          Tài khoản chưa có quyền quản lý lượt đặt sân.
        </p>
      ) : (
        <>
          <section aria-label="Thống kê của trang hiện tại" className="booking-ops-stats">
            {counters.map(([status, label, Icon, tone]) => (
              <div key={status} className="booking-ops-stat" data-tone={tone}>
                <StatCard label={label} value={state.rows ? String(rows.filter((row) => row.status === status).length) : '—'}
                  hint="Trong trang hiện tại" icon={Icon} />
              </div>
            ))}
          </section>
          <section aria-labelledby="booking-list-title" className="booking-ops-list">
            <header className="booking-ops-list-heading">
              <CalendarCheck aria-hidden="true" className="size-5 text-primary" />
              <h2 id="booking-list-title" className="font-semibold">Danh sách lượt đặt</h2>
            </header>
            <BookingsTable rows={rows} result={state.result} loading={state.loading}
              error={state.error} access={access} page={page} onPage={setPage} onRefresh={refresh} />
          </section>
        </>
      )}
    </div>
  );
}

export default function BookingsPage() {
  return <BookingManagement key={localStorage.getItem('accessToken')} />;
}
