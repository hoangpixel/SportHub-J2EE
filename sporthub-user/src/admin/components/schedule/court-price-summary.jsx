import { venueMoney } from '@/admin/components/venue-ui';
import { summarizeConfiguredPrices } from './price-defaults.mjs';

export function CourtPriceSummary({ prices, court, kind }) {
  if (!prices) return <span role="status">{'\u0110ang t\u1ea3i gi\u00e1...'}</span>;
  if (prices.error) return <span role="alert" className="text-destructive">{prices.error}</span>;
  const ranges = summarizeConfiguredPrices(prices, court)[kind];
  if (!ranges.length) return <span className="text-muted-foreground">{'Ch\u01b0a c\u00f3 gi\u00e1 hi\u1ec7n h\u00e0nh'}</span>;
  return <div className="space-y-1">
    {ranges.map((range) => <div key={range.duration}>
      <span>{venueMoney(range.min)}{range.min !== range.max && <> &ndash; {venueMoney(range.max)}</>}</span>
      <small className="block text-muted-foreground">{range.duration}{' ph\u00fat/\u00f4'}</small>
    </div>)}
  </div>;
}
