import { summarizeConfiguredPrices } from '../../admin/components/schedule/price-defaults.mjs';

export function minimumCourtPrice(prices, court, date) {
  const summary = summarizeConfiguredPrices(prices, court, date);
  return (
    [...summary.normal, ...summary.peak].sort(
      (first, second) => first.min - second.min || first.duration - second.duration,
    )[0] ?? null
  );
}
