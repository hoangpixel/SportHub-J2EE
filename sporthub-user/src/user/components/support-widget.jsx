import { formatVietnamTimestamp, parseUtcTimestamp } from '@/services/vietnam-time';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import SupportHistorySelect from './support-history-select';
import SupportConversationActions from '@/components/shared/support-conversation-actions';
import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { X, Send } from 'lucide-react';
import {
  getMySupportConversations,
  createSupportConversation,
  getSupportMessages,
  sendSupportMessage,
  getSupportConversation,
  getSupportEvents,
  deleteSupportConversation,
} from '@/services/supportService';
import { createSupportSocket, subscribeSupportInbox } from '@/services/supportSocket';
const labels = { OPEN: 'Đang hỗ trợ', RESOLVED: 'Đã xử lý', CLOSED: 'Đã đóng' };
const time = (v) => (formatVietnamTimestamp(v, 'dateTimeSeconds', ''));
export default function SupportWidget({ onClose, username }) {
  const [items, setItems] = useState([]),
    [selected, setSelected] = useState(null),
    [messages, setMessages] = useState([]),
    [events, setEvents] = useState([]);
  const [newMode, setNewMode] = useState(false),
    [subject, setSubject] = useState('Đặt sân'),
    [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [historyPage, setHistoryPage] = useState(0),
    [historyMore, setHistoryMore] = useState(false);
  const [messagePage, setMessagePage] = useState(0),
    [messageMore, setMessageMore] = useState(false),
    [eventPage, setEventPage] = useState(0),
    [eventMore, setEventMore] = useState(false);
  const idRef = useRef(null),
    newRef = useRef(false),
    mounted = useRef(true),
    sending = useRef(false);
  const detailRequestRef = useRef(0),
    listRequestRef = useRef(0),
    eventRequestRef = useRef(0);
  const [listLoading, setListLoading] = useState(true),
    [detailLoading, setDetailLoading] = useState(false);
  const [readErrors, setReadErrors] = useState({});
  const [deleteNotice, setDeleteNotice] = useState('');
  const listLoaded = useRef(false),
    detailLoaded = useRef(null);
  const paneRef = useRef(null),
    headingRef = useRef(null),
    composerRef = useRef(null);
  const returnFocus = useRef(document.activeElement);
  const followBottom = useRef(true),
    prependHeight = useRef(null);
  const readError = (key, value) => setReadErrors((old) => ({ ...old, [key]: value }));
  useEffect(() => {
    headingRef.current?.focus({ preventScroll: true });
    return () => {
      const target = returnFocus.current;
      if (target?.isConnected && target.getClientRects().length)
        target.focus({ preventScroll: true });
    };
  }, []);
  const merge = (old, add) =>
    [...new Map([...old, ...add].map((x) => [x.id, x])).values()].sort((a, b) => a.id - b.id);
  const loadDetails = async (id, older = false) => {
    if (!id) return;
    const request = ++detailRequestRef.current;
    const eventRequest = ++eventRequestRef.current;
    const page = older ? messagePage + 1 : 0;
    const viewport =
      older && paneRef.current
        ? { height: paneRef.current.scrollHeight, top: paneRef.current.scrollTop }
        : null;
    if (detailLoaded.current !== id || older) setDetailLoading(true);
    const [detail, msg, ev] = await Promise.allSettled([
      getSupportConversation(id),
      getSupportMessages(id, page, 30),
      getSupportEvents(id, 0, 30),
    ]);
    if (!mounted.current || idRef.current !== id || request !== detailRequestRef.current) return;
    if (detail.status === 'fulfilled') {
      setSelected(detail.value.data);
      readError('detail', '');
    } else readError('detail', 'Không thể tải hội thoại.');
    if (msg.status === 'fulfilled') {
      if (older) prependHeight.current = viewport;
      setMessages((prev) => merge(prev, msg.value.data.content || []));
      if (older) setMessagePage(page);
      if (older || messagePage === 0) setMessageMore(!msg.value.data.last);
      detailLoaded.current = id;
      readError('messages', '');
    } else readError('messages', 'Không thể tải tin nhắn.');
    if (eventRequest === eventRequestRef.current) {
      if (ev.status === 'fulfilled') {
        setEvents((prev) => merge(prev, ev.value.data.content || []));
        if (eventPage === 0) setEventMore(!ev.value.data.last);
        readError('events', '');
      } else readError('events', 'Không thể tải lịch sử xử lý. Tin nhắn vẫn có thể xem.');
    }
    setDetailLoading(false);
  };
  const loadList = async (page = 0, refreshing = false) => {
    const request = ++listRequestRef.current;
    if (!listLoaded.current) setListLoading(true);
    try {
      const list = [];
      let last = false;
      let loaded = page;
      for (let index = page; index <= (refreshing ? historyPage : page); index++) {
        const { data } = await getMySupportConversations(index, 20);
        if (!mounted.current || request !== listRequestRef.current) return;
        list.push(...(data.content || []));
        loaded = index;
        last = data.last;
        if (last) break;
      }
      setItems((prev) =>
        merge(page === 0 ? [] : prev, list).sort(
          (a, b) => parseUtcTimestamp(b.lastMessageAt) - parseUtcTimestamp(a.lastMessageAt),
        ),
      );
      listLoaded.current = true;
      readError('list', '');
      setHistoryPage(loaded);
      setHistoryMore(!last);
      if (refreshing && last && idRef.current && !list.some((item) => item.id === idRef.current)) {
        startNew();
        newRef.current = false;
      }
      if (!idRef.current && !newRef.current) {
        const c = list[0];
        if (c) select(c);
        else {
          newRef.current = true;
          setNewMode(true);
        }
      }
    } catch {
      if (mounted.current && request === listRequestRef.current)
        readError('list', 'Không thể tải danh sách hội thoại.');
    } finally {
      if (mounted.current && request === listRequestRef.current) setListLoading(false);
    }
  };
  const select = (c) => {
    ++detailRequestRef.current;
    ++eventRequestRef.current;
    detailLoaded.current = null;
    followBottom.current = true;
    prependHeight.current = null;
    setDetailLoading(true);
    setReadErrors((old) => ({ list: old.list }));
    idRef.current = c.id;
    newRef.current = false;
    setSelected(c);
    setNewMode(false);
    setMessages([]);
    setEvents([]);
    setDraft('');
    setMessagePage(0);
    setEventPage(0);
  };
  const startNew = () => {
    idRef.current = null;
    newRef.current = true;
    ++detailRequestRef.current;
    ++eventRequestRef.current;
    detailLoaded.current = null;
    setDetailLoading(false);
    setReadErrors((old) => ({ list: old.list }));
    setNewMode(true);
    setSelected(null);
    setMessages([]);
    setEvents([]);
    setDraft('');
  };
  const deleteCurrent = async (id) => {
    await deleteSupportConversation(id);
    if (!mounted.current) return;
    if (idRef.current === id) {
      startNew();
      newRef.current = false;
    }
    setItems((previous) => previous.filter((item) => item.id !== id));
    setDeleteNotice('Đã xóa cuộc hội thoại khỏi lịch sử của bạn.');
    await loadList();
  };
  const refresh = async () => {
    await Promise.all([loadList(0, true), loadDetails(idRef.current)]);
  };
  const refreshRef = useRef(refresh);
  refreshRef.current = refresh;
  useEffect(() => {
    mounted.current = true;
    const reload = () =>
      refreshRef.current().catch((e) => {
        if (mounted.current) setError(e.response?.data?.message || 'Không thể tải hỗ trợ.');
      });
    reload();
    const token = localStorage.getItem('accessToken');
    const client = createSupportSocket(token, () => {
      subscribeSupportInbox(client, reload);
      reload();
    });
    client.activate();
    const interval = setInterval(reload, 15000);
    window.addEventListener('focus', reload);
    return () => {
      mounted.current = false;
      clearInterval(interval);
      window.removeEventListener('focus', reload);
      client.deactivate();
    };
  }, []);
  useEffect(() => {
    if (selected?.id)
      loadDetails(selected.id).catch((e) =>
        setError(e.response?.data?.message || 'Không thể tải hội thoại.'),
      );
  }, [selected?.id]);
  const send = async (e) => {
    e.preventDefault();
    if (
      !draft.trim() ||
      sending.current ||
      (!newMode &&
        (!selected ||
          detailLoaded.current !== selected.id ||
          readErrors.detail ||
          selected.status === 'CLOSED'))
    )
      return;
    sending.current = true;
    setBusy(true);
    setError('');
    try {
      if (newMode) {
        const { data } = await createSupportConversation(subject, draft.trim());
        if (!mounted.current) return;
        select(data);
        await loadList();
        await loadDetails(data.id);
        if (mounted.current && idRef.current === data.id)
          composerRef.current?.focus({ preventScroll: true });
      } else {
        const id = idRef.current;
        const { data } = await sendSupportMessage(id, draft.trim());
        if (!mounted.current) return;
        if (idRef.current === id) {
          followBottom.current = true;
          setMessages((prev) => merge(prev, [data]));
          setDraft('');
        }
        await refresh();
        if (mounted.current && idRef.current === id)
          composerRef.current?.focus({ preventScroll: true });
      }
    } catch (e) {
      if (!mounted.current) return;
      setError(e.response?.data?.message || 'Không thể gửi tin nhắn.');
      composerRef.current?.focus({ preventScroll: true });
      await refresh().catch(() => {});
    } finally {
      sending.current = false;
      if (mounted.current) setBusy(false);
    }
  };
  const olderEvents = async () => {
    const id = idRef.current;
    const request = ++eventRequestRef.current;
    const viewport = paneRef.current
      ? { height: paneRef.current.scrollHeight, top: paneRef.current.scrollTop }
      : null;
    try {
      const page = eventPage + 1;
      const { data } = await getSupportEvents(id, page, 30);
      if (mounted.current && id === idRef.current && request === eventRequestRef.current) {
        prependHeight.current = viewport;
        readError('events', '');
        setEvents((prev) => merge(prev, data.content));
        setEventPage(page);
        setEventMore(!data.last);
      }
    } catch {
      if (mounted.current && id === idRef.current && request === eventRequestRef.current)
        readError('events', 'Không thể tải lịch sử xử lý.');
    }
  };
  const timeline = [
    ...messages.map((m) => ({ ...m, kind: 'message', at: m.sentAt })),
    ...events.map((e) => ({ ...e, kind: 'event', at: e.createdAt })),
  ].sort((a, b) => parseUtcTimestamp(a.at) - parseUtcTimestamp(b.at) || a.id - b.id);
  const timelineVersion = JSON.stringify(timeline.map((m) => [m.kind, m.id, m.content, m.note]));
  useLayoutEffect(() => {
    const pane = paneRef.current;
    if (!pane) return;
    if (prependHeight.current !== null) {
      pane.scrollTop = prependHeight.current.top + pane.scrollHeight - prependHeight.current.height;
      prependHeight.current = null;
    } else if (followBottom.current) pane.scrollTop = pane.scrollHeight;
  }, [timelineVersion, detailLoading, messagePage, eventPage]);
  return (
    <section
      aria-label="SportHub Support"
      onKeyDown={(e) => {
        if (
          e.key === 'Escape' &&
          !e.defaultPrevented &&
          !e.target.closest('[role="combobox"], [role="listbox"], [role="menu"], [role="alertdialog"]') &&
          !document.querySelector('[role="listbox"]')
        ) {
          e.preventDefault();
          onClose();
        }
      }}
      className="fixed bottom-20 right-3 z-50 flex h-[min(620px,80vh)] w-[calc(100vw-24px)] max-w-96 flex-col overflow-hidden rounded-2xl border border-border bg-card shadow-2xl sm:right-6"
    >
      <header className="flex items-center justify-between bg-primary p-3 text-primary-foreground">
        <div>
          <h4 ref={headingRef} tabIndex={-1} className="text-sm font-bold focus-visible:outline-2">
            SportHub Support
          </h4>
          <span className="text-xs">
            {newMode ? 'Yêu cầu mới' : labels[selected?.status] || 'Hỗ trợ khách hàng'}
          </span>
        </div>
        <div className="flex items-center gap-2">
          {selected && !newMode && <SupportConversationActions key={selected.id} disabled={busy}
            className="hover:bg-primary-foreground/15 hover:text-primary-foreground"
            onDelete={() => deleteCurrent(selected.id)} />}
          <button onClick={onClose} aria-label="Đóng chat">
            <X className="size-4" />
          </button>
        </div>
      </header>
      <div className="border-b border-border p-3 space-y-2">
        <div className="flex justify-between">
          <label htmlFor="support-history" className="text-xs font-bold">
            Lịch sử hội thoại
          </label>
          <button
            disabled={busy || listLoading || !listLoaded.current}
            onClick={startNew}
            className="rounded-lg bg-primary px-3 py-1 text-xs font-bold text-primary-foreground"
          >
            + Mới
          </button>
        </div>
        <SupportHistorySelect
          items={items}
          value={newMode ? null : selected}
          newMode={newMode}
          disabled={busy || listLoading}
          onChange={(c) => {
            if (c.id !== selected?.id || newMode) select(c);
          }}
          onLoadMore={() => loadList(historyPage + 1)}
          hasMore={historyMore}
        />
        {newMode && (
          <label className="block text-xs">
            Chủ đề
            <NativeSearchableSelect
              value={subject}
              onChange={(e) => setSubject(e.target.value)}
              className="mt-1 w-full rounded-lg border border-input bg-background p-2"
            >
              {['Đặt sân', 'Thanh toán', 'Giải đấu', 'Tài khoản', 'Khác'].map((s) => (
                <option key={s}>{s}</option>
              ))}
            </NativeSearchableSelect>
          </label>
        )}
        {selected?.assignedStaff && (
          <p className="text-xs text-muted-foreground">
            Người phụ trách:{' '}
            <strong>
              {selected.assignedStaff.fullName?.trim() || selected.assignedStaff.username}
            </strong>
          </p>
        )}
      </div>
      <div
        ref={paneRef}
        style={{ overflowAnchor: 'none' }}
        aria-label="Nội dung hội thoại"
        aria-busy={listLoading || detailLoading}
        onScroll={(e) => {
          const p = e.currentTarget;
          followBottom.current = p.scrollHeight - p.scrollTop - p.clientHeight < 80;
        }}
        className="min-h-0 flex-1 overflow-y-auto space-y-3 bg-muted/20 p-3"
        aria-live="polite"
      >
        {listLoading && <p role="status">Đang tải danh sách hội thoại...</p>}
        {detailLoading && <p role="status">Đang tải hội thoại...</p>}
        {!listLoading && newMode && items.length === 0 && (
          <p>Chưa có hội thoại. Bạn có thể tạo yêu cầu mới.</p>
        )}
        {!detailLoading && selected && !messages.length && !readErrors.messages && (
          <p>Chưa có tin nhắn.</p>
        )}
        {messageMore && (
          <button
            disabled={detailLoading}
            onClick={() =>
              loadDetails(selected.id, true).catch(() => setError('Không thể tải tin cũ.'))
            }
            className="text-xs text-primary"
          >
            Tin nhắn cũ hơn
          </button>
        )}
        {eventMore && (
          <button onClick={olderEvents} className="ml-3 text-xs text-primary">
            Lịch sử xử lý cũ hơn
          </button>
        )}
        {timeline.map((m) =>
          m.kind === 'event' ? (
            <div key={'e' + m.id} className="text-center text-[11px] text-muted-foreground">
              <p>{m.note}</p>
              <span>
                {m.actor?.fullName || m.actor?.username} · {time(m.at)}
              </span>
            </div>
          ) : (
            <div
              key={'m' + m.id}
              className={
                'flex flex-col ' + (m.sender?.username === username ? 'items-end' : 'items-start')
              }
            >
              <p
                className={
                  'max-w-[85%] whitespace-pre-wrap break-words rounded-xl px-3 py-2 text-xs ' +
                  (m.sender?.username === username
                    ? 'bg-primary text-primary-foreground'
                    : 'border border-border bg-card')
                }
              >
                {m.content}
              </p>
              <span className="mt-1 text-[10px] text-muted-foreground">
                {m.sender?.fullName || m.sender?.username} · {time(m.at)}
              </span>
            </div>
          ),
        )}
        {newMode && (
          <p className="text-xs text-muted-foreground">
            Chọn chủ đề và nhập tin nhắn đầu tiên để tạo yêu cầu hỗ trợ.
          </p>
        )}
      </div>
      {Object.entries(readErrors)
        .filter(([, value]) => value)
        .map(([key, value]) => (
          <div key={key} className="px-3 py-2 text-xs">
            <SweetNotice>{value}</SweetNotice>
            <button
              type="button"
              disabled={listLoading || detailLoading}
              className="underline focus-visible:outline-2"
              onClick={() => {
                if (key === 'list') loadList();
                else {
                  setDetailLoading(true);
                  loadDetails(idRef.current);
                }
              }}
            >
              Thử lại {key === 'list' ? 'danh sách' : 'hội thoại'}
            </button>
          </div>
        ))}
      {error && <SweetNotice>{error}</SweetNotice>}
      {deleteNotice && <p role="status" className="px-3 pb-2 text-xs text-success">{deleteNotice}</p>}
      {selected?.status === 'CLOSED' && !newMode ? (
        <p className="border-t border-border p-3 text-xs text-muted-foreground">
          Cuộc hội thoại đã đóng. Bạn không thể gửi thêm tin nhắn. Vui lòng tạo cuộc hội thoại mới
          nếu cần hỗ trợ.
        </p>
      ) : (
        <>
          <div className="flex gap-2 border-t border-border p-2">
            <button
              onClick={() => setDraft('Tôi cần hỗ trợ về đặt sân.')}
              className="rounded-full border border-border px-2 py-1 text-[10px]"
            >
              Hỏi đặt sân
            </button>
            <button
              onClick={() => setDraft('Tôi cần kiểm tra thanh toán.')}
              className="rounded-full border border-border px-2 py-1 text-[10px]"
            >
              Thanh toán
            </button>
          </div>
          <form onSubmit={send} className="flex gap-2 border-t border-border p-3">
            <textarea
              ref={composerRef}
              aria-label="Nội dung tin nhắn"
              rows={2}
              maxLength={10000}
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              placeholder={
                selected?.status === 'RESOLVED'
                  ? 'Phản hồi để yêu cầu tiếp tục hỗ trợ...'
                  : 'Nhập tin nhắn...'
              }
              className="min-w-0 flex-1 resize-none rounded-lg border border-input bg-background p-2 text-xs"
            />
            <button
              disabled={
                busy ||
                listLoading ||
                !draft.trim() ||
                (!newMode &&
                  (!selected || detailLoaded.current !== selected.id || !!readErrors.detail))
              }
              aria-label="Gửi tin nhắn"
              className="rounded-lg bg-primary px-3 text-primary-foreground disabled:opacity-50"
            >
              <Send className="size-4" />
            </button>
          </form>
        </>
      )}
    </section>
  );
}
