import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent } from '@/components/ui/card';
import { courtError, getCourtById, getCourtSchedule, getCourtPrices, getTimeSlots, setCourtSchedule, setCourtPrices } from '@/services/courtService';
import { getVenue } from '@/services/venueService';
import { getSportById } from '@/services/sportService';
import { PriceGenerator } from './price-generator';
import { TimeSlotManager } from './time-slot-manager';
import { setScheduleDaysActive } from './schedule-utils.mjs';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';

const days = ['Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy', 'Chủ nhật'];
const controlClass = 'h-9 rounded-md border bg-background px-2 text-sm';

export function CourtConfiguration({ courtId, onSaved }) {
  const [schedule, setSchedule] = useState([]);
  const [prices, setPrices] = useState([]);
  const [slots, setSlots] = useState([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState('');
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [revision, setRevision] = useState(0);
  const [context, setContext] = useState(null);
  const [savedSchedule, setSavedSchedule] = useState([]);
  const [generating, setGenerating] = useState(false);
  const [managerOpen, setManagerOpen] = useState(false);
  const submitting = useRef(false);
  const allDaysActive = schedule.length > 0 && schedule.every((day) => day.isActive);
  const someDaysActive = schedule.some((day) => day.isActive);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    const details = getCourtById(courtId, controller.signal).then(async ({ data: court }) => {
      const [venue, sport] = await Promise.all([getVenue(court.venueId, controller.signal), getSportById(court.sportId)]);
      return { court, venue: venue.data, duration: sport.data.defaultMatchDurationMinutes || 60 };
    });
    Promise.all([getCourtSchedule(courtId, controller.signal), getCourtPrices(courtId, controller.signal), getTimeSlots(controller.signal), details])
      .then(([scheduleResult, priceResult, slotResult, detailsResult]) => {
        if (controller.signal.aborted) return;
        setContext({ ...detailsResult, prices: priceResult.data });
        const week = days.map((label, index) => {
          const saved = scheduleResult.data.find((item) => item.dayOfWeek === index + 1);
          return { dayOfWeek: index + 1, openTime: saved?.openTime?.slice(0, 5) || detailsResult.venue.openTime?.slice(0, 5) || '06:00',
            closeTime: saved?.closeTime?.slice(0, 5) || detailsResult.venue.closeTime?.slice(0, 5) || '22:00', isActive: saved?.isActive ?? false };
        });
        setSchedule(week);
        setSavedSchedule(week);
        setPrices(priceResult.data.filter((price) => price.status === 'ACTIVE').map((price) => ({
          timeSlotId: price.timeSlotId, dayOfWeek: price.dayOfWeek ?? '', price: price.price,
          effectiveFrom: price.effectiveFrom || '', effectiveTo: price.effectiveTo || '',
        })));
        setSlots(slotResult.data);
      })
      .catch((failure) => { if (!controller.signal.aborted) setError(courtError(failure)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [courtId, revision]);

  const editDay = (index, field, value) => setSchedule((current) => current.map((item, itemIndex) => itemIndex === index ? { ...item, [field]: value } : item));
  const editPrice = (index, field, value) => setPrices((current) => current.map((item, itemIndex) => itemIndex === index ? { ...item, [field]: value } : item));

  const save = async (event, section) => {
    event.preventDefault();
    if (submitting.current || generating) return;
    if (section === 'schedule') {
      const invalid = schedule.find((item) => item.openTime >= item.closeTime || (item.isActive && (
        (context.venue.openTime && item.openTime < context.venue.openTime.slice(0, 5)) ||
        (context.venue.closeTime && item.closeTime > context.venue.closeTime.slice(0, 5)))));
      if (invalid) {
        setError(`${days[invalid.dayOfWeek - 1]}: giờ mở phải trước giờ đóng và nằm trong giờ hoạt động của cơ sở.`);
        return;
      }
    }
    submitting.current = true;
    setSaving(section);
    setError('');
    setNotice('');
    try {
      if (section === 'schedule') {
        await setCourtSchedule(courtId, schedule.map((item) => ({ ...item, openTime: `${item.openTime}:00`, closeTime: `${item.closeTime}:00` })));
        setSavedSchedule(schedule);
      } else {
        await setCourtPrices(courtId, prices.map((item) => ({ ...item, timeSlotId: Number(item.timeSlotId),
          dayOfWeek: item.dayOfWeek === '' ? null : Number(item.dayOfWeek), price: Number(item.price),
          effectiveFrom: item.effectiveFrom || null, effectiveTo: item.effectiveTo || null })));
      }
      setNotice(section === 'schedule' ? 'Đã lưu lịch tuần.' : 'Đã lưu bảng giá.');
      onSaved();
    } catch (failure) {
      setError(courtError(failure));
    } finally {
      submitting.current = false;
      setSaving('');
    }
  };

  if (loading) return <p role="status">Đang tải cấu hình...</p>;
  if (schedule.length === 0) return <div role="alert">{error}<Button variant="outline" onClick={() => setRevision((value) => value + 1)}>Thử lại</Button></div>;

  return <div className="space-y-5">
    {error && <p role="alert" className="text-destructive">{error}</p>}
    {notice && <p role="status">{notice}</p>}
    <div className="venue-config-stacked">
    <Card className="venue-week-card"><CardContent className="p-5">
      <form onSubmit={(event) => save(event, 'schedule')} className="space-y-4">
        <h2 className="font-semibold">Lịch hoạt động trong tuần</h2>
        <p className="text-sm text-muted-foreground">Giờ cơ sở: {context.venue.openTime?.slice(0, 5) || 'Chưa giới hạn'} – {context.venue.closeTime?.slice(0, 5) || 'Chưa giới hạn'}. Tích ngày hoạt động và lưu lịch trước khi sinh giá.</p>
        <fieldset disabled={Boolean(saving) || generating} className="space-y-3">
          <label className="flex items-center gap-2 border-b pb-3 text-sm font-medium">
            <input type="checkbox" className="size-[15px] accent-[#009b72]"
              checked={allDaysActive}
              ref={(input) => { if (input) input.indeterminate = someDaysActive && !allDaysActive; }}
              onChange={(event) => {
                const checked = event.target.checked;
                setSchedule((current) => setScheduleDaysActive(current, checked));
              }} />
            {'T\u1ea5t c\u1ea3'}
          </label>
          {schedule.map((item, index) => <div key={item.dayOfWeek} className="venue-week-row">
            <label><input type="checkbox" checked={item.isActive} onChange={(event) => editDay(index, 'isActive', event.target.checked)} />{days[index]}</label>
            <Input type="time" required aria-label={`Giờ mở ${days[index]}`} value={item.openTime} onChange={(event) => editDay(index, 'openTime', event.target.value)} />
            <span>–</span><Input type="time" required aria-label={`Giờ đóng ${days[index]}`} value={item.closeTime} onChange={(event) => editDay(index, 'closeTime', event.target.value)} />
          </div>)}
          <Button type="submit">{saving === 'schedule' ? 'Đang lưu...' : 'Lưu lịch tuần'}</Button>
        </fieldset>
      </form>
    </CardContent></Card>
    <PriceGenerator key={courtId} courtId={courtId} court={context.court} defaultDuration={context.duration} savedPrices={context.prices} schedule={savedSchedule} scheduleDirty={JSON.stringify(schedule) !== JSON.stringify(savedSchedule)} disabled={Boolean(saving)} onBusyChange={setGenerating} onManageSlots={() => setManagerOpen(true)} onGenerated={() => { setNotice('Đã áp dụng bảng giá.'); setRevision((value) => value + 1); onSaved(); }} />
    </div>
    <Card><CardContent className="space-y-4 p-5">
      <h2 className="font-semibold">Giá theo khung giờ</h2>
      <p className="text-sm text-muted-foreground">Giá theo thứ được ưu tiên hơn giá mọi ngày. Các khoảng ngày cùng thứ và khung giờ không được chồng lấn. Lưu sẽ thay thế toàn bộ bảng giá.</p>
      <form onSubmit={(event) => save(event, 'prices')} className="space-y-4">
        <fieldset disabled={Boolean(saving) || generating} className="space-y-3">
          {prices.map((item, index) => <div key={index} className="grid gap-2 rounded-lg border p-3 sm:grid-cols-2 lg:grid-cols-6">
            <label className="text-xs">Khung giờ<select className={`${controlClass} block w-full`} required value={item.timeSlotId} onChange={(event) => editPrice(index, 'timeSlotId', event.target.value)}>
              <option value="">Chọn khung giờ</option>{slots.map((slot) => <option key={slot.id} value={slot.id}>{slot.startTime.slice(0, 5)} – {slot.endTime.slice(0, 5)}</option>)}
            </select></label>
            <label className="text-xs">Ngày áp dụng<select className={`${controlClass} block w-full`} value={item.dayOfWeek} onChange={(event) => editPrice(index, 'dayOfWeek', event.target.value)}>
              <option value="">Mọi ngày</option>{days.map((day, dayIndex) => <option key={day} value={dayIndex + 1}>{day}</option>)}
            </select></label>
            <label className="text-xs">Giá (VND)<Input type="number" min="0" step="0.01" required value={item.price} onChange={(event) => editPrice(index, 'price', event.target.value)} /></label>
            <label className="text-xs">Từ ngày<Input type="date" value={item.effectiveFrom} onChange={(event) => editPrice(index, 'effectiveFrom', event.target.value)} /></label>
            <label className="text-xs">Đến ngày<Input type="date" min={item.effectiveFrom || undefined} value={item.effectiveTo} onChange={(event) => editPrice(index, 'effectiveTo', event.target.value)} /></label>
            <Button type="button" variant="outline" className="self-end" onClick={() => setPrices((current) => current.filter((entry, entryIndex) => entryIndex !== index))}>Xóa dòng {index + 1}</Button>
          </div>)}
          {!prices.length && <p className="text-sm">Chưa có giá. Thêm dòng để cấu hình.</p>}
          <div className="flex flex-wrap gap-2">
            <Button type="button" variant="outline" disabled={!slots.length} onClick={() => setPrices((current) => [...current, { timeSlotId: slots[0]?.id ?? '', dayOfWeek: '', price: '', effectiveFrom: '', effectiveTo: '' }])}>Thêm giá</Button>
            <Button type="submit">{saving === 'prices' ? 'Đang lưu...' : 'Lưu bảng giá'}</Button>
          </div>
        </fieldset>
      </form>
    </CardContent></Card>
    {managerOpen && <Dialog open onOpenChange={setManagerOpen}><DialogContent className="venue-dialog venue-dialog-wide"><DialogHeader><DialogTitle>Quản lý danh mục khung giờ</DialogTitle><DialogDescription>Danh mục dùng chung toàn hệ thống; không tự kích hoạt khung giờ đã ngừng.</DialogDescription></DialogHeader><div className="venue-dialog-scroll"><TimeSlotManager expanded onChanged={() => {
      getTimeSlots().then(({ data }) => setSlots(data)).catch((failure) => setError(courtError(failure)));
    }} /></div></DialogContent></Dialog>}
  </div>;
}
