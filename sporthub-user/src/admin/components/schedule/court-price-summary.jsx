import SweetNotice from '@/components/shared/sweet-notice';
import { venueMoney } from '@/admin/components/venue-ui';
import { summarizeConfiguredPrices } from './price-defaults.mjs';

export function CourtPriceSummary({ prices, court, kind }) {
  if (!prices) return <span role="status">{'\u0110ang t\u1ea3i gi\u00e1...'}</span>;
  if (prices.error) return <SweetNotice>{prices.error}</SweetNotice>;
  const ranges = summarizeConfiguredPrices(prices, court)[kind];
  if (!ranges.length)
    return (
      <span className="text-muted-foreground">
        {'Ch\u01b0a c\u00f3 gi\u00e1 hi\u1ec7n h\u00e0nh'}
      </span>
    );
  const min = venueMoney(Math.min(...ranges.map((range) => (range.min * 30) / range.duration)));
  const max = venueMoney(Math.max(...ranges.map((range) => (range.max * 30) / range.duration)));
  return (
    <span>
      {min}
      {min !== max && <> &ndash; {max}</>}
    </span>
  );
}
