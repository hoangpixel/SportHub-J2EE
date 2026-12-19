import { ChevronLeft, ChevronRight } from 'lucide-react';
import { Button } from '@/components/ui/button';

export function BookingHistoryPagination({ page, result, disabled, onPageChange, onRefresh }) {
  const totalPages = Math.max(1, result?.totalPages ?? 1);
  const blocked = disabled || !result;
  return (
    <nav aria-label="Phân trang lịch đặt" className="flex flex-wrap items-center gap-2 text-sm">
      <Button
        variant="outline"
        size="sm"
        disabled={blocked || page === 0}
        onClick={() => onPageChange(page - 1)}
      >
        <ChevronLeft size={16} aria-hidden="true" /> Trang trước
      </Button>
      <span className="px-1 text-muted-foreground" aria-live="polite">
        Trang {page + 1}
        {result?.totalPages != null && ' / ' + totalPages}
      </span>
      <Button
        variant="outline"
        size="sm"
        disabled={blocked || (result.last ?? page + 1 >= totalPages)}
        onClick={() => onPageChange(page + 1)}
      >
        Trang sau <ChevronRight size={16} aria-hidden="true" />
      </Button>
      {onRefresh && (
        <Button variant="ghost" size="sm" disabled={disabled} onClick={onRefresh}>
          Cập nhật
        </Button>
      )}
    </nav>
  );
}
