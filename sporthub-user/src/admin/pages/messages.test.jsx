import { chooseDropdownOption } from '@/test/choose-dropdown-option';

vi.mock('@/components/shared/sweet-notice', () => ({
  default: ({ children, icon }) => (
    <div role={icon === 'success' ? 'status' : 'alert'}>{children}</div>
  ),
}));
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, act, fireEvent, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import MessagesPage from './messages';
import * as api from '@/services/supportService';
import axiosClient from '@/config/axiosClient';
import Swal from 'sweetalert2';
const socket = vi.hoisted(() => ({ connect: null, notify: null }));
vi.mock('@/services/supportSocket', () => ({
  createSupportSocket: (token, connect) => {
    socket.connect = connect;
    return { activate() {}, deactivate() {} };
  },
  subscribeSupportInbox: (client, notify) => {
    socket.notify = notify;
    return { unsubscribe() {} };
  },
}));
vi.mock('@/components/shared', () => ({
  PageHeader: ({ children }) => <header>{children}</header>,
}));
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
vi.mock('sweetalert2', () => ({
  default: { fire: vi.fn().mockResolvedValue({}) },
}));
vi.mock('@/services/supportService', () => ({
  getStaffSupportConversations: vi.fn(),
  assignSupportConversation: vi.fn(),
  getSupportMessages: vi.fn(),
  sendStaffSupportMessage: vi.fn(),
  updateSupportConversationStatus: vi.fn(),
  getSupportEvents: vi.fn(),
  getSupportConversation: vi.fn(),
}));
const operator = {
  id: 10,
  fullName: 'Nhân viên B',
  roles: ['STAFF'],
  permissions: ['VIEW_SUPPORT', 'MANAGE_SUPPORT'],
};
const conversation = {
  venueId: 7,
  tournamentId: null,
  id: 1,
  subject: 'Thanh toán',
  status: 'OPEN',
  customer: { id: 2, fullName: 'Khách hàng A', username: 'customer' },
  assignedStaff: null,
  lastMessageAt: '2026-11-04T21:00:00',
};
const first = {
  id: 1,
  content: 'Tin nhắn đang mở',
  sender: conversation.customer,
  sentAt: '2026-11-04T21:00:00',
};
beforeEach(() => {
  Object.values(api).forEach((f) => f.mockReset());
  axiosClient.get.mockResolvedValue({ data: operator });
  api.getStaffSupportConversations.mockResolvedValue({
    data: { content: [conversation], last: true },
  });
  api.getSupportConversation.mockResolvedValue({ data: conversation });
  api.getSupportMessages.mockResolvedValue({
    data: { content: [first], last: true },
  });
  api.getSupportEvents.mockResolvedValue({ data: { content: [], last: true } });
  localStorage.setItem('accessToken', 'fixture');
  socket.connect = null;
  socket.notify = null;
});

it('keeps a short timeline above the composer in a three-column layout with a full inbox', async () => {
  const conversations = [
    conversation,
    ...Array.from({ length: 24 }, (_, index) => ({
      ...conversation,
      id: index + 2,
      subject: `Yêu cầu hỗ trợ ${index + 2}`,
    })),
  ];
  api.getStaffSupportConversations.mockResolvedValue({
    data: { content: conversations, last: false },
  });
  const { container } = render(<MessagesPage />);

  const message = await screen.findByText(first.content);
  const timeline = message.closest('.min-h-full');
  const viewport = timeline?.parentElement;
  const chat = viewport?.closest('section');
  const composer = screen.getByLabelText('Phản hồi công khai');
  const sidebars = container.querySelectorAll('aside');

  expect([...timeline.classList]).toEqual(expect.arrayContaining(['flex', 'flex-col', 'justify-end']));
  expect([...viewport.classList]).toEqual(expect.arrayContaining(['flex-1', 'min-h-0', 'overflow-y-auto']));
  expect([...chat.classList]).toEqual(expect.arrayContaining(['flex', 'flex-col', 'min-h-0', 'h-full']));
  expect(viewport.nextElementSibling.classList.contains('shrink-0')).toBe(true);
  expect(viewport.nextElementSibling.contains(composer)).toBe(true);
  expect([...chat.parentElement.children]).toEqual([sidebars[0], chat, sidebars[1]]);
  expect(within(sidebars[0]).getByText('Yêu cầu hỗ trợ 25')).toBeTruthy();
  expect(within(sidebars[0]).getByRole('button', { name: 'Tải thêm hội thoại' })).toBeTruthy();
  expect(within(sidebars[1]).getByText('Mã khách hàng')).toBeTruthy();
});

