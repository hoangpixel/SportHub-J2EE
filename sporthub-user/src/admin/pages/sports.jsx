import { useEffect, useState } from 'react';
import { hasPermission } from '@/services/authz';
import BatchImportExportButton from '@/components/batch/BatchImportExportButton';
import SportRankBackfillDialog from '@/admin/components/SportRankBackfillDialog';
import {
  ChevronLeft,
  ChevronRight,
  Loader2,
  Pencil,
  Plus,
  Search,
  Trash2,
  UserPlus,
  Volleyball,
} from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';

import {
  createSport,
  deleteSport,
  getSports,
  updateSport,
  updateSportIcon,
} from '@/services/sportService';

import { showErrorAlert, showToast } from '@/services/toast';

import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';

import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';

import { ConfirmDeleteModal, PageHeader, StatusBadge } from '@/components/shared';

export function SportIcon({
  src,
  alt,
  className = 'size-10 rounded-lg border',
  iconClassName = 'size-5',
}) {
  const [failed, setFailed] = useState(false);
  useEffect(() => setFailed(false), [src]);
  return (
    <div
      className={`flex shrink-0 items-center justify-center overflow-hidden bg-muted ${className}`}
    >
      {src && !failed ? (
        <img
          src={src}
          alt={alt}
          className="size-full object-cover"
          onError={() => setFailed(true)}
        />
      ) : (
        <Volleyball
          aria-label={`Biểu tượng mặc định: ${alt}`}
          className={`${iconClassName} text-muted-foreground`}
        />
      )}
    </div>
  );
}

