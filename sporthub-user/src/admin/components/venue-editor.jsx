import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import SweetNotice from '@/components/shared/sweet-notice';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { createVenue, updateVenue, uploadVenueImage, venueError } from '@/services/venueService';
import { showToast } from '@/services/toast';
import ImageCropper from '@/admin/components/image-cropper';
import { getVietnamProvinces, getVietnamWards } from '@/services/vietnam-address';
import { Upload } from 'lucide-react';
import { getAuthClaims, hasRole } from '@/services/authz';
import useCurrentUserProfile from '@/hooks/use-current-user-profile';
import api from '@/config/axiosClient';
import { VenueImage } from './venue-ui';
import {
  cleanVenueDescription,
  facilityNamesFromDescription,
  packVenueDescriptionWithFacilities,
} from '@/services/venue-facilities.mjs';
import { VenueLocationPanel } from '@/components/shared/venue-location-panel';
import { SportPicker } from '@/components/shared/sport-picker';
import { venueCoordinatePayload } from '@/services/venue-map.mjs';

const fields = [
  { name: 'name', label: 'Tên cơ sở', required: true, maxLength: 200 },
  { name: 'address', label: 'Số nhà, tên đường', required: true, maxLength: 255 },
  { name: 'phone', label: 'Số điện thoại', maxLength: 20 },
  { name: 'openTime', label: 'Giờ mở cửa', type: 'time', step: 1 },
  { name: 'closeTime', label: 'Giờ đóng cửa', type: 'time', step: 1 },
];