describe('Admin realtime conversation', () => {
  it('keeps message DOM and the list visible during a delayed realtime refresh', async () => {
    render(<MessagesPage />);
    const message = await screen.findByText(first.content);
    const composer = screen.getByLabelText('Phản hồi công khai');
    fireEvent.change(composer, { target: { value: 'Bản nháp' } });
    await act(async () => socket.connect());
    await waitFor(() => expect(socket.notify).toBeTypeOf('function'));
    let finish;
    api.getSupportMessages.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    );
    act(() => {
      socket.notify();
    });
    await waitFor(() => expect(finish).toBeTypeOf('function'));
    expect(screen.getByText(first.content)).toBe(message);
    expect(screen.queryByText('Đang tải tin nhắn...')).toBeNull();
    expect(screen.queryByText('Đang tải hội thoại...')).toBeNull();
    await act(async () => finish({ data: { content: [first], last: true } }));
    expect(screen.getByText(first.content)).toBe(message);
    expect(screen.getByLabelText('Phản hồi công khai')).toBe(composer);
    expect(composer.value).toBe('Bản nháp');
  });
  it('allows replying without claiming, updates the operator and deduplicates REST plus realtime', async () => {
    const user = userEvent.setup();
    render(<MessagesPage />);
    await screen.findByText(first.content);
    const input = screen.getByPlaceholderText('Nhập tin nhắn...');
    expect(screen.queryByRole('button', { name: 'Nhận xử lý' })).toBeNull();
    const reply = {
      id: 2,
      content: 'Nhân viên trả lời ngay',
      sender: operator,
      sentAt: '2026-11-04T21:00:01',
    };
    api.sendStaffSupportMessage.mockResolvedValue({ data: reply });
    await user.type(input, reply.content);
    await user.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }));
    await screen.findByText(reply.content);
    expect(api.sendStaffSupportMessage).toHaveBeenCalledWith(1, reply.content);
    expect(screen.getAllByText('Nhân viên B').length).toBeGreaterThan(0);
    api.getSupportConversation.mockResolvedValue({
      data: { ...conversation, assignedStaff: operator },
    });
    api.getStaffSupportConversations.mockResolvedValue({
      data: {
        content: [{ ...conversation, assignedStaff: operator }],
        last: true,
      },
    });
    api.getSupportMessages.mockResolvedValue({
      data: { content: [reply, first], last: true },
    });
    await act(async () => socket.connect());
    await act(async () => socket.notify());
    await waitFor(() => expect(screen.getAllByText(reply.content)).toHaveLength(1));
  });
});

