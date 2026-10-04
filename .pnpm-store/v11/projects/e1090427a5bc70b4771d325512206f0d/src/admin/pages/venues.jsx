import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Clock, MapPin, Plus, Eye, Edit } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { PageHeader, StatusBadge, venueStatusMeta } from '@/components/shared';
import { getAuthClaims, hasPermission } from '@/services/authz';
import { getVenues, venueError } from '@/services/venueService';
import VenueEditor from '@/admin/components/venue-editor';
import VenueDeleteButton from '@/admin/components/venue-delete-button';

export default function VenuesPage() {
  const [result, setResult] = useState({ content: [], totalElements: 0, totalPages: 0 });
  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [status, setStatus] = useState('all');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const [editor, setEditor] = useState(null);
  const { username } = getAuthClaims();

  useEffect(() => {
    const timer = setTimeout(() => { setKeyword(search.trim()); setPage(0); }, 300);
    return () => clearTimeout(timer);
  }, [search]);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getVenues({ keyword, status: status === 'all' ? undefined : status, page, size: 12 }, controller.signal)
      .then(({ data }) => { if (!controller.signal.aborted) setResult(data); })
      .catch((failure) => { if (!controller.signal.aborted) setError(venueError(failure)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [keyword, status, page, revision]);

  return <div className="space-y-6">
    <PageHeader title="Cơ sở & Sân" description={loading || error ? 'Quản lý cơ sở thể thao' : `${result.totalElements} cơ sở`}>
      {hasPermission('CREATE_VENUE') && <Button onClick={() => setEditor({ venue: null })}><Plus className="size-4" /> Thêm cơ sở</Button>}
    </PageHeader>
    <div className="flex flex-col gap-3 md:flex-row">
      <Input aria-label="Tìm cơ sở" placeholder="Tìm tên hoặc địa chỉ cơ sở..." value={search} onChange={(event) => setSearch(event.target.value)} />
      <Select value={status} onValueChange={(value) => { setStatus(value); setPage(0); }}>
        <SelectTrigger className="md:w-48" aria-label="Lọc trạng thái"><SelectValue /></SelectTrigger>
        <SelectContent>
          <SelectItem value="all">Tất cả trạng thái</SelectItem>
          <SelectItem value="ACTIVE">Hoạt động</SelectItem>
          <SelectItem value="INACTIVE">Tạm ngưng</SelectItem>
          <SelectItem value="PENDING">Chờ duyệt</SelectItem>
        </SelectContent>
      </Select>
    </div>
    {loading ? <p role="status">Đang tải cơ sở...</p> : error ? <div role="alert" className="space-y-2">
      <p className="text-destructive">{error}</p><Button variant="outline" onClick={() => setRevision((value) => value + 1)}>Thử lại</Button>
    </div> : <>
      {result.content.length === 0 && <p className="py-8 text-center text-muted-foreground">Không có cơ sở phù hợp.</p>}
      <section className="grid gap-6 grid-cols-1 sm:grid-cols-2 md:grid-cols-3 lg:grid-cols-4" aria-label="Danh sách cơ sở">
        {result.content.map((venue) => {
          const meta = venueStatusMeta[venue.status?.toLowerCase()] || { tone: 'neutral', label: venue.status || 'Chưa có trạng thái' };
          return <Card key={venue.id} className="overflow-hidden pt-0 flex flex-col justify-between">
            <Link to={`/admin/venues/${venue.id}`} className="relative block w-full h-48 sm:h-48 md:h-40 xl:h-40 overflow-hidden bg-muted">
              {venue.imageUrl ? <img src={venue.imageUrl} alt={venue.name} className="size-full object-cover" /> : <div className="grid h-full place-items-center text-muted-foreground">Chưa có hình ảnh</div>}
              <StatusBadge tone={meta.tone} className="absolute left-3 top-3 bg-card">{meta.label}</StatusBadge>
            </Link>
            <CardContent className="p-4 pt-3 space-y-2">
              <Link to={`/admin/venues/${venue.id}`} className="text-base font-bold line-clamp-1 leading-snug block hover:underline">{venue.name}</Link>
              <p className="text-xs text-muted-foreground flex items-center gap-1 line-clamp-1" title={[venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(", ")}><MapPin className="shrink-0 size-3.5 text-primary" />{[venue.address, venue.ward, venue.district, venue.city].filter(Boolean).join(', ')}</p>
              <div className="flex items-center justify-between text-xs text-muted-foreground mt-2"><span className="flex items-center gap-1"><Clock className="mr-1 inline size-4" />{venue.openTime?.slice(0, 5) || '—'} – {venue.closeTime?.slice(0, 5) || '—'}</span><span className="truncate">Chủ: {venue.ownerUsername || 'Chưa có thông tin'}</span></div>
              <div className="flex items-center justify-end gap-1.5 border-t mt-2 pt-3">
                <Button size="sm" className="h-8 px-2 text-xs" variant="outline" nativeButton={false} render={<Link to={`/admin/venues/${venue.id}`} />}><Eye className="size-4 mr-1" /> Chi tiết</Button>
                {hasPermission('UPDATE_OWN_VENUE') && venue.ownerUsername === username && <Button size="sm" className="h-8 px-2 text-xs" variant="outline" onClick={() => setEditor({ venue })}><Edit className="size-4 mr-1" /> Sửa</Button>}
                <VenueDeleteButton className="h-8 px-2 text-xs" venue={venue} onDeleted={() => {
                  if (result.content.length === 1 && page > 0) setPage((value) => value - 1);
                  setRevision((value) => value + 1);
                }} />
              </div>
            </CardContent>
          </Card>;
        })}
      </section>
      {result.totalPages > 1 && <div className="flex items-center justify-center gap-3">
        <Button variant="outline" disabled={page === 0} onClick={() => setPage((value) => value - 1)}>Trước</Button>
        <span>Trang {page + 1} / {result.totalPages}</span>
        <Button variant="outline" disabled={page + 1 >= result.totalPages} onClick={() => setPage((value) => value + 1)}>Sau</Button>
      </div>}
    </>}
    <p className="text-xs text-muted-foreground">Chỉ chủ sở hữu có quyền tương ứng mới được sửa/xóa cơ sở. Không thể xóa cơ sở còn sân hoặc giải đấu. API chưa hỗ trợ đổi trạng thái cơ sở.</p>
    {editor && <VenueEditor venue={editor.venue} onClose={() => setEditor(null)} onSaved={() => { setEditor(null); setRevision((value) => value + 1); }} />}
  </div>;
}
