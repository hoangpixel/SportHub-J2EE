import { useEffect, useState } from 'react';
import { QrCode } from 'lucide-react';
import QRCode from 'qrcode';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog';
import { bookingAttendance } from '@/services/bookingAttendance';
import { apiError } from '@/services/bookingService';

export default function BookingCheckInQr({ bookingId }) {
  const [open, setOpen] = useState(false);
  const [revision, setRevision] = useState(0);
  const [image, setImage] = useState('');
  const [error, setError] = useState('');

  useEffect(() => {
    if (!open) return;
    const controller = new AbortController();
    let refresh;
    setImage('');
    setError('');
    bookingAttendance
      .code(bookingId, controller.signal)
      .then(async ({ value }) => {
        const source = await QRCode.toDataURL(value, {
          width: 272,
          margin: 4,
          errorCorrectionLevel: 'M',
        });
        if (controller.signal.aborted) return;
        setImage(source);
        refresh = setTimeout(() => setRevision((current) => current + 1), 280000);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(apiError(failure));
      });
    return () => {
      controller.abort();
      clearTimeout(refresh);
    };
  }, [bookingId, open, revision]);

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        setImage('');
        setError('');
        setOpen(next);
      }}
    >
      <DialogTrigger render={<Button variant="outline" />}>
        <QrCode size={16} aria-hidden="true" />
        Hiện mã QR check-in
      </DialogTrigger>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Mã QR check-in</DialogTitle>
          <DialogDescription>
            Đưa mã này cho nhân viên tại sân để xác nhận bạn đã đến.
          </DialogDescription>
        </DialogHeader>
        <div className="grid min-h-40 place-items-center gap-3 text-center">
          {error ? (
            <>
              <p role="alert" className="text-destructive">
                {error}
              </p>
              <Button variant="outline" onClick={() => setRevision((current) => current + 1)}>
                Tải lại mã
              </Button>
            </>
          ) : image ? (
            <img
              src={image}
              width={272}
              height={272}
              className="max-w-full rounded-xl border bg-white"
              alt="Mã QR check-in của booking"
            />
          ) : (
            <p role="status" className="text-muted-foreground">
              Đang tạo mã QR…
            </p>
          )}
        </div>
      </DialogContent>
    </Dialog>
  );
}