it('renders profile photos in all three locations and resets the selected avatar when switching', async () => {
  const avatarUrl = 'https://example.invalid/customer.png';
  const withPhoto = { ...conversation, customer: { ...conversation.customer, avatarUrl } };
  const withoutPhoto = {
    ...conversation,
    id: 2,
    subject: 'Lịch sân',
    customer: { id: 3, fullName: 'Trần Minh Anh', username: 'other' },
  };
  api.getStaffSupportConversations.mockResolvedValue({
    data: { content: [withPhoto, withoutPhoto], last: true },
  });
  render(<MessagesPage />);
  await screen.findByText(first.content);
  const photos = screen.getAllByRole('img', { name: 'Ảnh đại diện của Khách hàng A' });
  expect(photos).toHaveLength(3);
  for (const avatar of photos) {
    const image = avatar.querySelector('img');
    expect(image.getAttribute('src')).toBe(avatarUrl);
    fireEvent.load(image);
    expect(image.classList.contains('invisible')).toBe(false);
    fireEvent.error(image);
    expect(image.classList.contains('invisible')).toBe(true);
    expect(within(avatar).getByText('HA')).toBeTruthy();
  }
  await userEvent.click(screen.getByRole('button', { name: /Lịch sân/ }));
  expect(screen.getAllByRole('img', { name: 'Ảnh đại diện của Khách hàng A' })).toHaveLength(1);
  const fallbacks = screen.getAllByRole('img', { name: 'Ảnh đại diện của Trần Minh Anh' });
  expect(fallbacks).toHaveLength(3);
  for (const avatar of fallbacks) {
    expect(avatar.querySelector('img')).toBeNull();
    expect(within(avatar).getByText('MA')).toBeTruthy();
  }
});

it('inserts a new line on Shift+Enter and exposes a disabled sending state after Enter', async () => {
  render(<MessagesPage />);
  await screen.findByText(first.content);
  const input = screen.getByLabelText('Phản hồi công khai');
  const send = screen.getByRole('button', { name: 'Gửi tin nhắn' });
  expect(send.disabled).toBe(true);
  let finish;
  api.sendStaffSupportMessage.mockReturnValue(new Promise((resolve) => { finish = resolve; }));
  await userEvent.type(input, 'Dòng đầu{Shift>}{Enter}{/Shift}Dòng sau');
  expect(input.value).toBe('Dòng đầu\nDòng sau');
  expect(api.sendStaffSupportMessage).not.toHaveBeenCalled();
  await userEvent.type(input, '{Enter}');
  expect(api.sendStaffSupportMessage).toHaveBeenCalledExactlyOnceWith(1, input.value);
  expect(send.disabled).toBe(true);
  expect(send.getAttribute('aria-busy')).toBe('true');
  await act(async () => finish({ data: { ...first, id: 2, sender: operator, content: input.value } }));
});

