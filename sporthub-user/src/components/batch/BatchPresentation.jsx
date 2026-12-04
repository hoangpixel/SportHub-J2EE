import {
  CheckCircle2,
  AlertCircle,
  XCircle,
  Clock3,
  List,
  Upload,
  Download,
  Eye,
  FileClock,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip';
import { jobStatus, operationName, jobTime, errorLabel } from './batchLabels';

export function BatchValue({ children }) {
  const text = String(children ?? '—');
  return (
    <TooltipProvider>
      <Tooltip>
        <TooltipTrigger
          render={
            <span
              tabIndex={0}
              className="block max-w-full truncate rounded outline-none focus-visible:ring-2 focus-visible:ring-ring"
            />
          }
        >
          {text}
        </TooltipTrigger>
        <TooltipContent className="max-w-xs whitespace-normal break-all">{text}</TooltipContent>
      </Tooltip>
    </TooltipProvider>
  );
}
export function BatchSummary({ total, valid, invalid }) {
  return (
    <div className="grid grid-cols-3 gap-2 sm:gap-3">
      {[
        [List, 'Tổng số dòng', total, 'text-foreground'],
        [CheckCircle2, 'Hợp lệ', valid, 'text-emerald-700 dark:text-emerald-400'],
        [AlertCircle, 'Không hợp lệ', invalid, 'text-amber-700 dark:text-amber-400'],
      ].map(([Icon, label, count, color]) => (
        <div key={label} className="rounded-xl border bg-background p-3 sm:p-4">
          <div className={`mb-2 flex flex-wrap items-center gap-2 text-xs ${color}`}>
            <Icon className="size-4" />
            {label}
          </div>
          <strong className="text-xl tabular-nums">{count}</strong>
        </div>
      ))}
    </div>
  );
}
export function BatchStatus({ status }) {
  return (
    <span
      className={`inline-flex rounded-full px-2.5 py-1 text-xs font-medium ${status === 'COMPLETED' ? 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-400' : status === 'FAILED' || status === 'UNKNOWN' ? 'bg-amber-500/10 text-amber-700 dark:text-amber-400' : 'bg-primary/10 text-primary'}`}
    >
      {jobStatus[status] ?? status}
    </span>
  );
}
export function BatchHistoryRow({ job, onDetail, disabled }) {
  const Icon = job.operation === 'EXPORT' ? Download : Upload;
  return (
    <article className="flex flex-wrap items-center gap-3 rounded-xl border bg-background p-4">
      <div className="rounded-lg bg-primary/10 p-2 text-primary">
        <Icon className="size-5" />
      </div>
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-2">
          <h4 className="font-semibold">
            {operationName(job.operation)} <span className="text-muted-foreground">#{job.id}</span>
          </h4>
          <BatchStatus status={job.status} />
        </div>
        <p className="mt-1 flex items-center gap-1 text-xs text-muted-foreground">
          <FileClock className="size-3 shrink-0" />
          {jobTime(job.createdAt)}
        </p>
        <p className="mt-2 text-xs">
          {job.success != null && `${job.success} thành công`}
          {job.rejected != null && ` · ${job.rejected} bị từ chối`}
        </p>
      </div>
      <Button
        variant="ghost"
        size="sm"
        disabled={disabled}
        onClick={onDetail}
        aria-label={`Chi tiết tác vụ ${job.id}`}
      >
        <Eye className="size-4" />
        Chi tiết
      </Button>
    </article>
  );
}
export function BatchRowReport({ row }) {
  const styles = {
    SUCCESS: [CheckCircle2, 'text-emerald-700 dark:text-emerald-400'],
    REJECTED: [AlertCircle, 'text-amber-700 dark:text-amber-400'],
    FAILED: [XCircle, 'text-red-700 dark:text-red-400'],
    UNRESOLVED: [Clock3, 'text-sky-700 dark:text-sky-400'],
  };
  const [Icon, color] = styles[row.outcome] ?? [AlertCircle, 'text-muted-foreground'];
  return (
    <li
      className="flex flex-col gap-2 border-b py-3 last:border-0 sm:flex-row sm:justify-between"
      data-outcome={row.outcome}
    >
      <span className="shrink-0 font-medium">Dòng {row.rowNumber}</span>
      <div className="min-w-0 space-y-1 sm:max-w-[78%] sm:text-right">
        <span className={`inline-flex items-center gap-1.5 font-medium ${color}`}>
          <Icon aria-hidden="true" className="size-4 shrink-0" />
          {errorLabel(row.outcome)}
        </span>
        <p className="whitespace-normal break-words [overflow-wrap:anywhere] text-muted-foreground">
          {errorLabel(row.code)}
        </p>
      </div>
    </li>
  );
}
