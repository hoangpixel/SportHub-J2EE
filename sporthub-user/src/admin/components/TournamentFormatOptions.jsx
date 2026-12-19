import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useId, useState } from 'react';
import { ChevronDown } from 'lucide-react';
import { supportedCounts, formatDescription } from '@/services/tournamentFormats';

const control =
  'w-full rounded-lg border border-input bg-background px-3 py-2 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';

function heading(count, options) {
  if (count === 3) return ['Vòng tròn', '3 trận · Mỗi đội 2 trận'];
  if (count === 4)
    return options.fourTeams === 'Knockout'
      ? ['Loại trực tiếp', '2 bán kết + chung kết']
      : ['Vòng tròn', '6 trận · Một bảng'];
  if (count === 5) return ['Vòng tròn', '10 trận vòng bảng · Có thể thêm play-off'];
  if (count <= 8) return ['2 bảng', 'Vòng bảng → bán kết, chung kết'];
  if (count <= 12 && !(count === 12 && options.twelveTeams === 'FourGroups'))
    return ['3 bảng', '3 đầu bảng + 1 nhì bảng tốt nhất'];
  if (count === 12) return ['4 bảng', '8 đội vào nhánh loại trực tiếp'];
  if (count === 24) return ['6 bảng', 'Vòng bảng → nhánh 16 đội'];
  return [count / 4 + ' bảng', 'Vòng bảng → nhánh ' + count / 2 + ' đội'];
}

