import { useRef, useState } from 'react';
import { Loader2, MoreHorizontal, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu';

export default function SupportConversationActions({ onDelete, disabled, className }) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const pending = useRef(false);

  async function confirm() {
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    setError('');
    try {
      await onDelete();
      setOpen(false);
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không thể xóa cuộc hội thoại. Vui lòng thử lại.');
    } finally {
      pending.current = false;
      setBusy(false);
    }
  }

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger render={
          <Button type="button" size="icon-sm" variant="ghost" aria-label="Tùy chọn hội thoại"
            disabled={disabled || busy} className={className} />
        }>
          <MoreHorizontal aria-hidden="true" />
        </DropdownMenuTrigger>
        <DropdownMenuContent
          align="end"
          className="z-[70] w-52 min-w-[min(13rem,var(--available-width,95vw))] max-w-[var(--available-width,95vw)]"
        >
          <DropdownMenuItem
            variant="destructive"
            className="h-9 items-center gap-2 whitespace-nowrap px-3 hover:bg-destructive/10 dark:hover:bg-destructive/20"
            onClick={() => { setError(''); setOpen(true); }}
          >
            <Trash2 className="size-4 shrink-0" aria-hidden="true" />
            Xóa cuộc hội thoại
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
      <Dialog open={open} onOpenChange={(next) => { if (!pending.current) setOpen(next); }}>
        <DialogContent role="alertdialog" showCloseButton={false} className="z-[70]" overlayClassName="z-[65]">
          <DialogHeader>
            <DialogTitle>Xóa cuộc hội thoại?</DialogTitle>
            <DialogDescription>
              Cuộc hội thoại sẽ được xóa khỏi lịch sử của bạn. Người khác vẫn xem được lịch sử của họ.
              Tin nhắn mới gửi đến có thể hiển thị lại cuộc hội thoại và các tin nhắn trước đó.
            </DialogDescription>
          </DialogHeader>
          {error && <p role="alert" className="text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" disabled={busy} onClick={() => setOpen(false)}>Hủy</Button>
            <Button type="button" variant="destructive" disabled={busy} onClick={confirm}>
              {busy && <Loader2 className="animate-spin" aria-hidden="true" />}
              Xóa cuộc hội thoại
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
