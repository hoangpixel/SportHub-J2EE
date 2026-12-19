import { useEffect, useRef } from 'react';
import Swal from 'sweetalert2';

export const ConfirmDeleteModal = ({
  isOpen,
  onClose,
  title = 'mục này',
  itemName = '',
  onConfirm,
  isLoading = false,
}) => {
  const callbacks = useRef({ onClose, onConfirm, isLoading });
  callbacks.current = { onClose, onConfirm, isLoading };
  useEffect(() => {
    if (!isOpen) return;
    let cancelled = false;
    Swal.fire({
      target: document.body,
      title: 'Xác nhận xóa ' + title + '?',
      text:
        'Bạn có chắc chắn muốn xóa ' + (itemName || title) + '? Hành động này không thể hoàn tác.',
      icon: 'warning',
      showCancelButton: true,
      confirmButtonText: 'Xóa dữ liệu',
      cancelButtonText: 'Hủy bỏ',
      customClass: { confirmButton: 'swal2-danger-confirm' },
      heightAuto: false,
    }).then((result) => {
      if (cancelled) return;
      callbacks.current.onClose();
      if (result.isConfirmed && !callbacks.current.isLoading) callbacks.current.onConfirm();
    });
    return () => {
      cancelled = true;
    };
  }, [isOpen, title, itemName]);
  return null;
};
