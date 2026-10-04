import { useRef, useState } from 'react';
import Swal from 'sweetalert2';
import { Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { getAuthClaims, hasPermission } from '@/services/authz';
import { deleteCourt, courtError } from '@/services/courtService';
import { showToast } from '@/services/toast';

export default function CourtDeleteButton({ venue, court, onDeleted, className }) {
  const [deleting, setDeleting] = useState(false);
  const pending = useRef(false);
  const { username } = getAuthClaims();

  const handleDelete = async () => {
    if (pending.current) return;
    pending.current = true;
    try {
      const result = await Swal.fire({
        title: 'Xóa sân?',
        text: `Bạn có chắc muốn xóa “${court.name}”? Thao tác không thể hoàn tác. Sân có đơn đặt hoặc lịch sẽ không thể xóa.`,
        icon: 'warning',
        showCancelButton: true,
        confirmButtonText: 'Xóa sân',
        cancelButtonText: 'Hủy',
        confirmButtonColor: '#dc2626',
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

  if (!hasPermission('MANAGE_OWN_COURTS') || venue.ownerUsername !== username) return null;

  return <Button size="sm" variant="destructive" disabled={deleting} onClick={handleDelete} className={className}>
    <Trash2 className="size-3 mr-1" />{deleting ? 'Đang xóa...' : 'Xóa'}
  </Button>;
}
