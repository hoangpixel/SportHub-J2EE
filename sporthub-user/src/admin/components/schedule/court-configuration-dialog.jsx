import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { CourtConfiguration } from './court-configuration';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import { Link } from 'react-router-dom';

export function CourtConfigurationDialog({ court, onClose, onSaved }) {
  const { allowed, loading, reason } = useOwnerOperations();
  return (
    <Dialog
      open
      onOpenChange={(open) => {
        if (!open) onClose();
      }}
    >
      <DialogContent className="venue-dialog venue-dialog-wide">
        <DialogHeader>
          <DialogTitle>Lịch hoạt động & bảng giá — {court.name}</DialogTitle>
          <DialogDescription>
            Cài đặt giờ mở/đóng cửa và bảng giá từng thứ trong tuần. Lịch và bảng giá được lưu
            riêng.
          </DialogDescription>
        </DialogHeader>
        <div className="venue-dialog-scroll">
          {!allowed && (
            <p role="status" className="mb-4 text-sm text-muted-foreground">
              {loading
                ? 'Đang kiểm tra quyền vận hành…'
                : reason || 'Chưa có kỳ phí đã đối soát còn hiệu lực.'}
              {!loading && (
                <Link to="/admin/contracts" onClick={onClose} className="ml-2 underline">
                  Xem hợp đồng
                </Link>
              )}
            </p>
          )}
          <CourtConfiguration
            key={court.id}
            courtId={court.id}
            onSaved={onSaved}
            readOnly={!allowed}
          />
        </div>
      </DialogContent>
    </Dialog>
  );
}
