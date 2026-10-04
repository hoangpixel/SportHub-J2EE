import { useRef, useState } from 'react';
import Swal from 'sweetalert2';
import { Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { getAuthClaims, hasPermission } from '@/services/authz';
import { deleteVenue, venueError } from '@/services/venueService';
import { showToast } from '@/services/toast';

export default function VenueDeleteButton({ venue, onDeleted, className }) {
  const [deleting, setDeleting] = useState(false);
  const pending = useRef(false);
  const { username } = getAuthClaims();

  const handleDelete = async () => {
    if (pending.current) return;
    pending.current = true;
    try {
      const result = await Swal.fire({
        title: 'Xóa cơ sở?',
        text: `Bạn có chắc muốn xóa “${venue.name}”? Thao tác không thể hoàn tác. Cơ sở còn sân hoặc giải đấu sẽ không được xóa.`,
        icon: 'warning',
        showCancelButton: true,
        confirmButtonText: 'Xóa cơ sở',
        cancelButtonText: 'Hủy',
        confirmButtonColor: '#dc2626',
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

  if (!hasPermission('DELETE_OWN_VENUE') || venue.ownerUsername !== username) return null;

  return <Button size="sm" variant="destructive" disabled={deleting} onClick={handleDelete} className={className}>
    <Trash2 className="size-4 mr-1" />{deleting ? 'Đang xóa...' : 'Xóa'}
  </Button>;
}
