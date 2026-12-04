import { useEffect, useId, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { CalendarDays, Phone } from 'lucide-react';
import { StatusBadge } from '@/components/shared';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogTitle,
} from '@/components/ui/dialog';
import { BookingCard, BookingError } from '@/user/components/booking-ui';
import { apiError, bookingDateToday, money } from '@/services/bookingService';
import { getTimeSlots } from '@/services/courtService';
import { recurringApi, recurringCustomerError } from '@/services/recurringBookingService';
import { RecurringQuote, RecurringSelection, SlotPicker } from './recurring-selection';
import { BookingHistoryPagination } from './booking-history-pagination';

const statuses = {
  REQUESTED: ['Chờ chủ sân phản hồi', 'warning'],
  OFFERED: ['Đã có đề nghị', 'info'],
  PENDING_PAYMENT: ['Chờ thanh toán', 'warning'],
  CONFIRMED: ['Đã xác nhận', 'success'],
  REJECTED: ['Đã từ chối', 'destructive'],
  CANCELLED: ['Đã hủy', 'neutral'],
  EXPIRED: ['Hết hạn', 'neutral'],
  COMPLETED: ['Đã hoàn tất', 'success'],
};
const formatDateTime = (value) =>
  value ? value.slice(0, 10).split('-').reverse().join('/') + ' lúc ' + value.slice(11, 16) : '';

export function RecurringRequests({ owner = false, keyword = '' }) {
  const [page, setPage] = useState(0);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [revision, refresh] = useState(0);
  useEffect(() => {
    let active = true;
    setResult(null);
    setError('');
    recurringApi
      .requests(owner, page, keyword)
      .then((value) => {
        if (active) setResult(value);
      })
      .catch((failure) => {
        if (active)
          setError(
            owner
              ? apiError(failure)
              : recurringCustomerError(
                  failure,
                  'Chưa tải được yêu cầu đặt sân. Vui lòng bấm Cập nhật để thử lại.',
                ),
          );
      });
    return () => {
      active = false;
    };
  }, [owner, page, revision, keyword]);
  return (
    <section className="space-y-3" aria-label="Yêu cầu đặt sân cố định">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="flex items-center gap-2 text-lg font-bold">
          <CalendarDays size={18} /> Yêu cầu đặt sân cố định
        </h2>
        {owner ? (
          <Button variant="outline" size="sm" onClick={() => refresh((value) => value + 1)}>
            Cập nhật
          </Button>
        ) : (
          result && (
            <span className="text-sm text-muted-foreground">{result.totalElements} yêu cầu</span>
          )
        )}
      </div>
      <BookingError message={error} />
      {!result && !error && (
        <p role="status" className="text-sm text-muted-foreground">
          Đang tải yêu cầu…
        </p>
      )}
      {result?.content.length === 0 && (
        <BookingCard>
          <p className="text-sm text-muted-foreground">
            {keyword ? 'Không có yêu cầu phù hợp với từ khóa.' : 'Chưa có yêu cầu đặt sân cố định.'}
          </p>
        </BookingCard>
      )}
      {result?.content.map((request) => (
        <RequestCard
          key={request.id + ':' + request.offerVersion}
          initial={request}
          owner={owner}
        />
      ))}
      {!owner && (
        <BookingHistoryPagination
          page={page}
          result={result}
          onPageChange={setPage}
          onRefresh={() => refresh((value) => value + 1)}
        />
      )}
      {owner && result?.totalPages > 1 && (
        <div className="flex items-center gap-3 text-sm">
          <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Trang trước
          </Button>
          <span>
            {page + 1} / {result.totalPages}
          </span>
          <Button
            variant="outline"
            disabled={page + 1 >= result.totalPages}
            onClick={() => setPage(page + 1)}
          >
            Trang sau
          </Button>
        </div>
      )}
    </section>
  );
}

