import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { bookingDateToday, money } from '@/services/bookingService';

const weekdays = ['Thứ 2', 'Thứ 3', 'Thứ 4', 'Thứ 5', 'Thứ 6', 'Thứ 7', 'Chủ nhật'];
const clock = (value) => value?.slice(0, 5);
const date = (value) => value.split('-').reverse().join('/');
const selectClass = 'h-9 w-full rounded-lg border border-input bg-background px-2.5 text-sm';

export function SlotPicker({ slots, selected, change, disabled, label = 'Khung giờ mong muốn' }) {
  function toggle(slot) {
    const range = slots.filter((item) => selected.includes(item.id));
    const index = range.findIndex((item) => item.id === slot.id);
    if (index >= 0) {
      change(
        index === 0
          ? selected.filter((id) => id !== slot.id)
          : range.slice(0, index).map((item) => item.id),
      );
    } else {
      change(
        slot.endTime === range[0]?.startTime || slot.startTime === range.at(-1)?.endTime
          ? [...selected, slot.id]
          : [slot.id],
      );
    }
  }
  return (
    <fieldset disabled={disabled} className="space-y-2">
      <legend className="text-sm font-medium">{label}</legend>
      <div className="grid max-h-52 grid-cols-2 gap-2 overflow-auto p-1 sm:grid-cols-3">
        {slots.map((slot) => (
          <Button
            key={slot.id}
            type="button"
            size="sm"
            disabled={disabled}
            variant={selected.includes(slot.id) ? 'default' : 'outline'}
            aria-pressed={selected.includes(slot.id)}
            onClick={() => toggle(slot)}
          >
            {clock(slot.startTime)} – {clock(slot.endTime)}
          </Button>
        ))}
      </div>
    </fieldset>
  );
}

export function RecurringSelection({
  selection,
  onChange,
  slots,
  disabled,
  fixedPackage = false,
  discounts,
}) {
  const change = (key, value) =>
    onChange({ ...selection, [key]: value, excludedDates: [], replacements: {} });
  return (
    <fieldset disabled={disabled} className="space-y-4">
      <div className="grid gap-3 sm:grid-cols-2">
        <label className="space-y-1 text-sm font-medium">
          Ngày bắt đầu
          <Input
            type="date"
            min={bookingDateToday()}
            value={selection.startDate}
            onChange={(e) => change('startDate', e.target.value)}
          />
        </label>
        <label className="space-y-1 text-sm font-medium">
          Thời hạn
          <NativeSearchableSelect
            className={selectClass}
            disabled={fixedPackage || disabled}
            value={selection.months}
            onChange={(e) => change('months', Number(e.target.value))}
          >
            {[1, 2, 3].map((month) => (
              <option key={month} value={month}>
                {month} tháng{discounts ? ' · gợi ý giảm ' + discounts[month - 1] + '%' : ''}
              </option>
            ))}
          </NativeSearchableSelect>
        </label>
      </div>
      <fieldset className="space-y-2">
        <legend className="text-sm font-medium">Ngày chơi hằng tuần</legend>
        <div className="flex flex-wrap gap-2">
          {weekdays.map((day, index) => {
            const value = index + 1;
            const selected = selection.weekdays.includes(value);
            return (
              <Button
                key={day}
                type="button"
                size="sm"
                variant={selected ? 'default' : 'outline'}
                disabled={disabled}
                aria-pressed={selected}
                onClick={() =>
                  change(
                    'weekdays',
                    selected
                      ? selection.weekdays.filter((item) => item !== value)
                      : [...selection.weekdays, value],
                  )
                }
              >
                {day}
              </Button>
            );
          })}
        </div>
      </fieldset>
      <SlotPicker
        slots={slots}
        selected={selection.timeSlotIds}
        change={(ids) => change('timeSlotIds', ids)}
        disabled={disabled}
      />
    </fieldset>
  );
}

export function RecurringQuote({ quote, label = 'Tổng tham khảo', months, sessionActions }) {
  if (!quote) return null;
  const hasUnavailable = quote.sessions.some((session) => session.conflict);
  const hasPrice = quote.sessions.some((session) => !session.conflict);
  const minimum = months
    ? quote.minSessions / months + ' buổi mỗi tháng'
    : quote.minSessions + ' buổi và đủ số buổi trong từng tháng';
  const scrollable = quote.sessions.length > 5;
  return (
    <div className="grid min-w-0 gap-4">
      <dl className="grid grid-cols-2 gap-3 rounded-xl border bg-muted/40 p-4 text-sm">
        <div>
          <dt className="text-muted-foreground">Tiền sân</dt>
          <dd className="font-semibold tabular-nums">{hasPrice ? money(quote.subtotal) : '—'}</dd>
        </div>
        <div>
          <dt className="text-muted-foreground">
            Ưu đãi{quote.discountPercent > 0 && ' ' + quote.discountPercent + '%'}
          </dt>
          <dd className="font-semibold tabular-nums">
            {quote.discountAmount > 0 ? '−' + money(quote.discountAmount) : 'Chưa áp dụng'}
          </dd>
        </div>
        <div className="col-span-2 flex flex-wrap items-baseline justify-between gap-1 border-t pt-3">
          <dt className="font-semibold">{label}</dt>
          <dd className="text-lg font-bold tabular-nums">
            {hasPrice ? money(quote.totalAmount) : 'Chưa tính được'}
          </dd>
        </div>
      </dl>
      {(hasUnavailable || !quote.meetsMinimum) && (
        <div className="grid gap-1 rounded-xl border border-warning/40 bg-warning/15 p-3 text-sm text-warning-ink">
          {hasUnavailable && (
            <p>
              Giá tham khảo chỉ tính các buổi có giờ và giá phù hợp. Chủ sân có thể đề xuất giờ khác
              cho những buổi cần xem lại.
            </p>
          )}
          {!quote.meetsMinimum && <p>Ưu đãi cần ít nhất {minimum}.</p>}
        </div>
      )}
      <section
        aria-label="Chi tiết từng buổi"
        className="min-w-0 overflow-hidden rounded-xl border"
      >
        <div className="flex flex-wrap items-baseline justify-between gap-1 border-b bg-muted/40 px-3 py-2.5">
          <h3 className="text-sm font-semibold">Chi tiết từng buổi</h3>
          <span className="text-xs font-medium text-muted-foreground">
            {quote.sessions.length} buổi{scrollable && ' · Cuộn để xem thêm'}
          </span>
        </div>
        {quote.sessions.length ? (
          <ul
            aria-label="Danh sách buổi chơi"
            tabIndex={scrollable ? 0 : undefined}
            className="max-h-60 min-w-0 divide-y overflow-y-auto px-3 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-ring"
          >
            {quote.sessions.map((session) => (
              <li
                key={session.date}
                className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1 py-2.5 text-sm"
              >
                <span className="min-w-0">
                  <strong>{date(session.date)}</strong>
                  {session.start && (
                    <span className="ml-2 inline-block whitespace-nowrap text-muted-foreground">
                      {clock(session.start)} – {clock(session.end)}
                    </span>
                  )}
                </span>
                <span
                  className={
                    session.conflict ? 'font-medium text-warning-ink' : 'font-semibold tabular-nums'
                  }
                >
                  {session.conflict ? 'Cần xem lại giờ' : money(session.total)}
                </span>
                {sessionActions && <div className="basis-full">{sessionActions(session)}</div>}
              </li>
            ))}
          </ul>
        ) : (
          <p className="px-3 py-4 text-sm text-muted-foreground">
            Chưa có buổi chơi trong khoảng thời gian đã chọn.
          </p>
        )}
      </section>
    </div>
  );
}
