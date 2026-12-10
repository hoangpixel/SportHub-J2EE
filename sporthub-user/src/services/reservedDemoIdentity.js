const demoUsername = /^(admin01|owner01|staff01|user(0[1-9]|1[0-9]|20))$/i;
const demoEmail = /^(admin01|owner01|staff01|user(0[1-9]|1[0-9]|20))@example\.com$/i;

export function reservedDemoIdentityErrors({ username, email }) {
  if (import.meta.env.VITE_VERCEL_ENV !== 'production') return {};

  const errors = {};
  if (demoUsername.test((username ?? '').trim())) {
    errors.username =
      'Tên đăng nhập này được dành riêng cho môi trường thử nghiệm. Vui lòng chọn tên khác.';
  }
  if (demoEmail.test((email ?? '').trim())) {
    errors.email =
      'Email này được dành riêng cho môi trường thử nghiệm. Vui lòng sử dụng email khác.';
  }
  return errors;
}
