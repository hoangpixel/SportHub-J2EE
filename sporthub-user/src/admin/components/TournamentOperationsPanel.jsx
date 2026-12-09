import { useContext, useEffect, useRef, useState } from 'react';
import { TournamentDetailReads } from '@/services/tournamentDetailReads';
import { CalendarClock, OctagonX, History, ShieldCheck } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { hasPermission } from '@/services/authz';
import {
  getTournamentOperations,
  operateTournament,
  operationError,
} from '@/services/tournamentOperationsService';
const date = (value) => (value ? value.split('-').reverse().join('/') : '—');
const moment = (value) =>
  new Date(value).toLocaleString('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  });
export default function TournamentOperationsPanel({ row, onChanged, onMutation, onBusyChange }) {
  const reads = useContext(TournamentDetailReads);
  const allowed = hasPermission(['MANAGE_TOURNAMENTS']);
  const [data, setData] = useState(null),
    [mode, setMode] = useState(''),
    [endDate, setEndDate] = useState(''),
    [reason, setReason] = useState(''),
    [confirmed, setConfirmed] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [busy, setBusy] = useState(false),
    [pending, setPending] = useState(false);
  const lock = useRef(false),
    alive = useRef(true),
    key = `sporthub.tournament.operations.${row.id}`;
  function saved() {
    try {
      return JSON.parse(sessionStorage.getItem(key) || 'null');
    } catch {
      return { unknown: true };
    }
  }
  async function load() {
    setBusy(true);
    setError('');
    try {
      const next = await getTournamentOperations(row.id, reads?.signal());
      if (!alive.current) return;
      setData(next);
      onChanged?.({ status: next.status, endDate: next.endDate });
      const old = saved();
      if (old && next.history.some((e) => e.commandId === old.commandId)) {
        sessionStorage.removeItem(key);
        setPending(false);
        setNotice('Đã xác minh thao tác được lưu.');
      } else setPending(!!old);
    } catch (e) {
      if (alive.current) setError(operationError(e));
    } finally {
      if (alive.current) setBusy(false);
    }
  }
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    alive.current = true;
    if (allowed) {
      setPending(!!saved());
      Promise.resolve().then(() => { if (!signal.aborted) load(); });
    }
    return () => {
      alive.current = false;
      controller.abort();
    };
  }, [row.id, allowed]);
  useEffect(() => {
    onBusyChange?.(busy && lock.current);
  }, [busy, onBusyChange]);
  if (!allowed) return null;
  const ongoing = (data?.status ?? row.status) === 'ONGOING';
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Ho_Chi_Minh',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(new Date());
  const today = ['year', 'month', 'day']
    .map((type) => parts.find((p) => p.type === type).value)
    .join('-');
  const season = data?.season;
  const maxDate = season?.latestTournamentEndDate;
  const oldDate = data?.endDate ?? row.endDate;
  const nextDay = oldDate
    ? new Date(Date.parse(oldDate + 'T00:00:00Z') + 86400000).toISOString().slice(0, 10)
    : today;
  const minDate = nextDay > today ? nextDay : today;
  const seasonKnown = !!data && Object.hasOwn(data, 'season');
  const extensionBlock =
    seasonKnown && !season
      ? 'Chưa xác định được mùa xếp hạng đã gắn với giải. Cập nhật thông tin trước khi gia hạn.'
      : season?.expired
        ? 'Mùa xếp hạng đã hết thời gian. Không thể gia hạn giải; bạn có thể dừng giải và giữ nguyên kết quả đã ghi.'
        : season && season.status !== 'ACTIVE'
          ? 'Mùa xếp hạng không còn hoạt động. Không thể gia hạn giải.'
          : maxDate && minDate > maxDate
            ? 'Mùa xếp hạng không còn ngày phù hợp để gia hạn giải. Bạn có thể dừng giải và giữ nguyên kết quả đã ghi.'
            : '';
  const valid =
    reason.trim() &&
    reason.trim().length <= 500 &&
    confirmed &&
    (mode === 'stop' ||
      (mode === 'extend' &&
        !extensionBlock &&
        endDate >= minDate &&
        (!maxDate || endDate <= maxDate)));
  async function submit(event) {
    event.preventDefault();
    if (lock.current || busy || pending || !data || !valid) return;
    lock.current = true;
    setBusy(true);
    setError('');
    setNotice('');
    let marked = false;
    try {
      const input = {
        commandId: crypto.randomUUID(),
        expectedRevision: data.revision,
        endDate: mode === 'extend' ? endDate : null,
        reason: reason.trim(),
      };
      sessionStorage.setItem(key, JSON.stringify({ commandId: input.commandId }));
      marked = true;
      setPending(true);
      const next = await operateTournament(row.id, mode, input);
      onMutation?.();
      sessionStorage.removeItem(key);
      if (alive.current) {
        setData(next);
        onChanged?.({ status: next.status, endDate: next.endDate });
        setPending(false);
        setMode('');
        setReason('');
        setConfirmed(false);
        setNotice(
          mode === 'stop'
            ? 'Đã dừng giải. Các trận chưa bắt đầu không thể tiếp tục.'
            : 'Đã gia hạn giải. Bạn có thể xếp lịch các trận còn lại.',
        );
      }
    } catch (e) {
      if (alive.current) {
        setError(operationError(e));
        if (!marked || (e.response && e.response.status >= 400 && e.response.status < 500)) {
          try {
            sessionStorage.removeItem(key);
            setPending(false);
          } catch {
            setPending(true);
          }
        }
      }
    } finally {
      lock.current = false;
      if (alive.current) setBusy(false);
    }
  }
  return (
    <section className="tmd-operations" aria-label="Điều chỉnh tiến độ giải">
      <div className="tmd-operations-heading">
        <span className="tmd-operations-icon">
          <CalendarClock size={21} />
        </span>
        <div>
          <h3>Điều chỉnh tiến độ giải</h3>
          <p>Hết ngày thi đấu không tự kết thúc giải. Xử lý các trận còn lại tại đây.</p>
        </div>
      </div>
      {data && (
        <div className="tmd-operation-stats">
          <span>
            Kết thúc <strong>{date(data.endDate)}</strong>
          </span>
          <span>
            {data.status === 'CANCELLED' ? 'Trận dừng theo giải' : 'Chưa bắt đầu'}{' '}
            <strong>{data.pendingMatches}</strong>
          </span>
          <span>
            Đang đấu <strong>{data.liveMatches}</strong>
          </span>
          <span>
            Đã hoàn tất <strong>{data.completedMatches}</strong>
          </span>
        </div>
      )}
      {season && (
        <div className="tmd-operation-season">
          <strong>Mùa xếp hạng · {season.name}</strong>
          <p>Mùa dùng để quản lý kết quả và điểm xếp hạng của các giải cùng môn.</p>
          <dl>
            <div>
              <dt>Bắt đầu</dt>
              <dd>{moment(season.startAt)}</dd>
            </div>
            <div>
              <dt>Đóng mùa</dt>
              <dd>{moment(season.endAt)}</dd>
            </div>
          </dl>
          <small>Giờ Việt Nam · Ngày kết thúc giải tối đa: {date(maxDate)}.</small>
        </div>
      )}
      {extensionBlock && ongoing && (
        <p role="status" className="tmd-operation-error">
          {extensionBlock}
        </p>
      )}
      {error && (
        <p role="alert" className="tmd-operation-error">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="tmd-operation-notice">
          {notice}
        </p>
      )}
      {pending && (
        <p role="alert" className="tmd-operation-error">
          Đang chờ đối chiếu thao tác trước. Không gửi thêm lệnh. Cập nhật thông tin để kiểm tra
          lịch sử.
        </p>
      )}
      <div className="flex flex-wrap gap-2">
        {ongoing && (
          <>
            <Button
              variant="outline"
              disabled={busy || pending || !data || data.liveMatches > 0 || !!extensionBlock}
              onClick={() => {
                setMode('extend');
                setConfirmed(false);
              }}
            >
              <CalendarClock size={16} />
              Gia hạn giải
            </Button>
            <Button
              variant="outline"
              className="text-destructive"
              disabled={busy || pending || !data || data.liveMatches > 0}
              onClick={() => {
                setMode('stop');
                setConfirmed(false);
              }}
            >
              <OctagonX size={16} />
              Dừng giải
            </Button>
          </>
        )}
        <Button variant="ghost" disabled={busy} onClick={load}>
          {busy ? 'Đang xử lý…' : 'Cập nhật thông tin'}
        </Button>
      </div>
      {data?.liveMatches > 0 && ongoing && (
        <p className="text-sm text-amber-800">
          Hoàn tất các trận đang đấu trước khi gia hạn hoặc dừng giải.
        </p>
      )}
      {mode && ongoing && (
        <form onSubmit={submit} className="tmd-operation-form">
          <h4>{mode === 'extend' ? 'Gia hạn thời gian thi đấu' : 'Xác nhận dừng giải đấu'}</h4>
          <p>
            {mode === 'extend'
              ? 'Giữ nguyên ngày bắt đầu, đội và nhánh đấu. Ngày mới phải nằm trong thời gian của mùa xếp hạng hiển thị phía trên.'
              : 'Các trận chưa bắt đầu sẽ dừng theo giải. Giữ nguyên tỷ số, cầu thủ và Rank của các trận đã hoàn tất; không tự xác định nhà vô địch.'}
          </p>
          {mode === 'extend' && (
            <label>
              Ngày kết thúc mới
              <Input
                type="date"
                required
                value={endDate}
                min={minDate}
                max={maxDate}
                disabled={busy || pending || !!extensionBlock}
                onChange={(e) => setEndDate(e.target.value)}
                aria-label="Ngày kết thúc mới"
                aria-describedby="tournament-extension-date-hint"
              />
              <small
                id="tournament-extension-date-hint"
                className="font-normal text-muted-foreground"
              >
                {maxDate
                  ? `Chọn từ ${date(minDate)} đến ${date(maxDate)}.`
                  : 'Ngày mới phải sau ngày kết thúc cũ và không trước hôm nay.'}
                {endDate && maxDate && endDate > maxDate
                  ? ' Ngày đã nhập vượt giới hạn của mùa xếp hạng.'
                  : ''}
              </small>
            </label>
          )}
          <label>
            {"Lý do "}
            <textarea
              required
              maxLength={500}
              rows={3}
              value={reason}
              disabled={busy || pending}
              placeholder="Nhập lý do để lưu vào lịch sử điều hành…"
              onChange={(e) => setReason(e.target.value)}
            />
          </label>
          <label className="tmd-operation-confirm">
            <input
              type="checkbox"
              checked={confirmed}
              disabled={busy || pending}
              onChange={(e) => setConfirmed(e.target.checked)}
            />
            <span>Tôi đã kiểm tra các trận và xác nhận thao tác này.</span>
          </label>
          <div className="flex flex-wrap gap-2">
            <Button
              type="submit"
              variant={mode === 'stop' ? 'destructive' : 'default'}
              disabled={!valid || busy || pending}
            >
              {busy
                ? 'Đang lưu…'
                : mode === 'stop'
                  ? 'Xác nhận dừng giải'
                  : 'Lưu ngày kết thúc mới'}
            </Button>
            <Button
              type="button"
              variant="ghost"
              disabled={busy || pending}
              onClick={() => setMode('')}
            >
              Quay lại
            </Button>
          </div>
        </form>
      )}
      {!!data?.history.length && (
        <details className="tmd-operation-history">
          <summary>
            <History size={16} />
            Lịch sử điều hành ({data.history.length})
          </summary>
          {data.history.map((e) => (
            <article key={e.commandId}>
              <strong>
                {e.operation === 'STOP'
                  ? 'Đã dừng giải'
                  : `Gia hạn ${date(e.previousEndDate)} → ${date(e.endDate)}`}
              </strong>
              <small>
                {e.actorName}{" · "}
                {new Date(e.occurredAt + 'Z').toLocaleString('vi-VN', {
                  timeZone: 'Asia/Ho_Chi_Minh',
                })}
              </small>
              <p>{e.reason}</p>
            </article>
          ))}
        </details>
      )}
      <p className="tmd-operation-footnote">
        <ShieldCheck size={14} />
        Giữ nguyên lịch sử đội, trận đấu và điểm xếp hạng.
      </p>
    </section>
  );
}
