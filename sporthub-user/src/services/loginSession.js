import Swal from "sweetalert2";
export async function finishLogin(data, navigate) {
  localStorage.setItem("accessToken", data.accessToken);
  await Swal.fire({
    icon: "success",
    title: "Đăng nhập thành công!",
    text:
      "Chào mừng " +
      (data.fullName?.trim() || "bạn") +
      " trở lại với SportHub.",
    timer: 1500,
    showConfirmButton: false,
  });
  navigate("/");
}