export default function SportsPage() {
  const emptySportForm = {
    name: '',
    description: '',
    defaultMatchDurationMinutes: '',
  };

  const [sportForm, setSportForm] = useState(emptySportForm);
  const [iconFile, setIconFile] = useState(null);
  const [iconPreview, setIconPreview] = useState('');

  const [sports, setSports] = useState([]);

  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');

  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);

  const [loading, setLoading] = useState(true);
  const [confirmedInactive, setConfirmedInactive] = useState(false);
  const [saving, setSaving] = useState(false);

  const [formOpen, setFormOpen] = useState(false);
  const [editingSport, setEditingSport] = useState(null);
  const deactivating = editingSport?.status === 'ACTIVE' && sportForm.status === 'INACTIVE';

  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);
  const [rankBackfillSport, setRankBackfillSport] = useState(null);

  const pageSize = 10;

  const canCreateSport = hasPermission('CREATE_SPORT');
  const canUpdateSport = hasPermission('UPDATE_SPORT');
  const canDeleteSport = hasPermission('DELETE_SPORT');
  const canBackfillRank = hasPermission('MANAGE_RANK_SEASONS');




  const loadSports = async () => {
    try {
      setLoading(true);

      const response = await getSports(keyword, page, pageSize);

      const data = response.data;

      setSports(data.content || []);
      setTotalPages(data.totalPages || 0);
      setTotalElements(data.totalElements || 0);
    } catch (error) {
      console.error('Lỗi tải môn thể thao:', error);

      showErrorAlert(
        'Không thể tải môn thể thao',
        error.response?.data?.message || 'Đã xảy ra lỗi khi tải dữ liệu.',
      );
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadSports();
  }, [keyword, page]);




  useEffect(() => {
    const timer = setTimeout(() => {
      setPage(0);
      setKeyword(search.trim());
    }, 400);

    return () => clearTimeout(timer);
  }, [search]);




  const openCreate = () => {
    setEditingSport(null);
    setSportForm(emptySportForm);
    setIconFile(null);
    setIconPreview('');
    setFormOpen(true);
  };




  const openEdit = (sport) => {
    setEditingSport(sport);
    setConfirmedInactive(false);

    setSportForm({
      name: sport.name || '',
      status: sport.status,
      description: sport.description || '',
      defaultMatchDurationMinutes: sport.defaultMatchDurationMinutes || '',
    });

    setIconFile(null);
    setIconPreview(sport.iconUrl || '');

    setFormOpen(true);
  };

  const handleSelectIcon = (event) => {
    const file = event.target.files?.[0];

    if (!file) {
      return;
    }

    if (!file.type.startsWith('image/')) {
      showErrorAlert('File không hợp lệ', 'Vui lòng chọn một file hình ảnh.');

      event.target.value = '';
      return;
    }

    setIconFile(file);

    const previewUrl = URL.createObjectURL(file);
    setIconPreview(previewUrl);
  };




  const handleSubmit = async (event) => {
    event.preventDefault();
    if (deactivating && !confirmedInactive) return;

    if (!sportForm.name.trim()) {
      showErrorAlert('Thiếu thông tin', 'Tên môn thể thao không được để trống.');
      return;
    }

    const duration = Number(sportForm.defaultMatchDurationMinutes);

    if (!duration || duration <= 0) {
      showErrorAlert('Thời lượng không hợp lệ', 'Thời lượng trận phải lớn hơn 0 phút.');
      return;
    }

    try {
      setSaving(true);

      const payload = {
        name: sportForm.name.trim(),
        description: sportForm.description?.trim() || null,



        iconUrl: editingSport?.iconUrl || null,

        defaultMatchDurationMinutes: duration,
        ...(editingSport && editingSport.status !== sportForm.status
          ? { status: sportForm.status }
          : {}),
      };

      let savedSport;

      if (editingSport) {
        const response = await updateSport(editingSport.id, payload);

        savedSport = response.data;
      } else {
        const response = await createSport(payload);
        savedSport = response.data;
      }


      if (iconFile) {
        const iconResponse = await updateSportIcon(savedSport.id, iconFile);

        savedSport = iconResponse.data;
      }

      showToast(editingSport ? 'Cập nhật môn thể thao thành công' : 'Thêm môn thể thao thành công');

      setFormOpen(false);
      setEditingSport(null);
      setSportForm(emptySportForm);
      setIconFile(null);
      setIconPreview('');

      await loadSports();
    } catch (error) {
      console.error('Lỗi lưu môn thể thao:', error);

      showErrorAlert(
        'Không thể lưu môn thể thao',
        error.response?.data?.message || 'Đã xảy ra lỗi khi lưu dữ liệu.',
      );
    } finally {
      setSaving(false);
    }
  };




  const handleDelete = async () => {
    if (!deleteTarget) {
      return;
    }

    try {
      setDeleting(true);

      await deleteSport(deleteTarget.id);

      showToast('Xóa môn thể thao thành công');

      setDeleteTarget(null);



      if (sports.length === 1 && page > 0) {
        setPage((current) => current - 1);
      } else {
        await loadSports();
      }
    } catch (error) {
      console.error('Lỗi xóa môn thể thao:', error);

      showErrorAlert(
        'Không thể xóa môn thể thao',
        error.response?.data?.message || 'Môn thể thao có thể đang được sử dụng.',
      );
    } finally {
      setDeleting(false);
    }
  };

  return (
    <>
      <PageHeader title="Môn thể thao" description="Quản lý danh mục môn thể thao của SportHub">
        {(canCreateSport || hasPermission('VIEW_SPORTS')) && (
          <BatchImportExportButton
            resource="SPORT"
            filters={{ keyword }}
            onImportComplete={loadSports}
          />
        )}
        {canCreateSport && (
          <Button onClick={openCreate}>
            <Plus className="size-4" />
            Thêm môn thể thao
          </Button>
        )}
      </PageHeader>


      <section className="grid gap-4 sm:grid-cols-2">
        <Card>
          <CardContent className="flex items-center gap-3">
            <span className="flex size-10 items-center justify-center rounded-lg bg-primary/10 text-primary">
              <Volleyball className="size-5" />
            </span>

            <div>
              <p className="text-sm font-semibold">{totalElements} môn thể thao</p>

              <p className="text-xs text-muted-foreground">Tổng số danh mục hiện có</p>
            </div>
          </CardContent>
        </Card>

        <Card>
          <CardContent className="flex items-center gap-3">
            <span className="flex size-10 items-center justify-center rounded-lg bg-success/10 text-success-ink">
              <Volleyball className="size-5" />
            </span>

            <div>
              <p className="text-sm font-semibold">
                {sports.filter((sport) => sport.status === 'ACTIVE').length}{" "}{"đang hoạt động"}
              </p>

              <p className="text-xs text-muted-foreground">Trên trang hiện tại</p>
            </div>
          </CardContent>
        </Card>
      </section>


      <Card>
        <CardHeader className="flex-col gap-3 md:flex-row md:items-center md:justify-between">
          <div>
            <CardTitle>Danh sách môn thể thao</CardTitle>

            <CardDescription>{totalElements} môn thể thao</CardDescription>
          </div>

          <div className="relative">
            <Search className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />

            <Input
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Tìm tên môn thể thao..."
              className="h-9 w-64 pl-8"
            />
          </div>
        </CardHeader>

        <CardContent className="p-0">
          {loading ? (
            <div className="flex min-h-64 items-center justify-center gap-2 text-muted-foreground">
              <Loader2 className="size-5 animate-spin text-primary" />

              <span className="text-sm">Đang tải môn thể thao...</span>
            </div>
          ) : sports.length === 0 ? (
            <div className="py-14 text-center text-sm text-muted-foreground">
              Không tìm thấy môn thể thao.
            </div>
          ) : (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead className="pl-4">Icon</TableHead>

                  <TableHead>Môn thể thao</TableHead>

                  <TableHead>Mô tả</TableHead>

                  <TableHead className="text-center">Thời lượng</TableHead>

                  <TableHead>Trạng thái</TableHead>

                  <TableHead className="text-center">Hành động</TableHead>
                </TableRow>
              </TableHeader>

              <TableBody>
                {sports.map((sport) => (
                  <TableRow key={sport.id}>

                    <TableCell className="pl-4">
                      <SportIcon src={sport.iconUrl} alt={sport.name} />
                    </TableCell>


                    <TableCell>
                      <div className="flex flex-col">
                        <span className="text-sm font-semibold">{sport.name}</span>

                        <span className="font-mono text-[11px] text-muted-foreground">
                          #{String(sport.id).padStart(4, '0')}
                        </span>
                      </div>
                    </TableCell>


                    <TableCell>
                      <p className="max-w-xs truncate text-sm text-muted-foreground">
                        {sport.description || 'Chưa có mô tả'}
                      </p>
                    </TableCell>


                    <TableCell className="text-center">
                      <span className="font-mono text-sm">
                        {sport.defaultMatchDurationMinutes}{" "}{"phút"}
                      </span>
                    </TableCell>


                    <TableCell>
                      {sport.status === 'ACTIVE' ? (
                        <StatusBadge tone="success">Hoạt động</StatusBadge>
                      ) : (
                        <StatusBadge tone="neutral">Không hoạt động</StatusBadge>
                      )}
                    </TableCell>


                    <TableCell>
                      <div className="flex flex-wrap items-center justify-center gap-2">
                        {canUpdateSport && (
                          <Button size="sm" variant="outline" onClick={() => openEdit(sport)}>
                            <Pencil className="size-4" />
                            Sửa
                          </Button>
                        )}

                        {canDeleteSport && (
                          <Button
                            size="sm"
                            variant="destructive"
                            onClick={() => setDeleteTarget(sport)}
                          >
                            <Trash2 className="size-4" />
                            Xóa
                          </Button>
                        )}

                        {canBackfillRank && (
                          <Button size="sm" variant="outline" onClick={() => setRankBackfillSport(sport)}
                            aria-label={`Bổ sung Rank cho ${sport.name}`}>
                            <UserPlus className="size-4" aria-hidden="true" />
                            Bổ sung Rank
                          </Button>
                        )}
                        {!canUpdateSport && !canDeleteSport && !canBackfillRank && (
                          <span className="text-xs text-muted-foreground">Chỉ xem</span>
                        )}
                      </div>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}


          {totalPages > 1 && (
            <div className="flex items-center justify-center gap-3 border-t p-4">
              <Button
                variant="outline"
                size="icon-sm"
                disabled={page === 0}
                onClick={() => setPage((current) => Math.max(current - 1, 0))}
              >
                <ChevronLeft className="size-4" />
              </Button>

              <span className="text-xs font-semibold text-muted-foreground">
                Trang {page + 1}{" /"}{" "}{totalPages}
              </span>

              <Button
                variant="outline"
                size="icon-sm"
                disabled={page >= totalPages - 1}
                onClick={() => setPage((current) => current + 1)}
              >
                <ChevronRight className="size-4" />
              </Button>
            </div>
          )}
        </CardContent>
      </Card>


      <Dialog
        open={formOpen}
        onOpenChange={(open) => {
          if (!saving) {
            setFormOpen(open);

            if (!open) {
              setEditingSport(null);
              setIconFile(null);
              setIconPreview('');
            }
          }
        }}
      >
        <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-[550px]">
          <DialogHeader>
            <DialogTitle className="text-xl font-bold">
              {editingSport ? 'Chỉnh sửa môn thể thao' : 'Thêm mới môn thể thao'}
            </DialogTitle>

            <DialogDescription>
              Nhập thông tin và chọn biểu tượng cho môn thể thao.
            </DialogDescription>
          </DialogHeader>

          <form onSubmit={handleSubmit} className="space-y-5 py-2">

            <div className="space-y-1.5">
              <Label htmlFor="sport-name">
                Tên môn thể thao
                <span className="ml-1 text-destructive">*</span>
              </Label>

              <Input
                id="sport-name"
                value={sportForm.name}
                onChange={(event) =>
                  setSportForm((current) => ({
                    ...current,
                    name: event.target.value,
                  }))
                }
                placeholder="VD: Bóng đá"
              />
            </div>


            <div className="space-y-1.5">
              <Label htmlFor="sport-description">Mô tả</Label>

              <Textarea
                id="sport-description"
                value={sportForm.description}
                onChange={(event) =>
                  setSportForm((current) => ({
                    ...current,
                    description: event.target.value,
                  }))
                }
                placeholder="Nhập mô tả môn thể thao..."
                rows={3}
              />
            </div>


            <div className="space-y-1.5">
              <Label htmlFor="sport-duration">
                Thời lượng trận mặc định (phút)
                <span className="ml-1 text-destructive">*</span>
              </Label>

              <Input
                id="sport-duration"
                type="number"
                min="1"
                value={sportForm.defaultMatchDurationMinutes}
                onChange={(event) =>
                  setSportForm((current) => ({
                    ...current,
                    defaultMatchDurationMinutes: event.target.value,
                  }))
                }
                placeholder="VD: 90"
              />
            </div>

            {editingSport && (
              <div className="space-y-2">
                <Label htmlFor="sport-status">Trạng thái</Label>
                <NativeSearchableSelect
                  id="sport-status"
                  aria-label="Trạng thái"
                  value={sportForm.status}
                  onChange={(event) => {
                    setConfirmedInactive(false);
                    setSportForm((current) => ({ ...current, status: event.target.value }));
                  }}
                >
                  <option value="ACTIVE">Hoạt động</option>
                  <option value="INACTIVE">Không hoạt động</option>
                </NativeSearchableSelect>
                {deactivating && (
                  <div className="space-y-2 rounded-lg border bg-muted/30 p-3 text-sm">
                    <p>Môn này sẽ biến mất khỏi lựa chọn cho nghiệp vụ mới. Các bản ghi và trận đã có vẫn được giữ.</p>
                    <p>Giải đã tạo nhưng chưa sinh nhánh đấu chỉ có thể bắt đầu sau khi môn được kích hoạt lại.</p>
                    <label className="flex items-center gap-2 font-medium">
                      <input type="checkbox" checked={confirmedInactive} onChange={(event) => setConfirmedInactive(event.target.checked)} />
                      Xác nhận ngừng hoạt động
                    </label>
                  </div>
                )}
              </div>
            )}

            {canUpdateSport && (
              <div className="space-y-2">
                <Label htmlFor="sport-icon">Icon môn thể thao</Label>

                <div className="rounded-xl border bg-muted/20 p-4">
                  <div className="flex items-center gap-4">
                    <div className="flex size-24 shrink-0 items-center justify-center overflow-hidden rounded-xl border bg-background">
                      <SportIcon
                        src={iconPreview}
                        alt="Xem trước icon"
                        className="size-full"
                        iconClassName="size-10"
                      />
                    </div>

                    <div className="space-y-2">
                      <Input
                        id="sport-icon"
                        type="file"
                        accept="image/*"
                        onChange={handleSelectIcon}
                      />

                      <p className="text-xs text-muted-foreground">
                        Chọn hình ảnh để xem trước trước khi lưu.
                      </p>

                      {iconFile && (
                        <p className="max-w-[300px] truncate text-xs font-medium">
                          {iconFile.name}
                        </p>
                      )}
                    </div>
                  </div>
                </div>
              </div>
            )}

            <DialogFooter className="pt-4">
              <Button
                type="button"
                variant="outline"
                disabled={saving}
                onClick={() => setFormOpen(false)}
              >
                Hủy
              </Button>

              <Button type="submit" disabled={saving || (deactivating && !confirmedInactive)}>
                {saving ? (
                  <>
                    <Loader2 className="size-4 animate-spin" />
                    Đang lưu...
                  </>
                ) : editingSport ? (
                  <>
                    <Pencil className="size-4" />
                    Cập nhật
                  </>
                ) : (
                  <>
                    <Plus className="size-4" />
                    Tạo mới
                  </>
                )}
              </Button>
            </DialogFooter>
          </form>
        </DialogContent>
      </Dialog>


      {rankBackfillSport && (
        <SportRankBackfillDialog key={rankBackfillSport.id} sport={rankBackfillSport}
          onClose={() => setRankBackfillSport(null)} />
      )}
      <ConfirmDeleteModal
        isOpen={Boolean(deleteTarget)}
        onClose={() => {
          if (!deleting) {
            setDeleteTarget(null);
          }
        }}
        title="môn thể thao"
        itemName={deleteTarget?.name || ''}
        onConfirm={handleDelete}
        isLoading={deleting}
      />
    </>
  );
}
