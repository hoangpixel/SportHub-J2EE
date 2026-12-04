import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import {
  registrationCapabilities,
  registrationInventory,
  approveRegistration,
  registrationUnknown,
  registrationError,
} from '@/services/tournamentRegistrationService';

export default function TournamentRegistrationInventory({ tournamentId }) {
  const [data, setData] = useState(null),
    [caps, setCaps] = useState(null),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false),
    [loading, setLoading] = useState(true),
    [revision, setRevision] = useState(0),
    [page, setPage] = useState(0),
    [unknown, setUnknown] = useState(false),
    [checked, setChecked] = useState(false);
  const epoch = useRef(0);
  useEffect(() => {
    let alive = true;
    const started = epoch.current;
    setLoading(true);
    setError('');
    setData(null);
    setCaps(null);
    registrationCapabilities(tournamentId)
      .then(async (c) => {
        if (!alive) return;
        setCaps(c);
        if (!c.inventoryAvailable) return;
        const inventory = await registrationInventory(tournamentId, page);
        if (alive && started === epoch.current) {
          setData(inventory);
          setChecked(started > 0);
        }
      })
      .catch((e) => {
        if (alive) setError(registrationError(e));
      })
      .finally(() => {
        if (alive) setLoading(false);
      });
    return () => {
      alive = false;
    };
  }, [tournamentId, page, revision]);
  async function approve(row) {
    if (busy || unknown || !caps?.approveAvailable || row.status !== 'PENDING' || row.version !== 1)
      return;
    setBusy(true);
    setError('');
    try {
      await approveRegistration(tournamentId, row.entryId, {
        commandId: crypto.randomUUID(),
        expectedVersion: row.version,
      });
      setRevision((n) => n + 1);
    } catch (e) {
      setError(registrationError(e));
      if (registrationUnknown(e)) {
        epoch.current++;
        setUnknown(true);
        setChecked(false);
      }
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="grid gap-3 rounded-xl border p-4" aria-label="Quản lý đăng ký">
      <h3 className="font-semibold">Yêu cầu tham gia</h3>
      <p className="text-xs text-muted-foreground">
        Roster đóng băng khi gửi đăng ký. Duyệt chỉ xác minh snapshot gốc; không thay người hoặc
        chụp lại Rank.
      </p>
      {loading && <p role="status">Đang tải đăng ký…</p>}
      {error && <p role="alert">{error}</p>}
      {caps && !caps.inventoryAvailable && (
        <p role="status">
          Chưa có runtime đọc FROZEN/audit được phê duyệt. Không thể xác nhận danh sách
          PENDING/APPROVED.
        </p>
      )}
      <Button
        variant="outline"
        disabled={busy || loading}
        onClick={() => {
          setChecked(false);
          setRevision((n) => n + 1);
        }}
      >
        Tải lại đăng ký
      </Button>
      {unknown && (
        <div role="alert">
          <p>
            Kết quả duyệt chưa rõ. Không tự gửi lại; tải danh sách mới và kiểm tra trước khi tiếp
            tục.
          </p>
          <Button
            disabled={!checked || loading || busy || !!error}
            onClick={() => {
              setUnknown(false);
              setChecked(false);
            }}
          >
            Tôi đã đối chiếu
          </Button>
        </div>
      )}
      {data?.content.length === 0 && <p>Không có đăng ký trên trang này.</p>}
      {data?.content.map((row) => (
        <article key={row.entryId} className="grid gap-2 rounded-lg border p-3">
          <h4>{row.teamName}</h4>
          <p>
            Chủ đội: {row.ownerName} · {row.status} · v{row.version}
          </p>
          <p>
            Snapshot: {row.capturedAt} · {row.members.length} người
          </p>
          <ul>
            {row.members.map((m) => (
              <li key={m.userId}>
                User #{m.userId}: {m.ratingPointsSnapshot} · {m.rankTierSnapshot}
              </li>
            ))}
          </ul>
          {row.status === 'PENDING' && (
            <Button
              disabled={!caps?.approveAvailable || busy || unknown || row.version !== 1}
              onClick={() => approve(row)}
            >
              Duyệt đội
            </Button>
          )}
        </article>
      ))}
      {data?.totalElements > 20 && (
        <nav aria-label="Phân trang đăng ký">
          <Button disabled={page === 0 || loading || busy} onClick={() => setPage((n) => n - 1)}>
            Trước
          </Button>
          <span>
            {page + 1}/{data.totalPages}
          </span>
          <Button
            disabled={page + 1 >= data.totalPages || loading || busy}
            onClick={() => setPage((n) => n + 1)}
          >
            Sau
          </Button>
        </nav>
      )}
    </section>
  );
}
