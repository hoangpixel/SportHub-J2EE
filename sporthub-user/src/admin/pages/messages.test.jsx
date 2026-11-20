import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, waitFor, act } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MessagesPage from "./messages";
import * as api from "@/services/supportService";
import axiosClient from "@/config/axiosClient";
const socket = vi.hoisted(() => ({ connect: null, notify: null }));
vi.mock("@/services/supportSocket", () => ({
  createSupportSocket: (token, connect) => {
    socket.connect = connect;
    return { activate() {}, deactivate() {} };
  },
  subscribeSupportInbox: (client, notify) => {
    socket.notify = notify;
    return { unsubscribe() {} };
  },
}));
vi.mock("@/components/shared", () => ({
  PageHeader: ({ children }) => <header>{children}</header>,
}));
vi.mock("@/config/axiosClient", () => ({ default: { get: vi.fn() } }));
vi.mock("sweetalert2", () => ({
  default: { fire: vi.fn().mockResolvedValue({}) },
}));
vi.mock("@/services/supportService", () => ({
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
  fullName: "Nhân viên B",
  roles: ["STAFF"],
  permissions: ["VIEW_SUPPORT", "MANAGE_SUPPORT"],
};
const conversation = {
  id: 1,
  subject: "Thanh toán",
  status: "OPEN",
  customer: { id: 2, fullName: "Khách hàng A", username: "customer" },
  assignedStaff: null,
  lastMessageAt: "2026-11-04T21:00:00",
};
const first = {
  id: 1,
  content: "Tin nhắn đang mở",
  sender: conversation.customer,
  sentAt: "2026-11-04T21:00:00",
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
  localStorage.setItem("accessToken", "fixture");
  socket.connect = null;
  socket.notify = null;
});
describe("Admin realtime conversation", () => {
  it("keeps message DOM and the list visible during a delayed realtime refresh", async () => {
    render(<MessagesPage />);
    const message = await screen.findByText(first.content);
    await act(async () => socket.connect());
    await waitFor(() => expect(socket.notify).toBeTypeOf("function"));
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
    await waitFor(() => expect(finish).toBeTypeOf("function"));
    expect(screen.getByText(first.content)).toBe(message);
    expect(screen.queryByText("Đang tải tin nhắn...")).toBeNull();
    expect(screen.queryByText("Đang tải hội thoại...")).toBeNull();
    await act(async () => finish({ data: { content: [first], last: true } }));
    expect(screen.getByText(first.content)).toBe(message);
  });
  it("allows replying without claiming, updates the operator and deduplicates REST plus realtime", async () => {
    const user = userEvent.setup();
    render(<MessagesPage />);
    await screen.findByText(first.content);
    const input = screen.getByPlaceholderText("Nhập tin nhắn...");
    expect(screen.queryByRole("button", { name: "Nhận xử lý" })).toBeNull();
    const reply = {
      id: 2,
      content: "Nhân viên trả lời ngay",
      sender: operator,
      sentAt: "2026-11-04T21:00:01",
    };
    api.sendStaffSupportMessage.mockResolvedValue({ data: reply });
    await user.type(input, reply.content);
    await user.click(screen.getByRole("button", { name: "Gửi tin nhắn" }));
    await screen.findByText(reply.content);
    expect(api.sendStaffSupportMessage).toHaveBeenCalledWith(1, reply.content);
    expect(screen.getAllByText("Nhân viên B").length).toBeGreaterThan(0);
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
    await waitFor(() =>
      expect(screen.getAllByText(reply.content)).toHaveLength(1),
    );
  });
});
