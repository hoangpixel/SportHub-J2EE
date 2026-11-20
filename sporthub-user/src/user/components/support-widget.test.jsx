import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import SupportWidget from "./support-widget";
import * as api from "@/services/supportService";
vi.mock("@/services/supportService", () => ({
  getMySupportConversations: vi.fn(),
  createSupportConversation: vi.fn(),
  getSupportMessages: vi.fn(),
  sendSupportMessage: vi.fn(),
  getSupportConversation: vi.fn(),
  getSupportEvents: vi.fn(),
}));
vi.mock("@/services/supportSocket", () => ({
  createSupportSocket: () => ({ activate() {}, deactivate() {} }),
  subscribeSupportInbox: vi.fn(),
}));
const records = Array.from({ length: 45 }, (_, i) => ({
  id: i + 1,
  subject: "Hội thoại " + (i + 1),
  status: i === 44 ? "CLOSED" : "OPEN",
  lastMessageAt: "2026-11-04T21:00:00",
  assignedStaff: { id: 90, fullName: "Nguyễn Văn A", roles: ["USER", "ADMIN"] },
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
  api.getSupportConversation.mockImplementation((id) =>
    Promise.resolve({ data: records[id - 1] }),
  );
  api.getSupportMessages.mockImplementation((id) =>
    Promise.resolve({
      data: {
        content: [
          {
            id: id * 100,
            content: "Nội dung " + id,
            sender: { username: "customer" },
          },
        ],
        last: true,
      },
    }),
  );
  api.getSupportEvents.mockResolvedValue({ data: { content: [], last: true } });
  localStorage.setItem("accessToken", "fixture");
});
describe("User conversation history", () => {
  it("searches inside the history dropdown and finds a conversation beyond the first page", async () => {
    const user = userEvent.setup();
    render(<SupportWidget username="customer" onClose={() => {}} />);
    await screen.findByText("Nội dung 1");
    const trigger = screen.getByRole("combobox", { name: "Lịch sử hội thoại" });
    expect(
      screen.queryByPlaceholderText("Tìm chủ đề, mã hoặc trạng thái..."),
    ).toBeNull();
    await user.click(trigger);
    await waitFor(() => expect(screen.getAllByRole("option")).toHaveLength(20));
    await user.type(
      await screen.findByRole("combobox", { name: "Tìm hội thoại" }),
      "Hoi thoai 35",
    );
    const option = await screen.findByRole("option", {
      name: /#35 · Hội thoại 35/,
    });
    expect(api.getMySupportConversations).toHaveBeenCalledWith(1, 20);
    await user.click(option);
    await screen.findByText("Nội dung 35");
    expect(screen.queryByText("Nội dung 1")).toBeNull();
    expect(trigger.textContent).toContain("Hội thoại 35");
  });
  it("shows only the responsible person name and keeps a selected closed thread read-only", async () => {
    const user = userEvent.setup();
    render(<SupportWidget username="customer" onClose={() => {}} />);
    await screen.findByText("Nội dung 1");
    expect(screen.getByText("Nguyễn Văn A").parentElement.textContent).toBe(
      "Người phụ trách: Nguyễn Văn A",
    );
    expect(screen.queryByText(/USER, ADMIN/)).toBeNull();
    await user.click(
      screen.getByRole("combobox", { name: "Lịch sử hội thoại" }),
    );
    await user.click(
      await screen.findByRole("button", { name: "Tải thêm hội thoại" }),
    );
    await waitFor(() => expect(screen.getAllByRole("option")).toHaveLength(40));
    await user.click(
      screen.getByRole("button", { name: "Tải thêm hội thoại" }),
    );
    await screen.findByRole("option", { name: /#45 · Hội thoại 45/ });
    await user.click(
      screen.getByRole("option", { name: /#45 · Hội thoại 45/ }),
    );
    await screen.findByText("Nội dung 45");
    expect(
      screen.queryByRole("textbox", { name: "Nội dung tin nhắn" }),
    ).toBeNull();
  });
  it("reports an empty search after all history pages and does not create a conversation", async () => {
    const user = userEvent.setup();
    render(<SupportWidget username="customer" onClose={() => {}} />);
    await screen.findByText("Nội dung 1");
    await user.click(
      screen.getByRole("combobox", { name: "Lịch sử hội thoại" }),
    );
    await user.type(
      await screen.findByRole("combobox", { name: "Tìm hội thoại" }),
      "Khong ton tai",
    );
    await screen.findByText("Không tìm thấy hội thoại.");
    await waitFor(() =>
      expect(
        screen.queryByRole("button", { name: "Tải thêm hội thoại" }),
      ).toBeNull(),
    );
    expect(screen.queryAllByRole("option")).toHaveLength(0);
    expect(api.createSupportConversation).not.toHaveBeenCalled();
  });
});
