import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { CourtConfiguration } from './court-configuration';

export function CourtConfigurationDialog({ court, onClose, onSaved }) {
  return <Dialog open onOpenChange={(open) => { if (!open) onClose(); }}>
    <DialogContent className="venue-dialog venue-dialog-wide">
      <DialogHeader><DialogTitle>Lịch hoạt động & bảng giá — {court.name}</DialogTitle><DialogDescription>Cài đặt giờ mở/đóng cửa và bảng giá từng thứ trong tuần. Lịch và bảng giá được lưu riêng.</DialogDescription></DialogHeader>
      <div className="venue-dialog-scroll"><CourtConfiguration key={court.id} courtId={court.id} onSaved={onSaved} /></div>
    </DialogContent>
  </Dialog>;
}
