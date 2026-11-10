import Swal from "sweetalert2";
export async function finishLogin(data, navigate, redirectTo) {
  localStorage.setItem("accessToken", data.accessToken);
  localStorage.setItem("user", JSON.stringify(data));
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
  const operator = (data.roles || []).some(role => ['ADMIN','STAFF','OWNER','ROLE_ADMIN','ROLE_STAFF','ROLE_OWNER'].includes(role));
  navigate(redirectTo || (operator ? '/admin' : '/'), { replace: true });
}
