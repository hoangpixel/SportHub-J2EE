import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import { useRef, useState } from 'react';
import Swal from 'sweetalert2';
import { Zap, Flame, Clock, DollarSign } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent } from '@/components/ui/card';
import { courtError, generateCourtPrices } from '@/services/courtService';
import { generationError, slotRate } from './schedule-utils.mjs';
import { configuredGeneratorPrices, initialGeneratorForm } from './price-defaults.mjs';

const days = ['Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy', 'Chủ nhật'];

export function PriceGenerator({
  courtId,
  court,
  defaultDuration,
  savedPrices = [],
  schedule,
  scheduleDirty,
  disabled,
  onBusyChange,
  onGenerated,
  onManageSlots,
  children,
}) {
  const [form, setForm] = useState(() => initialGeneratorForm(court, defaultDuration, savedPrices));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const submitting = useRef(false);
  const editedPrices = useRef(false);
  const change = (event) => {
    const { name, value } = event.target;
    if (name === 'basePrice' || name === 'peakPrice') editedPrices.current = true;
    setForm((current) => {
      const next = { ...current, [name]: value };
      const reloadPrices =
        ['durationMinutes', 'dayOfWeek', 'peakStartTime', 'peakEndTime'].includes(name) &&
        !editedPrices.current;
      return reloadPrices
        ? {
            ...next,
            ...configuredGeneratorPrices(
              savedPrices,
              next.durationMinutes,
              next.dayOfWeek,
              next.peakStartTime,
              next.peakEndTime,
            ),
          }
        : next;
    });
    setError('');
  };
  const prerequisite = generationError(
    schedule,
    scheduleDirty,
    form.dayOfWeek,
    Number(form.durationMinutes || defaultDuration),
  );

  const submit = async (event) => {
    event.preventDefault();
    if (submitting.current || disabled) return;
    if (prerequisite) {
      setError(prerequisite);
      return;
    }
    if (form.effectiveFrom && form.effectiveTo && form.effectiveFrom > form.effectiveTo) {
      setError('Ngày kết thúc hiệu lực phải bằng hoặc sau ngày bắt đầu.');
      return;
    }
    if (form.peakStartTime >= form.peakEndTime) {
      setError('Giờ cao điểm bắt đầu phải trước giờ kết thúc.');
      return;
    }
    const target = event.currentTarget.closest('[data-slot="dialog-content"]') || document.body;
    submitting.current = true;
    setSaving(true);
    onBusyChange(true);
    setError('');
    try {
      const result = await Swal.fire({
        target,
        title: 'Xác nhận áp dụng bảng giá?',
        text: 'Sinh giá sẽ thay toàn bộ giá đã lưu cho ngày áp dụng được chọn (hoặc nhóm mọi ngày). Các thứ khác được giữ nguyên; nội dung chưa lưu trong form giá sẽ bị tải lại. Tiếp tục?',
        icon: 'warning',
        showCancelButton: true,
        confirmButtonText: 'Áp dụng bảng giá',
        cancelButtonText: 'Hủy',
        confirmButtonColor: 'var(--primary)',
        cancelButtonColor: '#6b7280',
        focusCancel: true,
        reverseButtons: true,
        heightAuto: false,
        keydownListenerCapture: true,
        customClass: { popup: 'font-sans rounded-xl' },
      });
      if (!result.isConfirmed) return;
      await generateCourtPrices(courtId, {
        ...form,
        durationMinutes: form.durationMinutes ? Number(form.durationMinutes) : null,
        basePrice: Number(form.basePrice),
        peakPrice: form.peakPrice === '' ? null : Number(form.peakPrice),
        dayOfWeek: form.dayOfWeek === '' ? null : Number(form.dayOfWeek),
        peakStartTime: `${form.peakStartTime}:00`,
        peakEndTime: `${form.peakEndTime}:00`,
        effectiveFrom: form.effectiveFrom || null,
        effectiveTo: form.effectiveTo || null,
      });
      onGenerated();
    } catch (failure) {
      setError(courtError(failure));
    } finally {
      submitting.current = false;
      setSaving(false);
      onBusyChange(false);
    }
  };

  return (
    <Card className="venue-pricing-panel">
      <CardContent className="space-y-5 p-5">
        <div className="venue-pricing-heading">
          <div>
            <h2>
              <DollarSign size={18} />
              Bảng giá theo khung giờ & ngày trong tuần
            </h2>
            <p>
              Môn thi đấu: <b>{court.sportName}</b> · Thiết lập nhanh theo ca hoặc tùy chỉnh từng
              khung giờ bên dưới.
            </p>
          </div>
          <Button type="button" variant="outline" disabled={disabled} onClick={onManageSlots}>
            <Clock size={14} />
            Quản lý danh mục khung giờ
          </Button>
        </div>
        <form
          aria-label="Thiết lập nhanh bảng giá"
          aria-busy={saving}
          onSubmit={submit}
          className="venue-quick-pricing"
        >
          <div className="venue-quick-heading">
            <h3>
              <Zap size={17} />
              Thiết lập nhanh bảng giá theo Ca trong ngày
            </h3>
            <span>Tự động chia khung giờ theo lịch đã lưu và áp giá đồng loạt</span>
          </div>
          <fieldset disabled={saving || disabled} className="venue-quick-fields">
            <label>
              Độ dài mỗi khung giờ
              <NativeSearchableSelect
                name="durationMinutes"
                required
                value={form.durationMinutes}
                onChange={change}
              >
                {[...new Set([30, 60, 90, 120, defaultDuration])]
                  .sort((first, second) => first - second)
                  .map((duration) => (
                    <option key={duration} value={duration}>
                      {duration} phút / ô{duration === defaultDuration ? ' (Theo môn)' : ''}
                    </option>
                  ))}
              </NativeSearchableSelect>
            </label>
            <label>
              Giá Giờ thường <small>(ngoài giờ cao điểm)</small>
              <div className="venue-money-input">
                <Input
                  name="basePrice"
                  type="number"
                  required
                  min="0"
                  max="9999999999.99"
                  step="0.01"
                  placeholder="Nhập giá / ô"
                  value={form.basePrice}
                  onChange={change}
                />
                <span>VNĐ/ô</span>
              </div>
            </label>
            <label className="venue-peak-label">
              <span>
                <Flame size={13} />
                Giá Cao điểm ({form.peakStartTime}–{form.peakEndTime})
              </span>
              <div className="venue-money-input">
                <Input
                  name="peakPrice"
                  type="number"
                  min="0"
                  max="9999999999.99"
                  step="0.01"
                  placeholder="Bằng giá thường"
                  value={form.peakPrice}
                  onChange={change}
                />
                <span>VNĐ/ô</span>
              </div>
            </label>
            <label>
              Áp dụng cho ngày
              <NativeSearchableSelect name="dayOfWeek" value={form.dayOfWeek} onChange={change}>
                <option value="">Mọi ngày (Mặc định)</option>
                {days.map((day, index) => (
                  <option key={day} value={index + 1}>
                    {day}
                  </option>
                ))}
              </NativeSearchableSelect>
            </label>
            <Button type="submit" disabled={Boolean(prerequisite)}>
              <Zap size={15} />
              {saving ? 'Đang áp dụng...' : 'Áp dụng bảng giá'}
            </Button>
          </fieldset>
          <fieldset disabled={saving || disabled} className="venue-peak-settings">
            <div>
              <h3>
                <Clock size={15} />
                Chỉnh sửa giờ cao điểm
              </h3>
              <p>
                Áp dụng theo giờ bắt đầu của khung. Khoảng giờ này được lưu khi áp dụng bảng giá
                thành công.
              </p>
            </div>
            <label>
              Cao điểm từ
              <Input
                name="peakStartTime"
                type="time"
                required
                value={form.peakStartTime}
                onChange={change}
              />
            </label>
            <label>
              Cao điểm đến
              <Input
                name="peakEndTime"
                type="time"
                required
                value={form.peakEndTime}
                onChange={change}
              />
            </label>
          </fieldset>
          <details className="venue-pricing-options">
            <summary>Ngày hiệu lực và giá gợi ý</summary>
            <fieldset disabled={saving || disabled} className="grid gap-3 sm:grid-cols-3 mt-3">
              <label>
                Hiệu lực từ
                <Input
                  name="effectiveFrom"
                  type="date"
                  value={form.effectiveFrom}
                  onChange={change}
                />
              </label>
              <label>
                Hiệu lực đến
                <Input
                  name="effectiveTo"
                  type="date"
                  min={form.effectiveFrom || undefined}
                  value={form.effectiveTo}
                  onChange={change}
                />
              </label>
              <Button
                type="button"
                variant="outline"
                className="self-end"
                onClick={() => {
                  editedPrices.current = true;
                  const duration = Number(form.durationMinutes || defaultDuration);
                  setForm((current) => ({
                    ...current,
                    basePrice: slotRate(court.pricePerHour, duration),
                    peakPrice: slotRate(court.peakPricePerHour, duration),
                  }));
                }}
              >
                Lấy lại giá từ sân
              </Button>
            </fieldset>
          </details>
          <p className="venue-pricing-note">
            Giá tính cho một ô theo thời lượng đang chọn. Form ưu tiên bảng giá đã lưu còn hiệu lực;
            nếu chưa có hoặc có nhiều mức giá khác nhau, hãy nhập giá muốn áp dụng. Để trống giá cao
            điểm để dùng giá thường. Nút Lấy lại giá từ sân chỉ lấy giá gợi ý quy đổi từ giá/giờ.
          </p>
          {prerequisite && (
            <p role="status" className="text-sm text-warning-ink">
              {prerequisite}
            </p>
          )}
          {error && <SweetNotice>{error}</SweetNotice>}
        </form>
        {children}
      </CardContent>
    </Card>
  );
}
