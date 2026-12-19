import { Download, RefreshCw, FileClock } from 'lucide-react';
import {
  Dialog,
  DialogContent,
  DialogTitle,
  DialogDescription,
  DialogClose,
} from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { BatchStatus, BatchRowReport } from './BatchPresentation';
import { jobTime, operationName, errorLabel } from './batchLabels';

const terminal = new Set(['COMPLETED', 'FAILED', 'STOPPED', 'ABANDONED', 'UNKNOWN']);
export default function BatchJobDetailDialog({
  open,
  onOpenChange,
  job,
  busy,
  error,
  onDownload,
  onReport,
  returnFocus,
}) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent
        className="z-[70] flex max-h-[85dvh] flex-col gap-0 overflow-hidden p-0 sm:max-w-[700px]"
        overlayClassName="z-[60]"
        finalFocus={() => {
          if (returnFocus?.current?.isConnected) {
            returnFocus.current.focus({ preventScroll: true });
            return false;
          }
          return true;
        }}
      >
        <header className="space-y-3 border-b p-6 pr-12">
          <DialogTitle>Chi tiết tác vụ #{job?.id}</DialogTitle>
          <DialogDescription>Thông tin xử lý và báo cáo đã được máy chủ lưu.</DialogDescription>
        </header>
        {job && (
          <section
            aria-label="Tiến độ tác vụ"
            className="min-h-0 space-y-5 overflow-y-auto p-6 text-sm"
          >
            <div className="flex flex-wrap items-center justify-between gap-3">
              <h3 className="font-semibold">
                Tác vụ #{job.id} · {operationName(job.operation)}
              </h3>
              <BatchStatus status={job.status} />
            </div>
            <p className="flex items-center gap-2 text-xs text-muted-foreground">
              <FileClock className="size-4 shrink-0" />
              {jobTime(job.createdAt)}
            </p>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              {[
                ['Đã xử lý', job.processed],
                ['Thành công', job.success],
                ['Bị từ chối', job.rejected],
                ['Tổng số dòng', job.total],
              ]
                .filter(([, value]) => value != null)
                .map(([label, value]) => (
                  <div key={label} className="rounded-xl border bg-muted/20 p-3">
                    <p className="mb-2 text-xs text-muted-foreground">{label}</p>
                    <strong className="text-xl tabular-nums">{value}</strong>
                  </div>
                ))}
            </div>
            <p role="status">
              {terminal.has(job.status) ? 'Đã xử lý' : 'Đang xử lý'}: {job.processed ?? 0} dòng · Đã
              lưu: {job.success ?? 0}
              {job.rejected != null ? ` · Từ chối: ${job.rejected}` : ''}
              {job.total != null ? ` / Tổng ${job.total}` : ''}
            </p>
            {!terminal.has(job.status) && (
              <p className="flex items-center gap-2 text-xs text-muted-foreground">
                <RefreshCw className="size-3 animate-spin" />
                Đang cập nhật tiến độ từ máy chủ…
              </p>
            )}
            {error && (
              <p
                role="alert"
                className="rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-destructive"
              >
                {error}
              </p>
            )}
            {job.reconciliationRequired && (
              <p role="alert" className="rounded-lg bg-amber-500/10 p-3">
                Tác vụ gián đoạn hoặc không rõ tiến trình. Không restart; đối chiếu các dòng đã
                commit rồi tạo preview mới cho phần còn lại.
              </p>
            )}
            {(job.errors ?? []).map((code) => (
              <p key={code}>{errorLabel(code)}</p>
            ))}
            {job.rows?.length > 0 && (
              <section className="rounded-xl border p-4">
                <h4 className="mb-2 font-semibold">Báo cáo từng dòng ({job.rows.length})</h4>
                <ul>
                  {job.rows.map((row) => (
                    <BatchRowReport key={row.rowNumber} row={row} />
                  ))}
                </ul>
              </section>
            )}
          </section>
        )}
        <footer className="flex shrink-0 flex-wrap justify-end gap-2 border-t bg-muted/20 p-4 sm:px-6">
          {job?.rows?.length > 0 && (
            <Button variant="outline" disabled={busy} onClick={onReport}>
              <Download className="size-4" />
              Tải báo cáo dòng
            </Button>
          )}
          {job?.status === 'COMPLETED' && job.operation === 'EXPORT' && (
            <Button disabled={busy} onClick={onDownload}>
              <Download className="size-4" />
              Tải CSV
            </Button>
          )}
          <DialogClose render={<Button variant="outline" />}>Đóng chi tiết</DialogClose>
        </footer>
      </DialogContent>
    </Dialog>
  );
}
