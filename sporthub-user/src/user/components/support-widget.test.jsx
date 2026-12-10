
vi.mock('@/components/shared/sweet-notice', () => ({
  default: ({ children, icon }) => (
    <div role={icon === 'success' ? 'status' : 'alert'}>{children}</div>
  ),
}));
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, fireEvent, act } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import SupportWidget from './support-widget';
import * as api from '@/services/supportService';
vi.mock('@/services/supportService', () => ({
  getMySupportConversations: vi.fn(),
  createSupportConversation: vi.fn(),
  getSupportMessages: vi.fn(),
  sendSupportMessage: vi.fn(),
  getSupportConversation: vi.fn(),
  getSupportEvents: vi.fn(),
}));
vi.mock('@/services/supportSocket', () => ({
  createSupportSocket: () => ({ activate() {}, deactivate() {} }),
  subscribeSupportInbox: vi.fn(),
}));
const records = Array.from({ length: 45 }, (_, i) => ({
  id: i + 1,
  subject: 'Hội thoại ' + (i + 1),
  status: i === 44 ? 'CLOSED' : 'OPEN',
  lastMessageAt: '2026-11-04T21:00:00',
  assignedStaff: { id: 90, fullName: 'Nguyễn Văn A', roles: ['USER', 'ADMIN'] },
}));
beforeEach(() => {
  for (const fn of Object.values(api)) fn.mockReset();
  api.getMySupportConversations.mockImplementation((page) =>
    Promise.resolve({
      data: {
        content: records.slice(page * 20, page * 20 + 20),
        last: page >= 2,
      },
    }),
  );
  api.getSupportConversation.mockImplementation((id) => Promise.resolve({ data: records[id - 1] }));
  api.getSupportMessages.mockImplementation((id) =>
    Promise.resolve({
      data: {
        content: [
          {
            id: id * 100,
            content: 'Nội dung ' + id,
            sender: { username: 'customer' },
          },
        ],
        last: true,
      },
    }),
  );
  api.getSupportEvents.mockResolvedValue({ data: { content: [], last: true } });
  localStorage.setItem('accessToken', 'fixture');
});
describe('User conversation history', () => {
  it('displays a zone-less UTC message as Vietnam time on the following day', async () => {
    api.getSupportMessages.mockResolvedValue({
      data: {
        content: [{
          id: 1,
          content: 'Tin nhắn qua nửa đêm',
          sentAt: '2026-12-10T20:30:00.123456',
          sender: { username: 'customer' },
        }],
        last: true,
      },
    });
    render(<SupportWidget username="customer" onClose={() => {}} />);
    await screen.findByText('Tin nhắn qua nửa đêm');
    expect(screen.getByText(/03:30:00.*11\/12\/2026/)).toBeTruthy();
  });

  it('searches inside the history dropdown and finds a conversation beyond the first page', async () => {
    const user = userEvent.setup();
    render(<SupportWidget username="customer" onClose={() => {}} />);
    await screen.findByText('Nội dung 1');
    const trigger = screen.getByRole('combobox', { name: 'Lịch sử hội thoại' });
    expect(screen.queryByPlaceholderText('Tìm chủ đề, mã hoặc trạng thái...')).toBeNull();
    await user.click(trigger);
    await waitFor(() => expect(screen.getAllByRole('option')).toHaveLength(20));
    await user.type(await screen.findByRole('combobox', { name: 'Tìm hội thoại' }), 'Hoi thoai 35');
    const option = await screen.findByRole('option', {
      name: /#35 · Hội thoại 35/,
    });
    expect(api.getMySupportConversations).toHaveBeenCalledWith(1, 20);
    await user.click(option);
    await screen.findByText('Nội dung 35');
    expect(screen.queryByText('Nội dung 1')).toBeNull();
    expect(trigger.textContent).toContain('Hội thoại 35');
  });
  it('shows only the responsible person name and keeps a selected closed thread read-only', async () => {
    const user = userEvent.setup();
    render(<SupportWidget username="customer" onClose={() => {}} />);
    await screen.findByText('Nội dung 1');
    expect(screen.getByText('Nguyễn Văn A').parentElement.textContent).toBe(
      'Người phụ trách: Nguyễn Văn A',
    );
    expect(screen.queryByText(/USER, ADMIN/)).toBeNull();
    await user.click(screen.getByRole('combobox', { name: 'Lịch sử hội thoại' }));
    await user.click(await screen.findByRole('button', { name: 'Tải thêm hội thoại' }));
    await waitFor(() => expect(screen.getAllByRole('option')).toHaveLength(40));
    await user.click(screen.getByRole('button', { name: 'Tải thêm hội thoại' }));
    await screen.findByRole('option', { name: /#45 · Hội thoại 45/ });
    await user.click(screen.getByRole('option', { name: /#45 · Hội thoại 45/ }));
    await screen.findByText('Nội dung 45');
    expect(screen.queryByRole('textbox', { name: 'Nội dung tin nhắn' })).toBeNull();
  });
  it('reports an empty search after all history pages and does not create a conversation', async () => {
    const user = userEvent.setup();
    render(<SupportWidget username="customer" onClose={() => {}} />);
    await screen.findByText('Nội dung 1');
    await user.click(screen.getByRole('combobox', { name: 'Lịch sử hội thoại' }));
    await user.type(
      await screen.findByRole('combobox', { name: 'Tìm hội thoại' }),
      'Khong ton tai',
    );
    await screen.findByText('Không tìm thấy hội thoại.');
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: 'Tải thêm hội thoại' })).toBeNull(),
    );
    expect(screen.queryAllByRole('option')).toHaveLength(0);
    expect(api.createSupportConversation).not.toHaveBeenCalled();
  });
});

const deferred = () => {
  let resolve, reject;
  const promise = new Promise((a, b) => {
    resolve = a;
    reject = b;
  });
  return { promise, resolve, reject };
};
async function refreshWidget() {
  await act(async () => window.dispatchEvent(new Event('focus')));
}
async function openFirst() {
  render(<SupportWidget username="customer" onClose={vi.fn()} />);
  await screen.findByText('Nội dung 1');
}

describe('Customer loading and read recovery', () => {
  it('distinguishes pending list from successful empty result', async () => {
    const pending = deferred();
    api.getMySupportConversations.mockReturnValueOnce(pending.promise);
    render(<SupportWidget username="customer" onClose={vi.fn()} />);
    expect(screen.getByText('Đang tải danh sách hội thoại...')).toBeTruthy();
    expect(screen.queryByText(/Chưa có hội thoại/)).toBeNull();
    await act(async () => pending.resolve({ data: { content: [], last: true } }));
    expect(await screen.findByText(/Chưa có hội thoại/)).toBeTruthy();
  });
  it('retries a failed list without creating or sending anything', async () => {
    api.getMySupportConversations.mockRejectedValueOnce(new Error('synthetic'));
    render(<SupportWidget username="customer" onClose={vi.fn()} />);
    await screen.findByText('Không thể tải danh sách hội thoại.');
    await userEvent.click(screen.getByRole('button', { name: 'Thử lại danh sách' }));
    await screen.findByText('Nội dung 1');
    expect(screen.queryByText('Không thể tải danh sách hội thoại.')).toBeNull();
    expect(api.createSupportConversation).not.toHaveBeenCalled();
    expect(api.sendSupportMessage).not.toHaveBeenCalled();
  });
  it('announces detail loading and recovers failed details', async () => {
    const pending = deferred();
    api.getSupportConversation.mockReturnValueOnce(pending.promise);
    render(<SupportWidget username="customer" onClose={vi.fn()} />);
    await screen.findByText('Đang tải hội thoại...');
    await act(async () => pending.reject(new Error('synthetic')));
    await screen.findByText('Không thể tải hội thoại.');
    expect(screen.getByText('Nội dung 1')).toBeTruthy();
    await userEvent.click(screen.getByRole('button', { name: 'Thử lại hội thoại' }));
    await waitFor(() => expect(screen.queryByText('Không thể tải hội thoại.')).toBeNull());
  });
  it('keeps public messages when audit fails and clears only that error on recovery', async () => {
    api.getSupportEvents.mockRejectedValueOnce(new Error('synthetic'));
    await openFirst();
    expect(screen.getByText(/Tin nhắn vẫn có thể xem/)).toBeTruthy();
    await userEvent.click(screen.getByRole('button', { name: 'Thử lại hội thoại' }));
    await waitFor(() => expect(screen.queryByText(/Tin nhắn vẫn có thể xem/)).toBeNull());
  });
  it('keeps content and focus on background read failure then clears read error', async () => {
    await openFirst();
    const composer = screen.getByLabelText('Nội dung tin nhắn');
    composer.focus();
    api.getSupportMessages.mockRejectedValueOnce(new Error('synthetic'));
    await refreshWidget();
    await screen.findByText('Không thể tải tin nhắn.');
    expect(screen.getByText('Nội dung 1')).toBeTruthy();
    expect(document.activeElement).toBe(composer);
    await refreshWidget();
    await waitFor(() => expect(screen.queryByText('Không thể tải tin nhắn.')).toBeNull());
  });
  it('ignores old conversation responses after a quick selection', async () => {
    await openFirst();
    const pending = deferred();
    api.getSupportMessages.mockReturnValueOnce(pending.promise);
    await refreshWidget();
    await userEvent.click(screen.getByRole('combobox', { name: 'Lịch sử hội thoại' }));
    await userEvent.click(await screen.findByRole('option', { name: /#2 · Hội thoại 2/ }));
    await screen.findByText('Nội dung 2');
    await act(async () =>
      pending.resolve({
        data: {
          content: [{ id: 999, content: 'stale thread', sender: { username: 'customer' } }],
          last: true,
        },
      }),
    );
    expect(screen.queryByText('stale thread')).toBeNull();
    expect(screen.getByText('Nội dung 2')).toBeTruthy();
  });
});

describe('Customer focus and mutations', () => {
  it('focuses heading on keyboard opening, closes with Escape and restores connected launcher', async () => {
    const launcher = document.createElement('button');
    launcher.textContent = 'Synthetic launcher';
    document.body.append(launcher);
    launcher.getClientRects = () => [{}];
    launcher.focus();
    const close = vi.fn();
    const view = render(<SupportWidget username="customer" onClose={close} />);
    expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'SportHub Support' }));
    await screen.findByText('Nội dung 1');
    await userEvent.keyboard('{Escape}');
    expect(close).toHaveBeenCalledTimes(1);
    view.unmount();
    expect(document.activeElement).toBe(launcher);
    launcher.remove();
  });
  it('does not consume Escape reserved by the history combobox', async () => {
    const close = vi.fn();
    render(<SupportWidget username="customer" onClose={close} />);
    await screen.findByText('Nội dung 1');
    const combo = screen.getByRole('combobox', { name: 'Lịch sử hội thoại' });
    combo.focus();
    fireEvent.keyDown(combo, { key: 'Escape' });
    expect(close).not.toHaveBeenCalled();
  });
  it('retains failed draft/focus and does not retry mutations with read retry', async () => {
    await openFirst();
    api.sendSupportMessage.mockRejectedValueOnce(new Error('synthetic'));
    const composer = screen.getByLabelText('Nội dung tin nhắn');
    await userEvent.type(composer, 'Synthetic draft');
    await userEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }));
    await screen.findByText('Không thể gửi tin nhắn.');
    expect(composer.value).toBe('Synthetic draft');
    expect(document.activeElement).toBe(composer);
    await refreshWidget();
    expect(api.sendSupportMessage).toHaveBeenCalledTimes(1);
    expect(screen.getByText('Không thể gửi tin nhắn.')).toBeTruthy();
  });
  it('sends once on duplicate submits and restores composer after success on RESOLVED', async () => {
    api.getSupportConversation.mockResolvedValue({ data: { ...records[0], status: 'RESOLVED' } });
    await openFirst();
    const pending = deferred();
    api.sendSupportMessage.mockReturnValue(pending.promise);
    const composer = screen.getByLabelText('Nội dung tin nhắn');
    await userEvent.type(composer, 'Synthetic sent');
    const form = composer.closest('form');
    act(() => {
      fireEvent.submit(form);
      fireEvent.submit(form);
    });
    expect(api.sendSupportMessage).toHaveBeenCalledTimes(1);
    await act(async () =>
      pending.resolve({
        data: { id: 101, content: 'Synthetic sent', sender: { username: 'customer' } },
      }),
    );
    expect(await screen.findByText('Synthetic sent')).toBeTruthy();
    expect(composer.value).toBe('');
    expect(document.activeElement).toBe(composer);
  });
  it('creates once from empty list and preserves created selection', async () => {
    api.getMySupportConversations.mockResolvedValue({ data: { content: [], last: true } });
    render(<SupportWidget username="customer" onClose={vi.fn()} />);
    await screen.findByText(/Chưa có hội thoại/);
    api.createSupportConversation.mockResolvedValue({ data: records[0] });
    await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'), 'Synthetic initial');
    await userEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }));
    await screen.findByText('Nội dung 1');
    expect(api.createSupportConversation).toHaveBeenCalledTimes(1);
    expect(document.activeElement).toBe(screen.getByLabelText('Nội dung tin nhắn'));
  });
  it('allows focus outside the nonmodal panel and restores focus on reopen', async () => {
    const launcher = document.createElement('button');
    document.body.append(launcher);
    launcher.getClientRects = () => [{}];
    launcher.focus();
    const first = render(<SupportWidget username="customer" onClose={vi.fn()} />);
    await screen.findByText('Nội dung 1');
    launcher.focus();
    expect(document.activeElement).toBe(launcher);
    first.unmount();
    const reopened = render(<SupportWidget username="customer" onClose={vi.fn()} />);
    await screen.findByText('Nội dung 1');
    expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'SportHub Support' }));
    reopened.unmount();
    expect(document.activeElement).toBe(launcher);
    launcher.remove();
  });
});

