import { inactiveSportError, inactiveSportMessage, requireActiveCourtSport } from '@/services/sport-selection';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState } from 'react';
import { bookingApi, money, apiError, bookingDateToday } from '@/services/bookingService';
import { adminBookingApi } from '@/services/adminBookingService';
import { Button } from '@/components/ui/button';

export default function CreateForCustomer({ onCreated }) {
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
  const intent = useRef(null),
    inFlight = useRef(false);
  useEffect(() => {
    let active = true;
    Promise.all([adminBookingApi.customers(), bookingApi.courts({ size: 100, activeSportOnly: true })])
      .then(([users, courtPage]) => {
        if (active) {
          setCustomers(users);
          setCourts(courtPage.content);
        }
      })
      .catch((e) => {
        if (active) setError(apiError(e));
      });
    return () => {
      active = false;
    };
  }, []);
  useEffect(() => {
    let active = true;
    setSelected([]);
    setQuote(null);
    setSlots([]);
    intent.current = null;
    if (courtId && date)
      bookingApi
        .availability(courtId, date)
        .then((v) => {
          if (active) setSlots(v);
        })
        .catch((e) => {
          if (active) setError(apiError(e));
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
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(true);
    setError('');
    try {
      const q = await adminBookingApi.quoteFor(customerId, body());
      setQuote(q);
      intent.current = null;
    } catch (e) {
      setError(apiError(e));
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
    const replay = !!intent.current;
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
          setError(inactiveSportError(error) ? inactiveSportMessage : apiError(error));
          return;
        }
      }
      const saved = await adminBookingApi.createFor(customerId, intent.current);
      setResult(saved);
      setQuote(null);
      onCreated();
    } catch (e) {
      setError(apiError(e) + ' Nếu mất phản hồi, bấm lại để lấy cùng booking theo requestId.');
      if (e.response?.status === 409 && e.response.data?.currentQuote) {
        setQuote(e.response.data.currentQuote);
        intent.current = null;
      }
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  };
  return (
    <section className="border rounded-xl p-4 space-y-3" aria-label="Tạo booking hộ khách">
      <h2 className="font-bold">Tạo booking hộ khách</h2>
      <div className="flex flex-wrap gap-2">
        <input
          aria-label="Tìm khách"
          className="border rounded p-2"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
        <Button
          variant="outline"
          disabled={busy}
          onClick={async () => {
            try {
              setCustomers(await adminBookingApi.customers(search));
            } catch (e) {
              setError(apiError(e));
            }
          }}
        >
          Tìm khách
        </Button>
      </div>
      <fieldset disabled={busy || Boolean(result)} className="flex flex-wrap gap-3">
        <label>
          Khách
          <NativeSearchableSelect
            className="block border rounded p-2"
            value={customerId}
            onChange={(e) => {
              changed();
              setCustomer(e.target.value);
            }}
          >
            <option value="">Chọn khách</option>
            {customers.map((u) => (
              <option value={u.id} key={u.id}>
                {u.username} (#{u.id})
              </option>
            ))}
          </NativeSearchableSelect>
        </label>
        <label>
          Sân
          <NativeSearchableSelect
            className="block border rounded p-2"
            value={courtId}
            onChange={(e) => {
              changed();
              setCourt(e.target.value);
            }}
          >
            <option value="">Chọn sân</option>
            {courts.map((c) => (
              <option value={c.id} key={c.id}>
                {c.name}
              </option>
            ))}
          </NativeSearchableSelect>
        </label>
        <label>
          Ngày
          <input
            className="block border rounded p-2"
            type="date"
            min={bookingDateToday()}
            value={date}
            onChange={(e) => {
              changed();
              setDate(e.target.value);
            }}
          />
        </label>
        <label>
          Voucher
          <input
            className="block border rounded p-2"
            maxLength={50}
            value={voucherCode}
            onChange={(e) => {
              changed();
              setVoucher(e.target.value);
            }}
          />
        </label>
      </fieldset>
      <div className="flex flex-wrap gap-2">
        {slots.map((s) => (
          <label className="border rounded p-2" key={s.timeSlotId}>
            <input
              type="checkbox"
              disabled={busy || !s.available || Boolean(result)}
              checked={selected.includes(s.timeSlotId)}
              onChange={(e) => {
                changed();
                setSelected(
                  e.target.checked
                    ? [...selected, s.timeSlotId]
                    : selected.filter((id) => id !== s.timeSlotId),
                );
              }}
            />{' '}
            {s.startTime.slice(0, 5)}–{s.endTime.slice(0, 5)} · {money(s.price)}
          </label>
        ))}
      </div>
      {error && <p role="alert">{error}</p>}
      {!result && (
        <Button
          variant="outline"
          disabled={busy || !customerId || !selected.length}
          onClick={preview}
        >
          Lấy báo giá
        </Button>
      )}
      {quote && (
        <div>
          <p>
            Tạm tính {money(quote.subtotal)} · giảm {money(quote.discountAmount)}{" · tổng "}
            {money(quote.totalAmount)}
          </p>
          {!quote.voucherValid && <p role="alert">{quote.message}</p>}
          <Button disabled={busy || !quote.voucherValid} onClick={create}>
            Xác nhận tạo booking cho khách
          </Button>
        </div>
      )}
      {result && (
        <p role="status">
          Đã tạo {result.bookingCode} cho khách #{result.userId}; người thao tác #{result.createdBy}
          . Khách mở lịch đặt của mình để thanh toán payOS.
        </p>
      )}
    </section>
  );
}
