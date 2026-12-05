import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import { Eye, EyeOff } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { PageHeader, Stars, StatusBadge } from '@/components/shared';
import {
  adminReviewApi,
  managementReviewError,
  mapReviewPage,
  readBackReview,
  reviewManagementAccess,
  reviewSessionToken,
  reviewTimestamp,
  subscribeReviewSession,
} from '@/services/adminReviewService';

function ReviewBadge({ status }) {
  return (
    <StatusBadge tone={status === 'VISIBLE' ? 'success' : 'neutral'}>
      {status === 'VISIBLE' ? 'Đang hiển thị' : 'Đã ẩn'}
    </StatusBadge>
  );
}

function ReviewFilter({ label, value, onChange, children }) {
  return (
    <label className="space-y-1 text-sm">
      {label}
      <NativeSearchableSelect
        className="block h-9 w-full rounded-md border bg-background px-2"
        value={value}
        onChange={(event) => onChange(event.target.value)}
      >
        {children}
      </NativeSearchableSelect>
    </label>
  );
}

function ReviewManagement({ token }) {
  const [page, setPage] = useState(0),
    [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true });
  const [venue, setVenue] = useState(null),
    [court, setCourt] = useState(null),
    [selected, setSelected] = useState(null);
  const [query, setQuery] = useState(''),
    [rating, setRating] = useState('all'),
    [status, setStatus] = useState('all');
  const [confirmation, setConfirmation] = useState(null),
    [busy, setBusy] = useState(false),
    [notice, setNotice] = useState('');
  const mutationLock = useRef(false),
    mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  const current = () => mounted.current && token === reviewSessionToken();
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    setSelected(null);
    setConfirmation(null);
    async function load() {
      try {
        if (!token) throw { response: { status: 401 } };
        const access = reviewManagementAccess(await adminReviewApi.profile(token));
        if (!active || token !== reviewSessionToken()) return;
        if (!access.scope) {
          setState({ access });
          return;
        }
        const result = mapReviewPage(await adminReviewApi.list(access.scope, page, token));
        if (active && token === reviewSessionToken()) setState({ access, result });
      } catch (error) {
        if (active && token === reviewSessionToken()) setState({ error });
      }
    }
    load();
    return () => {
      active = false;
    };
  }, [token, page, revision]);
  const rows = state.result?.rows || [],
    selection = rows.find((row) => row.id === selected);
  const venues = new Map(
    rows.filter((row) => row.venueId != null).map((row) => [row.venueId, row.venueName]),
  );
  const courts = new Map(
    rows
      .filter((row) => venue === null || row.venueId === venue)
      .map((row) => [row.courtId, row.courtName || 'Sân #' + row.courtId]),
  );
  const normalized = query.trim().toLocaleLowerCase('vi-VN');
  const visible = rows.filter(
    (row) =>
      (venue === null || row.venueId === venue) &&
      (court === null || row.courtId === court) &&
      (rating === 'all' || row.rating === Number(rating)) &&
      (status === 'all' || row.status === status) &&
      [
        row.id,
        row.bookingId,
        row.courtId,
        row.venueName,
        row.courtName,
        row.bookingCode,
        row.username,
        row.comment,
      ].some((value) =>
        String(value ?? '')
          .toLocaleLowerCase('vi-VN')
          .includes(normalized),
      ),
  );
  const refresh = () => {
    if (mutationLock.current) return;
    setSelected(null);
    setState({ loading: true });
    setRevision((value) => value + 1);
  };
  const changePage = (value) => {
    if (mutationLock.current) return;
    setVenue(null);
    setCourt(null);
    setState({ loading: true });
    setSelected(null);
    setPage(value);
  };

  async function moderate() {
    if (
      mutationLock.current ||
      !confirmation ||
      !state.access?.canModerate ||
      token !== reviewSessionToken()
    )
      return;
    mutationLock.current = true;
    setBusy(true);
    setNotice('');
    const action = confirmation;
    const scope = state.access.scope;
    let failure = null;
    try {
      await adminReviewApi.status(scope, action.id, action.status, token);
    } catch (error) {
      failure = error;
    }
    if (!current()) return;


    setSelected(null);
    setConfirmation(null);
    setState({ loading: true });
    try {
      const access = reviewManagementAccess(await adminReviewApi.profile(token));
      if (!current()) return;
      if (!access.canModerate || access.scope !== scope) {
        setState({ access });
        setNotice('Quyền đã thay đổi. Chưa xác minh được kết quả thao tác.');
        return;
      }
      const result = mapReviewPage(await adminReviewApi.list(scope, page, token));
      const saved = await readBackReview(scope, action.id, token, result);
      if (!current()) return;
      setState({ access, result });
      const observed = saved
        ? 'Trạng thái đọc lại từ server: ' + saved.status + '.'
        : 'Không tìm thấy đánh giá trong danh sách được phép xem.';
      setNotice(
        failure
          ? managementReviewError(failure) + ' ' + observed + ' Không tự gửi lại thao tác.'
          : saved?.status === action.status
            ? 'Đã xác minh trạng thái ' + saved.status + ' từ server.'
            : observed +
              ' Dữ liệu có thể đã được cập nhật từ yêu cầu khác; hãy kiểm tra trước khi thao tác tiếp.',
      );
    } catch (error) {
      if (current()) {
        setState({ error });
        setNotice(
          'Chưa xác minh được kết quả kiểm duyệt. Tải lại dữ liệu trước khi thao tác tiếp; không tự gửi lại.',
        );
      }
    } finally {
      if (current()) {
        mutationLock.current = false;
        setBusy(false);
      }
    }
  }

  return (
    <div className="flex min-w-0 flex-col gap-6">
      <PageHeader
        title="Kiểm duyệt đánh giá"
        description={
          state.access?.scope === 'owner'
            ? 'Đánh giá thuộc sân của bạn'
            : 'Xem phản hồi của khách hàng và quản lý đánh giá công khai'
        }
      >
        <Button variant="outline" disabled={state.loading || busy} onClick={refresh}>
          Tải lại dữ liệu
        </Button>
      </PageHeader>
      {notice && (
        <p role="status" className="rounded-lg border bg-card p-4 text-sm">
          {notice}
        </p>
      )}
      {state.access?.unsupported ? (
        <p role="status">Chưa hỗ trợ xem đánh giá theo phạm vi Staff.</p>
      ) : state.access?.denied ? (
        <p role="alert">Tài khoản chưa có quyền quản lý đánh giá.</p>
      ) : (
        <Card className="min-w-0 gap-0">
          <CardHeader className="border-b pb-4">
            <CardTitle>Danh sách đánh giá</CardTitle>
            <CardDescription>
              {state.result
                ? visible.length + ' kết quả trong trang'
                : 'Bộ lọc áp dụng cho trang đang xem.'}
            </CardDescription>
          </CardHeader>
          <CardContent className="min-w-0 p-0">
            <div
              className="grid gap-3 border-b p-4 sm:grid-cols-2 xl:grid-cols-5"
              aria-label="Bộ lọc đánh giá"
            >
              <ReviewFilter
                label="Cơ sở"
                value={venue ?? ''}
                onChange={(value) => {
                  setVenue(value ? Number(value) : null);
                  setCourt(null);
                }}
              >
                <option value="">Tất cả cơ sở</option>
                {[...venues].map(([id, name]) => (
                  <option key={id} value={id}>
                    {name || 'Cơ sở #' + id}
                  </option>
                ))}
              </ReviewFilter>
              <ReviewFilter
                label="Sân"
                value={court ?? ''}
                onChange={(value) => setCourt(value ? Number(value) : null)}
              >
                <option value="">Tất cả sân</option>
                {[...courts].map(([id, name]) => (
                  <option key={id} value={id}>
                    {name}
                  </option>
                ))}
              </ReviewFilter>
              <ReviewFilter label="Số sao" value={rating} onChange={setRating}>
                <option value="all">Tất cả số sao</option>
                {[5, 4, 3, 2, 1].map((star) => (
                  <option key={star} value={star}>
                    {star} sao
                  </option>
                ))}
              </ReviewFilter>
              <ReviewFilter label="Hiển thị" value={status} onChange={setStatus}>
                <option value="all">Tất cả trạng thái</option>
                <option value="VISIBLE">Công khai</option>
                <option value="HIDDEN">Đã ẩn</option>
              </ReviewFilter>
              <label className="space-y-1 text-sm">
                Tìm đánh giá
                <Input
                  value={query}
                  placeholder="Mã đặt sân, nội dung..."
                  onChange={(event) => setQuery(event.target.value)}
                />
              </label>
            </div>
            {state.error && (
              <p role="alert" className="p-4 text-sm text-destructive">
                {managementReviewError(state.error)}{' '}
                {state.error.response?.status === 401 && <Link to="/login">Đăng nhập lại</Link>}
              </p>
            )}
            <Table
              className="min-w-[720px] table-fixed"
              aria-label="Danh sách đánh giá"
              aria-busy={state.loading || busy}
            >
              <TableHeader>
                <TableRow>
                  <TableHead className="w-[23%] pl-4">Cơ sở / Sân</TableHead>
                  <TableHead className="w-[32%]">Đánh giá</TableHead>
                  <TableHead className="w-[16%]">Mã đặt sân</TableHead>
                  <TableHead className="w-[12%]">Trạng thái</TableHead>
                  <TableHead className="w-[17%] pr-4 text-right">Thao tác</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {!visible.length && (
                  <TableRow>
                    <TableCell
                      colSpan={5}
                      className="py-12 text-center text-muted-foreground"
                      role={state.loading ? 'status' : undefined}
                    >
                      {state.loading
                        ? 'Đang tải đánh giá...'
                        : state.error
                          ? 'Chưa tải được danh sách.'
                          : 'Không có đánh giá phù hợp.'}
                    </TableCell>
                  </TableRow>
                )}
                {visible.map((row) => (
                  <TableRow key={row.id}>
                    <TableCell className="whitespace-normal py-4 pl-4 align-top">
                      <p className="font-semibold">{row.venueName || 'Cơ sở chưa có tên'}</p>
                      <p className="text-xs text-muted-foreground">
                        {row.courtName || 'Sân #' + row.courtId}
                      </p>
                    </TableCell>
                    <TableCell className="whitespace-normal py-4 align-top">
                      <Stars value={row.rating} />
                      <p className="mt-2 line-clamp-3 break-words">
                        {row.comment || 'Không có nhận xét.'}
                      </p>
                      <p className="mt-1 text-xs text-muted-foreground">
                        {row.username} · {reviewTimestamp(row.createdAt)}
                      </p>
                    </TableCell>
                    <TableCell className="whitespace-normal break-all py-4 align-top font-mono text-xs">
                      {row.bookingCode || '#' + row.bookingId}
                    </TableCell>
                    <TableCell className="py-4 align-top">
                      <ReviewBadge status={row.status} />
                    </TableCell>
                    <TableCell className="py-4 pr-4 align-top">
                      <div className="flex flex-wrap justify-end gap-1">
                        <Button
                          size="sm"
                          variant="ghost"
                          disabled={busy}
                          onClick={() => setSelected(row.id)}
                        >
                          Chi tiết
                        </Button>
                        {state.access?.canModerate && (
                          <Button
                            size="sm"
                            variant="outline"
                            disabled={busy}
                            onClick={() =>
                              setConfirmation({
                                id: row.id,
                                status: row.status === 'VISIBLE' ? 'HIDDEN' : 'VISIBLE',
                              })
                            }
                          >
                            {row.status === 'VISIBLE' ? (
                              <>
                                <EyeOff size={14} />
                                Ẩn
                              </>
                            ) : (
                              <>
                                <Eye size={14} />
                                Hiện lại
                              </>
                            )}
                          </Button>
                        )}
                      </div>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            <nav
              aria-label="Phân trang đánh giá"
              className="flex flex-wrap items-center justify-between gap-3 border-t px-4 py-3 text-sm"
            >
              <span>{state.result?.totalElements ?? 0} đánh giá trong phạm vi</span>
              <div className="flex items-center gap-2">
                <Button
                  size="sm"
                  variant="outline"
                  disabled={busy || state.loading || page === 0}
                  onClick={() => changePage(page - 1)}
                >
                  Trang trước
                </Button>
                <span>
                  Trang {page + 1}/{Math.max(state.result?.totalPages || 0, 1)}
                </span>
                <Button
                  size="sm"
                  variant="outline"
                  disabled={
                    busy ||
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
            </nav>
          </CardContent>
        </Card>
      )}
      {selection && (
        <Sheet
          open
          onOpenChange={(open) => {
            if (!open) setSelected(null);
          }}
        >
          <SheetContent className="overflow-y-auto data-[side=right]:w-full sm:max-w-md">
            <SheetHeader>
              <SheetTitle>Chi tiết đánh giá #{selection.id}</SheetTitle>
              <SheetDescription>
                Dữ liệu từ trang vừa tải · giờ Asia/Ho_Chi_Minh (UTC+07)
              </SheetDescription>
            </SheetHeader>
            <div className="space-y-4 px-4 pb-6">
              <ReviewBadge status={selection.status} />
              <Stars value={selection.rating} />
              <dl className="divide-y rounded-lg border px-3">
                {[
                  ['Review ID', selection.id],
                  ['Booking ID', selection.bookingId],
                  ['Court ID', selection.courtId],
                  ['User ID', selection.userId],
                  ['Username', selection.username],
                  ['Ngày tạo', reviewTimestamp(selection.createdAt)],
                  ['Cập nhật trạng thái lúc', reviewTimestamp(selection.updatedAt)],
                ].map(([label, value]) => (
                  <div key={label} className="py-2">
                    <dt className="text-xs text-muted-foreground">{label}</dt>
                    <dd className="break-all text-sm">{value}</dd>
                  </div>
                ))}
              </dl>
              <p className="whitespace-pre-wrap break-words text-sm">
                {selection.comment || 'Không có bình luận.'}
              </p>
            </div>
          </SheetContent>
        </Sheet>
      )}
      <Dialog
        open={Boolean(confirmation)}
        onOpenChange={(open) => {
          if (!open && !busy) setConfirmation(null);
        }}
      >
        <DialogContent showCloseButton={!busy}>
          <DialogHeader>
            <DialogTitle>Xác nhận kiểm duyệt</DialogTitle>
            <DialogDescription>
              Đánh giá #{confirmation?.id}{" sẽ "}
              {confirmation?.status === 'HIDDEN'
                ? 'được ẩn khỏi danh sách công khai. Điểm đánh giá vẫn được tính vào điểm trung bình.'
                : 'hiển thị lại trong danh sách công khai.'}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" disabled={busy} onClick={() => setConfirmation(null)}>
              Hủy
            </Button>
            <Button disabled={busy} onClick={moderate}>
              {busy ? 'Đang kiểm tra kết quả...' : 'Xác nhận đổi trạng thái'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}

export default function ReviewsPage() {
  const token = useSyncExternalStore(subscribeReviewSession, reviewSessionToken);
  return <ReviewManagement key={token} token={token} />;
}
