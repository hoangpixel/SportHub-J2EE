import { useEffect, useState } from 'react';
import { CalendarClock, CheckCircle2, Hourglass, XCircle } from 'lucide-react';
import { Link } from 'react-router-dom';
import { PageHeader, StatCard } from '@/components/shared';
import { BookingsTable } from '@/admin/components/bookings/bookings-table';
import { BookingManagementError } from '@/admin/components/bookings/booking-error';
import { adminBookingApi, bookingAccess, mapManagedBooking } from '@/services/adminBookingService';
import CreateForCustomer from '@/admin/components/bookings/create-for-customer';

import { Button } from '@/components/ui/button';
import { RecurringGroups } from '@/components/shared/recurring-groups';

function BookingManagement() {
  const [recurring, setRecurring] = useState(false);
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    async function load() {
      try {
        const profile = await adminBookingApi.profile();
        const access = bookingAccess(profile);
        if (!access.scope) {
          if (active) setState({ access });
          return;
        }
        access.canCreateForCustomer =
          access.scope === 'admin' && (profile.permissions || []).includes('CREATE_BOOKING');
        const result = await adminBookingApi.list(access.scope, page);
        const rows = result.content.map(mapManagedBooking);
        if (active) setState({ access, result, rows });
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
  const count = (status) =>
    state.rows ? String(rows.filter((row) => row.status === status).length) : '—';
  return (
    <>
      <PageHeader
        title="Quản lý đặt sân"
        description="Theo dõi lượt đặt, giữ chỗ và trạng thái sử dụng sân"
      >
        {state.access?.scope && (
          <Link
            to="/admin/bookings"
            className="rounded-lg border bg-card px-3 py-2 text-sm font-medium hover:bg-muted"
          >
            Lượt đặt theo cơ sở
          </Link>
        )}
      </PageHeader>
      {state.access?.scope === 'admin' && (
        <Button
          type="button"
          variant="outline"
          aria-expanded={recurring}
          onClick={() => setRecurring((value) => !value)}
        >
          Nhóm đặt sân cố định
        </Button>
      )}
      {recurring && state.access?.scope === 'admin' ? (
        <RecurringGroups scope="admin" />
      ) : (
        <>
          {state.access?.canCreateForCustomer && <CreateForCustomer onCreated={refresh} />}
          {state.access?.denied ? (
            <p role="alert" className="text-destructive">
              Tài khoản chưa có vai trò và quyền phù hợp để quản lý Booking.
            </p>
          ) : (
            <>
              <section className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
                <StatCard
                  label="Đang giữ chỗ"
                  value={count('PENDING')}
                  hint="Trong trang dữ liệu hiện tại"
                  icon={Hourglass}
                />
                <StatCard
                  label="Đã xác nhận"
                  value={count('CONFIRMED')}
                  hint="Trong trang dữ liệu hiện tại"
                  icon={CalendarClock}
                />
                <StatCard
                  label="Hoàn thành"
                  value={count('COMPLETED')}
                  hint="Trong trang dữ liệu hiện tại"
                  icon={CheckCircle2}
                />
                <StatCard
                  label="Đã hủy"
                  value={count('CANCELLED')}
                  hint="Trong trang dữ liệu hiện tại"
                  icon={XCircle}
                />
              </section>
              <BookingManagementError error={state.error} />
              <BookingsTable
                rows={rows}
                result={state.result}
                loading={state.loading}
                error={state.error}
                access={state.access}
                page={page}
                onPage={setPage}
                onRefresh={refresh}
              />
            </>
          )}
        </>
      )}
    </>
  );
}

export default function BookingsPage() {
  return <BookingManagement key={localStorage.getItem('accessToken')} />;
}
