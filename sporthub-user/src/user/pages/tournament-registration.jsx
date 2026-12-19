import { requireActiveSport } from '@/services/sport-selection';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { teamApi, teamApiError } from '@/services/teamService';
import { registrationApi } from '@/services/registrationService';

export default function TournamentRegistrationPage() {
  const { id } = useParams();
  const [tournamentId, setTournamentId] = useState(id || '');
  const [teams, setTeams] = useState([]);
  const [registrations, setRegistrations] = useState([]);
  const [options, setOptions] = useState(null);
  const [teamId, setTeamId] = useState('');
  const [roster, setRoster] = useState([]);
  const [error, setError] = useState('');
  const [historyError, setHistoryError] = useState('');
  const [notice, setNotice] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [checking, setChecking] = useState(false);
  const selectedTeam = useMemo(
    () => teams.find((team) => String(team.id) === teamId),
    [teams, teamId],
  );
  const captainedTeams = teams.filter(
    (team) =>
      team.currentUserRole === 'CAPTAIN' &&
      team.status === 'ACTIVE' &&
      (!options || team.sportId === options.rules.sportId),
  );

  const loadHistory = async () => {
    try {
      setRegistrations(await registrationApi.mine());
      setHistoryError('');
    } catch (failure) {
      setHistoryError(teamApiError(failure));
    }
  };

  useEffect(() => {
    let active = true;
    Promise.allSettled([teamApi.mine(), registrationApi.mine()]).then(
      ([teamResult, historyResult]) => {
        if (!active) return;
        if (teamResult.status === 'fulfilled') setTeams(teamResult.value);
        else setError(teamApiError(teamResult.reason));
        if (historyResult.status === 'fulfilled') setRegistrations(historyResult.value);
        else setHistoryError(teamApiError(historyResult.reason));
        setLoading(false);
      },
    );
    return () => {
      active = false;
    };
  }, []);

  const checkTournament = async (event) => {
    event.preventDefault();
    setOptions(null);
    setTeamId('');
    setRoster([]);
    setError('');
    setNotice('');
    setChecking(true);
    try {
      setOptions(await registrationApi.options(tournamentId));
    } catch (failure) {
      setError(teamApiError(failure));
    } finally {
      setChecking(false);
    }
  };

  const submit = async (event) => {
    event.preventDefault();
    setSaving(true);
    setError('');
    setNotice('');
    try {
      await requireActiveSport(options.rules.sportId);
      const result = await registrationApi.register(options.tournamentId, {
        teamId: Number(teamId),
        rosterUserIds: roster,
      });
      setNotice(
        'Đã gửi đăng ký #' + result.id + ': ' + result.status + '. Roster và rank đã được chốt.',
      );
      setOptions(null);
      setTeamId('');
      setRoster([]);
      await loadHistory();
    } catch (failure) {
      setError(teamApiError(failure));
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="mx-auto max-w-4xl space-y-6 px-4 py-8">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-black">Đăng ký giải / Roster</h1>
          <p className="text-sm text-muted-foreground">
            Chỉ đội trưởng được gửi. Không có rank hoặc policy hợp lệ thì không tạo đăng ký.
          </p>
        </div>
        <Link to="/my-teams" className="text-sm underline">
          Quản lý đội của tôi
        </Link>
      </div>
      {error && (
        <p
          role="alert"
          className="rounded-lg border border-destructive p-3 text-sm text-destructive"
        >
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="rounded-lg border p-3 text-sm">
          {notice}
        </p>
      )}
      <Card>
        <CardContent className="space-y-4 p-5">
          <form onSubmit={checkTournament} className="flex flex-wrap items-end gap-3">
            <div className="min-w-0 flex-1">
              <Label htmlFor="registration-tournament">Mã giải thực tế</Label>
              <Input
                id="registration-tournament"
                type="number"
                min="1"
                step="1"
                required
                value={tournamentId}
                disabled={checking || saving}
                onChange={(event) => {
                  setTournamentId(event.target.value);
                  setOptions(null);
                  setTeamId('');
                  setRoster([]);
                }}
              />
            </div>
            <Button type="submit" disabled={loading || checking || saving}>
              {checking ? 'Đang kiểm tra...' : 'Kiểm tra điều kiện giải'}
            </Button>
          </form>
          <p className="text-xs text-muted-foreground">
            Danh mục giải hiện có còn dùng dữ liệu mẫu. Nhập ID giải thật; API sẽ kiểm tra độc lập.
            Không thu lệ phí tại đây.
          </p>
          {options && (
            <form onSubmit={submit} className="space-y-4 border-t pt-4">
              <h2 className="font-bold">
                {options.tournamentName} — policy {options.rules.version}
              </h2>
              <Label htmlFor="registration-team">Đội bạn làm đội trưởng</Label>
              <NativeSearchableSelect
                id="registration-team"
                required
                value={teamId}
                disabled={saving}
                onChange={(event) => {
                  setTeamId(event.target.value);
                  setRoster([]);
                }}
                className="w-full rounded-md border bg-background p-2"
              >
                <option value="">Chọn đội</option>
                {captainedTeams.map((team) => (
                  <option key={team.id} value={team.id}>
                    {team.name}
                  </option>
                ))}
              </NativeSearchableSelect>
              {!captainedTeams.length && (
                <p className="text-sm">Chưa có đội ACTIVE cùng môn mà bạn là đội trưởng.</p>
              )}
              {selectedTeam && (
                <fieldset disabled={saving} className="space-y-2">
                  <legend className="mb-2 font-semibold">
                    Chọn roster ({options.rules.minPlayers}–{options.rules.maxPlayers} người)
                  </legend>
                  {selectedTeam.members.map((member) => (
                    <label
                      key={member.userId}
                      className="flex items-center gap-3 rounded border p-3 text-sm"
                    >
                      <input
                        type="checkbox"
                        checked={roster.includes(member.userId)}
                        onChange={(event) =>
                          setRoster((current) =>
                            event.target.checked
                              ? [...current, member.userId]
                              : current.filter((value) => value !== member.userId),
                          )
                        }
                      />
                      <span>
                        {member.username} · {member.role}
                      </span>
                    </label>
                  ))}
                </fieldset>
              )}
              <p className="text-xs text-muted-foreground">
                Rank lấy từ server và được lưu snapshot cùng roster. Thay đổi đội hình sau khi gửi
                không cập nhật snapshot.
              </p>
              <Button
                type="submit"
                disabled={
                  saving ||
                  !teamId ||
                  roster.length < options.rules.minPlayers ||
                  roster.length > options.rules.maxPlayers
                }
              >
                {saving ? 'Đang gửi...' : 'Chốt roster và gửi đăng ký'}
              </Button>
            </form>
          )}
        </CardContent>
      </Card>
      <section className="space-y-3">
        <div className="flex items-center justify-between gap-3">
          <h2 className="text-lg font-bold">Đăng ký do tôi gửi</h2>
          <Button variant="outline" disabled={loading || saving} onClick={loadHistory}>
            Tải lại trạng thái
          </Button>
        </div>
        {historyError && (
          <p role="alert" className="text-sm text-destructive">
            {historyError}
          </p>
        )}
        {loading ? (
          <p>Đang tải...</p>
        ) : (
          !historyError &&
          !registrations.length && (
            <p className="text-sm text-muted-foreground">Chưa gửi đăng ký nào.</p>
          )
        )}
        {registrations.map((registration) => (
          <Card key={registration.id}>
            <CardContent className="space-y-2 p-4">
              <h3 className="font-semibold">
                {registration.tournamentName}{" · "}
                {registration.teamName || 'Đăng ký cũ chưa có snapshot'}
              </h3>
              <p className="text-sm">
                #{registration.id} · {registration.status}{" · Policy: "}
                {registration.policyVersion || 'Chưa có'}
              </p>
              {registration.decisionReason && (
                <p className="text-sm">Phản hồi: {registration.decisionReason}</p>
              )}
              <ul className="space-y-1 text-sm text-muted-foreground">
                {registration.roster.map((member) => (
                  <li key={member.userId}>
                    {member.username} — {member.rankCode} ({member.ratingPoints}{"), phiên bản "}
                    {member.rankVersion}
                  </li>
                ))}
              </ul>
            </CardContent>
          </Card>
        ))}
      </section>
    </div>
  );
}
