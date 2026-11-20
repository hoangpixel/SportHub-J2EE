import SupportHistorySelect from "./support-history-select";
import { useEffect, useRef, useState } from "react";
import { X, Send } from "lucide-react";
import {
  getMySupportConversations,
  createSupportConversation,
  getSupportMessages,
  sendSupportMessage,
  getSupportConversation,
  getSupportEvents,
} from "@/services/supportService";
import {
  createSupportSocket,
  subscribeSupportInbox,
} from "@/services/supportSocket";
const labels = { OPEN: "Đang hỗ trợ", RESOLVED: "Đã xử lý", CLOSED: "Đã đóng" };
const time = (v) => (v ? new Date(v).toLocaleString("vi-VN") : "");
export default function SupportWidget({ onClose, username }) {
  const [items, setItems] = useState([]),
    [selected, setSelected] = useState(null),
    [messages, setMessages] = useState([]),
    [events, setEvents] = useState([]);
  const [newMode, setNewMode] = useState(false),
    [subject, setSubject] = useState("Đặt sân"),
    [draft, setDraft] = useState("");
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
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
  const detailRequestRef = useRef(0);
  const merge = (old, add) =>
    [...new Map([...old, ...add].map((x) => [x.id, x])).values()].sort(
      (a, b) => a.id - b.id,
    );
  const loadDetails = async (id, older = false) => {
    if (!id) return;
    const request = ++detailRequestRef.current;
    const page = older ? messagePage + 1 : 0;
    const [detail, msg, ev] = await Promise.all([
      getSupportConversation(id),
      getSupportMessages(id, page, 30),
      getSupportEvents(id, 0, 30),
    ]);
    if (
      !mounted.current ||
      idRef.current !== id ||
      request !== detailRequestRef.current
    )
      return;
    setSelected(detail.data);
    setMessages((prev) => merge(prev, msg.data.content || []));
    if (older) setMessagePage(page);
    if (older || messagePage === 0) setMessageMore(!msg.data.last);
    setEvents((prev) => merge(prev, ev.data.content || []));
    if (eventPage === 0) setEventMore(!ev.data.last);
  };
  const loadList = async (page = 0) => {
    const { data } = await getMySupportConversations(page, 20);
    if (!mounted.current) return;
    setItems((prev) =>
      merge(prev, data.content).sort(
        (a, b) => new Date(b.lastMessageAt) - new Date(a.lastMessageAt),
      ),
    );
    if (page > 0 || historyPage === 0) {
      setHistoryPage(page);
      setHistoryMore(!data.last);
    }
    if (!idRef.current && !newRef.current) {
      const c = data.content?.[0];
      if (c) select(c);
      else {
        newRef.current = true;
        setNewMode(true);
      }
    }
  };
  const select = (c) => {
    idRef.current = c.id;
    newRef.current = false;
    setSelected(c);
    setNewMode(false);
    setMessages([]);
    setEvents([]);
    setDraft("");
    setMessagePage(0);
    setEventPage(0);
  };
  const refresh = async () => {
    await Promise.all([loadList(), loadDetails(idRef.current)]);
  };
  const refreshRef = useRef(refresh);
  refreshRef.current = refresh;
  useEffect(() => {
    mounted.current = true;
    const reload = () =>
      refreshRef.current().catch((e) => {
        if (mounted.current)
          setError(e.response?.data?.message || "Không thể tải hỗ trợ.");
      });
    reload();
    const token = localStorage.getItem("accessToken");
    const client = createSupportSocket(token, () => {
      subscribeSupportInbox(client, reload);
      reload();
    });
    client.activate();
    const interval = setInterval(reload, 15000);
    window.addEventListener("focus", reload);
    return () => {
      mounted.current = false;
      clearInterval(interval);
      window.removeEventListener("focus", reload);
      client.deactivate();
    };
  }, []);
  useEffect(() => {
    if (selected?.id)
      loadDetails(selected.id).catch((e) =>
        setError(e.response?.data?.message || "Không thể tải hội thoại."),
      );
  }, [selected?.id]);
  const send = async (e) => {
    e.preventDefault();
    if (
      !draft.trim() ||
      sending.current ||
      (!newMode && selected?.status === "CLOSED")
    )
      return;
    sending.current = true;
    setBusy(true);
    setError("");
    try {
      if (newMode) {
        const { data } = await createSupportConversation(subject, draft.trim());
        select(data);
        await loadList();
        await loadDetails(data.id);
      } else {
        const id = idRef.current;
        const { data } = await sendSupportMessage(id, draft.trim());
        if (idRef.current === id) {
          setMessages((prev) => merge(prev, [data]));
          setDraft("");
        }
        await refresh();
      }
    } catch (e) {
      setError(e.response?.data?.message || "Không thể gửi tin nhắn.");
      await refresh().catch(() => {});
    } finally {
      sending.current = false;
      setBusy(false);
    }
  };
  const olderEvents = async () => {
    try {
      const id = idRef.current;
      const page = eventPage + 1;
      const { data } = await getSupportEvents(id, page, 30);
      if (id === idRef.current) {
        setEvents((prev) => merge(prev, data.content));
        setEventPage(page);
        setEventMore(!data.last);
      }
    } catch {
      setError("Không thể tải lịch sử xử lý.");
    }
  };
  const timeline = [
    ...messages.map((m) => ({ ...m, kind: "message", at: m.sentAt })),
    ...events.map((e) => ({ ...e, kind: "event", at: e.createdAt })),
  ].sort((a, b) => new Date(a.at) - new Date(b.at) || a.id - b.id);
  return (
    <section
      aria-label="SportHub Support"
      className="fixed bottom-20 right-3 z-50 flex h-[min(620px,80vh)] w-[calc(100vw-24px)] max-w-96 flex-col overflow-hidden rounded-2xl border border-border bg-card shadow-2xl sm:right-6"
    >
      <header className="flex items-center justify-between bg-primary p-3 text-primary-foreground">
        <div>
          <h4 className="text-sm font-bold">SportHub Support</h4>
          <span className="text-xs">
            {newMode
              ? "Yêu cầu mới"
              : labels[selected?.status] || "Hỗ trợ khách hàng"}
          </span>
        </div>
        <button onClick={onClose} aria-label="Đóng chat">
          <X className="size-4" />
        </button>
      </header>
      <div className="border-b border-border p-3 space-y-2">
        <div className="flex justify-between">
          <label htmlFor="support-history" className="text-xs font-bold">
            Lịch sử hội thoại
          </label>
          <button
            disabled={busy}
            onClick={() => {
              idRef.current = null;
              newRef.current = true;
              setNewMode(true);
              setSelected(null);
              setMessages([]);
              setEvents([]);
              setDraft("");
            }}
            className="rounded-lg bg-primary px-3 py-1 text-xs font-bold text-primary-foreground"
          >
            + Mới
          </button>
        </div>
        <SupportHistorySelect
          items={items}
          value={newMode ? null : selected}
          newMode={newMode}
          disabled={busy}
          onChange={(c) => {
            if (c.id !== selected?.id || newMode) select(c);
          }}
          onLoadMore={() => loadList(historyPage + 1)}
          hasMore={historyMore}
        />
        {newMode && (
          <label className="block text-xs">
            Chủ đề
            <select
              value={subject}
              onChange={(e) => setSubject(e.target.value)}
              className="mt-1 w-full rounded-lg border border-input bg-background p-2"
            >
              {["Đặt sân", "Thanh toán", "Giải đấu", "Tài khoản", "Khác"].map(
                (s) => (
                  <option key={s}>{s}</option>
                ),
              )}
            </select>
          </label>
        )}
        {selected?.assignedStaff && (
          <p className="text-xs text-muted-foreground">
            Người phụ trách:{" "}
            <strong>
              {selected.assignedStaff.fullName?.trim() ||
                selected.assignedStaff.username}
            </strong>
          </p>
        )}
      </div>
      <div
        className="flex-1 overflow-y-auto space-y-3 bg-muted/20 p-3"
        aria-live="polite"
      >
        {messageMore && (
          <button
            onClick={() =>
              loadDetails(selected.id, true).catch(() =>
                setError("Không thể tải tin cũ."),
              )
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
          m.kind === "event" ? (
            <div
              key={"e" + m.id}
              className="text-center text-[11px] text-muted-foreground"
            >
              <p>{m.note}</p>
              <span>
                {m.actor?.fullName || m.actor?.username} · {time(m.at)}
              </span>
            </div>
          ) : (
            <div
              key={"m" + m.id}
              className={
                "flex flex-col " +
                (m.sender?.username === username ? "items-end" : "items-start")
              }
            >
              <p
                className={
                  "max-w-[85%] whitespace-pre-wrap break-words rounded-xl px-3 py-2 text-xs " +
                  (m.sender?.username === username
                    ? "bg-primary text-primary-foreground"
                    : "border border-border bg-card")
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
      {error && (
        <p role="alert" className="px-3 py-2 text-xs text-destructive">
          {error}
        </p>
      )}
      {selected?.status === "CLOSED" && !newMode ? (
        <p className="border-t border-border p-3 text-xs text-muted-foreground">
          Cuộc hội thoại đã đóng. Bạn không thể gửi thêm tin nhắn. Vui lòng tạo
          cuộc hội thoại mới nếu cần hỗ trợ.
        </p>
      ) : (
        <>
          <div className="flex gap-2 border-t border-border p-2">
            <button
              onClick={() => setDraft("Tôi cần hỗ trợ về đặt sân.")}
              className="rounded-full border border-border px-2 py-1 text-[10px]"
            >
              Hỏi đặt sân
            </button>
            <button
              onClick={() => setDraft("Tôi cần kiểm tra thanh toán.")}
              className="rounded-full border border-border px-2 py-1 text-[10px]"
            >
              Thanh toán
            </button>
          </div>
          <form
            onSubmit={send}
            className="flex gap-2 border-t border-border p-3"
          >
            <textarea
              aria-label="Nội dung tin nhắn"
              rows={2}
              maxLength={10000}
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              placeholder={
                selected?.status === "RESOLVED"
                  ? "Phản hồi để yêu cầu tiếp tục hỗ trợ..."
                  : "Nhập tin nhắn..."
              }
              className="min-w-0 flex-1 resize-none rounded-lg border border-input bg-background p-2 text-xs"
            />
            <button
              disabled={busy || !draft.trim() || (!selected && !newMode)}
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
