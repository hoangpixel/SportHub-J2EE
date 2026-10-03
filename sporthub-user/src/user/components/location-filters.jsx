import { useEffect, useState } from 'react';
import { getVietnamProvinces } from '@/services/vietnam-address';

export const locationSelectClass = 'h-10 w-full min-w-0 rounded-xl border border-primary/25 bg-primary/5 px-3 text-xs font-semibold text-foreground outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:opacity-50';

export function LocationFilters({ value, onChange, className = 'contents' }) {
  const [provinces, setProvinces] = useState([]);
  const [wards, setWards] = useState([]);
  const [loading, setLoading] = useState(true);
  const [wardLoading, setWardLoading] = useState(false);
  const [wardError, setWardError] = useState(false);
  const [retry, setRetry] = useState(0);
  const province = provinces.find((item) => item.name === value.province);
  const district = province?.districts.find((item) => item.name === value.district);

  useEffect(() => {
    let active = true;
    getVietnamProvinces().then((items) => { if (active) { setProvinces(items); setLoading(false); } });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    setWards([]);
    setWardError(false);
    if (!district) { setWardLoading(false); return; }
    const controller = new AbortController();
    let active = true;
    const timeout = setTimeout(() => controller.abort(), 10000);
    setWardLoading(true);
    fetch('https://provinces.open-api.vn/api/d/' + district.code + '?depth=2', { signal: controller.signal })
      .then((response) => { if (!response.ok) throw new Error('Không tải được phường/xã'); return response.json(); })
      .then((data) => { if (active) setWards(data.wards || []); })
      .catch(() => { if (active) setWardError(true); })
      .finally(() => { clearTimeout(timeout); if (active) setWardLoading(false); });
    return () => { active = false; clearTimeout(timeout); controller.abort(); };
  }, [district?.code, retry]);

  return (
    <div className={className}>
      <label className="block min-w-0 space-y-2 text-[10px] font-medium text-muted-foreground">
        <span className="uppercase">Tỉnh / Thành phố</span>
        <select className={locationSelectClass} value={value.province} disabled={loading} onChange={(event) => onChange({ province: event.target.value, district: '', ward: '' })}>
          <option value="">{loading ? 'Đang tải địa chỉ…' : 'Tất cả tỉnh / thành phố'}</option>
          {provinces.map((item) => <option key={item.code} value={item.name}>{item.name}</option>)}
        </select>
      </label>
      <label className="block min-w-0 space-y-2 text-[10px] font-medium text-muted-foreground">
        <span className="uppercase">Quận / Huyện</span>
        <select className={locationSelectClass} value={value.district} disabled={!province} onChange={(event) => onChange({ ...value, district: event.target.value, ward: '' })}>
          <option value="">Tất cả quận / huyện</option>
          {province?.districts.map((item) => <option key={item.code} value={item.name}>{item.name}</option>)}
        </select>
        {!province && <span className="block">Chọn tỉnh/thành phố trước</span>}
      </label>
      <div className="min-w-0 space-y-2 text-[10px] text-muted-foreground">
        <label className="block space-y-2"><span className="uppercase">Phường / Xã</span>
          <select className={locationSelectClass} value={value.ward} disabled={!district || wardLoading || wardError} onChange={(event) => onChange({ ...value, ward: event.target.value })}>
            <option value="">{wardLoading ? 'Đang tải…' : 'Tất cả phường / xã'}</option>
            {wards.map((item) => <option key={item.code} value={item.name}>{item.name}</option>)}
          </select>
        </label>
        {!district && <p>Chọn quận/huyện trước</p>}
        {wardError && <p role="status">Không tải được phường/xã. <button type="button" className="underline text-primary" onClick={() => setRetry((count) => count + 1)}>Thử lại</button></p>}
      </div>
    </div>
  );
}
