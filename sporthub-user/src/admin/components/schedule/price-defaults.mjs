const venueDate = () => new Date(Date.now() + 7 * 60 * 60 * 1000).toISOString().slice(0, 10);

function effectivePrices(prices, date) {
  return prices.filter(
    (row) =>
      row.status === 'ACTIVE' &&
      (!row.effectiveFrom || row.effectiveFrom.slice(0, 10) <= date) &&
      (!row.effectiveTo || row.effectiveTo.slice(0, 10) >= date),
  );
}

function slotDuration(row) {
  const minutes = (time) => {
    if (typeof time !== 'string' || !/^\d{2}:\d{2}/.test(time)) return NaN;
    return Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));
  };
  return minutes(row.slotEndTime) - minutes(row.slotStartTime);
}

export function configuredGeneratorPrices(
  prices,
  duration,
  dayOfWeek,
  peakStartTime,
  peakEndTime,
  date = venueDate(),
) {
  const matching = effectivePrices(prices, date).filter(
    (row) =>
      String(row.dayOfWeek ?? '') === String(dayOfWeek) && slotDuration(row) === Number(duration),
  );
  const groups = { basePrice: [], peakPrice: [] };
  for (const row of matching) {
    const start = row.slotStartTime.slice(0, 5);
    const group = start >= peakStartTime && start < peakEndTime ? 'peakPrice' : 'basePrice';
    groups[group].push(row.price == null || row.price === '' ? NaN : Number(row.price));
  }
  return Object.fromEntries(
    Object.entries(groups).map(([field, values]) => [
      field,
      values.length &&
      values.every((price) => Number.isFinite(price) && price >= 0 && price === values[0])
        ? String(values[0])
        : '',
    ]),
  );
}

export function summarizeConfiguredPrices(prices, court, date = venueDate()) {
  const groups = { normal: new Map(), peak: new Map() };
  const peakStart = court.peakStartTime?.slice(0, 5) || '17:00';
  const peakEnd = court.peakEndTime?.slice(0, 5) || '21:00';
  for (const row of effectivePrices(prices, date)) {
    const duration = slotDuration(row);
    const price = row.price == null || row.price === '' ? NaN : Number(row.price);
    if (!(duration > 0) || !Number.isFinite(price) || price < 0) continue;
    const start = row.slotStartTime.slice(0, 5);
    const group = start >= peakStart && start < peakEnd ? groups.peak : groups.normal;
    const range = group.get(duration);
    group.set(duration, {
      duration,
      min: range ? Math.min(range.min, price) : price,
      max: range ? Math.max(range.max, price) : price,
    });
  }
  return Object.fromEntries(
    Object.entries(groups).map(([name, group]) => [
      name,
      [...group.values()].sort((first, second) => first.duration - second.duration),
    ]),
  );
}

export function initialGeneratorForm(court, defaultDuration, prices = [], date = venueDate()) {
  const effective = effectivePrices(prices, date);
  const dayOfWeek = effective.some((row) => row.dayOfWeek == null)
    ? ''
    : String(effective[0]?.dayOfWeek ?? '');
  const saved = effective.find(
    (row) => String(row.dayOfWeek ?? '') === dayOfWeek && slotDuration(row) > 0,
  );
  const durationMinutes = String(saved ? slotDuration(saved) : defaultDuration);
  const peakStartTime = court.peakStartTime?.slice(0, 5) || '17:00';
  const peakEndTime = court.peakEndTime?.slice(0, 5) || '21:00';
  return {
    durationMinutes,
    dayOfWeek,
    peakStartTime,
    peakEndTime,
    ...configuredGeneratorPrices(
      prices,
      durationMinutes,
      dayOfWeek,
      peakStartTime,
      peakEndTime,
      date,
    ),
    effectiveFrom: '',
    effectiveTo: '',
  };
}

export function courtEditorRates(court, prices, date = venueDate()) {
  const groups = summarizeConfiguredPrices(prices, court, date);
  return Object.fromEntries(
    [
      ['normal', court.pricePerHour],
      ['peak', court.peakPricePerHour],
    ].map(([group, hourly]) => {
      const ranges = groups[group];
      if (!ranges.length) return [group, hourly == null ? '' : String(Number(hourly) / 2)];
      const rates = ranges.flatMap(({ duration, min, max }) =>
        [min, max].map((price) => Math.round((price * 6000) / duration)),
      );
      return [group, rates.every((rate) => rate === rates[0]) ? String(rates[0] / 200) : ''];
    }),
  );
}
