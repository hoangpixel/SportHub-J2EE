import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { RecurringGroups } from '@/components/shared/recurring-groups';
import { BookingError } from '@/user/components/booking-ui';
import { recurringApi } from '@/services/recurringBookingService';
import { apiError } from '@/services/bookingService';

const rates = [
  ['discountOne', '1 tháng'],
  ['discountTwo', '2 tháng'],
  ['discountThree', '3 tháng'],
];

export function RecurringCourtSettings({ courtId, allowed }) {
  const [open, setOpen] = useState(false);
  return (
    <section className="space-y-3 border-t pt-4">
      <Button
        type="button"
        variant="outline"
        aria-expanded={open}
        onClick={() => setOpen((value) => !value)}
      >
        Đặt sân cố định
      </Button>
      {open && <RecurringSettings key={courtId} courtId={courtId} allowed={allowed} />}
    </section>
  );
}

function RecurringSettings({ courtId, allowed }) {
  const [policy, setPolicy] = useState(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [saved, setSaved] = useState(false);
  const [showGroups, setShowGroups] = useState(false);
  useEffect(() => {
    let active = true;
    recurringApi
      .ownerPolicy(courtId)
      .then((value) => {
        if (active) setPolicy(value);
      })
      .catch((failure) => {
        if (active) setError(apiError(failure));
      });
    return () => {
      active = false;
    };
  }, [courtId]);

  const change = (key, value) => {
    setSaved(false);
    setPolicy((current) => ({ ...current, [key]: value }));
  };
  const save = async (event) => {
    event.preventDefault();
    if (saving) return;
    setSaving(true);
    setError('');
    try {
      setPolicy(await recurringApi.savePolicy(courtId, policy));
      setSaved(true);
    } catch (failure) {
      setError(apiError(failure));
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-3">
      <BookingError message={error} />
      {!policy && !error && <p role="status">Đang tải chính sách…</p>}
      {policy && (
        <form onSubmit={save}>
          <fieldset disabled={!allowed || saving} className="space-y-3">
            <label className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={policy.enabled}
                onChange={(event) => change('enabled', event.target.checked)}
              />{" Mở đặt sân cố định"}
            </label>
            <div className="grid grid-cols-2 gap-2">
              {rates.map(([key, label]) => (
                <label key={key}>
                  Giảm {label} (%)
                  <Input
                    type="number"
                    min={0}
                    max={100}
                    required
                    value={policy[key]}
                    onChange={(event) =>
                      change(key, event.target.value === '' ? '' : Number(event.target.value))
                    }
                  />
                </label>
              ))}
              <label>
                Số buổi tối thiểu mỗi tháng
                <Input
                  type="number"
                  min={2}
                  max={92}
                  required
                  value={policy.minSessions}
                  onChange={(event) =>
                    change(
                      'minSessions',
                      event.target.value === '' ? '' : Number(event.target.value),
                    )
                  }
                />
              </label>
            </div>
            <Button type="submit">{saving ? 'Đang lưu…' : 'Lưu chính sách'}</Button>
            {saved && <p role="status">Đã lưu chính sách đặt sân cố định.</p>}
          </fieldset>
        </form>
      )}
      <Button
        type="button"
        variant="outline"
        aria-expanded={showGroups}
        onClick={() => setShowGroups((value) => !value)}
      >
        Khách đặt sân cố định
      </Button>
      {showGroups && <RecurringGroups scope="owner" courtId={courtId} />}
    </div>
  );
}
