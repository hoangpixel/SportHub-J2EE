import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { getTournament } from '@/services/tournamentManagementService';
import { getTournamentVenues, getTournamentCourts } from '@/services/tournamentLocationService';
import { vietnamTimeToUtc, vietnamDate } from '@/services/season-admin-v2';
import * as lifecycle from '@/services/tournamentMatchLifecycleService';
import { errorMessage } from '@/services/tournamentResultV2Service';
import { matchReadError } from '@/services/match-management-copy';
const input = 'w-full rounded-lg border bg-background p-2 text-sm';
export default function TournamentMatchLifecyclePanel({
  view,
  userId,
  metadata,
  canSchedule = false,
  onChanged,
  onBusy,
  onFailure,
  onNotice,
}) {
  const [cap, setCap] = useState(null),
    [tournament, setTournament] = useState(null),
    [venues, setVenues] = useState([]),
    [venue, setVenue] = useState(''),
    [courts, setCourts] = useState([]),
    [court, setCourt] = useState(''),
    [start, setStart] = useState('');
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [pending, setPending] = useState(false),
    [notice, setNotice] = useState(''),
    [stored, setStored] = useState(null);
  const alive = useRef(true),
    lock = useRef(false),
    courtTicket = useRef(0);
  const legacyKey = `sporthub.match.lifecycle.${userId}.${view.tournamentId}.${view.matchId}`;
  const key = cap?.context ? `${legacyKey}.${cap.context.identity}` : null;
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      courtTicket.current++;
    };
  }, []);
  useEffect(() => {
    if (!key) return;
    try {
      const scoped = sessionStorage.getItem(key),
        raw = scoped ?? sessionStorage.getItem(legacyKey),
        storageKey = scoped !== null ? key : legacyKey;
      if (raw) {
        const marker = JSON.parse(raw);
        if (
          storageKey === key &&
          marker.context === cap.context.identity &&
          lifecycle.reconciled(marker, view)
        ) {
          sessionStorage.removeItem(key);
          setPending(false);
          setStored(null);
        } else {
          setStored({ marker, storageKey, raw });
          setPending(true);
        }
      } else {
        setPending(false);
        setStored(null);
      }
    } catch {
      setStored(null);
      setPending(true);
      setError(
        'Không đọc được thông tin thao tác trước. Hãy kiểm tra trạng thái trước khi thao tác tiếp.',
      );
    }
  }, [key, view]);
  useEffect(() => {
    let active = true;
    setCap(null);
    setError('');
    lifecycle
      .capabilities(view.tournamentId, view.matchId)
      .then((c) => {
        if (active) setCap(c);
      })
      .catch((e) => {
        if (active) setError(matchReadError(e, 'Không tải được thông tin xếp lịch và bắt đầu trận.'));
      });
    if (canSchedule && view.status === 'CREATED')
      Promise.all([getTournament(view.tournamentId), getTournamentVenues()])
        .then(([t, v]) => {
          if (!active) return;
          setTournament(t);
          setVenues(t.location?.venueId ? v.filter((x) => x.id === t.location.venueId) : v);
          setVenue(t.location?.venueId ? String(t.location.venueId) : '');
        })
        .catch((e) => {
          if (active) setError(matchReadError(e, 'Không tải được thông tin giải hoặc cơ sở thi đấu.'));
        });
    return () => {
      active = false;
    };
  }, [view.tournamentId, view.matchId, view.status, canSchedule]);
  useEffect(() => {
    const n = ++courtTicket.current;
    setCourts([]);
    setCourt('');
    if (!venue || !tournament) return;
    getTournamentCourts(venue, tournament.sportId)
      .then((rows) => {
        if (alive.current && n === courtTicket.current) setCourts(rows);
      })
      .catch((e) => {
        if (alive.current && n === courtTicket.current)
          setError(matchReadError(e, 'Không tải được danh sách sân thi đấu.'));
      });
  }, [venue, tournament]);
  const duration = tournament?.matchDurationMinutes;
  const validDuration = Number.isInteger(duration) && duration > 0 && duration <= 1440;
  const enabled =
    cap?.available === true &&
    !!key &&
    !busy &&
    !pending &&
    (view.status !== 'CREATED' || canSchedule);
  async function reconcile() {
    if (lock.current || !stored || !cap?.context) return;
    lock.current = true;
    setBusy(true);
    onBusy?.(true);
    setError('');
    try {
      const result = await lifecycle.inspectCommand(
        view.tournamentId,
        view.matchId,
        stored.marker,
        cap.context,
      );
      if (!alive.current) return;
      if (result.outcome === 'UNRESOLVED') {
        setError(
          'Chưa thể xác định lệnh gốc vì thông tin trận đã thay đổi. Hãy kiểm tra lịch sử thao tác trước khi thử lại.',
        );
        return;
      }

      if (stored.storageKey === legacyKey)
        sessionStorage.setItem(`${legacyKey}.resolved.${stored.marker.commandId}`, stored.raw);
      sessionStorage.removeItem(stored.storageKey);
      setPending(false);
      setStored(null);
      const message =
        result.outcome === 'APPLIED'
          ? 'Đã xác minh lệnh gốc đã được lưu. Không gửi lại; dữ liệu trận sẽ được tải lại.'
          : 'Máy chủ xác nhận thao tác trước chưa được lưu tại thời điểm kiểm tra. Hãy xem lại thông tin trận trước khi thử lại.';
      setNotice(message);
      await onChanged();
      onNotice?.(message);
    } catch (e) {
      if (alive.current)
        setError(
          matchReadError(e,
            'Chưa đối chiếu được lệnh gốc. Hãy kiểm tra kết nối và quyền truy cập rồi chọn Kiểm tra trạng thái.',
          ),
        );
    } finally {
      lock.current = false;
      if (alive.current) {
        setBusy(false);
        onBusy?.(false);
      }
    }
  }
  async function submit(kind, event) {
    event.preventDefault();
    if (lock.current || !enabled) return;
    lock.current = true;
    setBusy(true);
    onBusy?.(true);
    setError('');
    setNotice('');
    let marked = false,
      returned = false;
    try {
      const c = { commandId: crypto.randomUUID(), expectedVersion: view.version };
      if (kind === 'schedule') {
        if (!validDuration || !courts.some((x) => String(x.id) === court))
          throw Error('INVALID_SCHEDULE');
        c.courtId = court;
        c.start = vietnamTimeToUtc(start);
        c.end = new Date(Date.parse(c.start) + duration * 60000).toISOString();
      }
      lifecycle.prepare(kind, view, c);
      const marker = {
          kind,
          commandId: c.commandId,
          version: c.expectedVersion,
          context: cap.context.identity,
        },
        raw = JSON.stringify(marker);
      sessionStorage.setItem(key, raw);
      marked = true;
      setPending(true);
      setStored({ marker, storageKey: key, raw });
      await lifecycle.submit(view.tournamentId, view.matchId, kind, view, c);
      returned = true;
      if (alive.current) await onChanged();
    } catch (e) {
      if (alive.current) {
        const message = marked
          ? lifecycle.failureMessage(e) || errorMessage(e)
          : 'Kiểm tra sân, ngày giờ và thời lượng trận.';
        setError(message);

        if (marked && !returned && lifecycle.definitelyRejected(e)) {
          sessionStorage.removeItem(key);
          setPending(false);
          setStored(null);
          await onChanged();
          onFailure?.(message);
        }
      }
    } finally {
      lock.current = false;
      if (alive.current) {
        setBusy(false);
        onBusy?.(false);
      }
    }
  }
  return (
    <section aria-label="Lịch và bắt đầu trận đấu" className="grid gap-3 rounded-lg border p-3">
      <h4 className="font-semibold">Lịch và bắt đầu trận đấu</h4>
      <p>
        {view.status === 'CREATED'
          ? 'Trận mới được tạo. Cần chọn sân và xếp lịch trước khi bắt đầu trận; chưa thể nhập kết quả.'
          : 'Trận đã lên lịch. Kiểm tra lịch và sân, sau đó bắt đầu trận trước khi xác nhận tinh thần thể thao và nhập tỷ số.'}
      </p>
      {view.status === 'SCHEDULED' && (
        <p>
          {"Sân đã lưu: "}
          {metadata?.courtId
            ? courts.find((c) => String(c.id) === String(metadata.courtId))?.name ||
              'Chưa tải được tên sân'
            : 'Chưa cập nhật sân'}
          {". "}
          {metadata?.scheduledStartAt && metadata?.scheduledEndAt && (
            <>
              {"Giờ Việt Nam: "}
              {vietnamDate(
                metadata.scheduledStartAt.endsWith('Z')
                  ? metadata.scheduledStartAt
                  : metadata.scheduledStartAt + 'Z',
              )}{" – "}
              {vietnamDate(
                metadata.scheduledEndAt.endsWith('Z')
                  ? metadata.scheduledEndAt
                  : metadata.scheduledEndAt + 'Z',
              )}
              .
            </>
          )}
        </p>
      )}
      {error && <p role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {pending && (
        <>
          <p role="status">
            Cần kiểm tra trạng thái của thao tác trước.
          </p>
          {stored?.storageKey === legacyKey && (
            <p>
              Chưa xác định được nguồn dữ liệu của thao tác trước. Hãy kiểm tra trạng thái để xác nhận.
            </p>
          )}
          <Button variant="outline" disabled={busy || !stored || !cap?.context} onClick={reconcile}>
            {'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i'}
          </Button>
        </>
      )}
      {cap?.available === false && (
        <p role="status">Máy chủ hiện chưa hỗ trợ xếp lịch hoặc bắt đầu trận.</p>
      )}
      {view.status === 'CREATED' && !canSchedule && (
        <p role="status">
          Cần quyền quản lý giải đấu để xếp lịch; máy chủ vẫn kiểm tra lại quyền đã lưu.
        </p>
      )}
      {view.status === 'CREATED' ? (
        <form onSubmit={(e) => submit('schedule', e)} className="grid gap-3 sm:grid-cols-2">
          <label>
            Cơ sở
            <NativeSearchableSelect
              aria-label="Cơ sở thi đấu"
              className={input}
              disabled={!enabled || !!tournament?.location?.venueId}
              value={venue}
              onChange={(e) => setVenue(e.target.value)}
            >
              <option value="">Chọn cơ sở</option>
              {venues.map((v) => (
                <option key={v.id} value={v.id}>
                  {v.name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
          <label>
            Sân
            <NativeSearchableSelect
              aria-label="Sân thi đấu"
              className={input}
              disabled={!enabled || !venue}
              value={court}
              onChange={(e) => setCourt(e.target.value)}
            >
              <option value="">Chọn sân</option>
              {courts.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
          <label>
            Bắt đầu dự kiến (giờ Việt Nam)
            <input
              aria-label="Giờ thi đấu Việt Nam"
              className={input}
              type="datetime-local"
              required
              disabled={!enabled}
              value={start}
              onChange={(e) => setStart(e.target.value)}
            />
          </label>
          <p>
            Thời lượng đã lưu: {validDuration ? duration : 'chưa cấu hình'} phút. Máy chủ kiểm tra
            lại Season, giờ sân, booking và khoảng nghỉ.
          </p>
          <Button type="submit" disabled={!enabled || !court || !start || !validDuration}>
            Xác nhận xếp lịch
          </Button>
        </form>
      ) : (
        <Button disabled={!enabled} onClick={(e) => submit('start', e)}>
          Bắt đầu trận đấu
        </Button>
      )}
    </section>
  );
}