export default function TournamentFormatOptions({
  options,
  option,
  maxTeams,
  actualCount = null,
  readOnly = false,
}) {
  const [expanded, setExpanded] = useState(null);
  const baseId = useId();
  const visible = supportedCounts.filter(
    (n) => n <= Number(maxTeams) && (actualCount === null || n === Number(actualCount)),
  );
  const groups = visible.some((n) => n !== 4 || options.fourTeams === 'RoundRobin');
  const sharedThird = visible.some((n) => n === 5 || (n === 4 && options.fourTeams === 'Knockout'));

  useEffect(() => setExpanded(null), [maxTeams, actualCount]);

  return (
    <fieldset className="tmd-format-options grid min-w-0 gap-3">
      <legend className="mb-1 text-sm font-semibold">Cấu hình thể thức theo số đội thực tế</legend>
      <p className="text-xs leading-relaxed text-muted-foreground">
        Chọn mục để xem hoặc chỉnh. Số đội thực tế quyết định thể thức, sức chứa chỉ là giới hạn.
      </p>
      <div className="grid min-w-0 items-start gap-2 sm:grid-cols-2">
        {visible.map((n) => {
          const open = expanded === n;
          const [label, summary] = heading(n, options);
          const triggerId = baseId + '-trigger-' + n;
          const panelId = baseId + '-panel-' + n;
          return (
            <div
              key={n}
              className="min-w-0 self-start overflow-hidden rounded-xl border border-border/70 bg-card text-card-foreground transition-colors dark:border-white/10"
            >
              <button
                id={triggerId}
                type="button"
                aria-label={'Thể thức ' + n + ' đội'}
                aria-expanded={open}
                aria-controls={open ? panelId : undefined}
                onClick={() => setExpanded((current) => (current === n ? null : n))}
                className="flex w-full items-start gap-2.5 p-3 text-left transition-colors hover:bg-muted/50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
              >
                <span
                  aria-hidden="true"
                  className="flex size-9 shrink-0 items-center justify-center rounded-lg bg-primary/10 text-sm font-bold tabular-nums text-primary dark:bg-primary/15"
                >
                  {n}
                </span>
                <span className="grid min-w-0 flex-1 gap-1">
                  <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
                    <span className="text-sm font-semibold">{n} đội</span>
                    <span className="rounded-md bg-muted px-1.5 py-0.5 text-[10px] font-medium leading-tight text-muted-foreground">
                      {label}
                    </span>
                  </span>
                  <span className="text-xs leading-relaxed text-muted-foreground">{summary}</span>
                </span>
                <ChevronDown
                  aria-hidden="true"
                  className={
                    'mt-1 size-4 shrink-0 text-muted-foreground transition-transform motion-reduce:transition-none ' +
                    (open ? 'rotate-180' : '')
                  }
                />
              </button>
              {open && (
                <div
                  id={panelId}
                  role="region"
                  aria-labelledby={triggerId}
                  className="grid gap-3 border-t border-border/60 px-3 py-3 text-sm"
                >
                  <p className="text-xs leading-relaxed text-muted-foreground">
                    {formatDescription(n, options)}
                  </p>
                  {n === 4 && !readOnly && (
                    <label className="grid gap-1.5 text-xs font-medium">
                      Chế độ 4 đội
                      <NativeSearchableSelect
                        aria-label="Chế độ 4 đội"
                        className={control}
                        value={options.fourTeams}
                        onChange={(e) => option('fourTeams', e.target.value)}
                      >
                        <option value="Knockout">Loại trực tiếp</option>
                        <option value="RoundRobin">Vòng tròn</option>
                      </NativeSearchableSelect>
                    </label>
                  )}
                  {n === 12 && !readOnly && (
                    <label className="grid gap-1.5 text-xs font-medium">
                      Số bảng 12 đội
                      <NativeSearchableSelect
                        aria-label="Số bảng 12 đội"
                        className={control}
                        value={options.twelveTeams}
                        onChange={(e) => option('twelveTeams', e.target.value)}
                      >
                        <option value="ThreeGroups">3 bảng</option>
                        <option value="FourGroups">4 bảng</option>
                      </NativeSearchableSelect>
                    </label>
                  )}
                  {n === 5 &&
                    (readOnly ? (
                      <p className="text-xs">Chung kết: {options.hasFinal ? 'Có' : 'Không'}</p>
                    ) : (
                      <label className="flex items-start gap-2 text-xs leading-relaxed">
                        <input
                          type="checkbox"
                          className="mt-0.5 shrink-0 accent-primary"
                          checked={options.hasFinal}
                          onChange={(e) => option('hasFinal', e.target.checked)}
                        />
                        Chung kết sau vòng tròn 5 đội
                      </label>
                    ))}
                  {(n === 5 || (n === 4 && options.fourTeams === 'Knockout')) &&
                    (readOnly ? (
                      <p className="text-xs">Hạng ba: {options.hasThirdPlace ? 'Có' : 'Không'}</p>
                    ) : (
                      <label className="flex items-start gap-2 text-xs leading-relaxed">
                        <input
                          type="checkbox"
                          className="mt-0.5 shrink-0 accent-primary"
                          checked={options.hasThirdPlace}
                          onChange={(e) => option('hasThirdPlace', e.target.checked)}
                        />
                        Tranh hạng ba cho {n} đội
                      </label>
                    ))}
                </div>
              )}
            </div>
          );
        })}
      </div>
      {groups && (
        <section
          aria-label="Thiết lập chung cho vòng bảng"
          className="grid gap-2 rounded-lg bg-muted/30 p-3"
        >
          <h3 className="text-xs font-semibold">Thiết lập chung cho vòng bảng</h3>
          <p className="text-xs leading-relaxed text-muted-foreground">
            Tiêu chí bằng điểm dùng chung cho mọi thể thức có vòng bảng theo contract hiện có.
          </p>
          {readOnly ? (
            <p className="text-sm">
              {options.tieBreaker === 'GdFirst' ? 'Hiệu số trước đối đầu' : 'Đối đầu trước hiệu số'}
            </p>
          ) : (
            <label className="grid gap-1.5 text-xs font-medium">
              Tiêu chí bằng điểm vòng bảng
              <NativeSearchableSelect
                aria-label="Tiêu chí bằng điểm vòng bảng"
                className={control}
                value={options.tieBreaker}
                onChange={(e) => option('tieBreaker', e.target.value)}
              >
                <option value="H2hFirst">Đối đầu trước hiệu số</option>
                <option value="GdFirst">Hiệu số trước đối đầu</option>
              </NativeSearchableSelect>
            </label>
          )}
        </section>
      )}
      {sharedThird && !readOnly && (
        <p className="text-xs leading-relaxed text-muted-foreground">
          Lựa chọn hạng ba dùng chung cho nhánh 4 đội loại trực tiếp và 5 đội; không cấu hình độc
          lập cho từng số đội. Các nhánh khác theo quy tắc cố định.
        </p>
      )}
    </fieldset>
  );
}
