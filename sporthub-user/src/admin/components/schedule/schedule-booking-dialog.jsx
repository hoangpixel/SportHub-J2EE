import { useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { reserveOperationsCourt } from '@/services/courtService';
import { inactiveSportError, inactiveSportMessage, requireActiveSport } from '@/services/sport-selection';
import { bookingSelection, formatScheduleDate } from './schedule-grid-utils.mjs';

export function ScheduleBookingDialog({ court, venueName, date, slots, onClose, onBooked }) {
  const [customer, setCustomer] = useState('');
  const [receipt, setReceipt] = useState(null);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const pending = useRef(false);
  const request = useRef(null);
  const selection = bookingSelection(slots);
  const range = `${selection.slots[0].startTime.slice(0, 5)} – ${selection.slots.at(-1).endTime.slice(0, 5)}`;

  const submit = async (event) => {
    event.preventDefault();
    if (pending.current || receipt) return;
    pending.current = true;
    setSaving(true);
    setError('');
    const note = customer.trim() ? `Khách: ${customer.trim()}` : 'Đặt trực tiếp tại quầy';
    try {
      if (request.current?.note !== note) {
        await requireActiveSport(court.sportId);
        request.current = { note, requestId: crypto.randomUUID() };
      }
      const { data } = await reserveOperationsCourt(court.id, {
        ...request.current,
        date,
        timeSlotIds: selection.timeSlotIds,
        expectedTotal: selection.total,
      });
      setReceipt(data);
      onBooked();
    } catch (failure) {
      setError(inactiveSportError(failure)
        ? inactiveSportMessage
        : failure.response?.data?.message || 'Không thể tạo phiếu đặt sân. Vui lòng thử lại.');
    } finally {
      pending.current = false;
      setSaving(false);
    }
  };

  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open && !saving) onClose();
      }}
    >
      <DialogContent className="sm:max-w-lg" showCloseButton={!saving}>
        <DialogHeader>
          <DialogTitle>{receipt ? 'Đã tạo phiếu đặt sân' : 'Tạo phiếu đặt sân'}</DialogTitle>
          <DialogDescription>
            {[court.name, venueName, formatScheduleDate(date), range].filter(Boolean).join(' · ')}
          </DialogDescription>
        </DialogHeader>
        {receipt ? (
          <div className="space-y-4">
            <p role="status">
              Mã phiếu <strong>{receipt.bookingCode}</strong>
            </p>
            <DialogFooter>
              <Button type="button" onClick={onClose}>
                Đóng
              </Button>
            </DialogFooter>
          </div>
        ) : (
          <form className="grid gap-4" onSubmit={submit}>
            <label className="grid gap-2 text-sm font-medium">
              Khách hàng
              <Input
                value={customer}
                maxLength={490}
                disabled={saving}
                onChange={(event) => setCustomer(event.target.value)}
                placeholder="Tên hoặc số điện thoại khách"
              />
            </label>
            <div className="flex items-center justify-between rounded-md bg-muted px-3 py-2 text-sm">
              <span>Tạm tính</span>
              <strong>{selection.total.toLocaleString('vi-VN')} đ</strong>
            </div>
            {error && (
              <p role="alert" className="text-sm text-destructive">
                {error}
              </p>
            )}
            <DialogFooter>
              <Button type="button" variant="outline" disabled={saving} onClick={onClose}>
                Hủy
              </Button>
              <Button type="submit" disabled={saving}>
                {saving ? 'Đang tạo phiếu…' : 'Tạo phiếu và giữ sân'}
              </Button>
            </DialogFooter>
          </form>
        )}
      </DialogContent>
    </Dialog>
  );
}
