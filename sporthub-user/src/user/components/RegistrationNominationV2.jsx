import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import * as api from '@/services/seasonRegistrationV2';
export default function RegistrationNominationV2({ tournamentId, teamId, memberUserIds }) {
  const [cap, setCap] = useState(null),
    [open, setOpen] = useState(false),
    [amending, setAmending] = useState(false),
    [data, setData] = useState(null),
    [busy, setBusy] = useState(false),
    [message, setMessage] = useState(''),
    [unknown, setUnknown] = useState(false),
    [fresh, setFresh] = useState(false);
  const epoch = useRef(0),
    ticket = useRef(0),
    lock = useRef(false),
    alive = useRef(true),
    uncertainScope = useRef(null);
  useEffect(() => {
    alive.current = true;
    api
      .capabilities()
      .then((value) => {
        if (alive.current) setCap(value);
      })
      .catch((e) => {
        if (alive.current) setMessage(api.workflowError(e));
      });
    return () => {
      alive.current = false;
      ticket.current++;
    };
  }, []);
  useEffect(() => {
    ticket.current++;
    setData(null);
    setFresh(false);
  }, [teamId, tournamentId]);
  async function reload() {
    if (!teamId) return;
    const current = ++ticket.current,
      started = epoch.current;
    setBusy(true);
    setData(null);
    setFresh(false);
    try {
      const target = uncertainScope.current || { tournamentId, teamId };
      const value = await api.ownRegistration(target.tournamentId, target.teamId);
      if (alive.current && current === ticket.current) {
        setData(value);
        setFresh(started === epoch.current && started > 0);
      }
    } catch (e) {
      if (alive.current && current === ticket.current) setMessage(api.workflowError(e));
    } finally {
      if (alive.current && current === ticket.current) setBusy(false);
    }
  }
  async function submit(e) {
    e.preventDefault();
    if (lock.current || unknown || !cap?.available) return;
    lock.current = true;
    setBusy(true);
    setMessage('');
    try {
      if (amending)
        await api.amendNomination(tournamentId, data.content[0], {
          commandId: crypto.randomUUID(),
          memberUserIds,
        });
      else
        await api.submitNomination(tournamentId, {
          commandId: crypto.randomUUID(),
          teamId,
          memberUserIds,
        });
      setOpen(false);
      setMessage('Lệnh đã được ghi nhận. Đối chiếu trạng thái từ máy chủ bên dưới.');
      await reload();
    } catch (e) {
      setMessage(api.workflowError(e));
      if (api.workflowUnknown(e)) {
        uncertainScope.current = { tournamentId, teamId };
        epoch.current++;
        ticket.current++;
        setUnknown(true);
        setData(null);
        setFresh(false);
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <div className="grid gap-3">
      <p className="text-sm">
        SUBMIT chỉ gửi đề cử PENDING, chưa giữ capacity hoặc đóng băng roster. Ranked cần
        Rank/enrollment thật khi duyệt; Unranked không giả lập dữ liệu Rank.
      </p>
      {!cap?.available && <p role="status">Runtime V2 chưa được duyệt. Chưa thể gửi đăng ký.</p>}
      {message && <p role="status">{message}</p>}
      <div className="flex flex-wrap gap-2">
        <Button
          disabled={
            !cap?.available ||
            !teamId ||
            !memberUserIds.length ||
            busy ||
            unknown ||
            !!data?.content.length
          }
          onClick={() => {
            setAmending(false);
            setOpen(true);
          }}
        >
          Gửi đề cử
        </Button>
        {data?.content[0]?.status === 'PENDING' && (
          <Button
            disabled={!cap?.available || busy || unknown || !memberUserIds.length}
            onClick={() => {
              setAmending(true);
              setOpen(true);
            }}
          >
            Sửa đề cử
          </Button>
        )}
        <Button variant="outline" disabled={!cap?.available || !teamId || busy} onClick={reload}>
          Tải trạng thái đăng ký của đội
        </Button>
      </div>
      {data && (
        <p>
          Đội #{data.teamId} · Season #{data.seasonId}{" · "}
          {data.content.length
            ? data.content[0].status +
              ' · phiên bản ' +
              data.content[0].version +
              ' · revision ' +
              data.content[0].nominationVersion +
              ' · đề cử ' +
              data.content[0].nominatedUserIds.join(', ')
            : 'Chưa có đăng ký cho đội này'}
        </p>
      )}
      {unknown && (
        <>
          <p>
            Kết quả chưa rõ. Không gửi lại tự động. Tải trạng thái mới và kiểm tra với ban tổ chức
            trước khi xác nhận.
          </p>
          <Button
            disabled={!fresh || busy}
            onClick={() => {
              setUnknown(false);
              setFresh(false);
              setOpen(false);
              uncertainScope.current = null;
              setData(null);
            }}
          >
            Tôi đã đối chiếu kết quả mới
          </Button>
        </>
      )}
      <Dialog
        open={open}
        onOpenChange={(value) => {
          if (!busy) setOpen(value);
        }}
      >
        <DialogContent>
          <DialogTitle>{amending ? 'Xác nhận sửa đề cử' : 'Xác nhận đề cử đăng ký'}</DialogTitle>
          <DialogDescription>
            Đội #{teamId}; người được đề cử: {memberUserIds.join(', ')}. Owner không tự được tính là
            thành viên. Máy chủ xác minh quyền và Membership thực tế.
          </DialogDescription>
          <form onSubmit={submit}>
            <Button type="submit" disabled={busy || unknown || !cap?.available}>
              {amending ? 'Xác nhận lưu đề cử mới' : 'Xác nhận gửi đề cử'}
            </Button>
          </form>
        </DialogContent>
      </Dialog>
    </div>
  );
}
