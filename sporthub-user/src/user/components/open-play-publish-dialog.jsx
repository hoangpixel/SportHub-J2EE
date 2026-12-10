import { inactiveSportError, inactiveSportMessage, requireActiveCourtSport } from '@/services/sport-selection';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useState } from 'react';
import { CalendarDays, MapPin, Users, Wallet, Flag } from 'lucide-react';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
} from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { displayOpenPlayTime, openPlayApi, openPlayLevels } from '@/services/open-play';
import './open-play-publish.css';
const money = (value) => Number(value).toLocaleString('vi-VN') + ' VND';
export default function OpenPlayPublishDialog({ booking, onDismiss, onPublished }) {
  const [form, setForm] = useState({
    title: 'Giao lưu ' + booking.sportName,
    capacity: Math.min(4, booking.openPlayMaxCapacity),
    existingGroupSize: 1,
    level: 'ANY',
    joinDeadline: (booking.defaultJoinDeadline || booking.startAt).slice(0, 16),
    description: '',
    feePerPersonVnd: 0,
  });
  const [busy, setBusy] = useState(false),
    [error, setError] = useState('');
  const change = (key, value) => setForm((current) => ({ ...current, [key]: value }));
  const capacity = Number(form.capacity),
    total = Number(booking.totalAmount),
    validTotal = Number.isFinite(total) && total >= 0;
  const maxFee = validTotal && capacity >= 2 ? Math.floor(total / capacity) : 0;
  const excess = Number(form.feePerPersonVnd) > maxFee;
  function deadlinePart(part, value) {
    const pieces = [
      form.joinDeadline.slice(0, 10),
      form.joinDeadline.slice(11, 13),
      form.joinDeadline.slice(14, 16),
    ];
    pieces[part] = value;
    change('joinDeadline', pieces[0] + 'T' + pieces[1] + ':' + pieces[2]);
  }
  async function submit(event) {
    event.preventDefault();
    if (busy) return;
    setError('');
    const group = Number(form.existingGroupSize),
      fee = Number(form.feePerPersonVnd);
    if (
      !Number.isInteger(capacity) ||
      capacity < 2 ||
      capacity > booking.openPlayMaxCapacity ||
      !Number.isInteger(group) ||
      group < 1 ||
      group > capacity ||
      !Number.isSafeInteger(fee) ||
      fee < 0
    ) {
      setError('Kiểm tra tổng số người, nhóm có sẵn và phí VND nguyên không âm.');
      return;
    }
    if (!validTotal || fee > maxFee) {
      setError(
        'Phí mỗi người tối đa ' +
          money(maxFee) +
          '. Tổng phí cả nhóm không được vượt tiền đặt sân.',
      );
      return;
    }
    if (
      form.joinDeadline > booking.startAt.slice(0, 16) ||
      Date.parse(form.joinDeadline + ':00+07:00') <= Date.now()
    ) {
      setError('Hạn tham gia phải ở tương lai và không muộn hơn giờ bắt đầu đặt sân.');
      return;
    }
    setBusy(true);
    try {
      await requireActiveCourtSport(booking.courtId);
      onPublished(
        await openPlayApi.publish({
          ...form,
          bookingId: booking.id,
          capacity,
          existingGroupSize: group,
          feePerPersonVnd: fee,
          joinDeadline: form.joinDeadline || null,
        }),
      );
    } catch (failure) {
      setError(
        inactiveSportError(failure)
          ? inactiveSportMessage
          : failure.response?.data?.message || 'Không mở được kèo. Hãy tải lại lịch đặt để kiểm tra.',
      );
    } finally {
      setBusy(false);
    }
  }
  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open && !busy) onDismiss();
      }}
    >
      <DialogContent className="op-publish-dialog" showCloseButton={!busy}>
        <DialogHeader className="op-publish-heading">
          <span className="op-publish-kicker">SPORTHUB / OPEN PLAY</span>
          <DialogTitle>Tìm thêm người, thêm niềm vui.</DialogTitle>
          <DialogDescription>
            Mở buổi chơi từ lịch đặt sân của bạn và rủ thêm đồng đội.
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="op-publish-form" aria-busy={busy}>
          <div className="op-publish-scroll">
            <fieldset disabled={busy} className="op-publish-fields">
              <div className="op-booking-summary">
                <span className="op-booking-icon">
                  <CalendarDays size={23} />
                </span>
                <div>
                  <span className="op-publish-section-label">GIỜ ĐẶT SÂN · GIỜ VIỆT NAM</span>
                  <strong>{displayOpenPlayTime(booking)}</strong>
                  <p>
                    <MapPin size={13} />
                    {booking.venueName} · {booking.courtName}
                  </p>
                </div>
                <span className="op-booking-sport">{booking.sportName}</span>
              </div>
              <label className="op-publish-field">
                Tên buổi chơi
                <input
                  required
                  maxLength={150}
                  value={form.title}
                  onChange={(e) => change('title', e.target.value)}
                />
              </label>
              <div className="op-publish-section-label">
                <Users size={14} />
                ĐỒNG ĐỘI & TRÌNH ĐỘ
              </div>
              <div className="op-publish-grid">
                <label className="op-publish-field">
                  Tổng số người muốn có
                  <input
                    type="number"
                    required
                    min={2}
                    max={booking.openPlayMaxCapacity}
                    step={1}
                    value={form.capacity}
                    onChange={(e) => change('capacity', e.target.value)}
                  />
                </label>
                <label className="op-publish-field">
                  Nhóm đã có (gồm chủ kèo)
                  <input
                    type="number"
                    required
                    min={1}
                    max={form.capacity}
                    step={1}
                    value={form.existingGroupSize}
                    onChange={(e) => change('existingGroupSize', e.target.value)}
                  />
                </label>
                <label className="op-publish-field">
                  Trình độ
                  <NativeSearchableSelect value={form.level} onChange={(e) => change('level', e.target.value)}>
                    {Object.entries(openPlayLevels).map(([id, name]) => (
                      <option key={id} value={id}>
                        {name}
                      </option>
                    ))}
                  </NativeSearchableSelect>
                </label>
                <fieldset className="op-publish-deadline">
                  <legend>Hạn tham gia (giờ Việt Nam)</legend>
                  <div>
                    <input
                      aria-label="Ngày hết hạn tham gia"
                      type="date"
                      required
                      max={booking.startAt.slice(0, 10)}
                      value={form.joinDeadline.slice(0, 10)}
                      onChange={(e) => deadlinePart(0, e.target.value)}
                    />
                    <select
                      aria-label="Giờ hết hạn tham gia"
                      value={form.joinDeadline.slice(11, 13)}
                      onChange={(e) => deadlinePart(1, e.target.value)}
                    >
                      {Array.from({ length: 24 }, (_, i) => String(i).padStart(2, '0')).map((h) => (
                        <option key={h}>{h}</option>
                      ))}
                    </select>
                    <span>:</span>
                    <select
                      aria-label="Phút hết hạn tham gia"
                      value={form.joinDeadline.slice(14, 16)}
                      onChange={(e) => deadlinePart(2, e.target.value)}
                    >
                      {Array.from({ length: 60 }, (_, i) => String(i).padStart(2, '0')).map((m) => (
                        <option key={m}>{m}</option>
                      ))}
                    </select>
                  </div>
                  <p className="op-deadline-help">
                    {"Đóng đăng ký lúc "}
                    <strong>
                      {form.joinDeadline.slice(11, 16)}{" ngày "}
                      {form.joinDeadline.slice(0, 10).split('-').reverse().join('/')}
                    </strong>
                    . Người tham gia chỉ được đăng ký/rời trước mốc này; giờ chơi vẫn theo booking.
                  </p>
                </fieldset>
              </div>
              <div className="op-publish-fees">
                <div className="op-publish-fee-title">
                  <span className="op-publish-section-label">
                    <Wallet size={14} />
                    CHIA SẺ CHI PHÍ
                  </span>
                  <span>
                    Giá đặt sân: <strong>{validTotal ? money(total) : 'Chưa xác định'}</strong>
                  </span>
                </div>
                <label className="op-publish-field">
                  Phí dự kiến mỗi người (VND)
                  <input
                    type="number"
                    required
                    min={0}
                    max={maxFee}
                    step={1}
                    aria-invalid={excess}
                    value={form.feePerPersonVnd}
                    onChange={(e) => change('feePerPersonVnd', e.target.value)}
                  />
                </label>
                <p className={excess ? 'op-fee-error' : ''}>
                  Tối đa <strong>{money(maxFee)}/người</strong> với {form.capacity} người. Tổng phí
                  cả nhóm không vượt giá đặt sân.
                </p>
                <span>Để 0 nếu miễn phí. Phí thu tại sân; payOS chỉ dùng cho lượt đặt sân.</span>
              </div>
              <label className="op-publish-field">
                Ghi chú
                <textarea
                  rows={2}
                  maxLength={500}
                  placeholder="Mang theo vợt, đến trước 10 phút…"
                  value={form.description}
                  onChange={(e) => change('description', e.target.value)}
                />
              </label>
            </fieldset>
            {error && (
              <p role="alert" className="op-publish-error">
                {error}
              </p>
            )}
          </div>
          <footer className="op-publish-footer">
            <span>
              <Flag size={14} />
              Giờ chơi lấy từ booking, không thể thay đổi.
            </span>
            <div>
              <Button type="button" variant="outline" disabled={busy} onClick={onDismiss}>
                Để sau
              </Button>
              <Button
                className="op-publish-submit"
                type="submit"
                disabled={busy || excess || !validTotal}
              >
                {busy ? 'Đang đăng…' : 'Đăng kèo'}
              </Button>
            </div>
          </footer>
        </form>
      </DialogContent>
    </Dialog>
  );
}