describe('Support capability presentation', () => {
  it('retains multiline public TEXT literally without interpreting markup or splitting message identity', async () => {
    const content = 'First synthetic line\n<em>literal text</em>\n' + 'LongToken'.repeat(120);
    api.getSupportMessages.mockResolvedValue({
      data: { content: [{ ...first, content, messageType: 'TEXT' }], last: true },
    });
    render(<MessagesPage />);
    const paragraph = await screen.findByText(
      (_, element) => element.tagName === 'P' && element.textContent === content,
    );
    expect(paragraph.textContent).toBe(content);
    expect(paragraph.querySelector('em')).toBeNull();
    await act(async () => socket.connect());
    await act(async () => socket.notify());
    await waitFor(() =>
      expect(
        screen.getAllByText(
          (_, element) => element.tagName === 'P' && element.textContent === content,
        ),
      ).toHaveLength(1),
    );
  });
  it.each([
    ['STAFF', ['VIEW_SUPPORT'], 'OPEN', null, false, false],
    ['STAFF', ['MANAGE_SUPPORT'], 'OPEN', null, true, false],
    ['STAFF', ['VIEW_SUPPORT', 'MANAGE_SUPPORT'], 'OPEN', 10, true, true],
    ['STAFF', ['MANAGE_SUPPORT'], 'RESOLVED', 10, true, true],
    ['STAFF', ['MANAGE_SUPPORT'], 'CLOSED', 10, true, false],
    ['ADMIN', [], 'OPEN', null, true, true],
    ['OWNER', ['MANAGE_SUPPORT'], 'OPEN', null, true, true],
    ['OWNER', ['VIEW_SUPPORT'], 'OPEN', null, false, false],
    ['STAFF', ['MANAGE_SUPPORT'], 'OPEN', 99, true, false],
  ])(
    '%s %j %s assigned=%s create=%s status=%s',
    async (role, permissions, status, assigned, createAllowed, statusAllowed) => {
      axiosClient.get.mockResolvedValue({ data: { ...operator, roles: [role], permissions } });
      const c = {
        ...conversation,
        status,
        assignedStaff: assigned ? { id: assigned, fullName: 'Assigned operator' } : null,
      };
      api.getStaffSupportConversations.mockResolvedValue({ data: { content: [c], last: true } });
      api.getSupportConversation.mockResolvedValue({ data: c });
      render(<MessagesPage />);
      await screen.findByText(first.content);
      expect(!!screen.queryByRole('button', { name: '+ Tạo cuộc hội thoại' })).toBe(createAllowed);
      expect(!!screen.queryByRole('button', { name: 'Đóng', exact: true })).toBe(statusAllowed);
      expect(!!screen.queryByRole('button', { name: 'Đã xử lý', exact: true })).toBe(
        statusAllowed && status === 'OPEN',
      );
      expect(!!screen.queryByRole('button', { name: 'Mở lại', exact: true })).toBe(
        status === 'CLOSED' && (role === 'ADMIN' || role === 'OWNER'),
      );
      expect(api.updateSupportConversationStatus).not.toHaveBeenCalled();
      if (!permissions.includes('MANAGE_SUPPORT') && role !== 'ADMIN')
        expect(screen.queryByRole('button', { name: 'Gửi tin nhắn' })).toBeNull();
    },
  );

  it('labels search/filter/composer and preserves Enter reply and filtering', async () => {
    render(<MessagesPage />);
    await screen.findByText(first.content);
    const search = screen.getByLabelText('Tìm hội thoại'),
      filter = screen.getByLabelText('Lọc trạng thái'),
      composer = screen.getByLabelText('Phản hồi công khai');
    expect(new Set([search.id, filter.id, composer.id]).size).toBe(3);
    for (const e of [search, filter, composer]) expect(e.labels.length).toBe(1);
    await userEvent.type(search, 'not-found');
    expect(search.value).toBe('not-found');
    await userEvent.clear(search);
    api.sendStaffSupportMessage.mockResolvedValue({
      data: { ...first, id: 2, content: 'Synthetic reply', sender: operator },
    });
    await userEvent.type(composer, 'Synthetic reply{Enter}');
    await waitFor(() =>
      expect(api.sendStaffSupportMessage).toHaveBeenCalledWith(1, 'Synthetic reply'),
    );
    await chooseDropdownOption(filter, 'RESOLVED');
    await waitFor(() =>
      expect(api.getStaffSupportConversations).toHaveBeenCalledWith('RESOLVED', 0, 50),
    );
  });

  it('does not claim status success when previously permitted mutation returns 403', async () => {
    axiosClient.get.mockResolvedValue({ data: { ...operator, roles: ['ADMIN'] } });
    api.updateSupportConversationStatus.mockRejectedValue({
      response: { status: 403, data: { message: 'Quyền đã bị thu hồi' } },
    });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    Swal.fire.mockClear();
    await userEvent.click(screen.getByRole('button', { name: 'Đã xử lý', exact: true }));
    await waitFor(() =>
      expect(Swal.fire).toHaveBeenCalledWith(
        expect.objectContaining({ icon: 'error', text: 'Quyền đã bị thu hồi' }),
      ),
    );
    expect(Swal.fire).not.toHaveBeenCalledWith(expect.objectContaining({ icon: 'success' }));
    expect(screen.getByRole('alert').textContent).toContain('Không có quyền thao tác hỗ trợ');
    expect(screen.queryByRole('button', { name: 'Đã xử lý', exact: true })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Đóng', exact: true })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Gửi tin nhắn' })).toBeNull();
    expect(screen.queryByLabelText('Phản hồi công khai')).toBeNull();
    expect(screen.queryByText(first.content)).toBeNull();
    expect(screen.queryByText(conversation.subject)).toBeNull();
    expect(screen.getByText('Chọn một hội thoại để bắt đầu xử lý.')).toBeTruthy();
    await userEvent.keyboard('{Enter}');
    expect(api.updateSupportConversationStatus).toHaveBeenCalledTimes(1);
    expect(api.sendStaffSupportMessage).not.toHaveBeenCalled();
    expect(api.assignSupportConversation).not.toHaveBeenCalled();
  });

  it('renders no conversation mutations when scoped list is empty', async () => {
    api.getStaffSupportConversations.mockResolvedValue({ data: { content: [], last: true } });
    render(<MessagesPage />);
    await screen.findByText('Chọn một hội thoại để bắt đầu xử lý.');
    expect(screen.queryByRole('button', { name: 'Đóng', exact: true })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Gửi tin nhắn' })).toBeNull();
    expect(api.sendStaffSupportMessage).not.toHaveBeenCalled();
  });
});

