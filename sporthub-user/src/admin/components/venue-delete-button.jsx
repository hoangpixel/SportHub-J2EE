import { useOwnerOperations } from '@/components/shared/owner-operations';
import { useRef, useState } from 'react';
import Swal from 'sweetalert2';
import { Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { canManageVenue } from '@/services/authz';
import { deleteVenue, venueError } from '@/services/venueService';
import { showToast } from '@/services/toast';

export default function VenueDeleteButton({ venue, onDeleted, className, iconOnly = false }) {
  const { allowed } = useOwnerOperations();
  const [deleting, setDeleting] = useState(false);
  const pending = useRef(false);

  const handleDelete = async () => {
    if (!allowed || pending.current) return;
    pending.current = true;
    try {
      const result = await Swal.fire({
        title: 'Xóa cơ sở?',
        text: `Bạn có chắc muốn xóa “${venue.name}”? Thao tác không thể hoàn tác. Cơ sở còn sân hoặc giải đấu sẽ không được xóa.`,
        icon: 'warning',
        showCancelButton: true,
        confirmButtonText: 'Xóa cơ sở',
        cancelButtonText: 'Hủy',
        customClass: { confirmButton: 'swal2-danger-confirm' },
        focusCancel: true,
      });
      if (!result.isConfirmed) return;
      setDeleting(true);
      await deleteVenue(venue.id);
      showToast('Đã xóa cơ sở.', 'success');
      onDeleted();
    } catch (error) {
      showToast(venueError(error), 'error');
    } finally {
      pending.current = false;
      setDeleting(false);
    }
  };

  if (!allowed || !canManageVenue(venue, 'DELETE_OWN_VENUE')) return null;

  return (
    <Button
      size={iconOnly ? 'icon-sm' : 'sm'}
      variant={iconOnly ? 'ghost' : 'destructive'}
      disabled={deleting}
      onClick={handleDelete}
      className={
        iconOnly ? `venue-icon-button venue-icon-button-danger ${className || ''}` : className
      }
      aria-label={`Xóa cơ sở ${venue.name}`}
      title="Xóa cơ sở"
    >
      <Trash2 className="size-4" />
      {!iconOnly && (deleting ? 'Đang xóa...' : 'Xóa')}
    </Button>
  );
}
