import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { createCourt, updateCourt, courtError } from '@/services/courtService';
import { uploadVenueImage } from '@/services/venueService';
import { getSports } from '@/services/sportService';
import { showToast } from '@/services/toast';
import ImageCropper from '@/admin/components/image-cropper';
import { Upload } from 'lucide-react';
import { VenueImage } from './venue-ui';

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
  const [imageUrl, setImageUrl] = useState(court?.imageUrl || '');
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
      setImageError('Chọn ảnh JPG, PNG hoặc WEBP không rỗng, tối đa 5 MB.');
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
    if (submitting.current || imageError) return;
    const form = new FormData(event.target);
    const data = {
      venueId,
      name: form.get('name').trim(),
      sportId: Number(form.get('sportId')),
      courtType: form.get('courtType')?.trim() || null,
      imageUrl: imageUrl.trim() || null,
      capacity: form.get('capacity') ? Number(form.get('capacity')) : null,
      pricePerHour: Number(form.get('pricePerHour')),
      peakPricePerHour: Number(form.get('peakPricePerHour')),
      peakStartTime: `${form.get('peakStartTime')}:00`,
      peakEndTime: `${form.get('peakEndTime')}:00`,
      description: form.get('description')?.trim() || null
    };

    if (!data.name || !data.sportId) {
      setError('Vui lòng điền đủ thông tin bắt buộc.');
      return;
    }

    if (['pricePerHour', 'peakPricePerHour'].some((field) => !form.get(field)?.trim() || !Number.isFinite(data[field]) || data[field] < 0 || data[field] > 9999999999.99)) {
      setError('Vui lòng nhập đủ giá giờ thường và giờ cao điểm, không âm và tối đa 9.999.999.999,99 đồng.');
      return;
    }

    submitting.current = true;
    if (data.peakStartTime >= data.peakEndTime) {
      submitting.current = false;
      setError('Giờ cao điểm bắt đầu phải trước giờ kết thúc.');
      return;
    }
    setSaving(true);
    setError('');

    try {
      if (imageFile && !uploadedImage.current) {
        const imageRes = await uploadVenueImage(imageFile);
        uploadedImage.current = imageRes.data.imageUrl;
      }
      if (uploadedImage.current) data.imageUrl = uploadedImage.current;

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
        <DialogContent className="venue-dialog venue-dialog-wide">
          <DialogHeader><DialogTitle>Căn chỉnh ảnh sân</DialogTitle><DialogDescription>Chọn vùng ảnh muốn hiển thị.</DialogDescription></DialogHeader>
          <div className="venue-dialog-scroll">
          <ImageCropper 
            file={croppingFile} 
            onCrop={(cropped, preview) => { setImageFile(cropped); setImagePreview(preview); setCroppingFile(null); }} 
            onCancel={() => { setCroppingFile(null); if (imageInput.current) imageInput.current.value = ''; }} 
          />
          </div>
        </DialogContent>
      </Dialog>
    );
  }

  return <Dialog open onOpenChange={(open) => { if (!open && !saving) onClose(); }}>
    <DialogContent className="venue-dialog venue-editor-dialog" showCloseButton={!saving}>
      <DialogHeader><DialogTitle>{court ? 'Chỉnh sửa sân thể thao' : 'Thêm sân thể thao mới'}</DialogTitle><DialogDescription>Thông tin sân thuộc cơ sở. Lịch và bảng giá được cấu hình riêng sau khi lưu.</DialogDescription></DialogHeader>
      <form onSubmit={submit} className="venue-editor-form">
        <div className="venue-editor-body" role="region" aria-label="Thông tin sân">
        <fieldset disabled={saving} className="venue-editor-fields">
          <label className="venue-field"><span>Tên sân <b>*</b></span><Input name="name" defaultValue={court?.name || ''} required maxLength={200} placeholder="Nhập tên sân..." /></label>
          <label className="venue-field"><span>Môn thể thao <b>*</b></span><select name="sportId" defaultValue={court?.sportId || ''} required disabled={loadingSports}><option value="" disabled>{loadingSports ? 'Đang tải...' : 'Chọn môn thể thao...'}</option>{sports.map((sport) => <option key={sport.id} value={sport.id}>{sport.name}</option>)}</select></label>
          <label className="venue-field"><span>Loại sân</span><Input name="courtType" defaultValue={court?.courtType || ''} maxLength={100} placeholder="VD: Sân 5 người, sân trong nhà..." /></label>
          <label className="venue-field"><span>Sức chứa</span><Input name="capacity" type="number" min={1} step={1} defaultValue={court?.capacity || ''} placeholder="Số người tối đa" /></label>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="venue-field"><span>Giá giờ thường (VNĐ/giờ) <b>*</b></span><Input name="pricePerHour" type="number" min={0} max="9999999999.99" step="0.01" defaultValue={court?.pricePerHour ?? ''} required placeholder="VD: 100000" /></label>
            <label className="venue-field"><span>Giá giờ cao điểm (VNĐ/giờ) <b>*</b></span><Input name="peakPricePerHour" type="number" min={0} max="9999999999.99" step="0.01" defaultValue={court?.peakPricePerHour ?? ''} required placeholder="VD: 150000" /></label>
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="venue-field">Cao điểm từ<Input name="peakStartTime" type="time" required defaultValue={court?.peakStartTime?.slice(0, 5) || '17:00'} /></label>
            <label className="venue-field">Cao điểm đến<Input name="peakEndTime" type="time" required defaultValue={court?.peakEndTime?.slice(0, 5) || '21:00'} /></label>
          </div>
          <p className="venue-field-help">Giá và giờ cao điểm lưu theo sân. Để áp dụng cho lịch, mở bảng giá và xác nhận Áp dụng bảng giá; sửa sân không tự thay thế bảng giá đã có.</p>
          <label className="venue-field"><span>Mô tả chi tiết</span><textarea name="description" rows={3} defaultValue={court?.description || ''} placeholder="Thông tin mặt sân, kích thước..." /></label>
          <div className="venue-field"><label htmlFor="court-image-url">Hình ảnh sân</label>
            <div className="venue-upload-row"><div className="venue-upload-preview"><VenueImage src={imagePreview || imageUrl} name="Ảnh xem trước sân" /></div><Input id="court-image-url" type="url" placeholder="Nhập link ảnh sân hoặc tải lên..." value={imageUrl} disabled={Boolean(imageFile)} onChange={(event) => setImageUrl(event.target.value)} /><Button type="button" variant="outline" size="icon" aria-label="Tải ảnh sân" onClick={() => imageInput.current?.click()}><Upload size={16} /></Button></div>
            <input ref={imageInput} type="file" hidden accept="image/jpeg,image/png,image/webp" onChange={selectImage} />
            <small>JPG, PNG hoặc WEBP tối đa 5 MB. Căn chỉnh ảnh sau khi chọn.</small>
            {imageFile && <small>Ảnh đã chọn: {imageFile.name}</small>}{imageError && <p role="alert" className="text-destructive">{imageError}</p>}{(imageFile || imageError) && <Button type="button" variant="outline" onClick={cancelImage}>Hủy chọn ảnh mới</Button>}
          </div>
          <label className="venue-field"><span>Trạng thái</span><select disabled value={court?.status || 'AVAILABLE'}><option value="AVAILABLE">Hoạt động</option><option value="MAINTENANCE">Bảo trì</option><option value="INACTIVE">Tạm ngưng</option></select><small>Đổi trạng thái bằng mục Quản lý trạng thái sân tại trang chi tiết cơ sở.</small></label>
          {error && <p role="alert" className="venue-error">{error}</p>}
        </fieldset>
        </div>
        <footer className="venue-editor-footer"><Button type="button" variant="outline" disabled={saving} onClick={onClose}>Hủy</Button><Button type="submit" disabled={saving || loadingSports || Boolean(imageError)}>{saving ? 'Đang lưu...' : court ? 'Lưu thay đổi' : 'Tạo mới'}</Button></footer>
      </form>
    </DialogContent>
  </Dialog>;
}