function RequestCard({ initial, owner }) {
  const navigate = useNavigate();
  const [request, setRequest] = useState(initial);
  const [editor, setEditor] = useState(false);
  const [decision, setDecision] = useState(null);
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [label, tone] = statuses[request.status] ?? [request.status, 'neutral'];
  const open = ['REQUESTED', 'OFFERED'].includes(request.status);
  async function decide() {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const updated =
        decision === 'accept'
          ? await recurringApi.accept(request.id, request.offerVersion)
          : await recurringApi.reject(request.id, owner, { version: request.offerVersion, reason });
      setRequest(updated);
      setDecision(null);
      if (!owner && decision === 'reject')
        setNotice('Bạn đã từ chối đề nghị. Bạn có thể gửi yêu cầu mới nếu muốn đổi lịch.');
      if (updated.status === 'PENDING_PAYMENT')
        navigate('/payment?bookingGroupId=' + updated.bookingGroupId);
    } catch (failure) {
      setError(
        owner
          ? apiError(failure)
          : recurringCustomerError(
              failure,
              'Chưa ghi nhận được phản hồi. Hãy bấm Cập nhật để kiểm tra trạng thái đề nghị.',
            ),
      );
      setDecision(null);
    } finally {
      setBusy(false);
    }
  }
  return (
    <BookingCard>
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h3 className="font-bold">{request.courtName}</h3>
          {request.venueName && (
            <p className="text-sm text-muted-foreground">{request.venueName}</p>
          )}
          <p className="text-sm text-muted-foreground">
            Yêu cầu #{request.id} · {request.requestedSelection.months} tháng
          </p>
        </div>
        <StatusBadge tone={tone}>{label}</StatusBadge>
      </div>
      {owner && (
        <p className="text-sm">
          Khách đặt {request.customer}{" · "}
          <a
            className="inline-flex items-center gap-1 font-semibold text-primary"
            href={'tel:' + request.contact.replace(/[^+0-9]/g, '')}
          >
            <Phone size={14} /> {request.contact}
          </a>
        </p>
      )}
      {request.note && (
        <p className="whitespace-pre-wrap break-words text-sm">
          Ghi chú của khách · {request.note}
        </p>
      )}
      {request.rejectionReason && (
        <p className="whitespace-pre-wrap break-words text-sm">
          Lý do từ chối · {request.rejectionReason}
        </p>
      )}
      {!owner && request.status === 'REQUESTED' && (
        <p className="text-sm text-muted-foreground">
          Bạn sẽ thấy đề nghị ở đây khi chủ sân phản hồi. Lịch này chưa được giữ chỗ.
        </p>
      )}
      {!owner && request.status === 'EXPIRED' && (
        <p className="text-sm text-muted-foreground">
          Thời hạn phản hồi đã qua. Bạn có thể gửi yêu cầu mới hoặc liên hệ chủ sân.
        </p>
      )}
      {open && (
        <p className="text-sm text-muted-foreground">
          {request.status === 'OFFERED' ? 'Đề nghị' : 'Yêu cầu'}{" có hiệu lực đến "}
          {formatDateTime(request.expiresAt)} (giờ Việt Nam).
        </p>
      )}
      <details open={!owner && request.status === 'OFFERED'} className="space-y-3">
        <summary className="cursor-pointer text-sm font-semibold">
          {request.offeredQuote
            ? 'Xem đề nghị #' + request.offerVersion
            : 'Xem lịch và giá dự kiến'}
        </summary>
        <RecurringQuote
          quote={request.offeredQuote ?? request.requestedQuote}
          months={request.requestedSelection.months}
          label={request.offeredQuote ? 'Tổng tiền theo đề nghị' : 'Tổng tham khảo'}
        />
        {request.offerNote && (
          <p className="whitespace-pre-wrap break-words text-sm">
            Thỏa thuận · {request.offerNote}
          </p>
        )}
        {owner && request.offeredQuote && (
          <details className="space-y-2">
            <summary className="cursor-pointer text-sm font-semibold">Xem nhu cầu ban đầu</summary>
            <RecurringQuote
              quote={request.requestedQuote}
              months={request.requestedSelection.months}
            />
          </details>
        )}
      </details>
      <BookingError message={error} />
      {notice && (
        <p role="status" className="rounded-xl border bg-muted/40 p-3 text-sm">
          {notice}
        </p>
      )}
      {owner && open && (
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => setEditor(true)}>
            {request.offeredQuote ? 'Cập nhật đề nghị' : 'Soạn đề nghị'}
          </Button>
          <Button
            variant="outline"
            onClick={() => {
              setReason('');
              setDecision('reject');
            }}
          >
            Từ chối yêu cầu
          </Button>
        </div>
      )}
      {!owner && request.status === 'OFFERED' && (
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => setDecision('accept')}>Đồng ý đề nghị</Button>
          <Button
            variant="outline"
            onClick={() => {
              setReason('');
              setDecision('reject');
            }}
          >
            Từ chối đề nghị
          </Button>
        </div>
      )}
      {!owner && request.status === 'PENDING_PAYMENT' && (
        <Link
          className="text-sm font-semibold text-primary"
          to={'/payment?bookingGroupId=' + request.bookingGroupId}
        >
          Thanh toán nhóm
        </Link>
      )}
      {decision && (
        <Dialog
          open
          onOpenChange={(value) => {
            if (!value && !busy) setDecision(null);
          }}
        >
          <DialogContent>
            <DialogTitle>
              {decision === 'accept' ? 'Đồng ý lịch và giá của chủ sân?' : 'Xác nhận từ chối?'}
            </DialogTitle>
            <DialogDescription>
              {decision === 'accept'
                ? 'Nếu lịch vẫn còn, SportHub sẽ giữ các buổi trong thời gian thanh toán. Lịch được xác nhận sau khi thanh toán thành công.'
                : 'Yêu cầu này sẽ kết thúc sau khi bạn từ chối.'}
            </DialogDescription>
            {decision === 'reject' && (
              <label className="space-y-1 text-sm">
                Lý do{owner ? ' từ chối' : ' (không bắt buộc)'}
                <Textarea
                  value={reason}
                  maxLength={1000}
                  disabled={busy}
                  onChange={(e) => setReason(e.target.value)}
                />
              </label>
            )}
            <DialogFooter>
              <Button variant="outline" disabled={busy} onClick={() => setDecision(null)}>
                Quay lại
              </Button>
              <Button
                onClick={decide}
                disabled={busy || (owner && decision === 'reject' && !reason.trim())}
              >
                {busy
                  ? 'Đang xử lý…'
                  : decision === 'accept'
                    ? 'Đồng ý và đến thanh toán'
                    : 'Xác nhận từ chối'}
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      )}
      {editor && (
        <OfferEditor
          request={request}
          close={() => setEditor(false)}
          saved={(value) => {
            setRequest(value);
            setEditor(false);
          }}
        />
      )}
    </BookingCard>
  );
}

