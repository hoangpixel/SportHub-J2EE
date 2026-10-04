const fs = require('fs');
const courtEditorCode = \import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { createCourt, updateCourt, courtError } from '@/services/courtService';
import { uploadVenueImage } from '@/services/venueService';
import { getSports } from '@/services/sportService';
import { showToast } from '@/services/toast';
import ImageCropper from '@/admin/components/image-cropper';

export default function CourtEditor({ venueId, court, onClose, onSaved }) {
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const submitting = useRef(false);
  const imageInput = useRef(null);
  const uploadedImage = useRef(null);
  const [imageFile, setImageFile] = useState(null);
  const [imagePreview, setImagePreview] = useState('');
  const [croppingFile, setCroppingFile] = useState(null);
  const [imageError, setImageError] = useState('');
  const [sports, setSports] = useState([]);
  const [loadingSports, setLoadingSports] = useState(true);

  useEffect(() => {
    let active = true;
    getSports().then(res => { if (active) setSports(res.data?.content ?? res.data); })
      .catch(() => { if (active) setError('Không tải được danh sách môn thể thao.'); })
      .finally(() => { if (active) setLoadingSports(false); });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    if (!imageFile) {
      setImagePreview('');
      return;
    }
    const preview = URL.createObjectURL(imageFile);
    setImagePreview(preview);
    return () => URL.revokeObjectURL(preview);
  }, [imageFile]);

  const selectImage = (event) => {
    const file = event.target.files?.[0];
    if (!file) return;
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type) || file.size === 0 || file.size > 5 * 1024 * 1024) {
      setImageError('Chọn ảnh JPG, PNG hoặc WEBP không rỗng, tối đa 5MB.');
      event.target.value = '';
      return;
    }
    setImageError('');
    setError('');
    uploadedImage.current = null;
    setCroppingFile(file);
  };

  const cancelImage = () => {
    setImageFile(null);
    setImageError('');
    uploadedImage.current = null;
    if (imageInput.current) imageInput.current.value = '';
  };

  const submit = async (event) => {
    event.preventDefault();
    if (submitting.current) return;
    const form = new FormData(event.target);
    const data = {
      venueId,
      name: form.get('name').trim(),
      sportId: Number(form.get('sportId')),
      courtType: form.get('courtType')?.trim() || null,
      capacity: form.get('capacity') ? Number(form.get('capacity')) : null,
      description: form.get('description')?.trim() || null
    };

    if (!data.name || !data.sportId) {
      setError('Vui lòng điền đủ thông tin bắt buộc.');
      return;
    }

    submitting.current = true;
    setSaving(true);
    setError('');

    try {
      if (imageFile && !uploadedImage.current) {
        const imageRes = await uploadVenueImage(imageFile);
        uploadedImage.current = imageRes.data.imageUrl;
      }
      if (uploadedImage.current) data.image = uploadedImage.current;

      const response = court ? await updateCourt(court.id, data) : await createCourt(data);
      showToast(court ? 'Đã cập nhật sân.' : 'Đã tạo sân.', 'success');
      onSaved(response.data);
    } catch (failure) {
      setError(courtError(failure));
    } finally {
      submitting.current = false;
      setSaving(false);
    }
  };

  if (croppingFile) {
    return (
      <Dialog open onOpenChange={(open) => { if (!open) { setCroppingFile(null); if (imageInput.current) imageInput.current.value = ''; } }}>
        <DialogContent className=\sm:max-w-xl max-h-[90vh] overflow-y-auto\>
          <ImageCropper 
            file={croppingFile} 
            onCrop={(cropped, preview) => { setImageFile(cropped); setImagePreview(preview); setCroppingFile(null); }} 
            onCancel={() => { setCroppingFile(null); if (imageInput.current) imageInput.current.value = ''; }} 
          />
        </DialogContent>
      </Dialog>
    );
  }

  return (
    <Dialog open onOpenChange={(open) => { if (!open && !saving) onClose(); }}>
      <DialogContent className=\sm:max-w-xl max-h-[90vh] overflow-y-auto\ showCloseButton={!saving}>
        <DialogHeader>
          <DialogTitle>{court ? 'Sửa sân' : 'Thêm sân'}</DialogTitle>
          <DialogDescription>Nhập thông tin chi tiết cho sân tại cơ sở.</DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className=\space-y-4\>
          <fieldset disabled={saving} className=\grid gap-4 sm:grid-cols-2\>
            <label className=\space-y-1 text-sm sm:col-span-2\>
              <span>Tên sân *</span>
              <Input name=\
ame\ defaultValue={court?.name ?? ''} required maxLength={200} />
            </label>
            <label className=\space-y-1 text-sm\>
              <span>Môn thể thao *</span>
              <select
                name=\sportId\
                defaultValue={court?.sportId ?? ''}
                required
                className=\h-9 w-full rounded-md border bg-background px-2 text-sm disabled:opacity-50\
              >
                <option value=\\ disabled>{loadingSports ? 'Đang tải...' : 'Chọn môn thể thao'}</option>
                {sports.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
              </select>
            </label>
            <label className=\space-y-1 text-sm\>
              <span>Loại sân (Ví dụ: 5 người, Sân đất nện...)</span>
              <Input name=\courtType\ defaultValue={court?.courtType ?? ''} maxLength={100} />
            </label>
            <label className=\space-y-1 text-sm\>
              <span>Sức chứa</span>
              <Input type=\
umber\ name=\capacity\ defaultValue={court?.capacity ?? ''} min={1} />
            </label>
            <div className=\space-y-2 text-sm sm:col-span-2\>
              <label htmlFor=\court-image\ className=\lock\>Ảnh sân</label>
              <Input id=\court-image\ ref={imageInput} type=\ile\ accept=\image/jpeg,image/png,image/webp\ onChange={selectImage} aria-describedby=\court-image-help\ />
              <p id=\court-image-help\ className=\	ext-xs text-muted-foreground\>Chọn ảnh JPG, PNG hoặc WEBP, tối đa 5 MB. Căn chỉnh ảnh 16:9 sau khi chọn.</p>
              {(imagePreview || court?.imageUrl || court?.image) && <img src={imagePreview || court?.imageUrl || court?.image} alt=\Ảnh xem trước của sân\ className=\spect-[16/10] w-full rounded-md border object-cover\ />}
              {imageFile && <p className=\reak-all text-xs\>Ảnh đã chọn: {imageFile.name}</p>}
              {imageError && <p role=\lert\ className=\	ext-destructive\>{imageError}</p>}
              {(imageFile || imageError) && <Button type=\utton\ variant=\outline\ onClick={cancelImage}>Hủy chọn ảnh mới</Button>}
            </div>
          </fieldset>
          {error && <p role=\lert\ className=\	ext-sm text-destructive\>{error}</p>}
          <div className=\lex justify-end gap-2\>
            <Button type=\utton\ variant=\outline\ disabled={saving} onClick={onClose}>Hủy</Button>
            <Button type=\submit\ disabled={saving || Boolean(imageError)}>{saving ? 'Đang lưu...' : 'Lưu sân'}</Button>
          </div>
        </form>
      </DialogContent>
    </Dialog>
  );
}
\;

fs.writeFileSync('sporthub-user/src/admin/components/court-editor.jsx', courtEditorCode);