import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import RegistrationNominationV2 from './RegistrationNominationV2';
import { useEffect, useRef, useState } from 'react';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { discoverTournaments, discoverTournament } from '@/services/tournamentDiscoveryService';
import { getOwnTeams } from '@/services/teamService';
import { getMembers } from '@/services/teamMembershipService';
import { registrationError } from '@/services/tournamentRegistrationService';

export default function TournamentRegistrationExplorer() {
  const [page, setPage] = useState(0),
    [keyword, setKeyword] = useState(''),
    [revision, setRevision] = useState(0),
    [listing, setListing] = useState(null),
    [error, setError] = useState(''),
    [loading, setLoading] = useState(true);
  const [selected, setSelected] = useState(null),
    [teams, setTeams] = useState([]),
    [teamId, setTeamId] = useState(''),
    [members, setMembers] = useState([]),
    [chosen, setChosen] = useState([]),
    [detailError, setDetailError] = useState(''),
    [detailBusy, setDetailBusy] = useState(false);
  const ticket = useRef(0),
    memberTicket = useRef(0);
  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError('');
    setListing(null);
    discoverTournaments(keyword, page)
      .then((data) => {
        if (alive) setListing(data);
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
  }, [keyword, page, revision]);
  useEffect(
    () => () => {
      ticket.current++;
      memberTicket.current++;
    },
    [],
  );
  async function detail(row) {
    const current = ++ticket.current;
    memberTicket.current++;
    setSelected(null);
    setTeams([]);
    setTeamId('');
    setMembers([]);
    setChosen([]);
    setDetailError('');
    setDetailBusy(true);
    try {
      const tournament = await discoverTournament(row.id);
      const all = [];
      for (let p = 0; p < 100; p++) {
        const data = await getOwnTeams(p);
        all.push(...data.content);
        if (p + 1 >= data.totalPages) break;
        if (p === 99) throw Error('TEAM_INVENTORY_LIMIT');
      }
      if (current === ticket.current) {
        setSelected(tournament);
        setTeams(
          all.filter((t) => String(t.sportId) === tournament.sportId && t.status === 'ACTIVE'),
        );
      }
    } catch (e) {
      if (current === ticket.current) setDetailError(registrationError(e));
    } finally {
      if (current === ticket.current) setDetailBusy(false);
    }
  }
  async function selectTeam(value) {
    const current = ++memberTicket.current;
    setTeamId(value);
    setMembers([]);
    setChosen([]);
    setDetailError('');
    if (!value) return;
    setDetailBusy(true);
    try {
      const all = [];
      for (let p = 0; p < 100; p++) {
        const data = await getMembers(Number(value), p);
        if (data.actorUserId !== data.ownerUserId || !data.teamActive)
          throw { response: { status: 403 } };
        all.push(...data.members.content);
        if (p + 1 >= data.members.totalPages) break;
        if (p === 99) throw Error('MEMBER_INVENTORY_LIMIT');
      }
      if (current === memberTicket.current) setMembers(all.filter((m) => m.status === 'ACTIVE'));
    } catch (e) {
      if (current === memberTicket.current) setDetailError(registrationError(e));
    } finally {
      if (current === memberTicket.current) setDetailBusy(false);
    }
  }
  return (
    <section aria-label="Giải đấu từ máy chủ" className="grid gap-4">
      <h2 className="text-xl font-semibold">Giải đấu từ máy chủ</h2>
      <p className="text-sm text-muted-foreground">
        Thông tin giải và đội dưới đây lấy từ API thật. Đăng ký/duyệt chưa mở cho đến khi schema
        FROZEN và runtime được phê duyệt.
      </p>
      <label className="grid gap-1 text-sm">
        Tìm giải trên hệ thống
        <input
          className="rounded-lg border p-2"
          value={keyword}
          onChange={(e) => {
            setKeyword(e.target.value);
            setPage(0);
          }}
        />
      </label>
      <Button variant="outline" disabled={loading} onClick={() => setRevision((n) => n + 1)}>
        Tải lại giải thật
      </Button>
      {loading && <p role="status">Đang tải giải từ máy chủ…</p>}
      {error && <p role="alert">{error}</p>}
      {listing?.content.length === 0 && <p>Chưa có giải phù hợp trên hệ thống.</p>}
      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        {listing?.content.map((t) => (
          <Card key={t.id}>
            <CardContent className="grid gap-2">
              <h3 className="font-semibold">{t.name}</h3>
              <p>
                {t.sportName} · {t.ranked ? 'Xếp hạng' : 'Phong trào'} · {t.status}
              </p>
              <p>
                Đăng ký: {t.registrationStart || 'Chưa cấu hình'}{" – "}
                {t.registrationEnd || 'Chưa cấu hình'} (UTC)
              </p>
              <p>
                {t.registeredTeams}/{t.maxTeams ?? '—'} đội · {t.venueName || 'Chưa chọn cơ sở'}
              </p>
              <Button disabled={detailBusy} onClick={() => detail(t)}>
                Xem giải thật
              </Button>
            </CardContent>
          </Card>
        ))}
      </div>
      {listing?.totalElements > 20 && (
        <nav aria-label="Phân trang giải thật">
          <Button disabled={loading || page === 0} onClick={() => setPage((n) => n - 1)}>
            Trước
          </Button>
          <span>
            {page + 1}/{listing.totalPages}
          </span>
          <Button
            disabled={loading || page + 1 >= listing.totalPages}
            onClick={() => setPage((n) => n + 1)}
          >
            Sau
          </Button>
        </nav>
      )}
      {detailError && <p role="alert">{detailError}</p>}
      {detailBusy && <p role="status">Đang tải đội/thành viên thật…</p>}
      {selected && (
        <section aria-label="Chuẩn bị đăng ký" className="grid gap-3 rounded-xl border p-4">
          <h3>{selected.name}</h3>
          <p>
            Người gửi phải sở hữu đội và có quyền REGISTER_TOURNAMENT. Với Ranked, máy chủ kiểm tra
            Rank/enrollment cùng môn tại APPROVE. Owner không tự là thành viên.
          </p>
          <label className="grid gap-1">
            Đội sở hữu cùng môn
            <NativeSearchableSelect
              value={teamId}
              disabled={detailBusy}
              onChange={(e) => selectTeam(e.target.value)}
            >
              <option value="">Chọn đội của tôi</option>
              {teams.map((t) => (
                <option key={t.id} value={t.id}>
                  {t.name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
          {teams.length === 0 && <p>Không có đội ACTIVE sở hữu cùng môn.</p>}
          {members.map((m) => (
            <label key={m.membershipId} className="flex gap-2">
              <input
                type="checkbox"
                checked={chosen.includes(m.userId)}
                onChange={(e) =>
                  setChosen((ids) =>
                    e.target.checked ? [...ids, m.userId] : ids.filter((id) => id !== m.userId),
                  )
                }
              />
              {m.displayName} · ACTIVE
            </label>
          ))}
          {teamId && members.length === 0 && !detailBusy && (
            <p>Không có thành viên ACTIVE trên đội đã chọn.</p>
          )}
          <p role="status">
            Đây chỉ là lựa chọn chuẩn bị; trạng thái ACTIVE hiện tại không chứng minh đủ điều kiện
            Rank/audit. Chưa tạo PENDING, chưa đóng băng roster. Máy chủ phải xác minh lại trong
            transaction khi runtime được duyệt.
          </p>
          <RegistrationNominationV2
            key={selected.id}
            tournamentId={selected.id}
            teamId={teamId}
            memberUserIds={chosen}
          />
        </section>
      )}
    </section>
  );
}
