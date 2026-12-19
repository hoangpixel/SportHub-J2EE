import { Card, CardContent } from '@/components/ui/card';

export function BookingPanel({ title, children }) {
  return (
    <div className="py-8">
      <div className="mx-auto max-w-6xl px-4 sm:px-6 lg:px-8 space-y-6">
        <h1 className="text-2xl font-black text-foreground">{title}</h1>
        {children}
      </div>
    </div>
  );
}
export function BookingCard({ children }) {
  return (
    <Card className="rounded-2xl border-border shadow-sm">
      <CardContent className="p-6 space-y-4">{children}</CardContent>
    </Card>
  );
}
export function BookingError({ message }) {
  return message ? (
    <p
      role="alert"
      className="rounded-xl border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive"
    >
      {message}
    </p>
  ) : null;
}
