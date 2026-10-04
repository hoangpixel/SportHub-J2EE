import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, Clock, MapPin, Pencil, Plus, Edit } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { StatusBadge, venueStatusMeta } from '@/components/shared';
import { getAuthClaims, hasPermission } from '@/services/authz';
import { getVenue, getVenueCourts, venueError } from '@/services/venueService';
import VenueEditor from '@/admin/components/venue-editor';
import VenueDeleteButton from '@/admin/components/venue-delete-button';
import CourtEditor from '@/admin/components/court-editor';
import CourtDeleteButton from '@/admin/components/court-delete-button';

export default function VenueDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const [venue, setVenue] = useState(null);
  const [courts, setCourts] = useState({ content: [], totalElements: 0, totalPages: 0 });
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [courtError, setCourtError] = useState('');
  const [courtsLoading, setCourtsLoading] = useState(true);
  const [revision, setRevision] = useState(0);
  const [editing, setEditing] = useState(false);
  const [courtEditor, setCourtEditor] = useState(null);
  const { username } = getAuthClaims();

  useEffect(() => { setPage(0); setEditing(false); }, [id]);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getVenue(id, controller.signal)
      .then(({ data }) => { if (!controller.signal.aborted) setVenue(data); })
      .catch((failure) => { if (!controller.signal.aborted) setError(venueError(failure)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [id, revision]);

  useEffect(() => {
    const controller = new AbortController();
    setCourtsLoading(true);
    setCourtError('');
    getVenueCourts(id, page, controller.signal)
      .then(({ data }) => { if (!controller.signal.aborted) setCourts(data); })
      .catch(() => { if (!controller.signal.aborted) setCourtError('Không tải được danh sách sân. Vui lòng thử lại.'); })
      .finally(() => { if (!controller.signal.aborted) setCourtsLoading(false); });
    return () => controller.abort();
  }, [id, page, revision]);

  const back = <Link to="/admin/venues" className="flex w-fit items-center gap-1 text-sm text-muted-foreground hover:text-foreground"><ArrowLeft className="size-4" /> Quay lại danh sách</Link>;
  if (loading) return <>{back}<p role="status">Đang tải cơ sở...</p></>;
  if (error || !venue) return <>{back}<p role="alert" className="text-destructive">{error || 'Không tìm thấy cơ sở.'}</p><Button onClick={() => setRevision((value) => value + 1)}>Thử lại</Button></>;
  const meta = venueStatusMeta[venue.status?.toLowerCase()] || { tone: 'neutral', label: venue.status || 'Chưa có trạng thái' };

  return <>
    <div className="flex flex-col gap-4">
      {back}
      <div className="grid gap-4 lg:grid-cols-3">
        <div className="relative h-102 overflow-hidden rounded-lg bg-muted lg:col-span-2">
          {venue.imageUrl ? <img src={venue.imageUrl} alt={venue.name} className="size-full object-cover" /> : <div className="grid h-full place-items-center text-muted-foreground">Chưa có hình ảnh</div>}
        </div>
        <Card><CardContent className="flex h-full flex-col gap-4 pt-4">
          <div className="flex items-start justify-between gap-2">
            <div className="flex flex-col gap-1">
              <h2 className="text-xl font-bold leading-tight">{venue.name}</h2>
              <p className="text-sm text-muted-foreground"><MapPin className="mr-1 inline size-4" />{[venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(', ')}</p>
            </div>
            <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>
          </div>
          <dl className="grid grid-cols-2 gap-3 text-sm">
            <div><dt className="text-xs text-muted-foreground">Giờ hoạt động</dt><dd><Clock className="mr-1 inline size-4" />{venue.openTime?.slice(0, 5) || '—'} – {venue.closeTime?.slice(0, 5) || '—'}</dd></div>
            <div><dt className="text-xs text-muted-foreground">Chủ sở hữu</dt><dd>{venue.ownerUsername || 'Chưa cập nhật'}</dd></div>
            <div><dt className="text-xs text-muted-foreground">Liên hệ</dt><dd>{venue.phone || 'Chưa cập nhật'}</dd></div>
          </dl>
          <p className="whitespace-pre-wrap text-sm text-muted-foreground">{venue.description || 'Chưa có mô tả.'}</p>
          {hasPermission('UPDATE_OWN_VENUE') && venue.ownerUsername === username && <Button variant="outline" className="mt-auto" onClick={() => setEditing(true)}><Pencil className="size-4" /> Chỉnh sửa cơ sở</Button>}
          <VenueDeleteButton venue={venue} onDeleted={() => navigate('/admin/venues', { replace: true })} />
        </CardContent></Card>
      </div>
    </div>
    <Tabs defaultValue="courts" className="gap-4">
      <TabsList variant="line" className="w-full justify-start">
        <TabsTrigger value="courts">Sân{!courtsLoading && !courtError ? ` (${courts.totalElements})` : ''}</TabsTrigger>
        <TabsTrigger value="prices">Bảng giá</TabsTrigger>
        <TabsTrigger value="facilities">Tiện ích</TabsTrigger>
        <TabsTrigger value="reviews">Đánh giá</TabsTrigger>
      </TabsList>
      <TabsContent value="courts">
        <Card>
          <CardHeader>
            <div className="flex items-center justify-between gap-4">
              <div>
                <CardTitle>Danh sách sân</CardTitle>
                <CardDescription>Dữ liệu sân thuộc cơ sở.</CardDescription>
              </div>
              {hasPermission('MANAGE_OWN_COURTS') && venue.ownerUsername === username && <Button size="sm" onClick={() => setCourtEditor({ court: null })}><Plus className="size-4 mr-1" /> Thêm sân</Button>}
            </div>
          </CardHeader>
          <CardContent className="space-y-4">
            {courtsLoading ? <p role="status">Đang tải sân...</p> : courtError ? <div role="alert"><p>{courtError}</p><Button variant="outline" onClick={() => setRevision((value) => value + 1)}>Thử lại</Button></div> : <>
              {courts.content.length === 0 ? <p className="text-muted-foreground">Cơ sở chưa có sân.</p> : <Table>
                <TableHeader><TableRow><TableHead>Tên sân</TableHead><TableHead>Môn thể thao</TableHead><TableHead>Loại sân</TableHead><TableHead>Sức chứa</TableHead><TableHead>Trạng thái</TableHead><TableHead>Thao tác</TableHead></TableRow></TableHeader>
                <TableBody>{courts.content.map((court) => <TableRow key={court.id}>
                  <TableCell className="font-medium">{court.name}</TableCell>
                  <TableCell>{court.sportName}</TableCell>
                  <TableCell>{court.courtType || 'Chưa cập nhật'}</TableCell>
                  <TableCell>{court.capacity ?? 'Chưa cập nhật'}</TableCell>
                  <TableCell>{court.status}</TableCell><TableCell className="space-x-2">
  {hasPermission('MANAGE_OWN_COURTS') && venue.ownerUsername === username && <Button size="sm" variant="outline" onClick={() => setCourtEditor({ court })}><Edit className="size-3 mr-1" /> Sửa</Button>}
  <CourtDeleteButton venue={venue} court={court} onDeleted={() => { if (courts.content.length === 1 && page > 0) setPage(p => p - 1); setRevision(r => r + 1); }} />
</TableCell>
                </TableRow>)}</TableBody>
              </Table>}
              {courts.totalPages > 1 && <div className="flex items-center justify-center gap-3">
                <Button variant="outline" disabled={page === 0} onClick={() => setPage((value) => value - 1)}>Trước</Button>
                <span>Trang {page + 1} / {courts.totalPages}</span>
                <Button variant="outline" disabled={page + 1 >= courts.totalPages} onClick={() => setPage((value) => value + 1)}>Sau</Button>
              </div>}
            </>}
            <p className="text-xs text-muted-foreground">Lịch sân chưa được tích hợp trên trang này.</p>
          </CardContent>
        </Card>
      </TabsContent>
      <TabsContent value="prices"><Card><CardContent className="pt-6 text-sm text-muted-foreground">Bảng giá sân chưa được tích hợp trên trang này.</CardContent></Card></TabsContent>
      <TabsContent value="facilities"><Card><CardContent className="pt-6 text-sm text-muted-foreground">API cơ sở hiện chưa cung cấp dữ liệu tiện ích.</CardContent></Card></TabsContent>
      <TabsContent value="reviews"><Card><CardContent className="pt-6 text-sm text-muted-foreground">API cơ sở hiện chưa cung cấp dữ liệu đánh giá.</CardContent></Card></TabsContent>
    </Tabs>
    {editing && <VenueEditor venue={venue} onClose={() => setEditing(false)} onSaved={(saved) => { setVenue(saved); setEditing(false); }} />}
    {courtEditor && <CourtEditor venueId={venue.id} court={courtEditor.court} onClose={() => setCourtEditor(null)} onSaved={() => { setCourtEditor(null); setRevision((v) => v + 1); }} />}
  </>;
}
