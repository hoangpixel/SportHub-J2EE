import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import SupportCustomerSelect from './support-customer-select';
import { useEffect, useRef, useState } from 'react';
import { createStaffSupportConversation } from '@/services/supportService';
import api from '@/config/axiosClient';
import { hasRole } from '@/services/authz';

const dialogSelectClass =
  'mt-1 h-10 rounded-lg border-input bg-background text-sm font-normal dark:bg-background';

export default function CreateSupportDialog({ onClose, onCreated }) {
  const ref = useRef(null);
  const returnFocus = useRef(document.activeElement);
  const [customer, setCustomer] = useState(null);
  const [venues, setVenues] = useState([]);
  const [venueId, setVenueId] = useState('');
  const [loadingVenues, setLoadingVenues] = useState(false);
  const [topic, setTopic] = useState('Đặt sân'),
    [title, setTitle] = useState(''),
    [text, setText] = useState(''),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false);
  useEffect(() => {
    ref.current.showModal();
    return () => {
      const trigger = returnFocus.current;
      if (trigger?.isConnected && trigger.getClientRects().length && !trigger.disabled)
        trigger.focus({ preventScroll: true });
    };
  }, []);
  useEffect(() => {
    if (!customer?.id || !hasRole(['ROLE_STAFF']) || hasRole(['ROLE_ADMIN', 'ROLE_OWNER'])) return;
    const request = new AbortController();
    setLoadingVenues(true);
    api
      .get(`/staff/support/conversations/customers/${customer.id}/venues`, {
        signal: request.signal,
      })
      .then(({ data }) => {
        if (!request.signal.aborted) setVenues(data);
      })
      .catch(() => {
        if (!request.signal.aborted) setError('Không tải được cơ sở hợp lệ của khách.');
      })
      .finally(() => {
        if (!request.signal.aborted) setLoadingVenues(false);
      });
    return () => request.abort();
  }, [customer?.id]);
  const dismiss = () => {
    if (busy) return;
    ref.current.close();
    onClose();
  };
  const submit = async (e) => {
    e.preventDefault();
    if (busy || loadingVenues) return;
    if (!customer || !text.trim()) {
      setError('Chọn khách hàng và nhập nội dung tin nhắn.');
      return;
    }
    if (venues.length > 1 && !venueId) {
      setError('Chọn cơ sở cho cuộc hội thoại.');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const { data } = await createStaffSupportConversation({
        customerUserId: customer.id,
        ...(venueId ? { venueId: Number(venueId) } : {}),
        subject: title.trim() ? topic + ' · ' + title.trim() : topic,
        initialMessage: text.trim(),
      });
      ref.current.close();
      onCreated(data);
    } catch (e) {
      setError(e.response?.data?.message || 'Không thể tạo hội thoại.');
    } finally {
      setBusy(false);
    }
  };
  return (
    <dialog
      ref={ref}
      onCancel={(e) => {
        e.preventDefault();
        dismiss();
      }}
      aria-labelledby="create-support-title"
      className="m-auto w-[calc(100%-2rem)] max-w-lg max-h-[90vh] overflow-y-auto rounded-2xl border border-border bg-card p-6 text-foreground shadow-xl backdrop:bg-black/50"
    >
      <form onSubmit={submit} className="space-y-4">
        <h2 id="create-support-title" className="text-lg font-bold">
          Tạo cuộc hội thoại mới
        </h2>
        <SupportCustomerSelect
          value={customer}
          onChange={(next) => {
            setVenueId('');
            setVenues([]);
            setLoadingVenues(false);
            setError('');
            setCustomer(next);
          }}
          disabled={busy}
          portalContainer={ref}
        />
        {venues.length > 1 && (
          <label className="block text-sm font-semibold">
            Cơ sở
            <NativeSearchableSelect
              className={dialogSelectClass}
              portalContainer={ref}
              disabled={busy}
              value={venueId}
              onChange={(event) => setVenueId(event.target.value)}
            >
              <option value="">Chọn cơ sở</option>
              {venues.map((venue) => (
                <option key={venue.id} value={venue.id}>
                  {venue.name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
        )}
        <label className="block text-sm font-semibold">
          Chủ đề
          <NativeSearchableSelect
            value={topic}
            onChange={(e) => setTopic(e.target.value)}
            className={dialogSelectClass}
            portalContainer={ref}
            disabled={busy}
          >
            {['Đặt sân', 'Thanh toán', 'Giải đấu', 'Tài khoản', 'Khác'].map((t) => (
              <option key={t}>{t}</option>
            ))}
          </NativeSearchableSelect>
        </label>
        <label className="block text-sm">
          Tiêu đề chi tiết (tùy chọn)
          <input
            value={title}
            maxLength={170}
            onChange={(e) => setTitle(e.target.value)}
            className="mt-1 block w-full rounded-lg border border-input bg-background p-2"
          />
        </label>
        <label className="block text-sm font-semibold">
          Nội dung tin nhắn
          <textarea
            required
            rows={4}
            maxLength={10000}
            value={text}
            onChange={(e) => setText(e.target.value)}
            className="mt-1 block w-full rounded-lg border border-input bg-background p-2"
          />
        </label>
        {error && <SweetNotice>{error}</SweetNotice>}
        <div className="flex justify-end gap-3">
          <button
            type="button"
            disabled={busy}
            onClick={dismiss}
            className="rounded-lg border border-border px-4 py-2 text-sm hover:bg-muted"
          >
            Hủy
          </button>
          <button
            disabled={
              busy || loadingVenues || !customer || !text.trim() || (venues.length > 1 && !venueId)
            }
            className="rounded-lg bg-primary px-4 py-2 text-sm font-bold text-primary-foreground hover:brightness-95 focus-visible:outline-2 disabled:opacity-50"
          >
            {busy ? 'Đang tạo...' : 'Tạo & gửi tin nhắn'}
          </button>
        </div>
      </form>
    </dialog>
  );
}
