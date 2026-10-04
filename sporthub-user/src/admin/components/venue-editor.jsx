import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { createVenue, updateVenue, uploadVenueImage, venueError } from '@/services/venueService';
import { showToast } from '@/services/toast';
import ImageCropper from '@/admin/components/image-cropper';
import { getVietnamProvinces, getVietnamWards } from '@/services/vietnam-address';

const fields = [
  { name: 'name', label: 'Tên cơ sở', required: true, maxLength: 200 },
  { name: 'address', label: 'Số nhà, tên đường', required: true, maxLength: 255 },
  { name: 'phone', label: 'Số điện thoại', maxLength: 20 },
  { name: 'openTime', label: 'Giờ mở cửa', type: 'time', step: 1 },
  { name: 'closeTime', label: 'Giờ đóng cửa', type: 'time', step: 1 },
];

export default function VenueEditor({ venue, onClose, onSaved }) {
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const submitting = useRef(false);
  const imageInput = useRef(null);
  const uploadedImage = useRef(null);
  const [imageFile, setImageFile] = useState(null);
  const [imagePreview, setImagePreview] = useState('');
  const [croppingFile, setCroppingFile] = useState(null);
  const [imageError, setImageError] = useState('');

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
    setImageFile(file);
  };

  const cancelImage = () => {
    setImageFile(null);
    setImageError('');
    uploadedImage.current = null;
    if (imageInput.current) imageInput.current.value = '';
  };
  const [address, setAddress] = useState({ city: venue?.city || '', district: venue?.district || '', ward: venue?.ward || '' });
  const [provinces, setProvinces] = useState([]);
  const [wards, setWards] = useState([]);
  const [loadingProvinces, setLoadingProvinces] = useState(true);
  const [loadingWards, setLoadingWards] = useState(false);
  const [provinceError, setProvinceError] = useState('');
  const [wardError, setWardError] = useState('');
  const [addressRevision, setAddressRevision] = useState(0);
  const province = provinces.find((item) => item.name === address.city);
  const districts = province?.districts || [];
  const district = districts.find((item) => item.name === address.district);
  const districtCode = district?.code;

  useEffect(() => {
    let active = true;
    setLoadingProvinces(true);
    setProvinceError('');
    getVietnamProvinces({ strict: true })
      .then((data) => { if (active) setProvinces(data); })
      .catch(() => { if (active) setProvinceError('Không tải được tỉnh/thành phố. Vui lòng thử lại.'); })
      .finally(() => { if (active) setLoadingProvinces(false); });
    return () => { active = false; };
  }, [addressRevision]);

  useEffect(() => {
    const controller = new AbortController();
    setWards([]);
    setWardError('');
    setLoadingWards(Boolean(districtCode));
    if (districtCode) {
      getVietnamWards(districtCode, controller.signal)
        .then((data) => { if (!controller.signal.aborted) setWards(data); })
        .catch(() => { if (!controller.signal.aborted) setWardError('Không tải được phường/xã. Vui lòng thử lại.'); })
        .finally(() => { if (!controller.signal.aborted) setLoadingWards(false); });
    }
    return () => controller.abort();
  }, [districtCode, addressRevision]);

  const addressFields = [
    { name: 'city', label: 'Tỉnh / Thành phố', options: provinces, disabled: loadingProvinces || Boolean(provinceError) },
    { name: 'district', label: 'Quận / Huyện', options: districts, disabled: loadingProvinces || !province },
    { name: 'ward', label: 'Phường / Xã', options: wards, disabled: loadingProvinces || !districtCode || loadingWards || Boolean(wardError) },
  ];

  const changeAddress = (name, value) => {
    setError('');
    if (name === 'city') {
      setAddress({ city: value, district: '', ward: '' });
      setWards([]);
    } else if (name === 'district') {
      setAddress((current) => ({ ...current, district: value, ward: '' }));
      setWards([]);
    } else {
      setAddress((current) => ({ ...current, ward: value }));
    }
  };

  const submit = async (event) => {
    event.preventDefault();
    if (submitting.current || imageError) return;
    const data = Object.fromEntries(new FormData(event.currentTarget));
    for (const name of ['city', 'district', 'ward']) data[name] = address[name] || null;
    for (const field of fields) data[field.name] = data[field.name]?.trim() || null;
    data.latitude = venue?.latitude ?? null;
    data.longitude = venue?.longitude ?? null;
    data.imageUrl = venue?.imageUrl || null;
    for (const field of ['openTime', 'closeTime']) {
      if (data[field]?.length === 5) data[field] += ':00';
    }
    if (!data.name || !data.address) {
      setError('Tên cơ sở và địa chỉ không được để trống.');
      return;
    }
    if (!data.city || !data.district || !data.ward) {
      setError('Vui lòng chọn đầy đủ tỉnh/thành phố, quận/huyện và phường/xã.');
      return;
    }
    if (data.openTime && data.closeTime && data.openTime >= data.closeTime) {
      setError('Giờ mở cửa phải trước giờ đóng cửa.');
      return;
    }
    submitting.current = true;
    setSaving(true);
    setError('');
    try {
      if (imageFile) {
        if (uploadedImage.current?.file !== imageFile) {
          const response = await uploadVenueImage(imageFile);
          uploadedImage.current = { file: imageFile, url: response.data.imageUrl };
        }
        data.imageUrl = uploadedImage.current.url;
      }
      const response = venue ? await updateVenue(venue.id, data) : await createVenue(data);
      showToast(venue ? 'Đã cập nhật cơ sở.' : 'Đã tạo cơ sở.', 'success');
      onSaved(response.data);
    } catch (failure) {
      setError(venueError(failure));
    } finally {
      submitting.current = false;
      setSaving(false);
    }
  };

  if (croppingFile) {
    return <Dialog open onOpenChange={(open) => { if (!open) { setCroppingFile(null); if (imageInput.current) imageInput.current.value = ''; } }}>
      <DialogContent className="sm:max-w-yl max-h[90vh] overflow-y-auto">
        <ImageCropper file={croppingFile} onCrop={(cropped, preview) => { setImageFile(cropped); setImagePreview(preview); setCroppingFile(null); }} onCancel={() => { setCroppingFile(null); if (imageInput.current) imageInput.current.value = ''; }} />
      </DialogContent>
    </Dialog>;
  }

  return <Dialog open onOpenChange={(open) => { if (!open && !saving) onClose(); }}>
    <DialogContent className="sm:max-w-xl max-h-[90vh] overflow-y-auto" showCloseButton={!saving}>
      <DialogHeader>
        <DialogTitle>{venue ? 'Sửa cơ sở' : 'Thêm cơ sở'}</DialogTitle>
        <DialogDescription>Cơ sở thuộc tài khoản tạo cơ sở. Trạng thái do hệ thống quản lý.</DialogDescription>
      </DialogHeader>
      <form onSubmit={submit} className="space-y-4">
        <fieldset disabled={saving} className="grid gap-4 sm:grid-cols-2">
          {addressFields.map((field) => <label key={field.name} className="space-y-1 text-sm">
            <span>{field.label} *</span>
            <select
              name={field.name}
              value={address[field.name]}
              disabled={field.disabled}
              required
              onChange={(event) => changeAddress(field.name, event.target.value)}
              className="h-9 w-full rounded-md border bg-background px-2 text-sm disabled:opacity-50"
            >
              <option value="">{loadingProvinces || (field.name === 'ward' && loadingWards) ? 'Đang tải...' : `Chọn ${field.label.toLowerCase()}`}</option>
              {address[field.name] && !field.options.some((option) => option.name === address[field.name]) && <option value={address[field.name]}>{address[field.name]} (đã lưu)</option>}
              {field.options.map((option) => <option key={option.code} value={option.name}>{option.name}</option>)}
            </select>
          </label>)}
          {(provinceError || wardError) && <div role="alert" className="space-y-2 sm:col-span-2">
            <p className="text-sm text-destructive">{provinceError || wardError}</p>
            <Button type="button" variant="outline" onClick={() => setAddressRevision((value) => value + 1)}>Tải lại địa chỉ</Button>
          </div>}
          <p className="text-xs text-muted-foreground sm:col-span-2">Danh mục địa chỉ dùng cấu trúc tỉnh/thành – quận/huyện – phường/xã (API v1) để khớp dữ liệu dự án. Số nhà, tên đường nhập bên dưới.</p>
          {fields.map(({ label, ...field }) => <label key={field.name} className="space-y-1 text-sm">
            <span>{label}{field.required ? ' *' : ''}</span>
            <Input {...field} defaultValue={venue?.[field.name] ?? ''} />
          </label>)}
          <div className="space-y-2 text-sm sm:col-span-2">
            <label htmlFor="venue-image" className="block">Ảnh cơ sở</label>
            <Input id="venue-image" ref={imageInput} type="file" accept="image/jpeg,image/png,image/webp" onChange={selectImage} aria-describedby="venue-image-help" />
            <p id="venue-image-help" className="text-xs text-muted-foreground">Chọn ảnh JPG, PNG hoặc WEBP, tối đa 5 MB. Ảnh được tải lên khi lưu cơ sở.</p>
            {(imagePreview || venue?.imageUrl) && <img src={imagePreview || venue.imageUrl} alt="Ảnh xem trước của cơ sở" className="aspect-video w-full rounded-md border object-cover" />}
            {imageFile && <p className="break-all text-xs">Ảnh đã chọn: {imageFile.name}</p>}
            {imageError && <p role="alert" className="text-destructive">{imageError}</p>}
            {(imageFile || imageError) && <Button type="button" variant="outline" onClick={cancelImage}>Hủy chọn ảnh mới</Button>}
          </div>
          <label className="space-y-1 text-sm sm:col-span-2">
            <span>Mô tả</span>
            <textarea name="description" defaultValue={venue?.description || ''} className="w-full rounded-md border p-2" rows={3} />
          </label>
        </fieldset>
        {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
        <div className="flex justify-end gap-2">
          <Button type="button" variant="outline" disabled={saving} onClick={onClose}>Hủy</Button>
          <Button type="submit" disabled={saving || Boolean(imageError)}>{saving ? 'Đang lưu...' : 'Lưu cơ sở'}</Button>
        </div>
      </form>
    </DialogContent>
  </Dialog>;
}