export default function VenueEditor({ venue, onClose, onSaved }) {
  const { allowed } = useOwnerOperations();
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const submitting = useRef(false);
  const imageInput = useRef(null);
  const uploadedImage = useRef(null);
  const [imageFile, setImageFile] = useState(null);
  const [imagePreview, setImagePreview] = useState('');
  const [croppingFile, setCroppingFile] = useState(null);
  const [imageError, setImageError] = useState('');
  const [imageUrl, setImageUrl] = useState(venue?.imageUrl || '');
  const [coordinates, setCoordinates] = useState({
    latitude: venue?.latitude ?? null,
    longitude: venue?.longitude ?? null,
  });
  const [street, setStreet] = useState(venue?.address || '');
  const { username } = getAuthClaims();
  const admin = hasRole(['ROLE_ADMIN']);
  const profile = useCurrentUserProfile(admin ? null : localStorage.getItem('accessToken'));
  const ownerName = profile?.fullName?.trim() || venue?.ownerUsername || username;
  const [owners, setOwners] = useState([]);
  const [ownerId, setOwnerId] = useState(String(venue?.ownerId || ''));
  const [ownerError, setOwnerError] = useState('');
  const [loadingOwners, setLoadingOwners] = useState(admin);
  const [ownerRevision, setOwnerRevision] = useState(0);

  useEffect(() => {
    if (!admin) return;
    const controller = new AbortController();
    setLoadingOwners(true);
    setOwnerError('');
    (async () => {
      const all = [];
      let page = 0;
      let result;
      do {
        result = (
          await api.get('/admin/users', {
            params: { role: 'OWNER', status: 'ACTIVE', size: 100, page },
            signal: controller.signal,
          })
        ).data;
        all.push(...result.content);
        page++;
      } while (!result.last);
      if (!controller.signal.aborted) setOwners(all);
    })()
      .catch(() => {
        if (!controller.signal.aborted) setOwnerError('Không tải được danh sách chủ sở hữu.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoadingOwners(false);
      });
    return () => controller.abort();
  }, [admin, ownerRevision]);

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
    if (
      !['image/jpeg', 'image/png', 'image/webp'].includes(file.type) ||
      file.size === 0 ||
      file.size > 5 * 1024 * 1024
    ) {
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
  const [address, setAddress] = useState({
    city: venue?.city || '',
    district: venue?.district || '',
    ward: venue?.ward || '',
  });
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
      .then((data) => {
        if (active) setProvinces(data);
      })
      .catch(() => {
        if (active) setProvinceError('Không tải được tỉnh/thành phố. Vui lòng thử lại.');
      })
      .finally(() => {
        if (active) setLoadingProvinces(false);
      });
    return () => {
      active = false;
    };
  }, [addressRevision]);

  useEffect(() => {
    const controller = new AbortController();
    setWards([]);
    setWardError('');
    setLoadingWards(Boolean(districtCode));
    if (districtCode) {
      getVietnamWards(districtCode, controller.signal)
        .then((data) => {
          if (!controller.signal.aborted) setWards(data);
        })
        .catch(() => {
          if (!controller.signal.aborted)
            setWardError('Không tải được phường/xã. Vui lòng thử lại.');
        })
        .finally(() => {
          if (!controller.signal.aborted) setLoadingWards(false);
        });
    }
    return () => controller.abort();
  }, [districtCode, addressRevision]);

  const addressFields = [
    {
      name: 'city',
      label: 'Tỉnh / Thành phố',
      options: provinces,
      disabled: loadingProvinces || Boolean(provinceError),
    },
    {
      name: 'district',
      label: 'Quận / Huyện',
      options: districts,
      disabled: loadingProvinces || !province,
    },
    {
      name: 'ward',
      label: 'Phường / Xã',
      options: wards,
      disabled: loadingProvinces || !districtCode || loadingWards || Boolean(wardError),
    },
  ];

  const changeAddress = (name, value) => {
    if (value === address[name]) return;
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
    if (!allowed || submitting.current || imageError) return;
    const data = Object.fromEntries(new FormData(event.currentTarget));
    if (admin) {
      if (!ownerId || loadingOwners || ownerError) {
        setError('Vui lòng chọn chủ sở hữu đang hoạt động.');
        return;
      }
      data.ownerId = Number(ownerId);
    }
    if (venue && facilityNamesFromDescription(venue.description).length)
      data.description = packVenueDescriptionWithFacilities(
        data.description,
        facilityNamesFromDescription(venue.description),
      );
    for (const name of ['city', 'district', 'ward']) data[name] = address[name] || null;
    for (const field of fields) data[field.name] = data[field.name]?.trim() || null;
    try {
      Object.assign(data, venueCoordinatePayload(coordinates));
    } catch (failure) {
      setError(failure.message);
      return;
    }
    data.imageUrl = imageUrl.trim() || null;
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
    return (
      <Dialog
        open
        onOpenChange={(open) => {
          if (!open) {
            setCroppingFile(null);
            if (imageInput.current) imageInput.current.value = '';
          }
        }}
      >
        <DialogContent className="venue-dialog venue-dialog-wide">
          <DialogHeader>
            <DialogTitle>Căn chỉnh ảnh cơ sở</DialogTitle>
            <DialogDescription>Chọn vùng ảnh muốn hiển thị.</DialogDescription>
          </DialogHeader>
          <div className="venue-dialog-scroll">
            <ImageCropper
              file={croppingFile}
              onCrop={(cropped, preview) => {
                setImageFile(cropped);
                setImagePreview(preview);
                setCroppingFile(null);
              }}
              onCancel={() => {
                setCroppingFile(null);
                if (imageInput.current) imageInput.current.value = '';
              }}
            />
          </div>
        </DialogContent>
      </Dialog>
    );
  }

  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open && !saving) onClose();
      }}
    >
      <DialogContent className="venue-dialog venue-editor-dialog" showCloseButton={!saving}>
        <DialogHeader>
          <DialogTitle>
            {venue ? 'Chỉnh sửa cơ sở thể thao' : 'Thêm cơ sở thể thao mới'}
          </DialogTitle>
          <DialogDescription className="sr-only">
            Thông tin cơ sở, địa chỉ, hình ảnh và giờ hoạt động.
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="venue-editor-form">
          <div className="venue-editor-body" role="region" aria-label="Thông tin cơ sở">
            <fieldset disabled={saving || !allowed} className="venue-editor-fields">
              <label className="venue-field">
                <span>
                  Tên cơ sở <b>*</b>
                </span>
                <Input
                  name="name"
                  required
                  maxLength={200}
                  placeholder="Nhập tên cơ sở..."
                  defaultValue={venue?.name || ''}
                />
              </label>
              <label className="venue-field">
                <span>Số điện thoại</span>
                <Input
                  name="phone"
                  type="tel"
                  maxLength={20}
                  placeholder="Nhập hotline cơ sở..."
                  defaultValue={venue?.phone || ''}
                />
              </label>
              <label className="venue-field">
                <span>Mô tả chi tiết</span>
                <textarea
                  name="description"
                  rows={3}
                  placeholder="Nhập giới thiệu, mô tả về cơ sở vật chất..."
                  defaultValue={cleanVenueDescription(venue?.description || '')}
                />
              </label>
              {addressFields.map((field) => {
                const saved = address[field.name];
                const options = field.options.map((option) => ({
                  id: option.name,
                  name: option.name,
                }));
                const value = saved
                  ? (options.find((option) => option.id === saved) ?? {
                      id: saved,
                      name: `${saved} (đã lưu)`,
                    })
                  : null;
                if (value && !options.some((option) => option.id === value.id))
                  options.unshift(value);
                const loading = loadingProvinces || (field.name === 'ward' && loadingWards);
                return (
                  <div key={field.name} className="venue-field">
                    <span aria-hidden="true">
                      {field.label} <b>*</b>
                    </span>
                    <SportPicker
                      sports={options}
                      value={value}
                      onChange={(option) => changeAddress(field.name, option.id)}
                      label={field.label}
                      searchLabel={`Tìm ${field.label.toLocaleLowerCase('vi')}`}
                      placeholder={
                        loading ? 'Đang tải…' : `Chọn ${field.label.toLocaleLowerCase('vi')}…`
                      }
                      disabled={saving || !allowed || field.disabled}
                      loading={loading}
                      hideLabel
                      showHint={false}
                      triggerClassName="h-9 py-0 text-[13px] font-medium"
                    />
                  </div>
                );
              })}
              {(provinceError || wardError) && (
                <SweetNotice>
                  {provinceError || wardError}
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => setAddressRevision((value) => value + 1)}
                  >
                    Tải lại địa chỉ
                  </Button>
                </SweetNotice>
              )}
              <label className="venue-field">
                <span>
                  Số nhà, Tên đường <b>*</b>
                </span>
                <Input
                  name="address"
                  required
                  maxLength={255}
                  placeholder="VD: 123 Nguyễn Huệ"
                  value={street}
                  onChange={(event) => setStreet(event.target.value)}
                />
              </label>
              <div className="venue-field">
                <span>Vị trí trên bản đồ</span>
                <VenueLocationPanel
                  latitude={coordinates.latitude}
                  longitude={coordinates.longitude}
                  address={{ ...address, address: street }}
                  onChange={setCoordinates}
                  disabled={saving || !allowed}
                />
              </div>
              <div className="venue-field">
                <label htmlFor="venue-image-url">Hình ảnh cơ sở</label>
                <div className="venue-upload-row">
                  <div className="venue-upload-preview">
                    <VenueImage src={imagePreview || imageUrl} name="Ảnh xem trước cơ sở" />
                  </div>
                  <Input
                    id="venue-image-url"
                    type="url"
                    placeholder="Nhập link ảnh cơ sở hoặc tải lên..."
                    value={imageUrl}
                    disabled={Boolean(imageFile)}
                    onChange={(event) => setImageUrl(event.target.value)}
                  />
                  <Button
                    type="button"
                    variant="outline"
                    size="icon"
                    onClick={() => imageInput.current?.click()}
                    aria-label="Tải ảnh cơ sở"
                  >
                    <Upload size={16} />
                  </Button>
                </div>
                <input
                  ref={imageInput}
                  type="file"
                  hidden
                  accept="image/jpeg,image/png,image/webp"
                  onChange={selectImage}
                />
                <small>Ảnh JPG, PNG hoặc WEBP tối đa 5 MB. Để trống nếu chưa có ảnh.</small>
                {imageFile && <small>Ảnh đã chọn: {imageFile.name}</small>}
                {imageError && <SweetNotice>{imageError}</SweetNotice>}
                {(imageFile || imageError) && (
                  <Button type="button" variant="outline" onClick={cancelImage}>
                    Hủy chọn ảnh mới
                  </Button>
                )}
              </div>
              <label className="venue-field">
                <span>Giờ mở cửa</span>
                <Input
                  name="openTime"
                  type="time"
                  defaultValue={venue?.openTime?.slice(0, 5) || ''}
                />
              </label>
              <label className="venue-field">
                <span>Giờ đóng cửa</span>
                <Input
                  name="closeTime"
                  type="time"
                  defaultValue={venue?.closeTime?.slice(0, 5) || ''}
                />
              </label>
              {admin ? (
                <div className="venue-field">
                  <label htmlFor="venue-owner">
                    Chủ sở hữu <b>*</b>
                  </label>
                  <NativeSearchableSelect
                    id="venue-owner"
                    required
                    value={ownerId}
                    disabled={loadingOwners || Boolean(ownerError)}
                    onChange={(event) => setOwnerId(event.target.value)}
                  >
                    <option value="">
                      {loadingOwners ? 'Đang tải chủ sở hữu…' : 'Chọn chủ sở hữu…'}
                    </option>
                    {owners.map((owner) => (
                      <option key={owner.id} value={owner.id}>
                        {owner.fullName?.trim() || owner.username}{" · "}
                        {owner.phone?.trim() || 'Chưa có số điện thoại'}
                      </option>
                    ))}
                  </NativeSearchableSelect>
                  {ownerError && (
                    <SweetNotice>
                      {ownerError}
                      <Button
                        type="button"
                        variant="outline"
                        onClick={() => setOwnerRevision((v) => v + 1)}
                      >
                        Thử lại
                      </Button>
                    </SweetNotice>
                  )}
                </div>
              ) : (
                <label className="venue-field">
                  <span>Chủ sở hữu</span>
                  <Input readOnly value={ownerName || ''} />
                </label>
              )}
              <label className="venue-field">
                <span>Trạng thái</span>
                <select disabled value={venue?.status || 'ACTIVE'}>
                  <option value="ACTIVE">Hoạt động</option>
                  <option value="INACTIVE">Tạm ngưng</option>
                  <option value="PENDING">Chờ duyệt</option>
                </select>
                <small>Đổi trạng thái bằng thao tác riêng tại trang chi tiết cơ sở.</small>
              </label>
              {error && <SweetNotice>{error}</SweetNotice>}
            </fieldset>
          </div>
          <footer className="venue-editor-footer">
            <Button type="button" variant="outline" disabled={saving} onClick={onClose}>
              Hủy
            </Button>
            <Button type="submit" disabled={!allowed || saving || Boolean(imageError)}>
              {saving ? 'Đang lưu...' : venue ? 'Lưu thay đổi' : 'Tạo mới'}
            </Button>
          </footer>
        </form>
      </DialogContent>
    </Dialog>
  );
}
