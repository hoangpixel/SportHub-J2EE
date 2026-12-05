import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import { useEffect, useRef, useState } from 'react';
import { CheckCircle2, Clock, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent } from '@/components/ui/card';
import {
  courtError,
  getCourtById,
  getCourtSchedule,
  getCourtPrices,
  getTimeSlots,
  setCourtSchedule,
  setCourtPrices,
} from '@/services/courtService';
import { getVenue } from '@/services/venueService';
import { getSportById } from '@/services/sportService';
import { PriceGenerator } from './price-generator';
import { TimeSlotManager } from './time-slot-manager';
import { setScheduleDaysActive } from './schedule-utils.mjs';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';

const days = ['Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy', 'Chủ nhật'];
const controlClass = 'h-9 rounded-md border bg-background px-2 text-sm';

export function CourtConfiguration({ courtId, onSaved, readOnly = false }) {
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
      const [venue, sport] = await Promise.all([
        getVenue(court.venueId, controller.signal),
        getSportById(court.sportId),
      ]);
      return { court, venue: venue.data, duration: sport.data.defaultMatchDurationMinutes || 60 };
    });
    Promise.all([
      getCourtSchedule(courtId, controller.signal),
      getCourtPrices(courtId, controller.signal),
      getTimeSlots(controller.signal),
      details,
    ])
      .then(([scheduleResult, priceResult, slotResult, detailsResult]) => {
        if (controller.signal.aborted) return;
        setContext({ ...detailsResult, prices: priceResult.data });
        const week = days.map((label, index) => {
          const saved = scheduleResult.data.find((item) => item.dayOfWeek === index + 1);
          return {
            dayOfWeek: index + 1,
            openTime:
              saved?.openTime?.slice(0, 5) || detailsResult.venue.openTime?.slice(0, 5) || '06:00',
            closeTime:
              saved?.closeTime?.slice(0, 5) ||
              detailsResult.venue.closeTime?.slice(0, 5) ||
              '22:00',
            isActive: saved?.isActive ?? false,
          };
        });
        setSchedule(week);
        setSavedSchedule(week);
        setPrices(
          priceResult.data
            .filter((price) => price.status === 'ACTIVE')
            .map((price) => ({
              timeSlotId: price.timeSlotId,
              dayOfWeek: price.dayOfWeek ?? '',
              price: price.price,
              effectiveFrom: price.effectiveFrom || '',
              effectiveTo: price.effectiveTo || '',
            })),
        );
        setSlots(slotResult.data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(courtError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [courtId, revision]);

  const editDay = (index, field, value) =>
    setSchedule((current) =>
      current.map((item, itemIndex) => (itemIndex === index ? { ...item, [field]: value } : item)),
    );
  const editPrice = (index, field, value) =>
    setPrices((current) =>
      current.map((item, itemIndex) => (itemIndex === index ? { ...item, [field]: value } : item)),
    );

  const save = async (event, section) => {
    event.preventDefault();
    if (readOnly || submitting.current || generating) return;
    if (section === 'schedule') {
      const invalid = schedule.find(
        (item) =>
          item.openTime >= item.closeTime ||
          (item.isActive &&
            ((context.venue.openTime && item.openTime < context.venue.openTime.slice(0, 5)) ||
              (context.venue.closeTime && item.closeTime > context.venue.closeTime.slice(0, 5)))),
      );
      if (invalid) {
        setError(
          `${days[invalid.dayOfWeek - 1]}: giờ mở phải trước giờ đóng và nằm trong giờ hoạt động của cơ sở.`,
        );
        return;
      }
    }
    submitting.current = true;
    setSaving(section);
    setError('');
    setNotice('');
    try {
      if (section === 'schedule') {
        await setCourtSchedule(
          courtId,
          schedule.map((item) => ({
            ...item,
            openTime: `${item.openTime}:00`,
            closeTime: `${item.closeTime}:00`,
          })),
        );
        setSavedSchedule(schedule);
      } else {
        await setCourtPrices(
          courtId,
          prices.map((item) => ({
            ...item,
            timeSlotId: Number(item.timeSlotId),
            dayOfWeek: item.dayOfWeek === '' ? null : Number(item.dayOfWeek),
            price: Number(item.price),
            effectiveFrom: item.effectiveFrom || null,
            effectiveTo: item.effectiveTo || null,
          })),
        );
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
  if (schedule.length === 0)
    return (
      <SweetNotice>
        {error}
        <Button variant="outline" onClick={() => setRevision((value) => value + 1)}>
          Thử lại
        </Button>
      </SweetNotice>
    );

  return (
    <div className="space-y-5">
      {error && <SweetNotice>{error}</SweetNotice>}
      {notice && <SweetNotice icon="success">{notice}</SweetNotice>}
      <Card>
        <CardContent className="space-y-4 px-5">
          <h2 className="flex items-center gap-2 text-base font-semibold">
            <Clock className="size-4" />
            Lịch hoạt động theo tuần
          </h2>
          <form
            aria-label="Lịch hoạt động theo tuần"
            onSubmit={(event) => save(event, 'schedule')}
            className="space-y-4"
          >
            <p className="text-sm text-muted-foreground">
              Giờ cơ sở: {context.venue.openTime?.slice(0, 5) || 'Chưa giới hạn'}{" – "}
              {context.venue.closeTime?.slice(0, 5) || 'Chưa giới hạn'}. Tích ngày hoạt động và lưu
              lịch trước khi sinh giá.
            </p>
            <fieldset disabled={readOnly || Boolean(saving) || generating} className="space-y-3">
              <label className="flex items-center gap-2 border-b pb-3 text-sm font-medium">
                <input
                  type="checkbox"
                  className="size-[15px] accent-primary"
                  checked={allDaysActive}
                  ref={(input) => {
                    if (input) input.indeterminate = someDaysActive && !allDaysActive;
                  }}
                  onChange={(event) => {
                    const checked = event.target.checked;
                    setSchedule((current) => setScheduleDaysActive(current, checked));
                  }}
                />
                {'T\u1ea5t c\u1ea3'}
              </label>
              <div className="overflow-x-auto rounded-xl border">
                <table className="w-full min-w-[560px] text-left text-xs">
                  <thead className="border-b bg-muted/50 text-muted-foreground">
                    <tr>
                      {['Thứ trong tuần', 'Trạng thái', 'Giờ mở cửa', 'Giờ đóng cửa'].map(
                        (label) => (
                          <th key={label} scope="col" className="px-4 py-2.5">
                            {label}
                          </th>
                        ),
                      )}
                    </tr>
                  </thead>
                  <tbody className="divide-y">
                    {schedule.map((item, index) => (
                      <tr
                        key={item.dayOfWeek}
                        className={item.isActive ? 'hover:bg-muted/20' : 'bg-muted/30'}
                      >
                        <th scope="row" className="whitespace-nowrap px-4 py-2 font-semibold">
                          {days[index]}
                          {index >= 5 && (
                            <span className="ml-2 rounded-full bg-warning/15 px-2 py-0.5 text-[10px] text-warning-ink">
                              Cuối tuần
                            </span>
                          )}
                        </th>
                        <td className="px-4 py-2">
                          <label className="inline-flex items-center gap-2 whitespace-nowrap">
                            <input
                              type="checkbox"
                              className="size-4 accent-primary"
                              aria-label={`Mở cửa ${days[index]}`}
                              checked={item.isActive}
                              onChange={(event) => editDay(index, 'isActive', event.target.checked)}
                            />
                            <span
                              className={
                                item.isActive ? 'text-success-ink' : 'text-muted-foreground'
                              }
                            >
                              {item.isActive ? 'Mở cửa' : 'Đóng / Nghỉ'}
                            </span>
                          </label>
                        </td>
                        <td className="px-4 py-2">
                          <Input
                            type="time"
                            required
                            disabled={!item.isActive}
                            className="w-36 font-mono"
                            aria-label={`Giờ mở ${days[index]}`}
                            value={item.openTime}
                            onChange={(event) => editDay(index, 'openTime', event.target.value)}
                          />
                        </td>
                        <td className="px-4 py-2">
                          <Input
                            type="time"
                            required
                            disabled={!item.isActive}
                            className="w-36 font-mono"
                            aria-label={`Giờ đóng ${days[index]}`}
                            value={item.closeTime}
                            onChange={(event) => editDay(index, 'closeTime', event.target.value)}
                          />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <div className="flex justify-end">
                <Button type="submit">
                  <CheckCircle2 size={15} />
                  {saving === 'schedule' ? 'Đang lưu...' : 'Lưu lịch tuần'}
                </Button>
              </div>
            </fieldset>
          </form>
        </CardContent>
      </Card>
      <PriceGenerator
        key={courtId}
        courtId={courtId}
        court={context.court}
        defaultDuration={context.duration}
        savedPrices={context.prices}
        schedule={savedSchedule}
        scheduleDirty={JSON.stringify(schedule) !== JSON.stringify(savedSchedule)}
        disabled={readOnly || Boolean(saving)}
        onBusyChange={setGenerating}
        onManageSlots={() => setManagerOpen(true)}
        onGenerated={() => {
          setNotice('Đã áp dụng bảng giá.');
          setRevision((value) => value + 1);
          onSaved();
        }}
      >
        <section className="space-y-4 border-t pt-5">
          <h2 className="font-semibold">Giá theo khung giờ</h2>
          <p className="text-sm text-muted-foreground">
            Giá theo thứ được ưu tiên hơn giá mọi ngày. Các khoảng ngày cùng thứ và khung giờ không
            được chồng lấn. Lưu sẽ thay thế toàn bộ bảng giá.
          </p>
          <form
            aria-label="Giá theo khung giờ"
            onSubmit={(event) => save(event, 'prices')}
            className="space-y-4"
          >
            <fieldset disabled={readOnly || Boolean(saving) || generating} className="space-y-3">
              <div className="max-h-[380px] overflow-auto rounded-xl border">
                <table className="w-full min-w-[840px] text-left text-xs">
                  <thead className="sticky top-0 z-10 bg-muted text-muted-foreground">
                    <tr>
                      {[
                        'Khung giờ',
                        'Áp dụng thứ',
                        'Đơn giá (VNĐ)',
                        'Từ ngày',
                        'Đến ngày',
                        'Xóa',
                      ].map((label) => (
                        <th key={label} scope="col" className="whitespace-nowrap px-3 py-2.5">
                          {label}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody className="divide-y">
                    {prices.map((item, index) => (
                      <tr key={index} className="hover:bg-muted/20">
                        <td className="px-3 py-2">
                          <NativeSearchableSelect
                            aria-label={`Khung giờ dòng ${index + 1}`}
                            className={`${controlClass} w-full min-w-36`}
                            required
                            value={item.timeSlotId}
                            onChange={(event) => editPrice(index, 'timeSlotId', event.target.value)}
                          >
                            <option value="">Chọn khung giờ</option>
                            {slots.map((slot) => (
                              <option key={slot.id} value={slot.id}>
                                {slot.startTime.slice(0, 5)} – {slot.endTime.slice(0, 5)}
                              </option>
                            ))}
                          </NativeSearchableSelect>
                        </td>
                        <td className="px-3 py-2">
                          <NativeSearchableSelect
                            aria-label={`Ngày áp dụng dòng ${index + 1}`}
                            className={`${controlClass} w-full min-w-28`}
                            value={item.dayOfWeek}
                            onChange={(event) => editPrice(index, 'dayOfWeek', event.target.value)}
                          >
                            <option value="">Mọi ngày</option>
                            {days.map((day, dayIndex) => (
                              <option key={day} value={dayIndex + 1}>
                                {day}
                              </option>
                            ))}
                          </NativeSearchableSelect>
                        </td>
                        <td className="px-3 py-2">
                          <Input
                            aria-label={`Giá dòng ${index + 1}`}
                            className="min-w-28 font-mono"
                            type="number"
                            min="0"
                            step="0.01"
                            required
                            value={item.price}
                            onChange={(event) => editPrice(index, 'price', event.target.value)}
                          />
                        </td>
                        <td className="px-3 py-2">
                          <Input
                            aria-label={`Từ ngày dòng ${index + 1}`}
                            className="min-w-32"
                            type="date"
                            value={item.effectiveFrom}
                            onChange={(event) =>
                              editPrice(index, 'effectiveFrom', event.target.value)
                            }
                          />
                        </td>
                        <td className="px-3 py-2">
                          <Input
                            aria-label={`Đến ngày dòng ${index + 1}`}
                            className="min-w-32"
                            type="date"
                            min={item.effectiveFrom || undefined}
                            value={item.effectiveTo}
                            onChange={(event) =>
                              editPrice(index, 'effectiveTo', event.target.value)
                            }
                          />
                        </td>
                        <td className="px-3 py-2 text-right">
                          <Button
                            type="button"
                            variant="destructive"
                            size="icon-sm"
                            aria-label={`Xóa dòng ${index + 1}`}
                            onClick={() =>
                              setPrices((current) =>
                                current.filter((entry, entryIndex) => entryIndex !== index),
                              )
                            }
                          >
                            <Trash2 size={14} />
                          </Button>
                        </td>
                      </tr>
                    ))}
                    {!prices.length && (
                      <tr>
                        <td colSpan={6} className="p-4 text-center text-muted-foreground">
                          Chưa có giá. Thêm dòng để cấu hình.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
              <div className="flex flex-wrap justify-between gap-2">
                <Button
                  type="button"
                  variant="outline"
                  disabled={!slots.length}
                  onClick={() =>
                    setPrices((current) => [
                      ...current,
                      {
                        timeSlotId: slots[0]?.id ?? '',
                        dayOfWeek: '',
                        price: '',
                        effectiveFrom: '',
                        effectiveTo: '',
                      },
                    ])
                  }
                >
                  Thêm giá
                </Button>
                <Button type="submit">
                  <CheckCircle2 size={15} />
                  {saving === 'prices' ? 'Đang lưu...' : 'Lưu bảng giá'}
                </Button>
              </div>
            </fieldset>
          </form>
        </section>
      </PriceGenerator>
      {managerOpen && !readOnly && (
        <Dialog open onOpenChange={setManagerOpen}>
          <DialogContent className="venue-dialog venue-dialog-wide">
            <DialogHeader>
              <DialogTitle>Quản lý danh mục khung giờ</DialogTitle>
              <DialogDescription>
                Danh mục dùng chung toàn hệ thống; không tự kích hoạt khung giờ đã ngừng.
              </DialogDescription>
            </DialogHeader>
            <div className="venue-dialog-scroll">
              <TimeSlotManager
                expanded
                onChanged={() => {
                  getTimeSlots()
                    .then(({ data }) => setSlots(data))
                    .catch((failure) => setError(courtError(failure)));
                }}
              />
            </div>
          </DialogContent>
        </Dialog>
      )}
    </div>
  );
}
