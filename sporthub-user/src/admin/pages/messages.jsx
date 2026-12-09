import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import SupportConversationActions from '@/components/shared/support-conversation-actions';
import { canOpenSupport, canReplySupport } from '@/services/supportAccess';
import CreateSupportDialog from '@/admin/components/create-support-dialog';
import UserAvatar from '@/components/auth/UserAvatar';
import { CheckCheck, Clock3, Loader2, Search, Send, UserRound } from 'lucide-react';
import Swal from 'sweetalert2';
import { PageHeader } from '@/components/shared';
import axiosClient from '@/config/axiosClient';
import {
  getStaffSupportConversations,
  assignSupportConversation,
  getSupportMessages,
  sendStaffSupportMessage,
  updateSupportConversationStatus,
  getSupportEvents,
  getSupportConversation,
  deleteSupportConversation,
} from '@/services/supportService';
import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { createSupportSocket, subscribeSupportInbox } from '@/services/supportSocket';

function formatTime(value) {
  if (!value) return '';
  return new Date(value).toLocaleTimeString('vi-VN', {
    hour: '2-digit',
    minute: '2-digit',
  });
}

function formatDateTime(value) {
  if (!value) return 'Chưa có';
  return new Date(value).toLocaleString('vi-VN', {
    hour: '2-digit',
    minute: '2-digit',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  });
}

function statusLabel(status) {
  if (status === 'OPEN') return 'Đang xử lý';
  if (status === 'RESOLVED') return 'Đã xử lý';
  if (status === 'CLOSED') return 'Đã đóng';
  return status || 'Không rõ';
}

function statusClass(status) {
  if (status === 'OPEN') return 'bg-success/10 text-success-ink';
  if (status === 'RESOLVED') return 'bg-warning/10 text-warning-ink';
  if (status === 'CLOSED') return 'bg-muted text-muted-foreground';
  return 'bg-muted text-muted-foreground';
}

function sameConversation(a, b) {
  return a?.id === b?.id && a?.status === b?.status && a?.lastMessageAt === b?.lastMessageAt &&
    a?.assignedStaff?.id === b?.assignedStaff?.id &&
    a?.customer?.id === b?.customer?.id &&
    a?.customer?.avatarUrl === b?.customer?.avatarUrl &&
    a?.customer?.fullName === b?.customer?.fullName &&
    a?.customer?.username === b?.customer?.username &&
    a?.customer?.email === b?.customer?.email;
}

function sameRows(previous, next) {
  return previous.length === next.length && previous.every((row, index) => sameConversation(row, next[index]));
}

