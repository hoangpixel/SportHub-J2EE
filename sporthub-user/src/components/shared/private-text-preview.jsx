import { useState, useId } from 'react';
import { Popover } from '@base-ui/react/popover';
export default function PrivateTextPreview({
  value,
  label,
  displayValue,
  multiline = false,
  content,
  icon: Icon,
  triggerClassName,
}) {
  const [open, setOpen] = useState(false),
    id = useId();
  return (
    <Popover.Root open={open} onOpenChange={setOpen} triggerId={id} modal={false}>
      <Popover.Trigger
        id={id}
        openOnHover
        delay={150}
        closeDelay={120}
        onFocus={(e) => {
          if (e.currentTarget.matches(':focus-visible')) setOpen(true);
        }}
        aria-label={`${label}: ${value}`}
        className={
          triggerClassName ??
          'block w-full min-w-0 truncate rounded text-left text-xs text-muted-foreground focus-visible:outline-2 focus-visible:outline-ring'
        }
      >
        {displayValue ?? value}
      </Popover.Trigger>
      <Popover.Portal>
        <Popover.Positioner
          sideOffset={8}
          collisionPadding={16}
          positionMethod="fixed"
          className="z-[90]"
        >
          <Popover.Popup
            initialFocus={false}
            finalFocus={false}
            className={`max-w-[min(26rem,calc(100vw-2rem))] rounded-2xl border bg-popover text-sm text-popover-foreground shadow-xl transition-opacity data-starting-style:opacity-0 data-ending-style:opacity-0 ${content ? 'w-[min(26rem,calc(100vw-2rem))] overflow-hidden' : 'p-4'}`}
          >
            <Popover.Title
              className={
                content
                  ? 'flex items-center gap-2.5 border-b bg-muted/35 px-5 py-4 font-bold'
                  : 'mb-1 font-semibold'
              }
            >
              {Icon && (
                <span className="flex size-8 shrink-0 items-center justify-center rounded-lg bg-emerald-600/10 text-emerald-700 dark:text-emerald-300">
                  <Icon className="size-4" aria-hidden="true" />
                </span>
              )}
              {label}
            </Popover.Title>
            {content ?? (
              <p
                className={
                  multiline
                    ? 'whitespace-pre-line break-words leading-relaxed'
                    : 'whitespace-normal break-all'
                }
              >
                {value}
              </p>
            )}
          </Popover.Popup>
        </Popover.Positioner>
      </Popover.Portal>
    </Popover.Root>
  );
}
