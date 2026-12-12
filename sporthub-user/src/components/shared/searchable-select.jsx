import { Children, isValidElement } from 'react';
import { SportPicker } from './sport-picker';

export function optionText(children) {
  return Children.toArray(children)
    .map((item) => (isValidElement(item) ? optionText(item.props.children) : String(item)))
    .join('');
}

export default function SearchableSelect({
  options,
  value,
  onChange,
  label,
  searchLabel,
  disabled = false,
  loading = false,
  hideLabel = false,
  compact = false,
  triggerClassName,
  triggerProps,
  triggerRef,
  error,
  retry,
  placeholder = 'Chọn lựa chọn',
  renderOption,
  triggerContent,
  rootProps,
  portalContainer,
}) {
  const items = options.map((o) => ({ ...o, id: String(o.value), name: o.label }));
  return (
    <SportPicker
      sports={items}
      value={items.find((o) => o.id === String(value)) ?? null}
      onChange={(o) => onChange(o.id)}
      label={label}
      searchLabel={searchLabel ?? (label ? `Tìm ${label.toLocaleLowerCase('vi')}` : 'Tìm lựa chọn')}
      placeholder={placeholder}
      disabled={disabled}
      loading={loading}
      showHint={false}
      hideLabel={hideLabel}
      compact={compact}
      triggerClassName={triggerClassName}
      triggerProps={triggerProps}
      triggerRef={triggerRef}
      error={error}
      retry={retry}
      loadingText="Đang tải lựa chọn…"
      errorText="Không thể tải danh sách lựa chọn."
      renderOption={renderOption}
      triggerContent={triggerContent}
      rootProps={rootProps}
      portalContainer={portalContainer}
    />
  );
}