export default function MessagesPage() {
  const supportClientRef = useRef(null);
  const inboxSubscriptionRef = useRef(null);
  const selectedConversationIdRef = useRef(null);
  const [createOpen, setCreateOpen] = useState(false);
  const [events, setEvents] = useState([]);
  const [listPage, setListPage] = useState(0),
    [listMore, setListMore] = useState(false);
  const [messagePage, setMessagePage] = useState(0),
    [messageMore, setMessageMore] = useState(false);
  const [eventPage, setEventPage] = useState(0),
    [eventMore, setEventMore] = useState(false);
  const refreshRef = useRef(null);
  const refreshingRef = useRef(false),
    refreshAgainRef = useRef(false);
  const messagePaneRef = useRef(null),
    stickToBottomRef = useRef(true),
    olderHeightRef = useRef(null);
  const listRequestRef = useRef(0),
    messageRequestRef = useRef(0);
  const [conversations, setConversations] = useState([]);
  const [selectedConversation, setSelectedConversation] = useState(null);
  const [messages, setMessages] = useState([]);
  const [operator, setOperator] = useState(null);
  const [query, setQuery] = useState('');
  const [draft, setDraft] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [operationalQueue, setOperationalQueue] = useState(false);
  const [deleteNotice, setDeleteNotice] = useState('');
  const [loading, setLoading] = useState(true);
  const [listError, setListError] = useState(null);
  const [messagesLoading, setMessagesLoading] = useState(false);
  const [sending, setSending] = useState(false);

  const authEpochRef = useRef(0),
    blockedRef = useRef(false),
    mountedRef = useRef(true);
  const profileRequestRef = useRef(0),
    loadedPageRef = useRef(0),
    refreshingEpochRef = useRef(null);
  const [accessBlocked, setAccessBlocked] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);
  const renderEpoch = authEpochRef.current;
  const current = (epoch) =>
    mountedRef.current && epoch === authEpochRef.current && !blockedRef.current;

  const clearForbidden = (error) => {
    if (error.response?.status !== 403) return;
    authEpochRef.current++;
    blockedRef.current = true;
    setAccessBlocked(true);
    selectedConversationIdRef.current = null;
    listRequestRef.current++;
    messageRequestRef.current++;
    profileRequestRef.current++;
    setCreateOpen(false);
    setSending(false);
    refreshAgainRef.current = false;
    setOperator(null);
    setSelectedConversation(null);
    setConversations([]);
    setMessages([]);
    setEvents([]);
    setDraft('');
    setListError('Không có quyền thao tác hỗ trợ. Vui lòng tải lại để kiểm tra quyền hiện tại.');
    setLoading(false);
    setMessagesLoading(false);
  };

  const appendMessage = (message) => {
    setMessages((prev) =>
      prev.some((item) => item.id === message.id) ? prev : [...prev, message],
    );
  };

  useEffect(() => {
    const token = localStorage.getItem('accessToken');
    if (!token) return;

    const client = createSupportSocket(
      token,
      () => {
        inboxSubscriptionRef.current?.unsubscribe();
        refreshRef.current?.();
        inboxSubscriptionRef.current = subscribeSupportInbox(client, () => refreshRef.current?.());
      },
      (error) => console.error('Admin Support WebSocket error:', error),
    );

    supportClientRef.current = client;
    client.activate();

    return () => {
      inboxSubscriptionRef.current?.unsubscribe();
      client.deactivate();
    };
  }, []);

  useEffect(() => {
    selectedConversationIdRef.current = selectedConversation?.id || null;
  }, [selectedConversation?.id]);

  const loadConversations = async (page = 0, silent = false) => {
    const epoch = authEpochRef.current;
    if (!current(epoch)) return;
    const request = ++listRequestRef.current;
    try {
      if (!silent && page === 0) setLoading(true);


      const lastRequested = page > 0 ? page : silent ? loadedPageRef.current : 0;
      const items = [];
      let last = true,
        fetchedPage = 0;
      for (let index = 0; index <= lastRequested; index++) {
        const { data } = operationalQueue
          ? await getStaffSupportConversations('OPEN', index, 50, true)
          : await getStaffSupportConversations(statusFilter || undefined, index, 50);
        if (!current(epoch) || request !== listRequestRef.current) return;
        items.push(...(data.content || []));
        last = data.last;
        fetchedPage = index;
        if (last) break;
      }
      setListError(null);
      const nextConversations = [...new Map(items.map((item) => [item.id, item])).values()];
      setConversations((previous) => sameRows(previous, nextConversations) ? previous : nextConversations);
      loadedPageRef.current = fetchedPage;
      setListPage(fetchedPage);
      setListMore(!last);
      setSelectedConversation((current) => {
        if (!current) return items[0] || null;
        const next = items.find((item) => item.id === current.id);
        return next && !sameConversation(current, next) ? next : current;
      });
    } catch (error) {
      if (!current(epoch) || request !== listRequestRef.current) return;
      if (error.response?.status === 403) clearForbidden(error);
      setListError(
        error.response?.status === 403
          ? 'Bạn không còn quyền xem các hội thoại hỗ trợ này.'
          : 'Không thể kết nối để tải hội thoại. Vui lòng thử lại.',
      );
      setConversations([]);
      setSelectedConversation(null);
      setMessages([]);
      setEvents([]);
      if (error.response?.status === 403) setOperator(null);
      console.error('Không thể tải danh sách hỗ trợ:', error);
      if (!silent)
        Swal.fire({
          icon: 'error',
          title: 'Không thể tải hội thoại',
          text: error.response?.data?.message || 'Vui lòng thử lại.',
        });
    } finally {
      if (current(epoch) && request === listRequestRef.current) setLoading(false);
    }
  };

  const loadMessages = async (conversationId, page = 0, refresh = false) => {
    const epoch = authEpochRef.current;
    if (!current(epoch)) return;
    const request = ++messageRequestRef.current;
    if (!conversationId) {
      setMessages([]);
      return;
    }
    try {
      if (!refresh && page === 0) setMessagesLoading(true);
      const response = await getSupportMessages(conversationId, page, 50);
      if (
        !current(epoch) ||
        selectedConversationIdRef.current !== conversationId ||
        request !== messageRequestRef.current
      )
        return;
      if (page > 0 && messagePaneRef.current)
        olderHeightRef.current = messagePaneRef.current.scrollHeight;
      setMessages((prev) =>
        [
          ...new Map(
            [...(!refresh && page === 0 ? [] : prev), ...(response.data.content || [])].map((x) => [
              x.id,
              x,
            ]),
          ).values(),
        ].sort((a, b) => a.id - b.id),
      );
      if (!refresh) {
        setMessagePage(page);
        setMessageMore(!response.data.last);
      }
      if (page === 0) {
        const ev = await getSupportEvents(conversationId, 0, 30);
        if (
          current(epoch) &&
          selectedConversationIdRef.current === conversationId &&
          request === messageRequestRef.current
        ) {
          setEvents((prev) =>
            [
              ...new Map(
                [...(refresh ? prev : []), ...(ev.data.content || [])].map((x) => [x.id, x]),
              ).values(),
            ].sort((a, b) => a.id - b.id),
          );
          if (!refresh) {
            setEventPage(0);
            setEventMore(!ev.data.last);
          }
        }
      }
    } catch (error) {
      if (!current(epoch)) return;
      clearForbidden(error);
      console.error('Không thể tải tin nhắn:', error);
      if (!refresh && page === 0 && selectedConversationIdRef.current === conversationId)
        setMessages([]);
      olderHeightRef.current = null;
    } finally {
      if (current(epoch) && selectedConversationIdRef.current === conversationId)
        setMessagesLoading(false);
    }
  };

  const refreshProfile = async () => {
    const epoch = authEpochRef.current,
      request = ++profileRequestRef.current;
    try {
      const { data } = await axiosClient.get('/users/me');
      if (
        !mountedRef.current ||
        epoch !== authEpochRef.current ||
        request !== profileRequestRef.current
      )
        return;
      if (!canOpenSupport(data)) {
        clearForbidden({ response: { status: 403 } });
        return;
      }
      setOperator(data);
      if (blockedRef.current) {
        blockedRef.current = false;
        setAccessBlocked(false);
        setListError(null);
        loadedPageRef.current = 0;
        setReloadKey((key) => key + 1);
      }
    } catch (error) {
      if (
        !mountedRef.current ||
        epoch !== authEpochRef.current ||
        request !== profileRequestRef.current
      )
        return;
      if (error.response?.status === 403) clearForbidden(error);
    }
  };
  useEffect(() => {
    mountedRef.current = true;
    refreshProfile();
    return () => {
      mountedRef.current = false;
      authEpochRef.current++;
    };
  }, []);
  useEffect(() => {
    loadConversations();
  }, [statusFilter, operationalQueue, reloadKey]);
  useEffect(() => {
    setMessages([]);
    setEvents([]);
    setDraft('');
    stickToBottomRef.current = true;
    olderHeightRef.current = null;
    loadMessages(selectedConversation?.id);
  }, [selectedConversation?.id]);
  refreshRef.current = async () => {
    const epoch = authEpochRef.current;
    if (!current(epoch)) return;
    if (refreshingRef.current && refreshingEpochRef.current === epoch) {
      refreshAgainRef.current = true;
      return;
    }
    refreshingRef.current = true;
    refreshingEpochRef.current = epoch;
    try {
      do {
        refreshAgainRef.current = false;
        const id = selectedConversationIdRef.current;
        await Promise.all([
          loadConversations(0, true),
          id
            ? (async () => {
                try {
                  const { data } = await getSupportConversation(id);
                  if (!current(epoch) || selectedConversationIdRef.current !== id) return;
                  setSelectedConversation(data);
                  await loadMessages(id, 0, true);
                } catch (e) {
                  if (!current(epoch) || selectedConversationIdRef.current !== id) return;
                  clearForbidden(e);
                  if (
                    selectedConversationIdRef.current === id &&
                    [403, 404].includes(e.response?.status)
                  ) {
                    setSelectedConversation(null);
                    setMessages([]);
                    setEvents([]);
                  }
                }
              })()
            : Promise.resolve(),
        ]);
      } while (current(epoch) && refreshAgainRef.current);
    } finally {
      if (refreshingEpochRef.current === epoch) refreshingRef.current = false;
    }
  };
  useEffect(() => {
    const reload = () => refreshRef.current?.();
    const timer = setInterval(reload, 15000);
    const focus = () => {
      if (!blockedRef.current) refreshProfile();
      reload();
    };
    window.addEventListener('focus', focus);
    return () => {
      clearInterval(timer);
      window.removeEventListener('focus', focus);
    };
  }, []);
  const loadOlderEvents = async () => {
    const epoch = authEpochRef.current;
    if (!current(epoch)) return;
    const id = selectedConversationIdRef.current;
    try {
      const { data } = await getSupportEvents(id, eventPage + 1, 30);
      if (current(epoch) && id === selectedConversationIdRef.current) {
        if (messagePaneRef.current) olderHeightRef.current = messagePaneRef.current.scrollHeight;
        setEvents((prev) =>
          [...new Map([...data.content, ...prev].map((x) => [x.id, x])).values()].sort(
            (a, b) => a.id - b.id,
          ),
        );
        setEventPage((p) => p + 1);
        setEventMore(!data.last);
      }
    } catch (e) {
      if (!current(epoch)) return;
      clearForbidden(e);
      Swal.fire({ icon: 'error', title: 'Không thể tải lịch sử' });
    }
  };

  const filtered = useMemo(() => {
    const keyword = query.trim().toLowerCase();
    if (!keyword) return conversations;
    return conversations.filter((conversation) => {
      const customerName = conversation.customer?.fullName || '';
      const username = conversation.customer?.username || '';
      const subject = conversation.subject || '';
      return (
        customerName.toLowerCase().includes(keyword) ||
        username.toLowerCase().includes(keyword) ||
        subject.toLowerCase().includes(keyword)
      );
    });
  }, [conversations, query]);

  const openCount = conversations.filter((conversation) => conversation.status === 'OPEN').length;
  const isAdmin = operator?.roles?.includes('ADMIN');
  const isManager =
    isAdmin ||
    (selectedConversation &&
      (selectedConversation.venueId != null || selectedConversation.tournamentId != null) &&
      operator?.roles?.includes('OWNER') &&
      operator?.permissions?.includes('MANAGE_SUPPORT'));
  const canReply = canReplySupport(operator, selectedConversation);


  const canCreate = Boolean(
    isAdmin ||
      operator?.permissions?.includes('MANAGE_SUPPORT') ||
      (operator?.roles?.includes('STAFF') &&
        operator?.permissions?.includes('MANAGE_GENERAL_SUPPORT')),
  );
  const canChangeStatus = Boolean(
    selectedConversation &&
      (isManager || (canReply && selectedConversation.assignedStaff?.id === operator?.id)),
  );

  const updateConversationInState = (updated) => {
    setSelectedConversation((current) => (current?.id === updated.id ? updated : current));
    setConversations((current) => current.map((item) => (item.id === updated.id ? updated : item)));
  };

  const deleteCurrent = async (id) => {
    const epoch = authEpochRef.current;
    await deleteSupportConversation(id, true);
    if (!current(epoch)) return;
    listRequestRef.current++;
    setConversations((previous) => previous.filter((item) => item.id !== id));
    if (selectedConversationIdRef.current === id) {
      selectedConversationIdRef.current = null;
      messageRequestRef.current++;
      setSelectedConversation(null);
      setMessages([]);
      setEvents([]);
      setDraft('');
    }
    setDeleteNotice('Đã xóa cuộc hội thoại khỏi lịch sử của bạn.');
    window.dispatchEvent(new Event('support-status-changed'));
    if (operationalQueue) setOperationalQueue(false);
    else await loadConversations();
  };

  const handleStatusChange = async (status) => {
    const epoch = authEpochRef.current;
    if (!current(epoch)) return;
    if (
      !selectedConversation ||
      !canChangeStatus ||
      (status === 'OPEN' && !isManager) ||
      (status !== 'OPEN' && selectedConversation.status === 'CLOSED')
    )
      return;
    try {
      let reason;
      if (status === 'OPEN') {
        const result = await Swal.fire({
          title: 'Lý do mở lại hội thoại',
          input: 'text',
          inputValidator: (v) => (!v?.trim() ? 'Vui lòng nhập lý do' : undefined),
          showCancelButton: true,
        });
        if (!current(epoch) || !result.isConfirmed) return;
        reason = result.value;
      }
      const response = await updateSupportConversationStatus(
        selectedConversation.id,
        status,
        reason,
      );
      if (!current(epoch)) return;
      updateConversationInState(response.data);
      await loadConversations();
    } catch (error) {
      if (!current(epoch)) return;
      clearForbidden(error);
      Swal.fire({
        icon: 'error',
        title: 'Không thể cập nhật trạng thái',
        text: error.response?.data?.message || 'Vui lòng thử lại.',
      });
    }
  };

  const sendMessage = async () => {
    const epoch = authEpochRef.current;
    if (!current(epoch)) return;
    const content = draft.trim();
    if (!content || !selectedConversation || sending) return;
    if (!canReply) {
      const message =
        selectedConversation.status === 'CLOSED'
          ? 'Hội thoại này đã đóng.'
          : 'Bạn không có quyền trả lời hội thoại này.';
      Swal.fire({
        icon: 'warning',
        title: 'Chưa thể gửi tin nhắn',
        text: message,
      });
      return;
    }
    try {
      setSending(true);
      stickToBottomRef.current = true;
      const response = await sendStaffSupportMessage(selectedConversation.id, content);
      if (!current(epoch)) return;
      if (selectedConversationIdRef.current === selectedConversation.id)
        appendMessage(response.data);
      if (selectedConversationIdRef.current === selectedConversation.id) setDraft('');
      const lastMessageAt = response.data.sentAt;
      setSelectedConversation((current) =>
        current?.id === selectedConversation.id
          ? {
              ...current,
              lastMessageAt,
              assignedStaff: operator,
              assignedAt:
                current.assignedStaff?.id === operator?.id
                  ? current.assignedAt
                  : response.data.sentAt,
            }
          : current,
      );
      setConversations((current) =>
        current.map((item) =>
          item.id === selectedConversation.id
            ? {
                ...item,
                lastMessageAt,
                assignedStaff: operator,
                assignedAt:
                  item.assignedStaff?.id === operator?.id ? item.assignedAt : response.data.sentAt,
              }
            : item,
        ),
      );
    } catch (error) {
      if (!current(epoch)) return;
      clearForbidden(error);
      Swal.fire({
        icon: 'error',
        title: 'Gửi tin nhắn thất bại',
        text: error.response?.data?.message || 'Vui lòng thử lại.',
      });
    } finally {
      if (current(epoch)) setSending(false);
    }
  };

  const transfer = async () => {
    const epoch = authEpochRef.current;
    if (!current(epoch)) return;
    const id = await Swal.fire({
      title: 'Chuyển người phụ trách',
      input: 'number',
      inputLabel: 'ID nhân viên được cấp quyền liên hệ khách hàng này',
      showCancelButton: true,
    });
    if (!current(epoch) || !id.isConfirmed || !id.value) return;
    const reason = await Swal.fire({
      title: 'Lý do chuyển giao',
      input: 'text',
      showCancelButton: true,
      inputValidator: (v) => (!v?.trim() ? 'Vui lòng nhập lý do' : undefined),
    });
    if (!current(epoch) || !reason.isConfirmed) return;
    try {
      const { data } = await assignSupportConversation(
        selectedConversation.id,
        Number(id.value),
        reason.value,
      );
      if (!current(epoch)) return;
      updateConversationInState(data);
      await refreshRef.current?.();
    } catch (e) {
      if (!current(epoch)) return;
      clearForbidden(e);
      Swal.fire({
        icon: 'error',
        title: 'Không thể chuyển giao',
        text: e.response?.data?.message || 'Vui lòng thử lại.',
      });
    }
  };
  const timeline = useMemo(
    () =>
      [
        ...messages.map((m) => ({ ...m, kind: 'message', at: m.sentAt })),
        ...events.map((e) => ({ ...e, kind: 'event', at: e.createdAt })),
      ].sort((a, b) => new Date(a.at) - new Date(b.at) || a.id - b.id),
    [messages, events],
  );
  useLayoutEffect(() => {
    const pane = messagePaneRef.current;
    if (!pane) return;
    if (olderHeightRef.current !== null) {
      pane.scrollTop += pane.scrollHeight - olderHeightRef.current;
      olderHeightRef.current = null;
    } else if (stickToBottomRef.current) pane.scrollTop = pane.scrollHeight;
  }, [timeline, messagesLoading]);
  const customer = selectedConversation?.customer;
  const assignedStaff = selectedConversation?.assignedStaff;

  return (
    <div className="flex flex-col gap-6">
      {accessBlocked && (
        <button type="button" onClick={refreshProfile}>
          Kiểm tra lại quyền hỗ trợ
        </button>
      )}
      {createOpen && !accessBlocked && (
        <CreateSupportDialog
          onClose={() => setCreateOpen(false)}
          onCreated={(c) => {
            if (!current(renderEpoch)) return;
            setCreateOpen(false);
            setStatusFilter('');
            setConversations((prev) => [c, ...prev]);
            setSelectedConversation(c);
          }}
        />
      )}
      <PageHeader
        title="Tin nhắn khách hàng"
        description="Theo dõi và hỗ trợ khách hàng qua hệ thống SportHub."
      >
        <div className="flex items-center gap-2 rounded-full bg-success/10 px-3 py-2 text-xs font-semibold text-success">
          <span className="size-2 rounded-full bg-success" /> {openCount} yêu cầu đang mở
        </div>
      </PageHeader>
      {deleteNotice && <p role="status" className="mt-3 text-sm text-success">{deleteNotice}</p>}

      <div className="mt-6 grid overflow-hidden rounded-2xl border border-border bg-card shadow-sm lg:h-[650px] lg:grid-cols-[320px_minmax(0,1fr)_260px] lg:grid-rows-[minmax(0,1fr)]">
        <aside className="flex min-h-0 flex-col border-b border-border lg:border-b-0 lg:border-r">
          <div className="shrink-0 space-y-3 border-b border-border p-4">
            <label htmlFor="staff-support-search" className="block text-xs font-semibold">
              Tìm hội thoại
            </label>
            <div className="relative">
              <Search className="absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
              <input
                id="staff-support-search"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="Tìm khách hàng / chủ đề..."
                className="h-10 w-full rounded-lg border border-input bg-muted/50 pl-9 pr-3 text-sm outline-none ring-primary focus:ring-2"
              />
            </div>
            {canCreate && (
              <button
                onClick={() => setCreateOpen(true)}
                className="w-full rounded-lg bg-primary px-3 py-2.5 text-sm font-bold text-primary-foreground hover:brightness-95 focus-visible:outline-2"
              >
                + Tạo cuộc hội thoại
              </button>
            )}
            {!canCreate && (
              <p className="text-xs text-muted-foreground">
                Chế độ chỉ xem: bạn không có quyền tạo hội thoại.
              </p>
            )}
            <label htmlFor="staff-support-status" className="block text-xs font-semibold">
              Lọc trạng thái
            </label>
            <NativeSearchableSelect
              id="staff-support-status"
              value={operationalQueue ? 'OPEN' : statusFilter}
              disabled={operationalQueue}
              onChange={(event) => setStatusFilter(event.target.value)}
              className="h-9 w-full rounded-lg border border-input bg-background px-3 text-xs outline-none focus:ring-2 focus:ring-primary"
            >
              <option value="">Tất cả trạng thái</option>
              <option value="OPEN">Đang xử lý</option>
              <option value="RESOLVED">Đã xử lý</option>
              <option value="CLOSED">Đã đóng</option>
            </NativeSearchableSelect>
            <button type="button" aria-pressed={operationalQueue}
              onClick={() => {
                selectedConversationIdRef.current = null;
                setSelectedConversation(null);
                setOperationalQueue((previous) => !previous);
              }}
              className="w-full rounded-lg border px-3 py-2 text-xs font-semibold hover:bg-muted aria-pressed:bg-muted"
            >
              Hàng chờ hỗ trợ chung
            </button>
          </div>

          <div className="min-h-0 flex-1 overflow-y-auto max-lg:max-h-[570px]">
            {loading ? (
              <div className="p-5 text-center text-xs text-muted-foreground">
                Đang tải hội thoại...
              </div>
            ) : listError ? (
              <SweetNotice>{listError}</SweetNotice>
            ) : filtered.length === 0 ? (
              <div className="p-5 text-center text-xs text-muted-foreground">
                Không có yêu cầu hỗ trợ.
              </div>
            ) : (
              filtered.map((conversation) => {
                const name =
                  conversation.customer?.fullName ||
                  conversation.customer?.username ||
                  'Khách hàng';
                const active = selectedConversation?.id === conversation.id;
                return (
                  <button
                    key={conversation.id}
                    onClick={() => setSelectedConversation(conversation)}
                    className={`flex w-full min-w-0 items-start gap-3 border-b border-border p-4 text-left transition hover:bg-muted/60 ${active ? 'bg-primary/8' : ''}`}
                  >
                    <UserAvatar src={conversation.customer?.avatarUrl} name={name} className="size-10" />
                    <span className="min-w-0 flex-1">
                      <span className="flex items-center justify-between gap-2">
                        <strong className="truncate text-sm" title={name}>{name}</strong>
                        <small className="shrink-0 text-[10px] text-muted-foreground">
                          {formatTime(conversation.lastMessageAt)}
                        </small>
                      </span>
                      <span className="mt-1 block truncate text-xs text-muted-foreground">
                        {conversation.subject || 'Yêu cầu hỗ trợ'}
                      </span>
                      <span
                        className={`mt-2 inline-flex rounded-full px-2 py-0.5 text-[10px] font-semibold ${statusClass(conversation.status)}`}
                      >
                        {statusLabel(conversation.status)}
                      </span>
                    </span>
                  </button>
                );
              })
            )}
          </div>
          {listMore && !accessBlocked && !listError && (
            <button
              type="button"
              disabled={loading}
              onClick={() => loadConversations(listPage + 1)}
              className="w-full shrink-0 p-3 text-sm font-semibold disabled:opacity-50"
            >
              Tải thêm hội thoại
            </button>
          )}
        </aside>

        <section className="flex h-full min-h-0 min-w-0 flex-col max-lg:h-[max(500px,min(75vh,800px))]">
          {!selectedConversation ? (
            <div className="flex flex-1 items-center justify-center text-sm text-muted-foreground">
              Chọn một hội thoại để bắt đầu xử lý.
            </div>
          ) : (
            <>
              <header className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-border px-5 py-4">
                <div className="flex min-w-0 max-w-full items-center gap-3">
                  <UserAvatar key={customer?.id} src={customer?.avatarUrl} name={customer?.fullName || customer?.username || 'Khách hàng'} className="size-10" />
                  <div className="min-w-0">
                    <h3 className="truncate font-bold" title={customer?.fullName || customer?.username}>
                      {customer?.fullName || customer?.username || 'Khách hàng'}
                    </h3>
                    <p className="truncate text-xs text-muted-foreground" title={customer?.username ? '@' + customer.username : undefined}>
                      {customer?.username && `@${customer.username} · `}{selectedConversation.subject || 'Yêu cầu hỗ trợ'}
                    </p>
                  </div>
                </div>
                <div className="flex shrink-0 flex-wrap items-center gap-2">
                  {canChangeStatus && selectedConversation.status === 'OPEN' && (
                    <button
                      onClick={() => handleStatusChange('RESOLVED')}
                      className="rounded-lg border border-border px-3 py-2 text-xs font-semibold hover:bg-muted"
                    >
                      Đã xử lý
                    </button>
                  )}
                  {canChangeStatus && selectedConversation.status !== 'CLOSED' && (
                    <button
                      onClick={() => handleStatusChange('CLOSED')}
                      className="rounded-lg border border-border px-3 py-2 text-xs font-semibold text-destructive hover:bg-destructive/10"
                    >
                      Đóng
                    </button>
                  )}
                  {selectedConversation.status === 'CLOSED' && isManager && (
                    <button
                      onClick={() => handleStatusChange('OPEN')}
                      className="rounded-lg border border-border px-3 py-2 text-xs font-semibold hover:bg-muted"
                    >
                      Mở lại
                    </button>
                  )}
                  {assignedStaff && isManager && selectedConversation.status !== 'CLOSED' && (
                    <button
                      onClick={transfer}
                      className="rounded-lg border border-border px-3 py-2 text-xs hover:bg-muted"
                    >
                      Chuyển giao
                    </button>
                  )}
                  {canOpenSupport(operator) && (
                    <SupportConversationActions key={selectedConversation.id} disabled={sending}
                      onDelete={() => deleteCurrent(selectedConversation.id)} />
                  )}
                </div>
              </header>

              <div
                ref={messagePaneRef}
                onScroll={(e) => {
                  const p = e.currentTarget;
                  stickToBottomRef.current = p.scrollHeight - p.scrollTop - p.clientHeight < 80;
                }}
                className="flex-1 min-h-0 overflow-y-auto bg-muted/20"
              >
                <div className="flex min-h-full flex-col justify-end p-5">
                  <div className="shrink-0 space-y-4">
                    {messageMore && (
                      <button
                        onClick={() => loadMessages(selectedConversation.id, messagePage + 1)}
                        className="text-xs text-primary"
                      >
                        Tin nhắn cũ hơn
                      </button>
                    )}
                    {eventMore && (
                      <button onClick={loadOlderEvents} className="ml-3 text-xs text-primary">
                        Lịch sử xử lý cũ hơn
                      </button>
                    )}
                    {messagesLoading ? (
                      <div className="text-center text-xs text-muted-foreground">
                        Đang tải tin nhắn...
                      </div>
                    ) : timeline.length === 0 ? (
                      <div className="text-center text-xs text-muted-foreground">Chưa có tin nhắn.</div>
                    ) : (
                      timeline.map((message) => {
                        if (message.kind === 'event')
                          return (
                            <div
                              key={'event-' + message.id}
                              className="text-center text-xs text-muted-foreground"
                            >
                              <p>{message.note}</p>
                              <span>
                                {message.actor?.fullName || message.actor?.username}{" "}{"· "}
                                {formatDateTime(message.createdAt)}
                              </span>
                            </div>
                          );
                        const isCustomerMessage = message.sender?.id === customer?.id;
                        const senderName =
                          message.sender?.fullName || message.sender?.username || 'Người dùng';
                        const senderRole = message.sender?.roles?.join(', ') || '';
                        return (
                          <div
                            key={'message-' + message.id}
                            className={`flex flex-col ${isCustomerMessage ? 'items-start' : 'items-end'}`}
                          >
                            <div
                              className={`min-w-0 max-w-[78%] whitespace-pre-wrap [overflow-wrap:anywhere] rounded-2xl px-4 py-3 text-sm ${isCustomerMessage ? 'rounded-bl-md bg-card shadow-sm' : 'rounded-br-md bg-primary text-primary-foreground'}`}
                            >
                              <p>{message.content}</p>
                              <div
                                className={`mt-1 flex items-center justify-end gap-1 text-[10px] ${isCustomerMessage ? 'text-muted-foreground' : 'text-primary-foreground/70'}`}
                              >
                                <span>{formatTime(message.sentAt)}</span>
                                {!isCustomerMessage && <CheckCheck className="size-3" />}
                              </div>
                            </div>
                            <span className="mt-1 px-1 text-[10px] text-muted-foreground">
                              {senderName}
                              {senderRole ? ` · ${senderRole}` : ''}
                            </span>
                          </div>
                        );
                      })
                    )}
                  </div>
                </div>
              </div>

              <div className="shrink-0 border-t border-border bg-card p-4">
                {selectedConversation.status === 'CLOSED' ? (
                  <div className="rounded-xl bg-muted px-4 py-3 text-center text-xs text-muted-foreground">
                    Hội thoại đã đóng. Chỉ người quản lý có thể mở lại kèm lý do.
                  </div>
                ) : !canReply ? (
                  <div className="rounded-xl bg-warning/10 px-4 py-3 text-center text-xs font-medium text-warning-ink">
                    Bạn chưa được cấp quyền trả lời hội thoại này.
                  </div>
                ) : (
                  <>
                    <div className="mb-3 flex flex-wrap gap-2">
                      <button
                        className="rounded-full border border-border px-3 py-1 text-[11px] text-muted-foreground hover:bg-muted"
                        onClick={() => setDraft('Mình đã kiểm tra và sẽ hỗ trợ bạn ngay nhé.')}
                      >
                        Mẫu trả lời nhanh
                      </button>
                      <button
                        className="rounded-full border border-border px-3 py-1 text-[11px] text-muted-foreground hover:bg-muted"
                        onClick={() => setDraft('Bạn vui lòng gửi thêm thông tin giúp mình nhé.')}
                      >
                        Xin thêm thông tin
                      </button>
                    </div>
                    <div className="space-y-3 rounded-xl border border-border bg-background p-3 sm:p-4">
                    <div className="space-y-1">
                    <label htmlFor="staff-support-reply" className="block text-sm font-semibold">
                      Phản hồi công khai
                    </label>
                    <p id="staff-support-reply-help" className="text-xs text-muted-foreground">
                      Enter để gửi, Shift+Enter để xuống dòng.
                    </p>
                    </div>
                    <div className="flex items-end gap-2">
                      <textarea
                        id="staff-support-reply"
                        aria-describedby="staff-support-reply-help"
                        value={draft}
                        onChange={(event) => setDraft(event.target.value)}
                        onKeyDown={(event) => {
                          if (
                            event.key === 'Enter' &&
                            !event.shiftKey &&
                            !event.nativeEvent.isComposing &&
                            event.keyCode !== 229
                          ) {
                            event.preventDefault();
                            sendMessage();
                          }
                        }}
                        placeholder="Nhập tin nhắn..."
                        rows={1}
                        className="field-sizing-content max-h-32 min-h-16 min-w-0 flex-1 resize-none overflow-y-auto rounded-lg border border-input bg-muted/30 px-3 py-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring"
                      />
                      <button
                        onClick={sendMessage}
                        disabled={sending || !draft.trim()}
                        aria-busy={sending}
                        className="rounded-lg bg-primary p-2 text-primary-foreground shadow-sm transition hover:brightness-95 disabled:cursor-not-allowed disabled:opacity-50"
                        aria-label="Gửi tin nhắn"
                      >
                        {sending ? <Loader2 aria-hidden="true" className="size-4 animate-spin" /> : <Send aria-hidden="true" className="size-4" />}
                      </button>
                    </div>
                    </div>
                  </>
                )}
              </div>
            </>
          )}
        </section>

        <aside className="hidden min-h-0 min-w-0 overflow-y-auto border-l border-border bg-muted/20 p-5 lg:block">
          {!selectedConversation ? (
            <div className="text-center text-xs text-muted-foreground">Chưa chọn khách hàng.</div>
          ) : (
            <>
              <div className="flex flex-col items-center border-b border-border pb-5">
                <UserAvatar key={customer?.id} src={customer?.avatarUrl} name={customer?.fullName || customer?.username || 'Khách hàng'} className="size-20 text-xl" />
                <h3 className="mt-3 min-w-0 max-w-full truncate text-center font-bold" title={customer?.fullName || customer?.username}>
                  {customer?.fullName || customer?.username}
                </h3>
                {customer?.username && <p className="max-w-full truncate text-xs text-muted-foreground" title={`@${customer.username}`}>@{customer.username}</p>}
                {customer?.email && <p className="max-w-full truncate text-xs text-muted-foreground" title={customer.email}>{customer.email}</p>}
                <span
                  className={`mt-2 rounded-full px-2.5 py-1 text-[10px] font-bold ${statusClass(selectedConversation.status)}`}
                >
                  {statusLabel(selectedConversation.status)}
                </span>
              </div>
              <div className="space-y-4 py-5 text-xs">
                <div>
                  <p className="mb-1 text-muted-foreground">Mã khách hàng</p>
                  <p className="font-mono font-medium">#{customer?.id}</p>
                </div>
                <div>
                  <p className="mb-1 text-muted-foreground">Chủ đề</p>
                  <p className="font-medium">{selectedConversation.subject || 'Yêu cầu hỗ trợ'}</p>
                </div>
                <div>
                  <p className="mb-1 text-muted-foreground">Người phụ trách</p>
                  <p className="font-medium">
                    {assignedStaff?.fullName || assignedStaff?.username || 'Chưa phân công'}
                  </p>
                </div>
                <div>
                  <p className="mb-1 text-muted-foreground">Tạo lúc</p>
                  <p className="font-medium">{formatDateTime(selectedConversation.createdAt)}</p>
                </div>
                <div>
                  <p className="mb-1 text-muted-foreground">Hoạt động gần nhất</p>
                  <p className="font-medium">
                    {formatDateTime(selectedConversation.lastMessageAt)}
                  </p>
                </div>
              </div>
              <div className="border-t border-border pt-4">
                <p className="mb-3 text-xs font-bold uppercase tracking-wider text-muted-foreground">
                  Tác vụ nhanh
                </p>
                <button className="flex w-full items-center gap-2 rounded-lg border border-border bg-card px-3 py-2 text-xs font-semibold hover:bg-muted">
                  <UserRound className="size-4" /> Khách hàng #{customer?.id}
                </button>
                <div className="mt-2 flex items-center gap-2 rounded-lg border border-border bg-card px-3 py-2 text-xs">
                  <Clock3 className="size-4" />
                  <span>{statusLabel(selectedConversation.status)}</span>
                </div>
              </div>
            </>
          )}
        </aside>
      </div>
    </div>
  );
}
