import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import { ArrowLeft, MapPin, MessageSquare, Star } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from '@/components/ui/sheet';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { PageHeader, Stars, StatCard, StatusBadge } from '@/components/shared';
import { adminReviewApi, managementReviewError, mapReviewPage, readBackReview, reviewManagementAccess, reviewSessionToken, reviewTimestamp, subscribeReviewSession } from '@/services/adminReviewService';

function ReviewBadge({ status }) {
  return <StatusBadge tone={status === 'VISIBLE' ? 'success' : 'neutral'}>{status === 'VISIBLE' ? 'Đang hiển thị' : 'Đã ẩn'} · {status}</StatusBadge>;
}

function ReviewManagement({ token }) {
  const [page, setPage] = useState(0), [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true });
  const [court, setCourt] = useState(null), [selected, setSelected] = useState(null);
  const [query, setQuery] = useState(''), [rating, setRating] = useState('all'), [status, setStatus] = useState('all');
  const [confirmation, setConfirmation] = useState(null), [busy, setBusy] = useState(false), [notice, setNotice] = useState('');
  const mutationLock = useRef(false), mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const current = () => mounted.current && token === reviewSessionToken();
  useEffect(() => {
    let active = true;
    setState({ loading: true }); setSelected(null); setConfirmation(null);
    async function load() {
      try {
        if (!token) throw { response: { status: 401 } };
        const access = reviewManagementAccess(await adminReviewApi.profile(token));
        if (!active || token !== reviewSessionToken()) return;
        if (!access.scope) { setState({ access }); return; }
        const result = mapReviewPage(await adminReviewApi.list(access.scope, page, token));
        if (active && token === reviewSessionToken()) setState({ access, result });
      } catch (error) { if (active && token === reviewSessionToken()) setState({ error }); }
    }
    load();
    return () => { active = false; };
  }, [token, page, revision]);
  const rows = state.result?.rows || [], selection = rows.find((row) => row.id === selected);
  const courts = [...new Set(rows.map((row) => row.courtId))];
  const normalized = query.trim().toLocaleLowerCase('vi-VN');
  const visible = rows.filter((row) => (court === null || row.courtId === court) && (rating === 'all' || row.rating === Number(rating)) &&
    (status === 'all' || row.status === status) && [row.id, row.bookingId, row.courtId, row.username, row.comment].some((value) => String(value ?? '').toLocaleLowerCase('vi-VN').includes(normalized)));
  const refresh = () => { if (mutationLock.current) return; setSelected(null); setState({ loading: true }); setRevision((value) => value + 1); };
  const changePage = (value) => { if (mutationLock.current) return; setCourt(null); setState({ loading: true }); setSelected(null); setPage(value); };

  async function moderate() {
    if (mutationLock.current || !confirmation || state.access?.scope !== 'admin' || token !== reviewSessionToken()) return;
    mutationLock.current = true; setBusy(true); setNotice('');
    const action = confirmation;
    let failure = null;
    try { await adminReviewApi.status(action.id, action.status, token); } catch (error) { failure = error; }
    if (!current()) return;
    // Read back even on errors: a PUT may commit before its response is lost.
    // Never repeat a mutation automatically.
    setSelected(null); setConfirmation(null); setState({ loading: true });
    try {
      const access = reviewManagementAccess(await adminReviewApi.profile(token));
      if (!current()) return;
      if (access.scope !== 'admin') { setState({ access }); setNotice('Quyền đã thay đổi. Chưa xác minh được kết quả thao tác.'); return; }
      const result = mapReviewPage(await adminReviewApi.list('admin', page, token));
      const saved = await readBackReview(action.id, token, result);
      if (!current()) return;
      setState({ access, result });
      const observed = saved ? 'Trạng thái đọc lại từ server: ' + saved.status + '.' : 'Không tìm thấy đánh giá trong danh sách được phép xem.';
      setNotice(failure ? managementReviewError(failure) + ' ' + observed + ' Không tự gửi lại thao tác.' :
        saved?.status === action.status ? 'Đã xác minh trạng thái ' + saved.status + ' từ server.' : observed + ' Dữ liệu có thể đã được cập nhật từ yêu cầu khác; hãy kiểm tra trước khi thao tác tiếp.');
    } catch (error) {
      if (current()) { setState({ error }); setNotice('Chưa xác minh được kết quả kiểm duyệt. Tải lại dữ liệu trước khi thao tác tiếp; không tự gửi lại.'); }
    } finally { if (current()) { mutationLock.current = false; setBusy(false); } }
  }

  return <div className="flex min-w-0 flex-col gap-6">
    <PageHeader title={court === null ? 'Quản lý Đánh giá Cơ sở & Sân' : 'Đánh giá · Sân #' + court}
      description={state.access?.scope === 'owner' ? 'Đánh giá thuộc sân của bạn · chỉ đọc' : 'Xem và kiểm duyệt đánh giá trong phạm vi được cấp quyền'}>
      {court !== null && <Button variant="outline" disabled={busy} onClick={() => setCourt(null)}><ArrowLeft className="size-4" /> Danh sách sân</Button>}
      <Button variant="outline" disabled={state.loading || busy} onClick={refresh}>Tải lại dữ liệu</Button>
    </PageHeader>
    {notice && <p role="status" className="rounded-lg border bg-card p-4 text-sm">{notice}</p>}
    {state.access?.unsupported ? <p role="status" className="rounded-lg border bg-card p-5">Review cho Staff chưa được hỗ trợ: backend chưa có API theo phạm vi nhân viên.</p> :
      state.access?.denied ? <p role="alert" className="text-destructive">Tài khoản cần vai trò Owner và VIEW_OWNER_DASHBOARD hoặc Admin và MODERATE_REVIEWS.</p> : <>
        <div className="grid gap-4 sm:grid-cols-3">
          <StatCard label="Sân có đánh giá trong trang" value={state.result ? String(courts.length) : '—'} icon={MapPin} />
          <StatCard label="Đánh giá trong trang" value={state.result ? String(rows.length) : '—'} icon={MessageSquare} />
          <StatCard label="Đánh giá đã ẩn trong trang" value={state.result ? String(rows.filter((row) => row.status === 'HIDDEN').length) : '—'} icon={Star} />
        </div>
        <Card className="min-w-0"><CardHeader><CardTitle>Danh sách đánh giá</CardTitle>
          <CardDescription>Tìm kiếm, bộ lọc và thống kê chỉ áp dụng trong trang hiện tại. API chỉ hỗ trợ page/size.</CardDescription>
          <div className="flex min-w-0 flex-wrap gap-2 pt-2">
            <Input aria-label="Tìm đánh giá" placeholder="ID, booking, sân, username, bình luận..." className="min-w-0 basis-full sm:basis-auto sm:flex-1" value={query} onChange={(event) => setQuery(event.target.value)} />
            <select aria-label="Lọc số sao" className="h-9 rounded-md border bg-background px-2 text-sm" value={rating} onChange={(event) => setRating(event.target.value)}><option value="all">Tất cả số sao</option>{[5, 4, 3, 2, 1].map((star) => <option key={star} value={star}>{star} sao</option>)}</select>
            <select aria-label="Lọc trạng thái đánh giá" className="h-9 rounded-md border bg-background px-2 text-sm" value={status} onChange={(event) => setStatus(event.target.value)}><option value="all">Tất cả trạng thái</option><option>VISIBLE</option><option>HIDDEN</option></select>
          </div>
        </CardHeader><CardContent className="space-y-4">
          {state.loading ? <p role="status">Đang tải đánh giá...</p> : state.error ? <div className="space-y-2"><p role="alert" className="text-destructive">{managementReviewError(state.error)}</p>{state.error.response?.status === 401 && <Link to="/login" className="text-primary">Đăng nhập lại</Link>}</div> :
            visible.length === 0 ? <p className="py-8 text-center text-muted-foreground">{rows.length ? 'Không có đánh giá phù hợp trong trang này.' : 'Chưa có đánh giá trong trang/phạm vi này.'}</p> : court === null ?
              <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">{[...new Set(visible.map((row) => row.courtId))].map((id) => {
                const group = visible.filter((row) => row.courtId === id);
                return <Card key={id} className="min-w-0 transition-colors hover:border-primary/50"><CardContent className="space-y-3 p-4">
                  <MapPin className="size-8 text-primary" /><h3 className="font-bold">Sân #{id}</h3><p className="text-sm text-muted-foreground">{group.length} đánh giá phù hợp trong trang</p>
                  <Button variant="outline" onClick={() => setCourt(id)}>Xem đánh giá sân {id}</Button>
                </CardContent></Card>;
              })}</div> : <div className="grid gap-6 lg:grid-cols-3">
                <Card className="h-fit"><CardHeader><CardTitle>Tổng quan đánh giá</CardTitle><CardDescription>Chỉ đánh giá đã tải và phù hợp bộ lọc</CardDescription></CardHeader><CardContent className="space-y-3">
                  {[5, 4, 3, 2, 1].map((star) => <div key={star} className="flex items-center justify-between text-sm"><span>{star} sao</span><span className="font-mono">{visible.filter((row) => row.rating === star).length}</span></div>)}
                </CardContent></Card>
                <div className="min-w-0 space-y-4 lg:col-span-2">{visible.map((row) => <Card key={row.id} className="min-w-0"><CardContent className="space-y-3 p-4">
                  <div className="flex flex-wrap items-center justify-between gap-2"><span className="break-all font-semibold">{row.username} · User #{row.userId}</span><ReviewBadge status={row.status} /></div>
                  <Stars value={row.rating} /><p className="whitespace-pre-wrap break-words text-sm">{row.comment || 'Không có bình luận.'}</p>
                  <p className="text-xs text-muted-foreground">Review #{row.id} · Booking #{row.bookingId} · {reviewTimestamp(row.createdAt)}</p>
                  <div className="flex flex-wrap gap-2"><Button variant="outline" disabled={busy} onClick={() => setSelected(row.id)}>Xem đánh giá {row.id}</Button>
                    {state.access?.scope === 'admin' && <Button variant="outline" disabled={busy} onClick={() => setConfirmation({ id: row.id, status: row.status === 'VISIBLE' ? 'HIDDEN' : 'VISIBLE' })}>{row.status === 'VISIBLE' ? 'Ẩn' : 'Hiện'} đánh giá {row.id}</Button>}</div>
                </CardContent></Card>)}</div>
              </div>}
        </CardContent></Card>
        <div className="flex flex-wrap items-center gap-3 text-sm"><Button variant="outline" disabled={busy || state.loading || page === 0} onClick={() => changePage(page - 1)}>Trang trước</Button>
          <span>Trang {page + 1}/{Math.max(state.result?.totalPages || 0, 1)} · {state.result?.totalElements ?? '—'} đánh giá trong phạm vi</span>
          <Button variant="outline" disabled={busy || state.loading || !state.result || state.result.last || page + 1 >= state.result.totalPages} onClick={() => changePage(page + 1)}>Trang sau</Button></div>
        <p className="text-xs text-muted-foreground">API chưa cung cấp tên/ảnh sân, địa điểm, phản hồi hoặc lịch sử người kiểm duyệt. Chức năng lưu phản hồi chưa được triển khai.</p>
      </>}
    {selection && <Sheet open onOpenChange={(open) => { if (!open) setSelected(null); }}><SheetContent className="overflow-y-auto data-[side=right]:w-full sm:max-w-md">
      <SheetHeader><SheetTitle>Chi tiết đánh giá #{selection.id}</SheetTitle><SheetDescription>Dữ liệu từ trang vừa tải · giờ Asia/Ho_Chi_Minh (UTC+07)</SheetDescription></SheetHeader>
      <div className="space-y-4 px-4 pb-6"><ReviewBadge status={selection.status} /><Stars value={selection.rating} /><dl className="divide-y rounded-lg border px-3">
        {[['Review ID', selection.id], ['Booking ID', selection.bookingId], ['Court ID', selection.courtId], ['User ID', selection.userId], ['Username', selection.username], ['Ngày tạo', reviewTimestamp(selection.createdAt)], ['Cập nhật trạng thái lúc', reviewTimestamp(selection.updatedAt)]].map(([label, value]) => <div key={label} className="py-2"><dt className="text-xs text-muted-foreground">{label}</dt><dd className="break-all text-sm">{value}</dd></div>)}
      </dl><p className="whitespace-pre-wrap break-words text-sm">{selection.comment || 'Không có bình luận.'}</p></div>
    </SheetContent></Sheet>}
    <Dialog open={Boolean(confirmation)} onOpenChange={(open) => { if (!open && !busy) setConfirmation(null); }}><DialogContent showCloseButton={!busy}>
      <DialogHeader><DialogTitle>Xác nhận kiểm duyệt</DialogTitle><DialogDescription>Chuyển đánh giá #{confirmation?.id} sang {confirmation?.status}? Đánh giá HIDDEN không hiển thị và không tính điểm trên trang công khai; vẫn được giữ trong lịch sử.</DialogDescription></DialogHeader>
      <DialogFooter><Button variant="outline" disabled={busy} onClick={() => setConfirmation(null)}>Hủy</Button><Button disabled={busy} onClick={moderate}>{busy ? 'Đang kiểm tra kết quả...' : 'Xác nhận đổi trạng thái'}</Button></DialogFooter>
    </DialogContent></Dialog>
  </div>;
}

export default function ReviewsPage() {
  const token = useSyncExternalStore(subscribeReviewSession, reviewSessionToken);
  return <ReviewManagement key={token} token={token} />;
}
