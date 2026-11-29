import SupportCustomerSelect from "./support-customer-select";
import { useEffect, useRef, useState } from "react";
import { createStaffSupportConversation } from "@/services/supportService";
export default function CreateSupportDialog({ onClose, onCreated }) {
  const ref = useRef(null);
  const returnFocus = useRef(document.activeElement);
  const [customer, setCustomer] = useState(null);
  const [topic, setTopic] = useState("Đặt sân"),
    [title, setTitle] = useState(""),
    [text, setText] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  useEffect(() => {
    ref.current.showModal();
    return () => {
      const trigger = returnFocus.current;
      if (trigger?.isConnected && trigger.getClientRects().length && !trigger.disabled)
        trigger.focus({ preventScroll: true });
    };
  }, []);
  const dismiss = () => {
    if (busy) return;
    ref.current.close();
    onClose();
  };
  const submit = async (e) => {
    e.preventDefault();
    if (busy) return;
    if (!customer || !text.trim()) {
      setError("Chọn khách hàng và nhập nội dung tin nhắn.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const { data } = await createStaffSupportConversation({
        customerUserId: customer.id,
        subject: title.trim() ? topic + " · " + title.trim() : topic,
        initialMessage: text.trim(),
      });
      ref.current.close();
      onCreated(data);
    } catch (e) {
      setError(e.response?.data?.message || "Không thể tạo hội thoại.");
    } finally {
      setBusy(false);
    }
  };
  return (
    <dialog
      ref={ref}
      onCancel={(e) => {
        e.preventDefault();
        dismiss();
      }}
      aria-labelledby="create-support-title"
      className="m-auto w-[calc(100%-2rem)] max-w-lg max-h-[90vh] overflow-y-auto rounded-2xl border border-border bg-card p-6 text-foreground shadow-xl backdrop:bg-black/50"
    >
      <form onSubmit={submit} className="space-y-4">
        <h2 id="create-support-title" className="text-lg font-bold">
          Tạo cuộc hội thoại mới
        </h2>
        <SupportCustomerSelect
          value={customer}
          onChange={setCustomer}
          disabled={busy}
          portalContainer={ref}
        />
        <label className="block text-sm font-semibold">
          Chủ đề
          <select
            value={topic}
            onChange={(e) => setTopic(e.target.value)}
            className="mt-1 block w-full rounded-lg border border-input bg-background p-2"
          >
            {["Đặt sân", "Thanh toán", "Giải đấu", "Tài khoản", "Khác"].map(
              (t) => (
                <option key={t}>{t}</option>
              ),
            )}
          </select>
        </label>
        <label className="block text-sm">
          Tiêu đề chi tiết (tùy chọn)
          <input
            value={title}
            maxLength={170}
            onChange={(e) => setTitle(e.target.value)}
            className="mt-1 block w-full rounded-lg border border-input bg-background p-2"
          />
        </label>
        <label className="block text-sm font-semibold">
          Nội dung tin nhắn
          <textarea
            required
            rows={4}
            maxLength={10000}
            value={text}
            onChange={(e) => setText(e.target.value)}
            className="mt-1 block w-full rounded-lg border border-input bg-background p-2"
          />
        </label>
        {error && (
          <p role="alert" className="text-sm text-destructive">
            {error}
          </p>
        )}
        <div className="flex justify-end gap-3">
          <button
            type="button"
            disabled={busy}
            onClick={dismiss}
            className="rounded-lg border border-border px-4 py-2 text-sm hover:bg-muted"
          >
            Hủy
          </button>
          <button
            disabled={busy || !customer || !text.trim()}
            className="rounded-lg bg-primary px-4 py-2 text-sm font-bold text-primary-foreground hover:brightness-95 focus-visible:outline-2 disabled:opacity-50"
          >
            {busy ? "Đang tạo..." : "Tạo & gửi tin nhắn"}
          </button>
        </div>
      </form>
    </dialog>
  );
}