function OfferEditor({ request, close, saved }) {
  const footerHintId = useId();
  const [selection, setSelection] = useState(
    request.offeredSelection ?? request.requestedSelection,
  );
  const [discount, setDiscount] = useState(
    request.offeredQuote?.discountPercent ?? request.suggestedDiscount,
  );
  const [expires, setExpires] = useState(
    request.status === 'OFFERED' ? request.expiresAt.slice(0, 16) : '',
  );
  const [note, setNote] = useState(request.offerNote ?? '');
  const [quote, setQuote] = useState(request.offeredQuote);
  const [slots, setSlots] = useState(null);
  const [editedDate, setEditedDate] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [sendError, setSendError] = useState('');
  useEffect(() => {
    const request = new AbortController();
    getTimeSlots(request.signal)
      .then(({ data }) => {
        if (!request.signal.aborted)
          setSlots(
            data
              .filter((slot) => slot.status == null || slot.status === 'ACTIVE')
              .sort((a, b) => a.startTime.localeCompare(b.startTime)),
          );
      })
      .catch((failure) => {
        if (!request.signal.aborted) setError(apiError(failure));
      });
    return () => request.abort();
  }, []);
  const terms = { selection, discountPercent: Number(discount) };
  const firstSession = quote?.sessions[0];
  const latestExpiry = firstSession?.start
    ? firstSession.date + 'T' + firstSession.start.slice(0, 5)
    : '';
  const expiresAtMs = Date.parse(expires + '+07:00');
  const expiryError = !expires
    ? 'Chọn thời hạn hiệu lực để gửi đề nghị.'
    : !(expiresAtMs > Date.now())
      ? 'Thời hạn hiệu lực phải sau thời điểm hiện tại.'
      : latestExpiry && expiresAtMs > Date.parse(latestExpiry + '+07:00')
        ? 'Thời hạn hiệu lực phải trước hoặc bằng giờ bắt đầu buổi đầu.'
        : '';
  const conflicts = quote?.sessions.filter((session) => session.conflict).length ?? 0;
  const blockedReason = !quote
    ? 'Bấm Kiểm tra lịch và giá trước khi gửi.'
    : conflicts
      ? `Có ${conflicts} buổi cần chỉnh giờ hoặc bỏ khỏi lịch. Sau đó, hãy kiểm tra lại lịch và giá.`
      : !quote.meetsMinimum
        ? `Cần ít nhất ${quote.minSessions / selection.months} buổi mỗi tháng.`
        : !quote.canConfirm
          ? `Đề nghị cần ít nhất 2 buổi và tổng tiền từ ${money(1000)} đến ${money(2147483647)}.`
          : expiryError;
  function update(next) {
    setSelection(next);
    setQuote(null);
    setSendError('');
  }
  async function action(send) {
    if (busy || (send && blockedReason)) return;
    setBusy(true);
    setError('');
    setSendError('');
    try {
      if (send)
        saved(
          await recurringApi.offer(request.id, {
            terms,
            expiresAt: expires,
            note,
            revision: quote.revision,
            version: request.offerVersion,
          }),
        );
      else setQuote(await recurringApi.previewOffer(request.id, terms));
    } catch (failure) {
      if (send) setSendError(apiError(failure));
      else setError(apiError(failure));
    } finally {
      setBusy(false);
    }
  }
  const omitted = selection.excludedDates ?? [];
  const replacements = selection.replacements ?? {};
  function omit(date) {
    const next = { ...replacements };
    delete next[date];
    update({ ...selection, excludedDates: [...omitted, date], replacements: next });
  }
  return (
    <Dialog
      open
      onOpenChange={(value) => {
        if (!value && !busy) close();
      }}
    >
      <DialogContent className="max-h-[90dvh] overflow-y-auto sm:max-w-3xl">
        <DialogTitle>Đề nghị đặt sân · {request.courtName}</DialogTitle>
        <DialogDescription>
          Điều chỉnh lịch và ưu đãi, sau đó kiểm tra giá trước khi gửi cho {request.customer}.
        </DialogDescription>
        <BookingError message={error} />
        {!slots && !error && <p role="status">Đang tải khung giờ…</p>}
        <RecurringSelection
          selection={selection}
          onChange={update}
          slots={slots ?? []}
          fixedPackage
          disabled={busy}
        />
        {omitted.length > 0 && (
          <div className="flex flex-wrap gap-2 text-sm">
            {omitted.map((date) => (
              <Button
                key={date}
                variant="outline"
                size="sm"
                disabled={busy}
                onClick={() =>
                  update({ ...selection, excludedDates: omitted.filter((item) => item !== date) })
                }
              >
                Thêm lại {date}
              </Button>
            ))}
          </div>
        )}
        <div className="grid gap-3 sm:grid-cols-2">
          <label className="space-y-1 text-sm font-medium">
            {"Ưu đãi (%) "}
            <Input
              type="number"
              min={0}
              max={99}
              step={1}
              value={discount}
              disabled={busy}
              onChange={(e) => {
                setDiscount(e.target.value);
                setQuote(null);
                setSendError('');
              }}
            />
          </label>
        </div>
        <Button
          variant="outline"
          disabled={
            busy ||
            !selection.timeSlotIds.length ||
            !selection.weekdays.length ||
            !selection.startDate ||
            !Number.isInteger(Number(discount)) ||
            Number(discount) < 0 ||
            Number(discount) > 99
          }
          onClick={() => action(false)}
        >
          Kiểm tra lịch và giá
        </Button>
        <RecurringQuote
          quote={quote}
          label="Tổng tiền theo đề nghị"
          months={selection.months}
          sessionActions={(session) => (
            <div className="flex flex-wrap gap-2">
              <Button
                variant="outline"
                size="sm"
                disabled={busy}
                onClick={() => setEditedDate(session.date)}
              >
                Đổi giờ
              </Button>
              <Button variant="ghost" size="sm" disabled={busy} onClick={() => omit(session.date)}>
                Bỏ buổi
              </Button>
            </div>
          )}
        />
        {editedDate && (
          <div className="space-y-2 rounded-lg border p-3">
            <SlotPicker
              label={'Giờ thay thế · ' + editedDate}
              slots={slots ?? []}
              disabled={busy}
              selected={replacements[editedDate] ?? selection.timeSlotIds}
              change={(ids) => {
                const next = { ...replacements };
                if (ids.length) next[editedDate] = ids;
                else delete next[editedDate];
                update({ ...selection, replacements: next });
              }}
            />
            <Button size="sm" variant="outline" onClick={() => setEditedDate('')}>
              Xong
            </Button>
          </div>
        )}
        <label className="space-y-1 text-sm font-medium">
          {"Ghi chú thỏa thuận "}
          <Textarea
            value={note}
            maxLength={1000}
            disabled={busy}
            onChange={(e) => setNote(e.target.value)}
          />
        </label>
        <DialogFooter className="flex-col sm:flex-col">
          <BookingError message={sendError} />
          <p
            id={footerHintId}
            role="status"
            className={blockedReason ? 'text-sm text-warning-ink' : 'text-sm text-muted-foreground'}
          >
            {blockedReason ||
              (latestExpiry ? 'Thời hạn chậm nhất: ' + formatDateTime(latestExpiry) + '.' : '')}
            {quote?.canConfirm &&
              expiryError &&
              latestExpiry &&
              ' Chậm nhất ' + formatDateTime(latestExpiry) + '.'}
          </p>
          <div className="flex flex-wrap items-end justify-between gap-2">
            <label className="grid max-w-full gap-1 text-sm font-medium">
              Hiệu lực đến (giờ Việt Nam)
              <Input
                type="datetime-local"
                min={bookingDateToday() + 'T00:00'}
                max={latestExpiry || undefined}
                value={expires}
                disabled={busy}
                aria-describedby={footerHintId}
                aria-invalid={Boolean(expires && expiryError)}
                onChange={(e) => {
                  setExpires(e.target.value);
                  setSendError('');
                }}
              />
            </label>
            <div className="ml-auto flex flex-wrap justify-end gap-2">
              <Button variant="outline" disabled={busy} onClick={close}>
                Đóng
              </Button>
              <Button
                disabled={busy || Boolean(blockedReason)}
                aria-describedby={footerHintId}
                onClick={() => action(true)}
              >
                Gửi đề nghị
              </Button>
            </div>
          </div>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
