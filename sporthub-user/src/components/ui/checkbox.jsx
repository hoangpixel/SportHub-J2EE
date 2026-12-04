import { Checkbox as Primitive } from '@base-ui/react/checkbox';
import { Check } from 'lucide-react';
import { cn } from 'cn';

export function Checkbox({ className, ...props }) {
  return (
    <Primitive.Root
      {...props}
      className={cn(
        'inline-flex size-4 shrink-0 items-center justify-center rounded border border-input bg-background outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50 data-checked:border-primary data-checked:bg-primary data-checked:text-primary-foreground',
        className,
      )}
    >
      <Primitive.Indicator>
        <Check className="size-3" />
      </Primitive.Indicator>
    </Primitive.Root>
  );
}
