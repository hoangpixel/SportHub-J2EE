import { hasPermission } from '@/services/authz';
import { Bracket } from './tournaments/bracket';
import { useContext, useEffect, useRef, useState } from 'react';
import { TournamentDetailReads } from '@/services/tournamentDetailReads';
import TournamentFormatOptions from './TournamentFormatOptions';
import { supportedCounts } from '@/services/tournamentFormats';
import * as api from '@/services/tournamentStartService';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
const text = {
  start: 'Bắt đầu giải',
  title: 'Khởi tạo cấu trúc giải',
  blocked:
    'Chưa sẵn sàng để bắt đầu giải. Máy chủ chưa xác nhận điều kiện khởi tạo; không tạo trận hoặc thay đổi trạng thái.',
  roster: 'Số đội đã duyệt chưa chứng minh đội hình đã đóng băng hợp lệ.',
  none: 'Chưa có dữ liệu cấu trúc đã lưu được xác minh.',
  close: 'Đóng',
  unavailable: 'Chưa sẵn sàng',
  teams: 'Đội được duyệt',
  format: 'Thể thức',
  reload: 'Tải cấu trúc',
  pending: 'Kết quả chưa rõ. Không tự gửi lại; tải cấu trúc để đối chiếu lệnh gốc.',
  saved: 'Cấu trúc đã lưu',
};
export default function TournamentStartPanel({ row, revision, onStarted }) {
  const reads = useContext(TournamentDetailReads);
  const canManage = hasPermission(['MANAGE_TOURNAMENTS']);
  const key = 'sporthub.start.intent.' + row.id;
  const [open, setOpen] = useState(false),
    [cap, setCap] = useState(null),
    [value, setValue] = useState(null),
    [loading, setLoading] = useState(true),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [readState, setReadState] = useState('idle'),
    [inspection, setInspection] = useState(null);
  const [pending, setPending] = useState(() => {
    try {
      return sessionStorage.getItem(key) != null;
    } catch {
      return true;
    }
  });
  const lock = useRef(false),
    ticket = useRef(0),
    alive = useRef(true),
    request = useRef(null);
  function reconcile(result) {
    setValue(result);
    try {
      const intent = JSON.parse(sessionStorage.getItem(key) || 'null');
      if (intent?.commandId === result.commandId) {
        sessionStorage.removeItem(key);
        setPending(false);
      }
    } catch {
      setPending(true);
    }
  }
  async function reload(fresh = false) {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    const { signal } = controller;
    const n = ++ticket.current;
    let phase = 'capability';
    setLoading(true);
    setReadState('checking');
    setInspection(null);
    setError('');
    try {
      const capability = await api.competitionCapabilities(row.id, signal);
      if (!alive.current || n !== ticket.current) return;
      setCap(capability);
      if (!capability.available) {
        setValue(null);
        setReadState('blocked');
        return;
      }
      if (row.status === 'UPCOMING' && !value) {
        phase = 'readiness';
        const checked = await api.startReadiness(row.id, signal);
        if (!alive.current || n !== ticket.current) return;
        setInspection(checked);
        if (!checked.ready && !checked.alreadyStarted) {
          setValue(null);
          setReadState('tournament-blocked');
          return;
        }
      }
      phase = 'structure';
      try {
        const result = await (reads
          ? reads.read('structure', (signal) => api.getStructure(row.id, signal), fresh)
          : api.getStructure(row.id));
        if (alive.current && n === ticket.current) {
          reconcile(result);
          setReadState('loaded');
        }
      } catch (e) {
        if (e?.response?.status !== 404) throw e;
        if (alive.current && n === ticket.current) {
          setValue(null);
          setReadState('missing');
        }
      }
    } catch (e) {
      if (alive.current && n === ticket.current) {
        setCap(null);
        setValue(null);
        setReadState('error');
        setError(
          (phase === 'capability'
            ? 'Không kiểm tra được điều kiện khởi tạo: '
            : phase === 'readiness'
              ? 'Không kiểm tra được điều kiện của giải: '
              : 'Không tải được cấu trúc: ') + api.startError(e),
        );
      }
    } finally {
      if (alive.current && n === ticket.current) setLoading(false);
    }
  }
  useEffect(() => {
    let active = true;
    alive.current = true;
    Promise.resolve().then(() => { if (active) reload(); });
    return () => {
      active = false;
      alive.current = false;
      ticket.current++;
      request.current?.abort();
    };
  }, [row.id, revision]);
  async function submit() {
    if (
      !canManage ||
      lock.current ||
      !cap?.available ||
      !inspection?.ready ||
      pending ||
      value ||
      loading ||
      row.status !== 'UPCOMING'
    )
      return;
    lock.current = true;
    setBusy(true);
    setError('');
    let writeReturned = false;
    try {
      const command = {
        commandId: crypto.randomUUID(),
        expectedVersion: inspection.expectedVersion,
      };
      sessionStorage.setItem(key, JSON.stringify(command));
      setPending(true);
      await api.startTournament(row.id, command);
      writeReturned = true;
      const persisted = await api.getStructure(row.id);
      if (persisted.commandId !== command.commandId) throw Error('INVALID_START_RESPONSE');
      if (alive.current) {
        reconcile(persisted);
        setOpen(false);
        onStarted?.();
      }
    } catch (e) {
      if (alive.current) {
        setError(api.startError(e));
        if (!writeReturned && !api.unknownStart(e)) {
          sessionStorage.removeItem(key);
          setPending(false);
        }
      }
    } finally {
      lock.current = false;
      if (alive.current) setBusy(false);
    }
  }
  const disabled = !cap?.available || !inspection?.ready || loading || busy || pending || !!value;
  return (
    <section
      className="tmd-start-panel grid min-w-0 gap-3 rounded-xl border p-4"
      aria-label={text.title}
    >
      <h3 className="text-sm font-semibold">{text.title}</h3>
      {!cap?.available && <p className="text-sm text-muted-foreground">{text.blocked}</p>}
      {error && !open && <p role="alert">{error}</p>}
      {pending && <p role="status">{text.pending}</p>}
      {cap?.available === false && (
        <p className="text-sm text-muted-foreground">
          {cap.reason === 'TOURNAMENT_STRUCTURE_STORAGE_NOT_APPROVED'
            ? 'Máy chủ chưa đăng ký hoặc phê duyệt bộ khởi tạo giải cho chế độ chạy hiện tại. Đủ đội và đóng đăng ký chưa tự bật chức năng này.'
            : 'Máy chủ chưa cho phép khởi tạo giải; chưa có lý do chi tiết được xác minh.'}
        </p>
      )}
      {inspection?.blockers.length > 0 && (
        <ul aria-label="Điều kiện bắt đầu giải" className="list-disc space-y-1 pl-5 text-sm">
          {inspection.blockers.map((code) => (
            <li key={code}>{api.startBlocker(code)}</li>
          ))}
        </ul>
      )}
      {inspection?.ready && (
        <p className="text-sm">
          Đã xác minh {inspection.officialTeams} đội chính thức · {inspection.initialMatches} trận
          ban đầu · Phiên bản {inspection.expectedVersion}. Máy chủ sẽ kiểm tra lại khi xác nhận.
        </p>
      )}
      <p className="text-xs text-muted-foreground">
        Tải cấu trúc chỉ đọc dữ liệu đã lưu; không tạo lịch hoặc bắt đầu giải.
      </p>
      <p aria-live="polite" className="text-sm">
        {readState === 'checking'
          ? 'Đang kiểm tra điều kiện và tải cấu trúc…'
          : readState === 'blocked'
            ? 'Đã kiểm tra điều kiện. Chưa gọi tải cấu trúc vì chức năng chưa khả dụng.'
            : readState === 'tournament-blocked'
              ? 'Đã kiểm tra điều kiện của giải. Chưa thể bắt đầu; xem lý do bên trên.'
              : readState === 'missing'
                ? text.none + ' Máy chủ chưa trả cấu trúc có thể xác minh cho giải này (404).'
                : readState === 'loaded'
                  ? 'Đã tải cấu trúc đã lưu từ máy chủ.'
                  : ''}
      </p>
      <Button variant="outline" disabled={busy || loading} onClick={() => reload(true)}>
        {text.reload}
      </Button>
      {value ? (
        <>
          <Bracket tournamentId={row.id} structure={value} />
          {hasPermission(['VIEW_MATCHES', 'MANAGE_MATCHES']) && (
            <Button asChild>
              <a href={'/admin/matches?tournamentId=' + row.id}>Điều hành trận đấu</a>
            </Button>
          )}
        </>
      ) : (
        canManage &&
        row.status === 'UPCOMING' && (
          <Button
            variant="outline"
            disabled={busy || loading || !cap?.available || !inspection?.ready}
            onClick={() => setOpen(true)}
          >
            {text.start}
          </Button>
        )
      )}
      <Dialog
        open={open}
        onOpenChange={(next) => {
          if (!busy) setOpen(next);
        }}
      >
        <DialogContent className="max-h-[85vh] overflow-y-auto sm:max-w-lg" showCloseButton={false}>
          <Button
            variant="ghost"
            className="absolute right-3 top-3"
            aria-label="Đóng xác nhận bắt đầu giải"
            disabled={busy}
            onClick={() => setOpen(false)}
          >
            ×
          </Button>
          <DialogTitle className="pr-10">{text.start}</DialogTitle>
          <DialogDescription>{cap?.available ? text.roster : text.blocked}</DialogDescription>
          <dl className="grid gap-2 text-sm">
            <div>
              <dt>{text.format}</dt>
              <dd>
                {supportedCounts.includes(inspection?.officialTeams ?? row.approvedTeams)
                  ? 'Theo ' + (inspection?.officialTeams ?? row.approvedTeams) + ' đội đã duyệt'
                  : 'Chưa đủ số đội hợp lệ'}
              </dd>
            </div>
            <div>
              <dt>{text.teams}</dt>
              <dd>
                {Number.isSafeInteger(inspection?.officialTeams ?? row.approvedTeams) &&
                (inspection?.officialTeams ?? row.approvedTeams) >= 0
                  ? (inspection?.officialTeams ?? row.approvedTeams)
                  : '-'}
              </dd>
            </div>
          </dl>
          {row.options &&
            supportedCounts.includes(inspection?.officialTeams ?? row.approvedTeams) &&
            (inspection?.officialTeams ?? row.approvedTeams) <= row.maxTeams && (
              <TournamentFormatOptions
                options={inspection?.options || row.options}
                maxTeams={row.maxTeams}
                actualCount={inspection?.officialTeams ?? row.approvedTeams}
                readOnly
              />
            )}
          <p className="text-sm">{text.roster}</p>
          {error && <p role="alert">{error}</p>}
          <div className="flex flex-wrap gap-2">
            <Button disabled={disabled} onClick={submit}>
              {cap?.available ? text.start : text.unavailable}
            </Button>
            <Button variant="outline" disabled={busy} onClick={() => setOpen(false)}>
              {text.close}
            </Button>
          </div>
        </DialogContent>
      </Dialog>
    </section>
  );
}
