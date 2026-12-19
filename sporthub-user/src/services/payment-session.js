export const paymentSessionToken = () => localStorage.getItem('accessToken');

export function subscribePaymentSession(listener) {
  window.addEventListener('storage', listener);
  window.addEventListener('focus', listener);
  const timer = setInterval(listener, 500);
  return () => {
    window.removeEventListener('storage', listener);
    window.removeEventListener('focus', listener);
    clearInterval(timer);
  };
}
