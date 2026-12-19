import { inactiveSportError, inactiveSportMessage, requireActiveCourtSport } from '@/services/sport-selection';
import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  ArrowUpRight,
  CalendarDays,
  ClipboardList,
  CreditCard,
  MapPin,
  MessageSquareText,
  Send,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { BookingError } from '@/user/components/booking-ui';
import { apiError, bookingDateToday } from '@/services/bookingService';
import { getCourtPrices, getCourtSchedule, getTimeSlots } from '@/services/courtService';
import { recurringApi, recurringCustomerError } from '@/services/recurringBookingService';
import { RecurringQuote, RecurringSelection } from '@/components/shared/recurring-selection';

export function RecurringBookingForm({ court, venue, initialDate }) {
  const navigate = useNavigate();
  const [selection, setSelection] = useState({
    courtId: court.id,
    startDate: initialDate || bookingDateToday(),
    months: 1,
    weekdays: [],
    timeSlotIds: [],
  });
  const [catalog, setCatalog] = useState(null);
  const [catalogError, setCatalogError] = useState('');
  const [catalogAttempt, setCatalogAttempt] = useState(0);
  const [quote, setQuote] = useState(null);
  const [contact, setContact] = useState('');
  const [note, setNote] = useState('');
  const [pending, setPending] = useState(null);
  const [quoteError, setQuoteError] = useState('');
  const [submitError, setSubmitError] = useState('');
  const [contactError, setContactError] = useState('');
  const contactInput = useRef(null);
  const busy = pending !== null;
  useEffect(() => {
    const controller = new AbortController();
    setCatalogError('');
    Promise.all([
      getTimeSlots(controller.signal),
      getCourtSchedule(court.id, controller.signal),
      getCourtPrices(court.id, controller.signal),
    ])
      .then(([slots, schedules, prices]) => {
        if (!controller.signal.aborted)
          setCatalog({ slots: slots.data, schedules: schedules.data, prices: prices.data });
      })
      .catch(() => {
        if (!controller.signal.aborted)
          setCatalogError('Chưa tải được khung giờ. Vui lòng thử lại.');
      });
    return () => controller.abort();
  }, [court.id, catalogAttempt]);
  const slots = useMemo(
    () =>
      (catalog?.slots ?? [])
        .filter(
          (slot) =>
            (slot.status == null || slot.status === 'ACTIVE') &&
            (!venue.openTime || slot.startTime >= venue.openTime) &&
            (!venue.closeTime || slot.endTime <= venue.closeTime) &&
            catalog.schedules.some(
              (day) =>
                day.isActive && day.openTime <= slot.startTime && day.closeTime >= slot.endTime,
            ) &&
            catalog.prices.some(
              (price) =>
                price.timeSlotId === slot.id && price.status === 'ACTIVE' && price.price > 0,
            ),
        )
        .sort((a, b) => a.startTime.localeCompare(b.startTime)),
    [catalog, venue],
  );
  const complete = Boolean(
    selection.startDate && selection.weekdays.length && selection.timeSlotIds.length,
  );
  async function submit(event) {
    event.preventDefault();
    if (busy || !quote?.sessions.length) return;
    const number = contact.trim();
    if (!/^[+0-9() .-]{7,60}$/.test(number) || number.replace(/\D/g, '').length < 7) {
      setContactError(
        number
          ? 'Số liên hệ chưa hợp lệ. Vui lòng kiểm tra lại.'
          : 'Nhập số điện thoại hoặc Zalo để chủ sân liên hệ.',
      );
      contactInput.current?.focus();
      return;
    }
    setPending('submit');
    setSubmitError('');
    try {
      try {
        await requireActiveCourtSport(selection.courtId);
      } catch (failure) {
        setSubmitError(inactiveSportError(failure) ? inactiveSportMessage : apiError(failure));
        return;
      }
      const request = await recurringApi.submit({ selection, contact: number, note });
      navigate('/my-bookings?tab=recurring&view=requests', {
        state: { recurringSubmitted: request.id },
      });
    } catch (failure) {
      const message = failure.response
        ? recurringCustomerError(
            failure,
            'Chưa gửi được yêu cầu. Vui lòng kiểm tra lại thông tin và thử lại.',
          )
        : 'Chưa xác định yêu cầu đã được gửi hay chưa. Hãy kiểm tra Lịch đặt cố định trước khi gửi lại.';
      setSubmitError(message);
    } finally {
      setPending(null);
    }
  }
  async function preview() {
    setPending('quote');
    setQuoteError('');
    setSubmitError('');
    setQuote(null);
    try {
      setQuote(await recurringApi.quote(selection));
    } catch (failure) {
      setQuoteError(
        recurringCustomerError(
          failure,
          'Chưa tính được giá tham khảo. Vui lòng kiểm tra lịch đã chọn và thử lại.',
        ),
      );
    } finally {
      setPending(null);
    }
  }
  return (
    <section className="grid w-full min-w-0 gap-5">
      <header className="court-booking-hero grid min-w-0 gap-5 p-5 sm:p-6 lg:grid-cols-[minmax(0,1fr)_auto] lg:items-center">
        <div className="grid min-w-0 gap-2">
          <h1 className="flex items-center gap-2 text-2xl font-bold sm:text-3xl">
            <CalendarDays className="shrink-0 text-brand-lime" aria-hidden="true" /> Đặt sân cố định
          </h1>
          <p className="flex items-start gap-2 text-sm font-medium text-white/85">
            <MapPin size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
            <span className="min-w-0 wrap-break-word">
              {court.name} · {venue.name}
            </span>
          </p>
        </div>
        <div className="grid gap-3 border-t border-white/20 pt-4 lg:border-t-0 lg:border-l lg:pt-0 lg:pl-5">
          <ol
            aria-label="Các bước đặt sân cố định"
            className="grid grid-cols-3 gap-2 text-xs font-semibold sm:gap-4 sm:text-sm"
          >
            <li className="flex flex-col gap-1.5 sm:flex-row sm:items-center">
              <ClipboardList size={17} className="text-brand-lime" aria-hidden="true" /> Gửi yêu cầu
            </li>
            <li className="flex flex-col gap-1.5 sm:flex-row sm:items-center">
              <MessageSquareText size={17} className="text-brand-lime" aria-hidden="true" /> Nhận đề
              nghị
            </li>
            <li className="flex flex-col gap-1.5 sm:flex-row sm:items-center">
              <CreditCard size={17} className="text-brand-lime" aria-hidden="true" /> Xác nhận và
              thanh toán
            </li>
          </ol>
          <Link
            to="/my-bookings?tab=recurring"
            className="inline-flex w-fit items-center gap-1 text-sm font-medium text-brand-lime hover:underline"
          >
            Theo dõi lịch đặt cố định <ArrowUpRight size={15} aria-hidden="true" />
          </Link>
        </div>
      </header>
      <form
        onSubmit={submit}
        noValidate
        className="grid min-w-0 items-start gap-5 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] lg:grid-rows-[auto_1fr]"
      >
        <Card className="min-w-0 rounded-2xl lg:col-start-1 lg:row-start-1">
          <CardHeader className="px-4 sm:px-6">
            <h2 className="text-lg font-bold">Chọn lịch mong muốn</h2>
          </CardHeader>
          <CardContent className="grid gap-4 px-4 sm:px-6">
            {!catalog && !catalogError && (
              <p role="status" className="text-sm text-muted-foreground">
                Đang tải khung giờ…
              </p>
            )}
            <BookingError message={catalogError} />
            {catalogError && (
              <Button
                type="button"
                variant="outline"
                className="justify-self-start"
                onClick={() => setCatalogAttempt((value) => value + 1)}
              >
                Tải lại khung giờ
              </Button>
            )}
            <RecurringSelection
              selection={selection}
              slots={slots}
              disabled={busy}
              discounts={[
                court.recurringDiscountOne,
                court.recurringDiscountTwo,
                court.recurringDiscountThree,
              ].map((value, index) => value ?? [5, 10, 15][index])}
              onChange={(value) => {
                setSelection(value);
                setQuote(null);
                setQuoteError('');
                setSubmitError('');
              }}
            />
            {catalog && !slots.length && (
              <p className="text-sm text-muted-foreground">
                Sân chưa có khung giờ phù hợp để đặt cố định.
              </p>
            )}
            <Button
              type="button"
              variant="outline"
              className="justify-self-start"
              disabled={busy || !complete}
              onClick={preview}
            >
              Xem lịch và giá tham khảo
            </Button>
          </CardContent>
        </Card>
        <Card className="min-w-0 rounded-2xl lg:col-start-2 lg:row-span-2 lg:row-start-1 lg:self-stretch">
          <CardHeader className="px-4 sm:px-6">
            <h2 className="text-lg font-bold">Lịch và giá tham khảo</h2>
          </CardHeader>
          <CardContent className="flex flex-1 flex-col gap-4 px-4 sm:px-6">
            <BookingError message={quoteError} />
            {pending === 'quote' ? (
              <p role="status" className="text-sm text-muted-foreground">
                Đang kiểm tra lịch và tính giá tham khảo…
              </p>
            ) : quote ? (
              <>
                <RecurringQuote quote={quote} months={selection.months} />
                <p className="mt-auto text-sm text-muted-foreground">
                  Chủ sân sẽ gửi lịch và giá chính thức sau khi xem yêu cầu.
                </p>
              </>
            ) : (
              !quoteError && (
                <p className="rounded-xl border border-dashed p-4 text-sm text-muted-foreground">
                  Chọn ngày, thứ và khung giờ rồi bấm Xem lịch và giá tham khảo.
                </p>
              )
            )}
          </CardContent>
        </Card>
        <Card className="min-w-0 rounded-2xl lg:col-start-1 lg:row-start-2 lg:self-stretch">
          <CardHeader className="px-4 sm:px-6">
            <h2 className="text-lg font-bold">Thông tin liên hệ</h2>
          </CardHeader>
          <CardContent className="flex flex-1 flex-col gap-4 px-4 sm:px-6">
            <div className="grid gap-1.5">
              <label htmlFor="recurring-contact" className="text-sm font-medium">
                Số điện thoại hoặc Zalo
              </label>
              <Input
                id="recurring-contact"
                ref={contactInput}
                type="tel"
                required
                maxLength={60}
                autoComplete="tel"
                value={contact}
                aria-invalid={Boolean(contactError)}
                aria-describedby={
                  contactError ? 'recurring-contact-error' : 'recurring-contact-hint'
                }
                onChange={(e) => {
                  setContact(e.target.value);
                  setContactError('');
                }}
                disabled={busy}
              />
              {contactError ? (
                <p id="recurring-contact-error" role="alert" className="text-sm text-destructive">
                  {contactError}
                </p>
              ) : (
                <p id="recurring-contact-hint" className="text-xs text-muted-foreground">
                  Chủ sân dùng số này để trao đổi về yêu cầu.
                </p>
              )}
            </div>
            <div className="grid gap-1.5">
              <label htmlFor="recurring-note" className="text-sm font-medium">
                {"Ghi chú cho chủ sân "}
                <span className="font-normal text-muted-foreground">(không bắt buộc)</span>
              </label>
              <Textarea
                id="recurring-note"
                maxLength={1000}
                value={note}
                onChange={(e) => setNote(e.target.value)}
                disabled={busy}
              />
            </div>
            <BookingError message={submitError} />
            <div className="mt-auto grid gap-3 border-t pt-4 sm:justify-items-start">
              <p className="text-sm text-muted-foreground">
                Bước gửi yêu cầu chưa giữ chỗ và chưa phát sinh thanh toán.
              </p>
              <Button type="submit" disabled={busy || !quote?.sessions.length}>
                <Send size={16} aria-hidden="true" />{' '}
                {pending === 'submit' ? 'Đang gửi yêu cầu…' : 'Gửi yêu cầu'}
              </Button>
            </div>
          </CardContent>
        </Card>
      </form>
    </section>
  );
}
