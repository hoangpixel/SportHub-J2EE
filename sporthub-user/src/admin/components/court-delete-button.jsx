import { useOwnerOperations } from '@/components/shared/owner-operations';
import { useRef, useState } from 'react';
import Swal from 'sweetalert2';
import { Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { canManageVenue } from '@/services/authz';
import { deleteCourt, courtError } from '@/services/courtService';
import { showToast } from '@/services/toast';

export default function CourtDeleteButton({
  venue,
  court,
  onDeleted,
  className,
  iconOnly = false,
}) {
  const { allowed } = useOwnerOperations();
  const [deleting, setDeleting] = useState(false);
  const pending = useRef(false);

  const handleDelete = async () => {
    if (!allowed || pending.current) return;
    pending.current = true;
    try {
      const result = await Swal.fire({
        title: 'Xóa sân?',
        text: `Bạn có chắc muốn xóa “${court.name}”? Thao tác không thể hoàn tác. Sân có đơn đặt hoặc lịch sẽ không thể xóa.`,
        icon: 'warning',
        showCancelButton: true,
        confirmButtonText: 'Xóa sân',
        cancelButtonText: 'Hủy',
        customClass: { confirmButton: 'swal2-danger-confirm' },
        focusCancel: true,
      });
      if (!result.isConfirmed) return;
      setDeleting(true);
      await deleteCourt(court.id);
      showToast('Đã xóa sân.', 'success');
      onDeleted();
    } catch (error) {
      showToast(courtError(error), 'error');
    } finally {
      pending.current = false;
      setDeleting(false);
    }
  };

  if (!allowed || !canManageVenue(venue, 'MANAGE_OWN_COURTS')) return null;

  return (
    <Button
      size={iconOnly ? 'icon-sm' : 'sm'}
      variant={iconOnly ? 'ghost' : 'destructive'}
      disabled={deleting}
      onClick={handleDelete}
      className={
        iconOnly ? `venue-icon-button venue-icon-button-danger ${className || ''}` : className
      }
      aria-label={`Xóa sân ${court.name}`}
      title="Xóa sân"
    >
      <Trash2 className="size-3" />
      {!iconOnly && (deleting ? 'Đang xóa...' : 'Xóa')}
    </Button>
  );
}
