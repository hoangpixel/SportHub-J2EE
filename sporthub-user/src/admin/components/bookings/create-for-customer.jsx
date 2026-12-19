import { inactiveSportError, inactiveSportMessage, requireActiveCourtSport } from '@/services/sport-selection';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState } from 'react';
import { bookingApi, money, bookingDateToday } from '@/services/bookingService';
import { adminBookingApi } from '@/services/adminBookingService';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Check, Clock3, Search } from 'lucide-react';

const bookingError = (error) =>
  error.response?.data?.message || 'Chưa nhận được phản hồi. Vui lòng thử lại.';

export default function CreateForCustomer({ open, onOpenChange, openerRef, onCreated }) {
  const [customers, setCustomers] = useState([]),
    [courts, setCourts] = useState([]),
    [slots, setSlots] = useState([]);
  const [customerId, setCustomer] = useState(''),
    [courtId, setCourt] = useState(''),
    [date, setDate] = useState(bookingDateToday());
  const [selected, setSelected] = useState([]),
    [voucherCode, setVoucher] = useState(''),
    [search, setSearch] = useState('');
  const [quote, setQuote] = useState(null),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false),
    [result, setResult] = useState(null);
  const [opened, setOpened] = useState(false);
  const [loadingSlots, setLoadingSlots] = useState(false);
  const [recovering, setRecovering] = useState(false);
  const intent = useRef(null),
    inFlight = useRef(false);
  useEffect(() => {
    if (open) setOpened(true);
  }, [open]);
  useEffect(() => {
    if (!opened) return;
    let active = true;
    Promise.all([adminBookingApi.customers(), bookingApi.courts({ size: 100, activeSportOnly: true })])
      .then(([users, courtPage]) => {
        if (active) {
          setCustomers(users);
          setCourts(courtPage.content);
        }
      })
      .catch((e) => {
        if (active) setError(bookingError(e));
      });
    return () => {
      active = false;
    };
  }, [opened]);
  useEffect(() => {
    let active = true;
    setSelected([]);
    setQuote(null);
    setSlots([]);
    intent.current = null;
    setLoadingSlots(Boolean(courtId && date));
    if (courtId && date)
      bookingApi
        .availability(courtId, date)
        .then((v) => {
          if (active) setSlots(v);
        })
        .catch((e) => {
          if (active) setError(bookingError(e));
        })
        .finally(() => {
          if (active) setLoadingSlots(false);
        });
    return () => {
      active = false;
    };
  }, [courtId, date]);
  const changed = () => {
    setQuote(null);
    setResult(null);
    intent.current = null;
    setError('');
  };
  const body = () => ({
    courtId: Number(courtId),
    bookingDate: date,
    timeSlotIds: selected,
    bookingType: 'PRIVATE',
    voucherCode,
  });
  const preview = async () => {
    if (inFlight.current || intent.current) return;
    inFlight.current = true;
    setBusy(true);
    setError('');
    try {
      const q = await adminBookingApi.quoteFor(customerId, body());
      setQuote(q);
      intent.current = null;
    } catch (e) {
      setError(bookingError(e));
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  };
  const create = async () => {
    if (inFlight.current || !quote?.voucherValid) return;
    inFlight.current = true;
    setBusy(true);
    setError('');
    const replay = Boolean(intent.current);
    intent.current ||= {
      ...body(),
      expectedTotal: quote.totalAmount,
      revision: quote.revision,
      requestId: crypto.randomUUID(),
    };
    try {
      if (!replay) {
        try {
          await requireActiveCourtSport(courtId);
        } catch (error) {
          intent.current = null;
          if (inactiveSportError(error)) setCourt('');
          setError(inactiveSportError(error) ? inactiveSportMessage : bookingError(error));
          return;
        }
      }
      const saved = await adminBookingApi.createFor(customerId, intent.current);
      intent.current = null;
      setRecovering(false);
      setResult(saved);
      setQuote(null);
      onCreated();
    } catch (e) {
      setError(bookingError(e));
      const status = e.response?.status;
      if (status === 409 && e.response.data?.currentQuote) {
        setQuote(e.response.data.currentQuote);
        intent.current = null;
        setRecovering(false);
      } else if (!replay && status >= 400 && status < 500 && status !== 408) {
        intent.current = null;
        setRecovering(false);
      } else {
        setRecovering(true);
      }
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  };
  const locked = busy || recovering || Boolean(result);
  function changeOpen(next, details) {
    if (!next && inFlight.current) {
      details?.cancel?.();
      return;
    }
    if (!next && result) {
      setResult(null);
      setSelected([]);
      setVoucher('');
    }
    onOpenChange(next);
  }

  return (
    <Dialog open={open} onOpenChange={changeOpen}>
      <DialogContent finalFocus={openerRef} showCloseButton={!busy} className="booking-ops-dialog sm:max-w-[48rem]">
        <DialogHeader>
          <DialogTitle>Đặt sân hộ khách</DialogTitle>
          <DialogDescription>Chọn khách và lịch chơi, sau đó kiểm tra giá trước khi đặt.</DialogDescription>
        </DialogHeader>
        <div className="grid gap-4">
          {error && <p role="alert" className="booking-ops-notice text-destructive">{error}</p>}
          {recovering && (
            <p role="status" className="booking-ops-notice">
              Chưa xác nhận được kết quả đặt sân. Chọn “Kiểm tra lại lượt đặt” để tiếp tục yêu cầu cũ, kể cả sau khi đóng và mở lại cửa sổ.
            </p>
          )}
          {result && (
            <p role="status" className="booking-ops-notice text-success-ink">
              Đã tạo lượt đặt <strong>{result.bookingCode}</strong> cho khách #{result.userId}. Khách có thể thanh toán trong Lượt đặt của tôi.
            </p>
          )}
          <section className="booking-ops-block" aria-label="Khách hàng và lịch chơi">
            <h3>Khách hàng và lịch chơi</h3>
            <div className="booking-ops-form-grid">
              <div className="booking-ops-field">
                <label htmlFor="booking-customer-search">Tìm khách</label>
                <span className="flex min-w-0 gap-2">
                  <Input id="booking-customer-search" placeholder="Tên đăng nhập" maxLength={100} value={search}
                    disabled={locked} onChange={(event) => setSearch(event.target.value)} className="min-w-0" />
                  <Button type="button" variant="outline" disabled={locked} onClick={async () => {
                    try {
                      setCustomers(await adminBookingApi.customers(search));
                    } catch (failure) {
                      setError(bookingError(failure));
                    }
                  }}>
                    <Search /> Tìm khách
                  </Button>
                </span>
              </div>
              <label className="booking-ops-field">
                Khách hàng
                <NativeSearchableSelect aria-label="Khách hàng" value={customerId} disabled={locked}
                  onChange={(event) => { changed(); setCustomer(event.target.value); }}>
                  <option value="">Chọn khách</option>
                  {customers.map((user) => <option value={user.id} key={user.id}>{user.username} (#{user.id})</option>)}
                </NativeSearchableSelect>
              </label>
              <label className="booking-ops-field">
                Sân
                <NativeSearchableSelect aria-label="Sân" value={courtId} disabled={locked}
                  onChange={(event) => { changed(); setCourt(event.target.value); }}>
                  <option value="">Chọn sân</option>
                  {courts.map((court) => <option value={court.id} key={court.id}>{court.name}</option>)}
                </NativeSearchableSelect>
              </label>
              <label className="booking-ops-field">
                Ngày chơi
                <Input type="date" min={bookingDateToday()} value={date} disabled={locked}
                  onChange={(event) => { changed(); setDate(event.target.value); }} />
              </label>
            </div>
          </section>
          <section className="booking-ops-block" aria-label="Khung giờ chơi">
            <h3><Clock3 className="size-4" aria-hidden="true" /> Khung giờ chơi</h3>
            {loadingSlots ? <p role="status">Đang tải khung giờ…</p> : slots.length ? (
              <div className="booking-ops-slots">
                {slots.map((slot) => {
                  const chosen = selected.includes(slot.timeSlotId);
                  return (
                    <button type="button" className="booking-ops-slot" key={slot.timeSlotId}
                      disabled={locked || !slot.available} aria-pressed={chosen}
                      onClick={() => {
                        changed();
                        setSelected((current) => chosen
                          ? current.filter((id) => id !== slot.timeSlotId)
                          : [...current, slot.timeSlotId]);
                      }}>
                      <span>{slot.startTime.slice(0, 5)}–{slot.endTime.slice(0, 5)}
                        {chosen && <Check aria-hidden="true" className="size-4" />}
                      </span>
                      <small>{slot.available ? money(slot.price) : 'Không khả dụng'}</small>
                    </button>
                  );
                })}
              </div>
            ) : (
              <p className="text-muted-foreground">{courtId && date ? 'Chưa có khung giờ cho ngày này.' : 'Chọn sân và ngày chơi để xem khung giờ.'}</p>
            )}
          </section>
          <section className="booking-ops-block" aria-label="Ưu đãi và báo giá">
            <h3>Ưu đãi và báo giá</h3>
            <label className="booking-ops-field">
              Mã voucher
              <Input maxLength={50} value={voucherCode} disabled={locked} placeholder="Nhập mã nếu có"
                onChange={(event) => { changed(); setVoucher(event.target.value); }} />
            </label>
            {quote && (
              <>
                <dl className="booking-ops-totals">
                  <div><dt>Tạm tính</dt><dd>{money(quote.subtotal)}</dd></div>
                  <div><dt>Giảm giá</dt><dd>{money(quote.discountAmount)}</dd></div>
                  <div><dt>Tổng tiền</dt><dd>{money(quote.totalAmount)}</dd></div>
                </dl>
                {!quote.voucherValid && <p role="alert" className="text-destructive">{quote.message}</p>}
              </>
            )}
          </section>
        </div>
        <DialogFooter>
          <Button type="button" variant="outline" disabled={busy} onClick={() => changeOpen(false)}>Đóng</Button>
          {!result && !recovering && (
            <Button type="button" variant={quote ? 'outline' : 'default'}
              disabled={busy || !customerId || !selected.length} onClick={preview}>
              Lấy báo giá
            </Button>
          )}
          {!result && quote && (
            <Button type="button" disabled={busy || !quote.voucherValid} onClick={create}>
              {recovering ? 'Kiểm tra lại lượt đặt' : 'Xác nhận đặt sân'}
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