describe('Policy B list states', () => {
  it('shows forbidden rather than empty and clears cached conversation content', async () => {
    api.getStaffSupportConversations.mockRejectedValue({
      response: { status: 403, data: { message: 'Forbidden' } },
    });
    render(<MessagesPage />);
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.queryByText(first.content)).toBeNull();
  });
  it('keeps a successful empty inbox distinct from a network failure', async () => {
    api.getStaffSupportConversations.mockResolvedValue({ data: { content: [], last: true } });
    render(<MessagesPage />);
    await waitFor(() => expect(api.getStaffSupportConversations).toHaveBeenCalled());
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull());
    expect(screen.queryByText(first.content)).toBeNull();
  });
  it('shows an error state for a network failure', async () => {
    api.getStaffSupportConversations.mockRejectedValue(new Error('synthetic-offline'));
    render(<MessagesPage />);
    expect(await screen.findByRole('alert')).toBeTruthy();
  });
});

const deferredResponse = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
};
const ticketB = {
  ...conversation,
  id: 2,
  subject: 'Authorized ticket B',
  customer: { ...conversation.customer, id: 3 },
};
async function connectInbox() {
  await act(async () => socket.connect());
  await waitFor(() => expect(socket.notify).toBeTypeOf('function'));
}
describe('PB-02/PB-03 revoked access and response ordering', () => {
  it('replaces the loaded list after a 200 shrink and clears a denied selection while B remains usable', async () => {
    api.getStaffSupportConversations.mockResolvedValueOnce({
      data: { content: [conversation, ticketB], last: true },
    });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    await connectInbox();
    api.getStaffSupportConversations.mockResolvedValue({
      data: { content: [ticketB], last: true },
    });
    api.getSupportMessages.mockImplementation((id) =>
      Promise.resolve({
        data: {
          content: [
            id === 2
              ? { ...first, id: 22, content: 'Authorized B message', sender: ticketB.customer }
              : first,
          ],
          last: true,
        },
      }),
    );
    api.getSupportConversation.mockRejectedValueOnce({ response: { status: 403 } });
    await act(async () => {
      socket.notify();
    });
    await waitFor(() => expect(screen.queryAllByText(conversation.subject)).toHaveLength(0));
    await waitFor(() => expect(screen.queryByText(first.content)).toBeNull());

    await userEvent.click(screen.getByRole('button', { name: 'Kiểm tra lại quyền hỗ trợ' }));
    await screen.findAllByText(ticketB.subject);
    await screen.findByText('Authorized B message');
    api.sendStaffSupportMessage.mockResolvedValueOnce({
      data: { ...first, id: 23, content: 'Reply B', sender: operator },
    });
    await userEvent.type(screen.getByRole('textbox', { name: /Phản hồi công khai/ }), 'Reply B');
    await userEvent.click(screen.getByRole('button', { name: /Gửi tin nhắn/ }));
    expect(api.sendStaffSupportMessage).toHaveBeenCalledWith(2, 'Reply B');
    expect(screen.queryAllByText(conversation.subject)).toHaveLength(0);
  });
  it('refetches the loaded page window without treating a moved selection as revoked', async () => {
    api.getStaffSupportConversations.mockResolvedValueOnce({
      data: { content: [conversation], last: false },
    });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    api.getStaffSupportConversations.mockImplementation((status, page) =>
      Promise.resolve({
        data: { content: page === 0 ? [conversation] : [ticketB], last: page !== 0 },
      }),
    );
    await userEvent.click(screen.getByRole('button', { name: 'Tải thêm hội thoại' }));
    await screen.findAllByText(ticketB.subject);
    await connectInbox();
    api.getStaffSupportConversations.mockImplementation((status, page) =>
      Promise.resolve({
        data: { content: page === 0 ? [ticketB] : [conversation], last: page !== 0 },
      }),
    );
    await act(async () => {
      socket.notify();
    });
    await waitFor(() =>
      expect(api.getStaffSupportConversations).toHaveBeenLastCalledWith(undefined, 1, 50),
    );
    expect(screen.getByText(first.content)).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
  });
  it('does not resurrect profile or a stale list after 403 and allows explicit revalidation', async () => {
    axiosClient.get.mockResolvedValue({ data: { ...operator, roles: ['ADMIN'] } });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    const profile = deferredResponse(),
      list = deferredResponse();
    axiosClient.get.mockReturnValueOnce(profile.promise);
    api.getStaffSupportConversations.mockReturnValueOnce(list.promise);
    act(() => window.dispatchEvent(new Event('focus')));
    api.updateSupportConversationStatus.mockRejectedValueOnce({ response: { status: 403 } });
    await userEvent.click(screen.getByRole('button', { name: 'Đã xử lý', exact: true }));
    await screen.findByRole('alert');
    await act(async () => {
      profile.resolve({ data: { ...operator, roles: ['ADMIN'] } });
      list.resolve({ data: { content: [conversation], last: true } });
    });
    expect(screen.queryByText(first.content)).toBeNull();
    expect(screen.queryAllByText(conversation.subject)).toHaveLength(0);
    expect(screen.queryByRole('button', { name: '+ Tạo cuộc hội thoại' })).toBeNull();
    axiosClient.get.mockResolvedValue({ data: operator });
    await userEvent.click(screen.getByRole('button', { name: 'Kiểm tra lại quyền hỗ trợ' }));
    await screen.findByText(first.content);
  });
  it('ignores a message response that completes after mutation denial', async () => {
    axiosClient.get.mockResolvedValue({ data: { ...operator, roles: ['ADMIN'] } });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    await connectInbox();
    const pending = deferredResponse();
    const before = api.getSupportMessages.mock.calls.length;
    api.getSupportMessages.mockReturnValueOnce(pending.promise);
    await act(async () => {
      socket.notify();
    });
    await waitFor(() => expect(api.getSupportMessages).toHaveBeenCalledTimes(before + 1));
    api.updateSupportConversationStatus.mockRejectedValueOnce({ response: { status: 403 } });
    await userEvent.click(screen.getByRole('button', { name: 'Đã xử lý', exact: true }));
    await screen.findByRole('alert');
    await act(async () =>
      pending.resolve({
        data: { content: [{ ...first, content: 'Stale secret fixture' }], last: true },
      }),
    );
    expect(screen.queryByText('Stale secret fixture')).toBeNull();
    expect(screen.queryByText(first.content)).toBeNull();
  });
});