describe('Customer measured scroll lifecycle (jsdom synthetic geometry)', () => {
  it('opens an overflowing conversation at the bottom', async () => {
    const pending = deferred();
    api.getSupportMessages.mockReturnValueOnce(pending.promise);
    render(<SupportWidget username="customer" onClose={vi.fn()} />);
    await screen.findByText('Đang tải hội thoại...');
    const pane = screen.getByLabelText('Nội dung hội thoại');
    Object.defineProperty(pane, 'scrollHeight', { value: 1200, configurable: true });
    await act(async () =>
      pending.resolve({
        data: {
          content: [{ id: 100, content: 'Initial overflow', sender: { username: 'staff' } }],
          last: true,
        },
      }),
    );
    expect(await screen.findByText('Initial overflow')).toBeTruthy();
    expect(pane.scrollTop).toBe(1200);
  });
  async function setupPane() {
    await openFirst();
    const pane = screen.getByLabelText('Nội dung hội thoại');
    let height = 1000;
    Object.defineProperty(pane, 'scrollHeight', { get: () => height, configurable: true });
    Object.defineProperty(pane, 'clientHeight', { value: 200, configurable: true });
    return {
      pane,
      setHeight: (v) => {
        height = v;
      },
    };
  }
  it('follows incoming data near bottom but preserves reading position otherwise', async () => {
    const { pane, setHeight } = await setupPane();
    pane.scrollTop = 790;
    fireEvent.scroll(pane);
    setHeight(1200);
    api.getSupportMessages.mockResolvedValue({
      data: {
        content: [{ id: 101, content: 'Incoming one', sender: { username: 'staff' } }],
        last: true,
      },
    });
    await refreshWidget();
    await screen.findByText('Incoming one');
    expect(pane.scrollTop).toBe(1200);
    pane.scrollTop = 100;
    fireEvent.scroll(pane);
    setHeight(1400);
    api.getSupportMessages.mockResolvedValue({
      data: {
        content: [{ id: 102, content: 'Incoming two', sender: { username: 'staff' } }],
        last: true,
      },
    });
    await refreshWidget();
    await screen.findByText('Incoming two');
    expect(pane.scrollTop).toBe(100);
    await refreshWidget();
    expect(pane.scrollTop).toBe(100);
  });
  it('preserves approximate viewport when older messages prepend', async () => {
    api.getSupportMessages.mockResolvedValueOnce({
      data: {
        content: [{ id: 100, content: 'Nội dung 1', sender: { username: 'customer' } }],
        last: false,
      },
    });
    const { pane, setHeight } = await setupPane();
    pane.scrollTop = 100;
    fireEvent.scroll(pane);
    api.getSupportMessages.mockImplementationOnce(() => {
      setHeight(1000);
      return Promise.resolve({
        data: {
          content: [{ id: 50, content: 'Older synthetic', sender: { username: 'customer' } }],
          last: true,
        },
      });
    });

    let reads = 0;
    Object.defineProperty(pane, 'scrollHeight', {
      get: () => (++reads === 1 ? 1000 : 1300),
      configurable: true,
    });
    await userEvent.click(screen.getByRole('button', { name: 'Tin nhắn cũ hơn' }));
    await screen.findByText('Older synthetic');
    expect(pane.scrollTop).toBe(400);
    expect(api.getSupportMessages).toHaveBeenCalledWith(1, 1, 30);
  });
  it('does not scroll a failed send as if it succeeded', async () => {
    const { pane } = await setupPane();
    pane.scrollTop = 100;
    fireEvent.scroll(pane);
    api.sendSupportMessage.mockRejectedValueOnce(new Error('synthetic'));
    await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'), 'Failed synthetic');
    await userEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }));
    await screen.findByText('Không thể gửi tin nhắn.');
    expect(pane.scrollTop).toBe(100);
    expect(screen.queryByText('Failed synthetic', { selector: 'p' })).toBeNull();
  });
});
