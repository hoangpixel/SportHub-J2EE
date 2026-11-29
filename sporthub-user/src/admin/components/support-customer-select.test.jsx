import { useRef, useState } from "react";
import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, waitFor, act } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import SupportCustomerSelect from "./support-customer-select";
import { searchSupportCustomers } from "@/services/supportService";
vi.mock("@/services/supportService", () => ({
  searchSupportCustomers: vi.fn(),
}));
const hoang = { id: 1, fullName: "Phạm Minh Hoàng", username: "google123" },
  other = { id: 2, fullName: "Khách khác", username: "other" };
function Harness() {
  const dialog = useRef(null),
    [value, setValue] = useState(null);
  return (
    <dialog open ref={dialog}>
      <SupportCustomerSelect
        value={value}
        onChange={setValue}
        portalContainer={dialog}
      />
      <span data-testid="selection">{value?.id || ""}</span>
    </dialog>
  );
}
beforeEach(() => {
  searchSupportCustomers.mockReset();
});
describe("Customer dropdown with integrated search", () => {
  it("searches inside the dropdown, selects the full name and keeps the popup in the dialog", async () => {
    const user = userEvent.setup();
    searchSupportCustomers.mockImplementation((keyword) =>
      Promise.resolve({
        data: { content: keyword ? [hoang] : [other], last: true },
      }),
    );
    render(<Harness />);
    const trigger = screen.getByRole("combobox", { name: "Khách hàng" });
    expect(
      screen.queryByPlaceholderText("Tên, username hoặc email..."),
    ).toBeNull();
    await user.click(trigger);
    const input = await screen.findByPlaceholderText(
      "Tên, username hoặc email...",
    );
    await user.type(input, "Hoàng");
    const option = await screen.findByRole("option", {
      name: /Phạm Minh Hoàng/,
    });
    expect(option.closest("dialog")).not.toBeNull();
    await user.click(option);
    await waitFor(() =>
      expect(screen.getByTestId("selection").textContent).toBe("1"),
    );
    expect(trigger.textContent).toContain("Phạm Minh Hoàng");
    expect(trigger.textContent).not.toContain("google123");
  });
  it("loads more options within the same dropdown", async () => {
    const user = userEvent.setup();
    searchSupportCustomers.mockImplementation((q, page) =>
      Promise.resolve({
        data: { content: page ? [hoang] : [other], last: page > 0 },
      }),
    );
    render(<Harness />);
    await user.click(screen.getByRole("combobox", { name: "Khách hàng" }));
    await screen.findByRole("option", { name: /Khách khác/ });
    await user.click(
      screen.getByRole("button", { name: "Tải thêm khách hàng" }),
    );
    await screen.findByRole("option", { name: /Phạm Minh Hoàng/ });
    expect(screen.getAllByRole("option")).toHaveLength(2);
  });
  it("does not replace newer search results with a late response", async () => {
    let finishOld;
    const user = userEvent.setup();
    searchSupportCustomers.mockImplementation((keyword) =>
      keyword === "old"
        ? new Promise((resolve) => {
            finishOld = resolve;
          })
        : Promise.resolve({
            data: { content: keyword === "new" ? [hoang] : [], last: true },
          }),
    );
    render(<Harness />);
    await user.click(screen.getByRole("combobox", { name: "Khách hàng" }));
    const input = await screen.findByPlaceholderText(
      "Tên, username hoặc email...",
    );
    await user.type(input, "old");
    await waitFor(() => expect(finishOld).toBeTypeOf("function"));
    await user.clear(input);
    await user.type(input, "new");
    await screen.findByRole("option", { name: /Phạm Minh Hoàng/ });
    await act(async () =>
      finishOld({ data: { content: [other], last: true } }),
    );
    expect(screen.queryByRole("option", { name: /Khách khác/ })).toBeNull();
  });
});