describe('PB-03 remaining sensitive response fences', () => {
  it('ignores stale detail after a status mutation was denied', async () => {
    axiosClient.get.mockResolvedValue({ data: { ...operator, roles: ['ADMIN'] } });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    await connectInbox();
    const detail = deferredResponse();
    api.getSupportConversation.mockReturnValueOnce(detail.promise);
    await act(async () => {
      socket.notify();
    });
    api.updateSupportConversationStatus.mockRejectedValueOnce({ response: { status: 403 } });
    await userEvent.click(screen.getByRole('button', { name: /^Đã xử lý$/ }));
    await screen.findByRole('alert');
    await act(async () =>
      detail.resolve({ data: { ...conversation, subject: 'Stale detail fixture' } }),
    );
    expect(screen.queryByText('Stale detail fixture')).toBeNull();
    expect(screen.queryByText(first.content)).toBeNull();
  });
  it('ignores stale event history after access was denied', async () => {
    axiosClient.get.mockResolvedValue({ data: { ...operator, roles: ['ADMIN'] } });
    const history = deferredResponse();
    api.getSupportEvents.mockReturnValueOnce(history.promise);
    render(<MessagesPage />);
    await waitFor(() => expect(api.getSupportEvents).toHaveBeenCalled());
    api.updateSupportConversationStatus.mockRejectedValueOnce({ response: { status: 403 } });
    await userEvent.click(screen.getByRole('button', { name: /^Đã xử lý$/ }));
    await screen.findByRole('alert');
    await act(async () =>
      history.resolve({
        data: {
          content: [{ id: 99, note: 'Stale history fixture', eventType: 'CREATED' }],
          last: true,
        },
      }),
    );
    expect(screen.queryByText('Stale history fixture')).toBeNull();
    expect(screen.queryByText(first.content)).toBeNull();
  });
  it('ignores a successful reply response after another mutation failed closed', async () => {
    axiosClient.get.mockResolvedValue({ data: { ...operator, roles: ['ADMIN'] } });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    const reply = deferredResponse();
    api.sendStaffSupportMessage.mockReturnValueOnce(reply.promise);
    await userEvent.type(
      screen.getByRole('textbox', { name: /Phản hồi công khai/ }),
      'Pending reply',
    );
    await userEvent.click(screen.getByRole('button', { name: /Gửi tin nhắn/ }));
    api.updateSupportConversationStatus.mockRejectedValueOnce({ response: { status: 403 } });
    await userEvent.click(screen.getByRole('button', { name: /^Đã xử lý$/ }));
    await screen.findByRole('alert');
    await act(async () =>
      reply.resolve({ data: { ...first, id: 88, content: 'Stale reply fixture' } }),
    );
    expect(screen.queryByText('Stale reply fixture')).toBeNull();
    expect(screen.queryByText(first.content)).toBeNull();
    expect(api.sendStaffSupportMessage).toHaveBeenCalledTimes(1);
  });
});

describe('PB-03 revalidation survives old failure responses', () => {
  it('does not block a revalidated session when an old reply rejects with 403', async () => {
    axiosClient.get.mockResolvedValue({ data: { ...operator, roles: ['ADMIN'] } });
    render(<MessagesPage />);
    await screen.findByText(first.content);
    const reply = deferredResponse();
    api.sendStaffSupportMessage.mockReturnValueOnce(reply.promise);
    await userEvent.type(
      screen.getByRole('textbox', { name: /Phản hồi công khai/ }),
      'Pending reply',
    );
    await userEvent.click(screen.getByRole('button', { name: /Gửi tin nhắn/ }));
    api.updateSupportConversationStatus.mockRejectedValueOnce({ response: { status: 403 } });
    await userEvent.click(screen.getByRole('button', { name: /^Đã xử lý$/ }));
    await screen.findByRole('alert');
    await userEvent.click(screen.getByRole('button', { name: /Kiểm tra lại quyền hỗ trợ/ }));
    await screen.findByText(first.content);
    await act(async () => reply.reject({ response: { status: 403 } }));
    expect(screen.getByText(first.content)).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
  });
});
