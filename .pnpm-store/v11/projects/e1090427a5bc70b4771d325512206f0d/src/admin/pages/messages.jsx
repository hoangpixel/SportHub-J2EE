import { CheckCheck, Clock3, MoreHorizontal, Search, Send, UserRound } from 'lucide-react';
import Swal from 'sweetalert2';
import { PageHeader } from '@/components/shared';
import axiosClient from '@/config/axiosClient';
import { getStaffSupportConversations, assignSupportConversation, getSupportMessages, sendStaffSupportMessage, updateSupportConversationStatus } from '@/services/supportService';
import { useEffect, useMemo, useRef, useState } from 'react';
import { createSupportSocket, subscribeSupportConversation, subscribeSupportInbox } from '@/services/supportSocket';

function initials(name) {
  if (!name) return 'KH';
  return name.split(' ').slice(-2).map((part) => part[0]).join('').toUpperCase();
}

function formatTime(value) {
  if (!value) return '';
  return new Date(value).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
}

function formatDateTime(value) {
  if (!value) return 'Chưa có';
  return new Date(value).toLocaleString('vi-VN', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', year: 'numeric' });
}

function statusLabel(status) {
  if (status === 'OPEN') return 'Đang xử lý';
  if (status === 'RESOLVED') return 'Đã xử lý';
  if (status === 'CLOSED') return 'Đã đóng';
  return status || 'Không rõ';
}

function statusClass(status) {
  if (status === 'OPEN') return 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400';
  if (status === 'RESOLVED') return 'bg-amber-500/10 text-amber-600 dark:text-amber-400';
  if (status === 'CLOSED') return 'bg-muted text-muted-foreground';
  return 'bg-muted text-muted-foreground';
}

export default function MessagesPage() {
  const supportClientRef = useRef(null);
  const messageSubscriptionRef = useRef(null);
  const inboxSubscriptionRef = useRef(null);
  const selectedConversationIdRef = useRef(null);
  const [conversations, setConversations] = useState([]);
  const [selectedConversation, setSelectedConversation] = useState(null);
  const [messages, setMessages] = useState([]);
  const [operator, setOperator] = useState(null);
  const [query, setQuery] = useState('');
  const [draft, setDraft] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [loading, setLoading] = useState(true);
  const [messagesLoading, setMessagesLoading] = useState(false);
  const [sending, setSending] = useState(false);

  const appendMessage = (message) => {
  setMessages((prev) => prev.some((item) => item.id === message.id) ? prev : [...prev, message]);
};

const subscribeSelectedConversation = () => {
  messageSubscriptionRef.current?.unsubscribe();

  const client = supportClientRef.current;
  const conversationId = selectedConversationIdRef.current;

  if (!client?.connected || !conversationId) return;

  messageSubscriptionRef.current = subscribeSupportConversation(client, conversationId, appendMessage);
};

useEffect(() => {
  const token = localStorage.getItem('accessToken');
  if (!token) return;

  const client = createSupportSocket(
    token,
    () => {
      subscribeSelectedConversation();
      inboxSubscriptionRef.current = subscribeSupportInbox(client, () => loadConversations());
    },
    (error) => console.error('Admin Support WebSocket error:', error)
  );

  supportClientRef.current = client;
  client.activate();

  return () => {
    messageSubscriptionRef.current?.unsubscribe();
    inboxSubscriptionRef.current?.unsubscribe();
    client.deactivate();
  };
}, []);

useEffect(() => {
  selectedConversationIdRef.current = selectedConversation?.id || null;

  if (supportClientRef.current?.connected) subscribeSelectedConversation();
}, [selectedConversation?.id]);

  const loadConversations = async () => {
    try {
      setLoading(true);
      const response = await getStaffSupportConversations(statusFilter || undefined, 0, 50);
      const items = response.data.content || [];
      setConversations(items);
      setSelectedConversation((current) => {
        if (!current) return items[0] || null;
        return items.find((item) => item.id === current.id) || items[0] || null;
      });
    } catch (error) {
      console.error('Không thể tải danh sách hỗ trợ:', error);
      Swal.fire({ icon: 'error', title: 'Không thể tải hội thoại', text: error.response?.data?.message || 'Vui lòng thử lại.' });
    } finally {
      setLoading(false);
    }
  };

  const loadMessages = async (conversationId) => {
    if (!conversationId) { setMessages([]); return; }
    try {
      setMessagesLoading(true);
      const response = await getSupportMessages(conversationId, 0, 50);
      setMessages([...(response.data.content || [])].reverse());
    } catch (error) {
      console.error('Không thể tải tin nhắn:', error);
      setMessages([]);
    } finally {
      setMessagesLoading(false);
    }
  };

  useEffect(() => {
    axiosClient.get('/users/me').then(({ data }) => setOperator(data)).catch((error) => console.error('Không thể tải thông tin nhân viên đang đăng nhập:', error));
  }, []);

  useEffect(() => { loadConversations(); }, [statusFilter]);
  useEffect(() => { loadMessages(selectedConversation?.id); }, [selectedConversation?.id]);

  const filtered = useMemo(() => {
    const keyword = query.trim().toLowerCase();
    if (!keyword) return conversations;
    return conversations.filter((conversation) => {
      const customerName = conversation.customer?.fullName || '';
      const username = conversation.customer?.username || '';
      const subject = conversation.subject || '';
      return customerName.toLowerCase().includes(keyword) || username.toLowerCase().includes(keyword) || subject.toLowerCase().includes(keyword);
    });
  }, [conversations, query]);

  const openCount = conversations.filter((conversation) => conversation.status === 'OPEN').length;
  const isAdmin = operator?.roles?.includes('ADMIN');
  const isAssignedToMe = selectedConversation?.assignedStaff?.id === operator?.id;
  const canReply = Boolean(selectedConversation && selectedConversation.status !== 'CLOSED' && (isAdmin || isAssignedToMe));

  const updateConversationInState = (updated) => {
    setSelectedConversation(updated);
    setConversations((current) => current.map((item) => item.id === updated.id ? updated : item));
  };

  const handleAssignToMe = async () => {
    if (!selectedConversation || !operator?.id) return;
    try {
      const response = await assignSupportConversation(selectedConversation.id, operator.id);
      updateConversationInState(response.data);
      Swal.fire({ icon: 'success', title: 'Đã nhận xử lý', timer: 1200, showConfirmButton: false });
    } catch (error) {
      Swal.fire({ icon: 'error', title: 'Không thể nhận hội thoại', text: error.response?.data?.message || 'Vui lòng thử lại.' });
    }
  };

  const handleStatusChange = async (status) => {
    if (!selectedConversation) return;
    try {
      const response = await updateSupportConversationStatus(selectedConversation.id, status);
      updateConversationInState(response.data);
      await loadConversations();
    } catch (error) {
      Swal.fire({ icon: 'error', title: 'Không thể cập nhật trạng thái', text: error.response?.data?.message || 'Vui lòng thử lại.' });
    }
  };

  const sendMessage = async () => {
    const content = draft.trim();
    if (!content || !selectedConversation || sending) return;
    if (!canReply) {
      const message = selectedConversation.status === 'CLOSED' ? 'Hội thoại này đã đóng.' : 'Bạn cần nhận xử lý hội thoại trước khi trả lời.';
      Swal.fire({ icon: 'warning', title: 'Chưa thể gửi tin nhắn', text: message });
      return;
    }
    try {
      setSending(true);
      const response = await sendStaffSupportMessage(selectedConversation.id, content);
      appendMessage(response.data);
      setDraft('');
      const lastMessageAt = response.data.sentAt;
      setSelectedConversation((current) => current ? { ...current, lastMessageAt } : current);
      setConversations((current) => current.map((item) => item.id === selectedConversation.id ? { ...item, lastMessageAt } : item));
    } catch (error) {
      Swal.fire({ icon: 'error', title: 'Gửi tin nhắn thất bại', text: error.response?.data?.message || 'Vui lòng thử lại.' });
    } finally {
      setSending(false);
    }
  };

  const customer = selectedConversation?.customer;
  const assignedStaff = selectedConversation?.assignedStaff;

  return (
    <div className="flex flex-col gap-6">
      <PageHeader title="Tin nhắn khách hàng" description="Theo dõi và hỗ trợ khách hàng qua hệ thống SportHub.">
        <div className="flex items-center gap-2 rounded-full bg-success/10 px-3 py-2 text-xs font-semibold text-success"><span className="size-2 rounded-full bg-success" /> {openCount} yêu cầu đang mở</div>
      </PageHeader>

      <div className="mt-6 grid min-h-[650px] overflow-hidden rounded-2xl border border-border bg-card shadow-sm lg:grid-cols-[320px_minmax(0,1fr)_260px]">
        <aside className="border-b border-border lg:border-b-0 lg:border-r">
          <div className="space-y-3 border-b border-border p-4">
            <div className="relative"><Search className="absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" /><input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Tìm khách hàng / chủ đề..." className="h-10 w-full rounded-lg border border-input bg-muted/50 pl-9 pr-3 text-sm outline-none ring-primary focus:ring-2" /></div>
            <select value={statusFilter} onChange={(event) => setStatusFilter(event.target.value)} className="h-9 w-full rounded-lg border border-input bg-background px-3 text-xs outline-none focus:ring-2 focus:ring-primary"><option value="">Tất cả trạng thái</option><option value="OPEN">Đang xử lý</option><option value="RESOLVED">Đã xử lý</option><option value="CLOSED">Đã đóng</option></select>
          </div>

          <div className="flex max-h-[570px] flex-col overflow-y-auto">
            {loading ? <div className="p-5 text-center text-xs text-muted-foreground">Đang tải hội thoại...</div> : filtered.length === 0 ? <div className="p-5 text-center text-xs text-muted-foreground">Không có yêu cầu hỗ trợ.</div> : filtered.map((conversation) => {
              const name = conversation.customer?.fullName || conversation.customer?.username || 'Khách hàng';
              const active = selectedConversation?.id === conversation.id;
              return <button key={conversation.id} onClick={() => setSelectedConversation(conversation)} className={`flex items-start gap-3 border-b border-border p-4 text-left transition hover:bg-muted/60 ${active ? 'bg-primary/8' : ''}`}><span className="flex size-10 shrink-0 items-center justify-center rounded-full bg-primary/15 text-xs font-bold text-primary">{initials(name)}</span><span className="min-w-0 flex-1"><span className="flex items-center justify-between gap-2"><strong className="truncate text-sm">{name}</strong><small className="shrink-0 text-[10px] text-muted-foreground">{formatTime(conversation.lastMessageAt)}</small></span><span className="mt-1 block truncate text-xs text-muted-foreground">{conversation.subject || 'Yêu cầu hỗ trợ'}</span><span className={`mt-2 inline-flex rounded-full px-2 py-0.5 text-[10px] font-semibold ${statusClass(conversation.status)}`}>{statusLabel(conversation.status)}</span></span></button>;
            })}
          </div>
        </aside>

        <section className="flex min-h-[650px] flex-col">
          {!selectedConversation ? <div className="flex flex-1 items-center justify-center text-sm text-muted-foreground">Chọn một hội thoại để bắt đầu xử lý.</div> : <>
            <header className="flex items-center justify-between gap-3 border-b border-border px-5 py-4"><div className="flex min-w-0 items-center gap-3"><span className="flex size-10 shrink-0 items-center justify-center rounded-full bg-primary/15 text-sm font-bold text-primary">{initials(customer?.fullName || customer?.username)}</span><div className="min-w-0"><h3 className="truncate font-bold">{customer?.fullName || customer?.username || 'Khách hàng'}</h3><p className="truncate text-xs text-muted-foreground">@{customer?.username} · {selectedConversation.subject || 'Yêu cầu hỗ trợ'}</p></div></div><div className="flex shrink-0 items-center gap-2">{!assignedStaff && <button onClick={handleAssignToMe} className="rounded-lg bg-primary px-3 py-2 text-xs font-bold text-primary-foreground hover:brightness-95">Nhận xử lý</button>}{selectedConversation.status === 'OPEN' && <button onClick={() => handleStatusChange('RESOLVED')} className="rounded-lg border border-border px-3 py-2 text-xs font-semibold hover:bg-muted">Đã xử lý</button>}{selectedConversation.status !== 'CLOSED' && <button onClick={() => handleStatusChange('CLOSED')} className="rounded-lg border border-border px-3 py-2 text-xs font-semibold text-destructive hover:bg-destructive/10">Đóng</button>}{selectedConversation.status === 'CLOSED' && <button onClick={() => handleStatusChange('OPEN')} className="rounded-lg border border-border px-3 py-2 text-xs font-semibold hover:bg-muted">Mở lại</button>}<button onClick={() => { loadConversations(); loadMessages(selectedConversation.id); }} className="rounded-lg p-2 text-muted-foreground hover:bg-muted" title="Làm mới"><MoreHorizontal className="size-4" /></button></div></header>

            <div className="flex-1 space-y-4 overflow-y-auto bg-muted/20 p-5">
              {messagesLoading ? <div className="text-center text-xs text-muted-foreground">Đang tải tin nhắn...</div> : messages.length === 0 ? <div className="text-center text-xs text-muted-foreground">Chưa có tin nhắn.</div> : messages.map((message) => {
                const isCustomerMessage = message.sender?.id === customer?.id;
                const senderName = message.sender?.fullName || message.sender?.username || 'Người dùng';
                const senderRole = message.sender?.roles?.join(', ') || '';
                return <div key={message.id} className={`flex flex-col ${isCustomerMessage ? 'items-start' : 'items-end'}`}><div className={`max-w-[78%] rounded-2xl px-4 py-3 text-sm ${isCustomerMessage ? 'rounded-bl-md bg-card shadow-sm' : 'rounded-br-md bg-primary text-primary-foreground'}`}><p>{message.content}</p><div className={`mt-1 flex items-center justify-end gap-1 text-[10px] ${isCustomerMessage ? 'text-muted-foreground' : 'text-primary-foreground/70'}`}><span>{formatTime(message.sentAt)}</span>{!isCustomerMessage && <CheckCheck className="size-3" />}</div></div><span className="mt-1 px-1 text-[10px] text-muted-foreground">{senderName}{senderRole ? ` · ${senderRole}` : ''}</span></div>;
              })}
            </div>

            <div className="border-t border-border bg-card p-4">
              {selectedConversation.status === 'CLOSED' ? <div className="rounded-xl bg-muted px-4 py-3 text-center text-xs text-muted-foreground">Hội thoại đã đóng. Mở lại nếu cần tiếp tục hỗ trợ.</div> : !canReply ? <div className="rounded-xl bg-amber-500/10 px-4 py-3 text-center text-xs font-medium text-amber-700 dark:text-amber-400">Hội thoại đang thuộc nhân viên khác hoặc chưa được giao cho bạn. Hãy nhận xử lý trước khi trả lời.</div> : <><div className="mb-2 flex gap-2"><button className="rounded-full border border-border px-3 py-1 text-[11px] text-muted-foreground hover:bg-muted" onClick={() => setDraft('Mình đã kiểm tra và sẽ hỗ trợ bạn ngay nhé.')}>Mẫu trả lời nhanh</button><button className="rounded-full border border-border px-3 py-1 text-[11px] text-muted-foreground hover:bg-muted" onClick={() => setDraft('Bạn vui lòng gửi thêm thông tin giúp mình nhé.')}>Xin thêm thông tin</button></div><div className="flex items-end gap-2 rounded-xl border border-input bg-muted/30 p-2"><textarea value={draft} onChange={(event) => setDraft(event.target.value)} onKeyDown={(event) => { if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing && event.keyCode !== 229) { event.preventDefault(); sendMessage(); } }} placeholder="Nhập tin nhắn..." rows={1} className="max-h-24 min-h-9 flex-1 resize-none bg-transparent px-1 py-2 text-sm outline-none" /><button onClick={sendMessage} disabled={sending || !draft.trim()} className="rounded-lg bg-primary p-2 text-primary-foreground shadow-sm transition hover:brightness-95 disabled:cursor-not-allowed disabled:opacity-50" aria-label="Gửi tin nhắn"><Send className="size-4" /></button></div></>}
            </div>
          </>}
        </section>

        <aside className="hidden border-l border-border bg-muted/20 p-5 lg:block">
          {!selectedConversation ? <div className="text-center text-xs text-muted-foreground">Chưa chọn khách hàng.</div> : <><div className="flex flex-col items-center border-b border-border pb-5"><span className="flex size-20 items-center justify-center rounded-full bg-primary/15 text-xl font-bold text-primary">{initials(customer?.fullName || customer?.username)}</span><h3 className="mt-3 text-center font-bold">{customer?.fullName || customer?.username}</h3><p className="text-xs text-muted-foreground">@{customer?.username}</p><span className={`mt-2 rounded-full px-2.5 py-1 text-[10px] font-bold ${statusClass(selectedConversation.status)}`}>{statusLabel(selectedConversation.status)}</span></div><div className="space-y-4 py-5 text-xs"><div><p className="mb-1 text-muted-foreground">Mã khách hàng</p><p className="font-mono font-medium">#{customer?.id}</p></div><div><p className="mb-1 text-muted-foreground">Chủ đề</p><p className="font-medium">{selectedConversation.subject || 'Yêu cầu hỗ trợ'}</p></div><div><p className="mb-1 text-muted-foreground">Người phụ trách</p><p className="font-medium">{assignedStaff?.fullName || assignedStaff?.username || 'Chưa phân công'}</p></div><div><p className="mb-1 text-muted-foreground">Tạo lúc</p><p className="font-medium">{formatDateTime(selectedConversation.createdAt)}</p></div><div><p className="mb-1 text-muted-foreground">Hoạt động gần nhất</p><p className="font-medium">{formatDateTime(selectedConversation.lastMessageAt)}</p></div></div><div className="border-t border-border pt-4"><p className="mb-3 text-xs font-bold uppercase tracking-wider text-muted-foreground">Tác vụ nhanh</p><button className="flex w-full items-center gap-2 rounded-lg border border-border bg-card px-3 py-2 text-xs font-semibold hover:bg-muted"><UserRound className="size-4" /> Khách hàng #{customer?.id}</button><div className="mt-2 flex items-center gap-2 rounded-lg border border-border bg-card px-3 py-2 text-xs"><Clock3 className="size-4" /><span>{statusLabel(selectedConversation.status)}</span></div></div></>}
        </aside>
      </div>
    </div>
  );
}
