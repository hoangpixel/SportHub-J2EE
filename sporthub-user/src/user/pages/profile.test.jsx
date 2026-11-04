import { it, expect, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import UserProfilePage from "./profile";
import axiosClient from "@/config/axiosClient";
vi.mock("@/config/axiosClient", () => ({ default: { get: vi.fn() } }));
it("shows the saved full name and no Google account linking section", async () => {
  localStorage.setItem("accessToken", "fixture");
  axiosClient.get.mockResolvedValue({
    data: {
      id: 1,
      username: "google123456789",
      fullName: "Phạm Minh Hoàng",
      email: "fixture@example.invalid",
      hasPassword: false,
    },
  });
  render(
    <MemoryRouter>
      <UserProfilePage />
    </MemoryRouter>,
  );
  await screen.findByRole("heading", { name: "Phạm Minh Hoàng" });
  expect(screen.queryByText("Liên kết tài khoản Google")).toBeNull();
});
