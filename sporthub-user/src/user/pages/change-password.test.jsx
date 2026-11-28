// Test feature state separately from SweetAlert presentation (covered by sweet-notice.test.jsx).
vi.mock('@/components/shared/sweet-notice', () => ({ default: ({ children, icon }) => <div role={icon === 'success' ? 'status' : 'alert'}>{children}</div> }));
import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import UserChangePasswordPage from "./change-password";
import axiosClient from "@/config/axiosClient";
import Swal from "sweetalert2";
vi.mock("@/config/axiosClient", () => ({
  default: { get: vi.fn(), put: vi.fn() },
}));
vi.mock("sweetalert2", () => ({
  default: { fire: vi.fn().mockResolvedValue({}) },
}));
vi.mock("./profile", () => ({ ProfileSidebar: () => <aside>Hồ sơ</aside> }));
const mount = async (open = true) => {
  render(
    <MemoryRouter>
      <UserChangePasswordPage />
    </MemoryRouter>,
  );
  if (open) await userEvent.click(await screen.findByRole('button', { name: 'Đổi mật khẩu' }));
};
beforeEach(() => {
  axiosClient.get
    .mockReset()
    .mockResolvedValue({ data: { hasPassword: false } });
  axiosClient.put
    .mockReset()
    .mockResolvedValue({ data: { message: "Đổi mật khẩu thành công" } });
  Swal.fire.mockClear();
  localStorage.setItem("accessToken", "fixture");
});
async function fill(
  user,
  password = "FirstPassword123!",
  confirmation = password,
) {
  await user.type(await screen.findByLabelText("Mật khẩu mới"), password);
  await user.type(screen.getByLabelText("Xác nhận mật khẩu mới"), confirmation);
}
describe("Password setup for a Google-only account", () => {
  it("hides the old password, submits two new passwords, then requires the old password for later changes", async () => {
    const user = userEvent.setup();
    await mount();
    await fill(user);
    expect(screen.queryByLabelText("Mật khẩu hiện tại")).toBeNull();
    await user.click(screen.getByRole("button", { name: "Cập nhật mật khẩu" }));
    await waitFor(() =>
      expect(axiosClient.put).toHaveBeenCalledWith("/users/me/password", {
        newPassword: "FirstPassword123!",
        confirmPassword: "FirstPassword123!",
      }),
    );
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    await user.click(screen.getByRole('button', { name: 'Đổi mật khẩu' }));
    expect(await screen.findByLabelText("Mật khẩu hiện tại")).not.toBeNull();
    expect(screen.getByLabelText("Mật khẩu mới").value).toBe("");
  });
  it("keeps current-password confirmation for an existing password account", async () => {
    axiosClient.get.mockResolvedValue({ data: { hasPassword: true } });
    const user = userEvent.setup();
    await mount();
    await user.type(
      await screen.findByLabelText("Mật khẩu hiện tại"),
      "OldPassword123!",
    );
    await fill(user, "NewPassword123!");
    await user.click(screen.getByRole("button", { name: "Cập nhật mật khẩu" }));
    await waitFor(() =>
      expect(axiosClient.put).toHaveBeenCalledWith("/users/me/password", {
        oldPassword: "OldPassword123!",
        newPassword: "NewPassword123!",
        confirmPassword: "NewPassword123!",
      }),
    );
  });
  it("does not submit when the confirmation differs", async () => {
    const user = userEvent.setup();
    await mount();
    await fill(user, "FirstPassword123!", "AnotherPassword123!");
    await user.click(screen.getByRole("button", { name: "Cập nhật mật khẩu" }));
    expect(axiosClient.put).not.toHaveBeenCalled();
    expect((await screen.findAllByRole('alert'))[0].textContent).toContain('Mật khẩu xác nhận không khớp');
  });
  it("refreshes password presence if a first password was set in another session", async () => {
    axiosClient.get
      .mockResolvedValueOnce({ data: { hasPassword: false } })
      .mockResolvedValue({ data: { hasPassword: true } });
    axiosClient.put.mockRejectedValueOnce({
      response: { data: { message: "Vui lòng nhập mật khẩu hiện tại" } },
    });
    const user = userEvent.setup();
    await mount();
    await fill(user);
    await user.click(screen.getByRole("button", { name: "Cập nhật mật khẩu" }));
    expect(await screen.findByLabelText("Mật khẩu hiện tại")).not.toBeNull();
  });
  it("does not assume a password is absent when an older backend omits the flag", async () => {
    axiosClient.get.mockResolvedValue({ data: {} });
    await mount();
    expect(await screen.findByLabelText("Mật khẩu hiện tại")).not.toBeNull();
  });
  it("does not expose the password form if account status cannot be loaded", async () => {
    axiosClient.get.mockRejectedValueOnce(new Error("Offline"));
    await mount(false);
    expect(await screen.findByRole("alert")).not.toBeNull();
    expect(screen.queryByLabelText("Mật khẩu mới")).toBeNull();
    expect(axiosClient.put).not.toHaveBeenCalled();
  });
});
