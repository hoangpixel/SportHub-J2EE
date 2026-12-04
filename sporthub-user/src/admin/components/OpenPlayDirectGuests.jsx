import { useEffect, useRef, useState } from 'react';
import { UserPlus, Phone, UserRound, ShieldCheck, History } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { openPlayManagement as api } from '@/services/open-play-management';
const stamp = (value) => (value ? value.slice(0, 16).replace('T', ' ') : '—');
const message = (e) =>
  e.response?.data?.message ||
  'Chưa xác định kết quả. Cập nhật danh sách để kiểm tra; không gửi lại thao tác.';
export default function OpenPlayDirectGuests({
  session,
  disabled = false,
  onUpdated,
  onBusyChange,
}) {
  const id = session.id,
    key = `sporthub.openplay.guests.${id}`;
  const [guests, setGuests] = useState(null),
    [form, setForm] = useState(false),
    [name, setName] = useState(''),
    [phone, setPhone] = useState(''),
    [notes, setNotes] = useState(''),
    [confirmed, setConfirmed] = useState(false),
    [removing, setRemoving] = useState(null),
    [reason, setReason] = useState(''),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [busy, setBusy] = useState(false),
    [pending, setPending] = useState(false);
  const lock = useRef(false),
    alive = useRef(true);
  function intent() {
    try {
      return JSON.parse(sessionStorage.getItem(key) || 'null');
    } catch {
      return { unknown: true };
    }
  }
  async function reload(signal) {
    const data = await api.guests(id, signal);
    if (!Array.isArray(data)) throw Error('INVALID_RESPONSE');
    if (!alive.current || signal?.aborted) return;
    setGuests(data);
    const old = intent();
    if (old) {
      const found = data.find((g) =>
        old.kind === 'add' ? g.commandId === old.commandId : g.id === old.guestId && g.removedAt,
      );
      if (found) {
        await onUpdated();
        sessionStorage.removeItem(key);
        if (!alive.current) return;
        setPending(false);
        setForm(false);
        setRemoving(null);
        setConfirmed(false);
        setNotice(
          old.kind === 'add' ? 'Đã thêm khách trực tiếp.' : 'Đã gỡ khách và giải phóng một suất.',
        );
      } else setPending(true);
    }
  }
  useEffect(() => {
    alive.current = true;
    const request = new AbortController();
    setPending(!!intent());
    reload(request.signal).catch((e) => {
      if (!request.signal.aborted) setError(message(e));
    });
    return () => {
      alive.current = false;
      request.abort();
    };
  }, [id]);
  useEffect(() => {
    onBusyChange?.(busy);
  }, [busy, onBusyChange]);
  async function refresh() {
    if (lock.current) return;
    setBusy(true);
    setError('');
    try {
      await reload();
      await onUpdated();
    } catch (e) {
      if (alive.current) setError(message(e));
    } finally {
      if (alive.current) setBusy(false);
    }
  }
  async function mutate(event, kind) {
    event.preventDefault();
    if (
      lock.current ||
      busy ||
      disabled ||
      pending ||
      (kind === 'add' && (!confirmed || !name.trim() || !phone.trim() || !session.canJoin)) ||
      (kind === 'remove' && (!reason.trim() || !session.canLeave))
    )
      return;
    lock.current = true;
    setBusy(true);
    setError('');
    setNotice('');
    let marked = false;
    try {
      const command =
        kind === 'add' ? { kind, commandId: crypto.randomUUID() } : { kind, guestId: removing.id };
      sessionStorage.setItem(key, JSON.stringify(command));
      marked = true;
      setPending(true);
      if (kind === 'add')
        await api.addGuest(id, {
          commandId: command.commandId,
          name: name.trim(),
          phone: phone.trim(),
          notes: notes.trim() || null,
        });
      else await api.removeGuest(id, removing.id, reason.trim());
      await reload();
      if (alive.current) {
        setName('');
        setPhone('');
        setNotes('');
        setReason('');
      }
    } catch (e) {
      if (alive.current) {
        setError(message(e));
        if (!marked || (e.response && e.response.status >= 400 && e.response.status < 500)) {
          sessionStorage.removeItem(key);
          setPending(false);
        }
      }
    } finally {
      lock.current = false;
      if (alive.current) setBusy(false);
    }
  }
  const active = guests?.filter((g) => !g.removedAt) || [],
    removed = guests?.filter((g) => g.removedAt) || [];
  return (
    <section className="aop-direct-guests" aria-label="Khách tham gia trực tiếp">
      <div className="aop-guest-heading">
        <div>
          <h3>
            <UserRound size={18} />
            Khách trực tiếp <span>{active.length}</span>
          </h3>
          <p>Khách đến sân, không cần tài khoản SportHub.</p>
        </div>
        <Button
          variant="outline"
          size="sm"
          disabled={busy || disabled || pending || !guests || !session.canJoin}
          onClick={() => {
            setForm((v) => !v);
            setRemoving(null);
            setError('');
          }}
        >
          <UserPlus size={15} />
          Thêm khách trực tiếp
        </Button>
      </div>
      <p className="aop-guest-privacy">
        <ShieldCheck size={14} />
        Số điện thoại chỉ hiển thị trong phạm vi quản lý sân.
      </p>
      {error && (
        <p role="alert" className="aop-error">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="aop-guest-notice">
          {notice}
        </p>
      )}
      {pending && (
        <p role="alert" className="aop-error">
          Đang chờ đối chiếu thao tác trước. Cập nhật danh sách trước khi tiếp tục.
        </p>
      )}
      {!session.canJoin && (
        <p className="aop-guest-hint">
          {session.remainingSlots === 0
            ? 'Kèo đã đủ người. Không thể thêm khách.'
            : 'Kèo không còn nhận người. Không thể thêm khách.'}
        </p>
      )}
      {form && (
        <form className="aop-guest-form" onSubmit={(e) => mutate(e, 'add')}>
          <h4>Thông tin khách tham gia</h4>
          <div className="aop-guest-fields">
            <label>
              Họ tên khách
              <Input
                required
                maxLength={100}
                value={name}
                onChange={(e) => setName(e.target.value)}
                disabled={busy || pending || disabled}
                autoComplete="off"
                placeholder="Ví dụ: Nguyễn Văn An"
              />
            </label>
            <label>
              Số điện thoại
              <Input
                required
                type="tel"
                maxLength={30}
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
                disabled={busy || pending || disabled}
                autoComplete="off"
                placeholder="090… hoặc +84…"
              />
            </label>
          </div>
          <label>
            Ghi chú
            <textarea
              maxLength={500}
              rows={2}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              disabled={busy || pending || disabled}
              placeholder="Thông tin cần lưu ý khi liên hệ…"
            />
          </label>
          <label className="aop-confirm">
            <input
              type="checkbox"
              required
              checked={confirmed}
              onChange={(e) => setConfirmed(e.target.checked)}
              disabled={busy || pending || disabled}
            />
            Khách này chưa nằm trong nhóm có sẵn và sẽ chiếm một suất.
          </label>
          <div className="flex flex-wrap gap-2">
            <Button
              type="submit"
              disabled={
                busy ||
                pending ||
                disabled ||
                !session.canJoin ||
                !confirmed ||
                !name.trim() ||
                !phone.trim()
              }
            >
              {busy ? 'Đang lưu…' : 'Xác nhận thêm khách'}
            </Button>
            <Button
              variant="ghost"
              type="button"
              disabled={busy || pending}
              onClick={() => setForm(false)}
            >
              Quay lại
            </Button>
          </div>
        </form>
      )}
      {!guests ? (
        <p role="status">Đang tải khách trực tiếp…</p>
      ) : !active.length ? (
        <p className="aop-guest-hint">Chưa có khách trực tiếp.</p>
      ) : (
        <ul className="aop-guest-list">
          {active.map((g) => (
            <li key={g.id}>
              <span className="aop-guest-avatar">
                <UserRound size={18} />
              </span>
              <div>
                <strong>{g.name}</strong>
                <span className="aop-guest-tag">Khách trực tiếp</span>
                <a href={'tel:' + g.phone}>
                  <Phone size={13} />
                  {g.phone}
                </a>
                {g.notes && <p>{g.notes}</p>}
                <small>
                  Thêm bởi {g.addedByName} · {stamp(g.addedAt)}
                </small>
              </div>
              <Button
                variant="ghost"
                size="sm"
                className="text-destructive"
                disabled={busy || pending || disabled || !session.canLeave}
                aria-label={'Gỡ khách ' + g.name}
                onClick={() => {
                  setRemoving(g);
                  setReason('');
                  setForm(false);
                }}
              >
                Gỡ khách
              </Button>
            </li>
          ))}
        </ul>
      )}
      {removing && (
        <form className="aop-guest-form" onSubmit={(e) => mutate(e, 'remove')}>
          <h4>Gỡ {removing.name} khỏi kèo</h4>
          <p>Giải phóng một suất và giữ lịch sử khách đã tham gia.</p>
          <label>
            Lý do gỡ khách
            <textarea
              required
              maxLength={500}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              disabled={busy || pending || disabled}
            />
          </label>
          <div className="flex flex-wrap gap-2">
            <Button
              variant="destructive"
              type="submit"
              disabled={busy || pending || disabled || !reason.trim() || !session.canLeave}
            >
              Xác nhận gỡ khách
            </Button>
            <Button
              variant="ghost"
              type="button"
              disabled={busy || pending}
              onClick={() => setRemoving(null)}
            >
              Quay lại
            </Button>
          </div>
        </form>
      )}
      {!!removed.length && (
        <details className="aop-guest-history">
          <summary>
            <History size={15} />
            Lịch sử khách đã gỡ ({removed.length})
          </summary>
          {removed.map((g) => (
            <article key={g.id}>
              <strong>
                {g.name} · {g.phone}
              </strong>
              <p>{g.removalReason}</p>
              <small>
                Thêm bởi {g.addedByName} · {stamp(g.addedAt)}
                <br />
                Gỡ bởi {g.removedByName} · {stamp(g.removedAt)}
              </small>
            </article>
          ))}
        </details>
      )}
      <Button variant="ghost" size="sm" disabled={busy || disabled} onClick={refresh}>
        Cập nhật danh sách khách
      </Button>
    </section>
  );
}
