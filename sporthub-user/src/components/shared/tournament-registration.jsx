import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { tournamentsApi } from '@/services/tournamentService';

export default function TournamentRegistration({ tournament, manager = false }) {
  const { id, status } = tournament;
  const [teams, setTeams] = useState([]);
  const [entries, setEntries] = useState([]);
  const [choice, setChoice] = useState('');
  const [editing, setEditing] = useState(null);
  const [selected, setSelected] = useState([]);
  const [busy, setBusy] = useState(false);
  const [ready, setReady] = useState(false);
  const [error, setError] = useState('');
  const open = status === 'REGISTRATION_OPEN';
  const team = teams.find((item) => String(item.id) === choice);

  useEffect(() => {
    let active = true;
    Promise.all([
      tournamentsApi.registrations(id, manager),
      manager ? [] : tournamentsApi.eligible(id),
    ])
      .then(([registrations, eligible]) => {
        if (active) {
          setEntries(registrations);
          setTeams(eligible);
          setReady(true);
        }
      })
      .catch((failure) => {
        if (active) setError(failure.response?.data?.message || 'Không tải được dữ liệu đăng ký.');
      });
    return () => {
      active = false;
    };
  }, [id, manager]);

  async function mutate(action) {
    setBusy(true);
    setError('');
    try {
      const { data } = await action();
      setEntries((current) =>
        [...current.filter((entry) => entry.id !== data.id), data].sort((a, b) => a.id - b.id),
      );
      setChoice('');
      setEditing(null);
      setSelected([]);
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không thể lưu đăng ký.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="space-y-4 rounded-xl border p-4">
      <h2 className="text-lg font-semibold">{manager ? 'Hồ sơ đăng ký' : 'Đăng ký đội'}</h2>
      {error && <SweetNotice>{error}</SweetNotice>}
      {ready && entries.length === 0 && <p>Chưa có hồ sơ đăng ký.</p>}
      {entries.map((entry) => (
        <article key={entry.id} className="space-y-2 border-b pb-3">
          <p className="font-medium">
            {entry.teamName}{" · "}
            {{ PENDING: 'Chờ duyệt', APPROVED: 'Đã duyệt', REJECTED: 'Đã từ chối' }[entry.status]}
          </p>
          {entry.frozenRoster?.length > 0 && (
            <ul className="text-sm">
              {entry.frozenRoster.map((player) => (
                <li key={player.userId}>
                  {entry.nominees.find((member) => member.userId === player.userId)?.name ??
                    `Thành viên #${player.userId}`}{" · "}{player.rankTierSnapshot} · {player.ratingPointsSnapshot} điểm
                </li>
              ))}
            </ul>
          )}
          {entry.status === 'PENDING' && (
            <p className="text-sm">{entry.nominees.map((member) => member.name).join(', ')}</p>
          )}
          {open && entry.status === 'PENDING' && (
            <div className="flex flex-wrap gap-2">
              {manager ? (
                <>
                  <Button
                    disabled={busy}
                    onClick={() => mutate(() => tournamentsApi.review(id, entry.id, true))}
                  >
                    Duyệt và chốt đội hình
                  </Button>
                  <Button
                    variant="outline"
                    disabled={busy}
                    onClick={() => mutate(() => tournamentsApi.review(id, entry.id, false))}
                  >
                    Từ chối
                  </Button>
                </>
              ) : (
                teams.some((item) => item.id === entry.teamId) && (
                  <Button
                    variant="outline"
                    disabled={busy}
                    onClick={() => {
                      setEditing(entry.id);
                      setChoice(String(entry.teamId));
                      setSelected(entry.nominatedUserIds);
                    }}
                  >
                    Sửa đội hình
                  </Button>
                )
              )}
            </div>
          )}
        </article>
      ))}
      {!manager && open && ready && (
        <CrudFormDialog
          title="Đăng ký đội hình"
          busy={busy}
          error={error}
          openKey={editing}
          className="space-y-3"
          onSubmit={(event) => {
            event.preventDefault();
            if (!team || selected.length === 0) return;
            mutate(() =>
              editing
                ? tournamentsApi.amend(id, editing, selected)
                : tournamentsApi.register(id, { teamId: team.id, userIds: selected }),
            );
          }}
        >
          <label className="block">
            Đội
            <NativeSearchableSelect
              className="ml-2 rounded border bg-background p-2"
              value={choice}
              disabled={Boolean(editing) || busy}
              onChange={(event) => {
                setChoice(event.target.value);
                setSelected([]);
              }}
            >
              <option value="">Chọn đội</option>
              {teams
                .filter(
                  (item) =>
                    String(item.id) === choice ||
                    !entries.some((entry) => entry.teamId === item.id),
                )
                .map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.name}
                  </option>
                ))}
            </NativeSearchableSelect>
          </label>
          {team && (
            <fieldset className="space-y-2" disabled={busy}>
              <legend>Đội hình đề cử</legend>
              {team.members.map((member) => (
                <label key={member.userId} className="block">
                  <input
                    type="checkbox"
                    className="mr-2"
                    checked={selected.includes(member.userId)}
                    onChange={(event) =>
                      setSelected((current) =>
                        event.target.checked
                          ? [...current, member.userId]
                          : current.filter((value) => value !== member.userId),
                      )
                    }
                  />
                  {member.name}
                </label>
              ))}
            </fieldset>
          )}
          <Button type="submit" disabled={busy || !team || selected.length === 0}>
            {editing ? 'Lưu đội hình' : 'Gửi đăng ký'}
          </Button>
          {editing && (
            <Button
              type="button"
              variant="outline"
              disabled={busy}
              onClick={() => {
                setEditing(null);
                setChoice('');
                setSelected([]);
              }}
            >
              Hủy sửa
            </Button>
          )}
        </CrudFormDialog>
      )}
    </section>
  );
}
