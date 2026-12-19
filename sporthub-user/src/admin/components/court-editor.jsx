import { inactiveSportError, inactiveSportMessage, loadSportsForSelection, requireActiveSport } from '@/services/sport-selection';
import { sortSportOptions } from '@/services/sport-options';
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
import { createCourt, getCourtPrices, updateCourt, courtError } from '@/services/courtService';
import { uploadVenueImage } from '@/services/venueService';
import { showToast } from '@/services/toast';
import ImageCropper from '@/admin/components/image-cropper';
import { Upload } from 'lucide-react';
import { VenueImage } from './venue-ui';
import { courtEditorRates } from './schedule/price-defaults.mjs';
import { RecurringCourtSettings } from './recurring-court-settings';
import Swal from 'sweetalert2';

export default function CourtEditor({ venueId, court, onClose, onSaved }) {
  const { allowed } = useOwnerOperations();
  const [saving, setSaving] = useState(false);
  const dialogContent = useRef(null);
  const notifyError = (message) =>
    Swal.fire({
      target: document.body,
      icon: 'error',
      title: 'Không thể hoàn tất',
      text: message,
      confirmButtonText: 'Đã hiểu',
      heightAuto: false,
    });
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
  const courtId = court?.id;
  const [savedPricing, setSavedPricing] = useState(null);
  const [pricing, setPricing] = useState({
    normal: '',
    peak: '',
    start: court?.peakStartTime?.slice(0, 5) || '17:00',
    end: court?.peakEndTime?.slice(0, 5) || '21:00',
  });
  const [pricingError, setPricingError] = useState('');
  const pricingReady = !courtId || savedPricing !== null;
  const applyPricing =
    !courtId ||
    (savedPricing !== null &&
      Object.keys(pricing).some((field) => pricing[field] !== savedPricing[field]));
  const changePricing = (field) => (event) => {
    const value = event.target.value;
    setPricing((current) => ({ ...current, [field]: value }));
  };

  useEffect(() => {
    if (!courtId) return;
    const controller = new AbortController();
    getCourtPrices(courtId, controller.signal)
      .then(({ data }) => {
        if (controller.signal.aborted) return;
        const initial = {
          ...courtEditorRates(court, data),
          start: court.peakStartTime?.slice(0, 5) || '17:00',
          end: court.peakEndTime?.slice(0, 5) || '21:00',
        };
        setSavedPricing(initial);
        setPricing(initial);
      })
      .catch(() => {
        if (!controller.signal.aborted)
          setPricingError('Không tải được bảng giá. Hãy mở lại form để thử lại.');
      });
    return () => controller.abort();
  }, [courtId, court]);

  useEffect(() => {
    let active = true;
    loadSportsForSelection()
      .then((items) => {
        if (active) setSports(items);
      })
      .catch(() => {
        if (active) notifyError('Không tải được danh sách môn thể thao.');
      })
      .finally(() => {
        if (active) setLoadingSports(false);
      });
    return () => {
      active = false;
    };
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
    if (!allowed || submitting.current || imageError || !pricingReady) return;
    const form = new FormData(event.target);
    const data = {
      venueId,
      name: form.get('name').trim(),
      ...(form.get('status') !== court?.status ? { status: form.get('status') } : {}),
      sportId: Number(form.get('sportId')),
      courtType: form.get('courtType')?.trim() || null,
      imageUrl: imageUrl.trim() || null,
      capacity: form.get('capacity') ? Number(form.get('capacity')) : null,
      openPlayEnabled: form.get('openPlayEnabled') === 'on',
      openPlayMaxCapacity: Number(form.get('openPlayMaxCapacity')),
      openPlayCloseBeforeMinutes: Number(form.get('openPlayCloseBeforeMinutes')),
      applyPricing,
      pricePerHour: applyPricing
        ? Number((Number(pricing.normal) * 2).toFixed(2))
        : (court.pricePerHour ?? 0),
      peakPricePerHour: applyPricing
        ? Number((Number(pricing.peak) * 2).toFixed(2))
        : (court.peakPricePerHour ?? 0),
      peakStartTime: `${pricing.start}:00`,
      peakEndTime: `${pricing.end}:00`,
      description: form.get('description')?.trim() || null,
    };

    if (!data.name || !data.sportId) {
      notifyError('Vui lòng điền đủ thông tin bắt buộc.');
      return;
    }

    if (
      applyPricing &&
      (!pricing.normal ||
        !pricing.peak ||
        [data.pricePerHour, data.peakPricePerHour].some(
          (price) => !Number.isFinite(price) || price < 0 || price > 9999999999.99,
        ))
    ) {
      notifyError(
        'Vui lòng nhập đủ giá thường và giá cao điểm, từ 0 đến 4.999.999.999,995 đồng mỗi 30 phút.',
      );
      return;
    }

    submitting.current = true;
    if (data.peakStartTime >= data.peakEndTime) {
      submitting.current = false;
      notifyError('Giờ cao điểm bắt đầu phải trước giờ kết thúc.');
      return;
    }
    setSaving(true);

    try {
      if (data.sportId !== court?.sportId) await requireActiveSport(data.sportId);
      if (imageFile && !uploadedImage.current) {
        const imageRes = await uploadVenueImage(imageFile);
        uploadedImage.current = imageRes.data.imageUrl;
      }
      if (uploadedImage.current) data.imageUrl = uploadedImage.current;

      const response = court ? await updateCourt(court.id, data) : await createCourt(data);
      showToast(court ? 'Đã cập nhật sân.' : 'Đã tạo sân.', 'success');
      onSaved(response.data);
    } catch (failure) {
      if (inactiveSportError(failure)) {
        loadSportsForSelection().then(setSports).catch(() => {});
      }
      await notifyError(inactiveSportError(failure) ? inactiveSportMessage : courtError(failure));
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
            <DialogTitle>Căn chỉnh ảnh sân</DialogTitle>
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
      <DialogContent
        ref={dialogContent}
        className="venue-dialog venue-editor-dialog"
        showCloseButton={!saving}
      >
        <DialogHeader>
          <DialogTitle>{court ? 'Chỉnh sửa sân thể thao' : 'Thêm sân thể thao mới'}</DialogTitle>
          <DialogDescription>
            Thông tin, giá giờ thường và giá giờ cao điểm của sân.
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="venue-editor-form">
          <div className="venue-editor-body" role="region" aria-label="Thông tin sân">
            <fieldset disabled={saving || !allowed} className="venue-editor-fields">
              <label className="venue-field">
                <span>
                  Tên sân <b>*</b>
                </span>
                <Input
                  name="name"
                  defaultValue={court?.name || ''}
                  required
                  maxLength={200}
                  placeholder="Nhập tên sân..."
                />
              </label>
              <label className="venue-field">
                <span>
                  Môn thể thao <b>*</b>
                </span>
                <NativeSearchableSelect
                  name="sportId"
                  defaultValue={court?.sportId || ''}
                  required
                  disabled={loadingSports}
                >
                  <option value="" disabled>
                    {loadingSports ? 'Đang tải...' : 'Chọn môn thể thao...'}
                  </option>
                  {sortSportOptions(court?.sportId && !sports.some((sport) => sport.id === court.sportId)
                    ? [...sports, { id: court.sportId, name: court.sportName || 'Môn hiện tại' }]
                    : sports).map((sport) => (
                    <option key={sport.id} value={sport.id}>
                      {sport.name}
                    </option>
                  ))}
                </NativeSearchableSelect>
              </label>
              <label className="venue-field">
                <span>Loại sân</span>
                <Input
                  name="courtType"
                  defaultValue={court?.courtType || ''}
                  maxLength={100}
                  placeholder="VD: Sân 5 người, sân trong nhà..."
                />
              </label>
              <fieldset className="rounded-xl border border-border p-4 space-y-3">
                <legend className="px-2 text-sm font-semibold">Open Play · Tìm thêm người</legend>
                <p className="text-xs text-muted-foreground">
                  Áp dụng cho kèo mới. Tắt tính năng vẫn giữ thông tin các kèo đã đăng.
                </p>
                <label className="venue-field">
                  <span>
                    <input
                      name="openPlayEnabled"
                      type="checkbox"
                      defaultChecked={court?.openPlayEnabled ?? true}
                    />{" Cho phép mở kèo Open Play mới"}
                  </span>
                </label>
                <label className="venue-field">
                  <span>Sức chứa Open Play tối đa</span>
                  <Input
                    name="openPlayMaxCapacity"
                    type="number"
                    min={2}
                    max={100}
                    step={1}
                    required
                    defaultValue={court?.openPlayMaxCapacity ?? 100}
                  />
                </label>
                <label className="venue-field">
                  <span>Đóng đăng ký mặc định trước giờ chơi (phút)</span>
                  <Input
                    name="openPlayCloseBeforeMinutes"
                    type="number"
                    min={0}
                    max={10080}
                    step={1}
                    required
                    defaultValue={court?.openPlayCloseBeforeMinutes ?? 0}
                  />
                </label>
              </fieldset>
              <label className="venue-field">
                <span>Sức chứa</span>
                <Input
                  name="capacity"
                  type="number"
                  min={1}
                  step={1}
                  defaultValue={court?.capacity || ''}
                  placeholder="Số người tối đa"
                />
              </label>
              <div className="grid gap-4 sm:grid-cols-2">
                <label className="venue-field">
                  <span>Giá thường (VNĐ/30 phút)</span>
                  <Input
                    name="basePricePerHalfHour"
                    type="number"
                    min={0}
                    max="4999999999.995"
                    step="0.005"
                    value={pricing.normal}
                    onChange={changePricing('normal')}
                    required={applyPricing}
                    disabled={!pricingReady}
                    placeholder={court ? 'Xem bảng giá chi tiết' : 'VD: 50000'}
                  />
                </label>
                <label className="venue-field">
                  <span>Giá cao điểm (VNĐ/30 phút)</span>
                  <Input
                    name="peakPricePerHalfHour"
                    type="number"
                    min={0}
                    max="4999999999.995"
                    step="0.005"
                    value={pricing.peak}
                    onChange={changePricing('peak')}
                    required={applyPricing}
                    disabled={!pricingReady}
                    placeholder={court ? 'Xem bảng giá chi tiết' : 'VD: 75000'}
                  />
                </label>
              </div>
              <div className="grid gap-4 sm:grid-cols-2">
                <label className="venue-field">
                  Cao điểm từ
                  <Input
                    name="peakStartTime"
                    type="time"
                    required
                    value={pricing.start}
                    onChange={changePricing('start')}
                    disabled={!pricingReady}
                  />
                </label>
                <label className="venue-field">
                  Cao điểm đến
                  <Input
                    name="peakEndTime"
                    type="time"
                    required
                    value={pricing.end}
                    onChange={changePricing('end')}
                    disabled={!pricingReady}
                  />
                </label>
              </div>
              {pricingError ? (
                <SweetNotice>{pricingError}</SweetNotice>
              ) : !pricingReady ? (
                <p role="status">Đang tải bảng giá…</p>
              ) : (
                <p className="venue-field-help">
                  {court
                    ? 'Giá đang áp dụng được quy đổi về 30 phút. Nếu có nhiều mức giá, ô tương ứng sẽ để trống. Khi đổi giá hoặc giờ cao điểm tại đây, hệ thống tính lại giá cho toàn bộ khung giờ của sân.'
                    : 'Giá nhập cho 30 phút. Hệ thống quy đổi theo thời lượng thực tế của từng khung giờ.'}
                </p>
              )}
              <label className="venue-field">
                <span>Mô tả chi tiết</span>
                <textarea
                  name="description"
                  rows={3}
                  defaultValue={court?.description || ''}
                  placeholder="Thông tin mặt sân, kích thước..."
                />
              </label>
              <div className="venue-field">
                <label htmlFor="court-image-url">Hình ảnh sân</label>
                <div className="venue-upload-row">
                  <div className="venue-upload-preview">
                    <VenueImage src={imagePreview || imageUrl} name="Ảnh xem trước sân" />
                  </div>
                  <Input
                    id="court-image-url"
                    type="url"
                    placeholder="Nhập link ảnh sân hoặc tải lên..."
                    value={imageUrl}
                    disabled={Boolean(imageFile)}
                    onChange={(event) => setImageUrl(event.target.value)}
                  />
                  <Button
                    type="button"
                    variant="outline"
                    size="icon"
                    aria-label="Tải ảnh sân"
                    onClick={() => imageInput.current?.click()}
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
                <small>JPG, PNG hoặc WEBP tối đa 5 MB. Căn chỉnh ảnh sau khi chọn.</small>
                {imageFile && <small>Ảnh đã chọn: {imageFile.name}</small>}
                {imageError && <SweetNotice>{imageError}</SweetNotice>}
                {(imageFile || imageError) && (
                  <Button type="button" variant="outline" onClick={cancelImage}>
                    Hủy chọn ảnh mới
                  </Button>
                )}
              </div>
              <label className="venue-field">
                <span>Trạng thái</span>
                <NativeSearchableSelect name="status" defaultValue={court?.status || 'AVAILABLE'}>
                  {court?.status &&
                    !['AVAILABLE', 'MAINTENANCE', 'INACTIVE'].includes(court.status) && (
                      <option value={court.status}>
                        {court.status === 'UNAVAILABLE' ? 'Không khả dụng' : court.status}
                      </option>
                    )}
                  <option value="AVAILABLE">Hoạt động</option>
                  <option value="MAINTENANCE">Bảo trì</option>
                  <option value="INACTIVE">Tạm ngưng</option>
                </NativeSearchableSelect>
              </label>
            </fieldset>
          </div>
          <footer className="venue-editor-footer">
            <Button type="button" variant="outline" disabled={saving} onClick={onClose}>
              Hủy
            </Button>
            <Button
              type="submit"
              disabled={!allowed || saving || loadingSports || !pricingReady || Boolean(imageError)}
            >
              {saving ? 'Đang lưu...' : court ? 'Lưu thay đổi' : 'Tạo mới'}
            </Button>
          </footer>
        </form>
        {courtId && <RecurringCourtSettings key={courtId} courtId={courtId} allowed={allowed} />}
      </DialogContent>
    </Dialog>
  );
}
