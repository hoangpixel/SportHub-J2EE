import { useId, useRef, useState } from 'react';
import { Popover } from '@base-ui/react/popover';
import { cn } from '@/services/utils';
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip';

export function ImagePreviewText({ children, className }) {
  const tooltipId = useId();
  const trigger = useRef(null);
  const [open, setOpen] = useState(false);
  return (
    <Tooltip
      open={open}
      onOpenChange={(nextOpen) => {
        const line = trigger.current;
        setOpen(nextOpen && !!line && line.scrollWidth > line.clientWidth);
      }}
    >
      <TooltipTrigger
        ref={trigger}
        delay={150}
        render={<span tabIndex={0} />}
        aria-describedby={open ? tooltipId : undefined}
        className={cn(
          'block w-full min-w-0 truncate rounded outline-none focus-visible:ring-2 focus-visible:ring-ring',
          className,
        )}
      >
        {children}
      </TooltipTrigger>
      <TooltipContent
        id={tooltipId}
        role="tooltip"
        positionerClassName="z-[110]"
        className="max-w-[min(20rem,calc(100vw-24px))] whitespace-normal break-all"
      >
        {children}
      </TooltipContent>
    </Tooltip>
  );
}

export default function ImagePreview({
  children,
  preview,
  title,
  label,
  details,
  className,
  style,
  pixels = 175,
  compact = false,
}) {
  const [open, setOpen] = useState(false),
    id = useId();
  return (
    <Popover.Root open={open} onOpenChange={setOpen} triggerId={id} modal={false}>
      <Popover.Trigger
        id={id}
        type="button"
        openOnHover
        delay={150}
        closeDelay={120}
        onFocus={(e) => {
          if (e.currentTarget.matches(':focus-visible')) setOpen(true);
        }}
        aria-label={label || title}
        style={style}
        className={cn(
          'inline-flex shrink-0 cursor-zoom-in items-center justify-center rounded-lg border-0 bg-transparent p-0 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring',
          className,
        )}
      >
        {children}
      </Popover.Trigger>
      <Popover.Portal>
        <Popover.Positioner
          side="top"
          sideOffset={10}
          collisionPadding={12}
          positionMethod="fixed"
          collisionAvoidance={{ side: 'shift', align: 'shift', fallbackAxisSide: 'none' }}
          className="z-[100]"
        >
          <Popover.Popup
            initialFocus={false}
            finalFocus={false}
            className={cn(
              'flex max-w-[calc(100vw-24px)] flex-col items-center gap-3 rounded-2xl border bg-popover p-4 text-center text-popover-foreground shadow-xl outline-none transition duration-150 data-starting-style:scale-95 data-starting-style:opacity-0 data-ending-style:opacity-0',
              compact && 'w-[240px] min-w-0',
            )}
            style={{
              '--image-preview-size': `min(${pixels}px, calc(100vw - 72px), calc(100dvh - 180px))`,
              '--rank-preview-size': 'var(--image-preview-size)',
            }}
          >
            <div
              data-image-preview={pixels}
              className="aspect-square shrink-0"
              style={{ width: 'var(--image-preview-size)', height: 'var(--image-preview-size)' }}
            >
              {preview}
            </div>
            <Popover.Title
              className={cn(
                'text-sm font-semibold',
                compact ? 'w-full min-w-0' : 'max-w-72 whitespace-normal break-words',
              )}
            >
              {compact ? <ImagePreviewText>{title}</ImagePreviewText> : title}
            </Popover.Title>
            {details}
          </Popover.Popup>
        </Popover.Positioner>
      </Popover.Portal>
    </Popover.Root>
  );
}
