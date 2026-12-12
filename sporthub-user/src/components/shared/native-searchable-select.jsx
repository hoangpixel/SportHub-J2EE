import { Children, isValidElement, useLayoutEffect, useRef, useState } from 'react';
import SearchableSelect, { optionText } from './searchable-select';

function selectOptions(children, inheritedDisabled = false) {
  return Children.toArray(children).flatMap((item) => {
    if (!isValidElement(item)) return [];
    const { value, label, children: content, disabled, hidden } = item.props;
    if (item.type !== 'option') return selectOptions(content, inheritedDisabled || disabled);
    if (hidden) return [];
    const text = optionText(content).replace(/\s+/g, ' ').trim();
    return [
      { value: value ?? text, label: label ?? text, disabled: disabled || inheritedDisabled,
        searchText: item.props['data-search'] },
    ];
  });
}

export default function NativeSearchableSelect({
  children,
  value,
  defaultValue,
  disabled,
  required,
  className,
  searchLabel,
  portalContainer,
  id,
  title,
  onChange,
  onBlur,
  onInvalid,
  'aria-label': ariaLabel,
  'aria-labelledby': labelledBy,
  'aria-describedby': describedBy,
  'aria-invalid': ariaInvalid,
  ...fieldProps
}) {
  const field = useRef(null);
  const trigger = useRef(null);
  const [nativeValue, setNativeValue] = useState(defaultValue);
  const [invalid, setInvalid] = useState(false);
  const options = selectOptions(children);

  useLayoutEffect(() => {
    const select = field.current;
    setNativeValue(select.value);
    const reset = () =>
      queueMicrotask(() => {
        if (field.current !== select) return;
        if (value != null) select.value = String(value);
        setNativeValue(select.value);
        setInvalid(false);
      });
    const form = select.form;
    form?.addEventListener('reset', reset);
    return () => form?.removeEventListener('reset', reset);
  }, [value, children]);

  return (
    <span data-slot="searchable-select" className="relative block min-w-0">
      <SearchableSelect
        options={options}
        value={value ?? nativeValue}
        onChange={(next) => {
          const select = field.current;
          if (select.value === next) return;
          select.value = next;
          select.dispatchEvent(new Event('change', { bubbles: true }));
        }}
        label={null}
        searchLabel={searchLabel}
        hideLabel
        compact
        disabled={disabled}
        triggerRef={trigger}
        portalContainer={portalContainer}
        triggerClassName={`h-9 ${className ?? ''}`}
        triggerProps={{
          id,
          'aria-label': ariaLabel,
          'aria-labelledby': labelledBy,
          'data-value': value ?? nativeValue,
          'aria-describedby': describedBy,
          'aria-invalid': ariaInvalid || invalid || undefined,
          'aria-required': required || undefined,
          type: 'button',
          onBlur,
          ...(title ? { title } : {}),
        }}
      />
      <select
        hidden
        style={{ display: 'none' }}
        aria-hidden="true"
        tabIndex={-1}
        ref={field}
        value={value}
        defaultValue={defaultValue}
        disabled={disabled}
        required={required}
        onChange={(event) => {
          setNativeValue(event.currentTarget.value);
          setInvalid(!event.currentTarget.validity.valid);
          onChange?.(event);
        }}
        onInvalid={(event) => {
          onInvalid?.(event);
          event.preventDefault();
          setInvalid(true);
          const select = event.currentTarget;
          if (
            !select.form ||
            select.form.querySelector('input:invalid,select:invalid,textarea:invalid') === select
          ) {
            trigger.current?.focus();
          }
        }}
        {...fieldProps}
      >
        {children}
      </select>
      {invalid && required && !nativeValue && !disabled && (
        <span role="alert" className="mt-1 block text-xs text-destructive">
          Vui lòng chọn một giá trị.
        </span>
      )}
    </span>
  );
}
