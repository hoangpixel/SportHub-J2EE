import SweetNotice from '@/components/shared/sweet-notice';
import { useEffect, useRef, useState } from "react";
import axiosClient from "@/config/axiosClient";
let scriptPromise;
function loadGoogle() {
  if (window.google?.accounts?.id) return Promise.resolve();
  if (!scriptPromise)
    scriptPromise = new Promise((resolve, reject) => {
      const script = document.createElement("script");
      script.src = "https://accounts.google.com/gsi/client?hl=vi";
      script.async = true;
      script.onload = resolve;
      script.onerror = () => {
        scriptPromise = null;
        script.remove();
        reject(new Error("Không thể tải Google. Vui lòng thử lại."));
      };
      document.head.appendChild(script);
    });
  return scriptPromise;
}
export default function GoogleSignIn({
  onSuccess,
  currentPassword,
  linking = false,
}) {
  const ref = useRef(null);
  const latest = useRef({ onSuccess, currentPassword });
  latest.current = { onSuccess, currentPassword };
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const busyRef = useRef(false);
  const clientId = import.meta.env.VITE_GOOGLE_CLIENT_ID;
  useEffect(() => {
    let disposed = false;
    if (!clientId) {
      setError("Đăng nhập Google chưa được cấu hình.");
      return;
    }
    loadGoogle()
      .then(() => {
        if (disposed) return;
        window.google.accounts.id.initialize({
          client_id: clientId,
          auto_select: false,
          callback: async ({ credential }) => {
            if (disposed || busyRef.current) return;
            if (linking && !latest.current.currentPassword?.trim()) {
              setError("Nhập mật khẩu hiện tại để xác nhận liên kết.");
              return;
            }
            busyRef.current = true;
            setBusy(true);
            setError("");
            try {
              const { data } = await axiosClient.post(
                linking ? "/auth/google/link" : "/auth/google",
                {
                  idToken: credential,
                  ...(linking
                    ? { currentPassword: latest.current.currentPassword }
                    : {}),
                },
              );
              await latest.current.onSuccess?.(data);
            } catch (err) {
              setError(
                err.response?.data?.message ||
                  "Không thể đăng nhập hoặc liên kết Google.",
              );
            } finally {
              busyRef.current = false;
              if (!disposed) setBusy(false);
            }
          },
        });
        window.google.accounts.id.renderButton(ref.current, {
          type: "standard",
          theme: "outline",
          size: "large",
          text: "continue_with",
          locale: "vi",
          width: Math.min(ref.current.clientWidth || 300, 400),
        });
      })
      .catch((err) => {
        if (!disposed) setError(err.message);
      });
    return () => {
      disposed = true;
    };
  }, [clientId, linking]);
  return (
    <div className="space-y-2">
      <div
        ref={ref}
        className={busy ? "pointer-events-none opacity-60" : ""}
        aria-label="Tiếp tục với Google"
      />
      {busy && (
        <p className="text-xs text-muted-foreground">Đang xác minh Google...</p>
      )}
      {error && (
        <SweetNotice>
          {error}
        </SweetNotice>
      )}
    </div>
  );
}
