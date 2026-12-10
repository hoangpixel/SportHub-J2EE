import { sortSportOptions } from '@/services/sport-options';
import { PageHeader } from '@/components/shared';
import AvatarPreview from '@/components/shared/avatar-preview';
import SearchableSelect from '@/components/shared/searchable-select';
import TeamLogoPicker from '@/components/teams/TeamLogoPicker';
import { uploadTeamLogo } from '@/services/teamLogoService';
import AdminTeamCreateDialog from '../components/AdminTeamCreateDialog';
import {
  Plus,
  UserPlus,
  Settings,
  Edit,
  Trash2,
  Search,
  RefreshCw,
  Pencil,
  Crown,
  Trophy,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { Card, CardContent } from '@/components/ui/card';
import { Button, buttonVariants } from '@/components/ui/button';
import { Link } from 'react-router-dom';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import TeamLogo from '@/components/teams/TeamLogo';
import TeamMembersPanel from '@/components/teams/TeamMembersPanel';
import { getAdminTeams, getAdminTeam } from '@/services/adminTeamService';
import { updateTeam, teamApiError, uncertainTeamMutation } from '@/services/teamService';
import { getPublicSports } from '@/services/parity-adapters';
import { hasPermission } from '@/services/authz';


export function teamCreatedDate(value) {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(value || '');
  return m ? `${m[3]}/${m[2]}/${m[1]} ${m[4]}:${m[5]}` : '—';
}
const statusText = (value) => ({ ACTIVE: 'Hoạt động', INACTIVE: 'Vô hiệu hóa' })[value] || value;
const selectClass = 'h-10 rounded-lg border border-input bg-background px-3 text-sm';
export default function TeamsPage() {
  const [page, setPage] = useState(0),
    [keyword, setKeyword] = useState(''),
    [sportId, setSport] = useState(''),
    [status, setStatus] = useState(''),
    [revision, refresh] = useState(0);
  const [sports, setSports] = useState([]),
    [sportError, setSportError] = useState(''),
    [state, setState] = useState({ loading: true }),
    [selected, setSelected] = useState(null),
    [mode, setMode] = useState('detail');
  const [detail, setDetail] = useState({}),
    [form, setForm] = useState({}),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [unknown, setUnknown] = useState(null);
  const lock = useRef(false),
    detailTicket = useRef(0),
    uploaded = useRef(null);
  const [file, setFile] = useState(null),
    [createOpen, setCreateOpen] = useState(false),
    [createUnknown, setCreateUnknown] = useState(false),
    [memberLocked, setMemberLocked] = useState(false),
    [registrationAllowed, setRegistrationAllowed] = useState(false);
  const allowed = hasPermission('VIEW_TEAMS');
  const key = [page, keyword, sportId, status, revision, allowed].join(':');
  useEffect(() => {
    let active = true;
    getPublicSports().then(
      (r) => {
        if (active) setSports(r.data);
      },
      () => {
        if (active) setSportError('Không tải được bộ lọc môn thể thao.');
      },
    );
    return () => {
      active = false;
    };
  }, [createOpen]);
  useEffect(() => {
    let active = true;
    setState({ key, loading: true });
    if (!allowed) {
      setState({ key, error: 'Bạn không có quyền xem danh sách đội.' });
      return;
    }
    getAdminTeams({ page, keyword, sportId, status }).then(
      (data) => {
        if (active) setState({ key, data });
      },
      (e) => {
        if (active) setState({ key, error: teamApiError(e) });
      },
    );
    return () => {
      active = false;
    };
  }, [key]);
  const list = state.key === key ? state : { loading: true };
  async function loadDetail(id, requestedMode = 'detail') {
    setRegistrationAllowed(false);
    setFile(null);
    uploaded.current = null;
    const ticket = ++detailTicket.current;
    setSelected(id);
    setMode('detail');
    setDetail({ loading: true });
    setError('');
    setNotice('');
    try {
      const data = await getAdminTeam(id);
      if (ticket !== detailTicket.current) return;
      setDetail({ data });
      if (requestedMode === 'invite' && data.canManageMembership) setMode('invite');
      if (requestedMode === 'edit' && data.canEditMetadata) {
        setForm({
          name: data.team.name,
          description: data.team.description || '',
          logoUrl: data.team.logoUrl || '',
        });
        setMode('edit');
      }
    } catch (e) {
      if (ticket === detailTicket.current) setDetail({ error: teamApiError(e) });
    }
  }
  function close() {
    if (busy || memberLocked) return;
    detailTicket.current++;
    setSelected(null);
    setDetail({});
    setError('');
  }
  async function submit(e) {
    e.preventDefault();
    if (lock.current || unknown || !detail.data?.canEditMetadata) return;
    const payload = {
      name: form.name.trim(),
      description: form.description.trim() || null,
      logoUrl: form.logoUrl.trim() || null,
    };
    if (!payload.name) {
      setError('Nhập tên đội.');
      return;
    }
    lock.current = true;
    setBusy(true);
    setError('');
    let accepted = false,
      started = false;
    try {
      if (file) {
        if (!uploaded.current) uploaded.current = await uploadTeamLogo(file, selected);
        payload.logoUrl = uploaded.current;
      }
      started = true;
      await updateTeam(selected, payload);
      accepted = true;
      const next = await getAdminTeam(selected);
      if (
        next.team.name !== payload.name ||
        next.team.description !== payload.description ||
        next.team.logoUrl !== payload.logoUrl
      )
        throw Error('READBACK_MISMATCH');
      setDetail({ data: next });
      setMode('detail');
      setNotice('Đã lưu và đọc lại thông tin đội từ máy chủ.');
      refresh((n) => n + 1);
    } catch (e) {
      setError(teamApiError(e));
      if (accepted || (started && uncertainTeamMutation(e))) setUnknown({ id: selected, payload });
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function reconcile() {
    if (lock.current || !unknown) return;
    lock.current = true;
    setBusy(true);
    setError('');
    try {
      const next = await getAdminTeam(unknown.id);
      const t = next.team,
        p = unknown.payload;
      if (t.name !== p.name || t.description !== p.description || t.logoUrl !== p.logoUrl)
        throw Error('UNCONFIRMED_METADATA');
      setUnknown(null);
      if (selected === t.id) {
        setDetail({ data: next });
        setMode('detail');
      }
      refresh((n) => n + 1);
      setNotice('Đã đối chiếu thông tin đội với máy chủ.');
    } catch {
      setError('Chưa đối chiếu được thay đổi. Không gửi lại; hãy kiểm tra với quản trị viên.');
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  const team = detail.data?.team;
  return (
    <section className="space-y-6" aria-label="Quản lý đội thể thao">
      <PageHeader
        headingAs="h1"
        title="Quản lý đội thể thao"
        description="Tạo đội, cập nhật thông tin và hỗ trợ các thành viên."
      >
        {hasPermission('CREATE_TEAM') && hasPermission('MANAGE_TEAMS') && (
          <Button disabled={createUnknown || busy || !!unknown} onClick={() => setCreateOpen(true)}>
            <Plus aria-hidden="true" />
            Tạo đội mới
          </Button>
        )}
      </PageHeader>
      {createUnknown && (
        <p role="alert" className="rounded-xl border border-amber-400 p-4">
          Kết quả tạo đội chưa rõ. Không gửi lại; kiểm tra danh sách với chủ đội trước khi thao tác
          tiếp.
        </p>
      )}
      <div
        className="grid items-center gap-3 sm:grid-cols-2 lg:grid-cols-[minmax(0,1.3fr)_minmax(0,1fr)_minmax(0,1fr)]"
        aria-label="Công cụ quản lý đội"
      >
        <div className="relative min-w-0">
          <Search
            aria-hidden="true"
            className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground"
          />
          <Input
            className="h-11 w-full pl-9"
            aria-label="Tìm tên đội"
            placeholder="Tìm tên đội…"
            maxLength={150}
            value={keyword}
            onChange={(e) => {
              setKeyword(e.target.value);
              setPage(0);
            }}
          />
        </div>
        <SearchableSelect
          compact
          hideLabel
          label="Lọc môn thể thao"
          value={sportId}
          onChange={(value) => {
            setSport(value);
            setPage(0);
          }}
          options={[
            { value: '', label: 'Tất cả môn thể thao' },
            ...sortSportOptions(sports).map((s) => ({ value: s.id, label: s.name })),
          ]}
        />
        <SearchableSelect
          compact
          hideLabel
          label="Lọc trạng thái"
          value={status}
          onChange={(value) => {
            setStatus(value);
            setPage(0);
          }}
          options={[
            { value: '', label: 'Tất cả trạng thái' },
            { value: 'ACTIVE', label: 'Hoạt động' },
            { value: 'INACTIVE', label: 'Vô hiệu hóa' },
          ]}
        />
      </div>
      {sportError && <p role="alert">{sportError}</p>}
      {unknown && (
        <div role="alert" className="rounded-xl border border-amber-400 p-4 space-y-3">
          <p>
            Kết quả thay đổi đội chưa rõ. Không tự gửi lại; đối chiếu dữ liệu trước khi chỉnh sửa
            tiếp.
          </p>
          <Button variant="outline" disabled={busy} onClick={reconcile}>
            Đối chiếu thông tin đội
          </Button>
        </div>
      )}
      {error && !selected && <p role="alert">{error}</p>}
      {notice && !selected && <p role="status">{notice}</p>}
      {list.loading ? (
        <p role="status">Đang tải danh sách đội…</p>
      ) : list.error ? (
        <div role="alert" className="rounded-xl border border-destructive p-4">
          {list.error}
          <Button variant="ghost" onClick={() => refresh((n) => n + 1)}>
            Thử tải lại
          </Button>
        </div>
      ) : (
        <>
          <div className="grid gap-6 sm:grid-cols-2 xl:grid-cols-3 2xl:grid-cols-4">
            {list.data.content.map((view) => (
              <Card key={view.team.id} className="min-w-0 rounded-2xl hover:shadow-md">
                <CardContent className="flex h-full flex-col items-center gap-4 p-6 text-center">
                  <TeamLogo team={view.team} />
                  <div>
                    <h2 className="break-words text-lg font-bold">{view.team.name}</h2>
                    <p className="text-sm text-muted-foreground">
                      {view.team.sportName} · {statusText(view.team.status)}
                    </p>
                  </div>
                  <div className="flex items-center gap-2">
                    <AvatarPreview
                      pixels={230}
                      src={view.team.ownerAvatarUrl}
                      name={view.team.ownerName || String(view.team.ownerUserId)}
                      className="size-9"
                    />
                    <p className="text-sm">
                      Chủ đội: {view.team.ownerName || 'Tài khoản #' + view.team.ownerUserId}
                    </p>
                  </div>
                  {view.team.description && (
                    <p className="line-clamp-2 text-sm text-muted-foreground">
                      {view.team.description}
                    </p>
                  )}
                  <div className="mt-auto flex flex-wrap justify-center gap-2">
                    <Button
                      variant="outline"
                      onClick={() => loadDetail(view.team.id)}
                      aria-label={'Chi tiết ' + view.team.name}
                    >
                      <Settings aria-hidden="true" className="size-4" />
                      Quản lý đội
                    </Button>
                    {view.canManageMembership && view.team.status === 'ACTIVE' && (
                      <Button
                        variant="outline"
                        title="Mời thành viên"
                        aria-label={'Mời thành viên ' + view.team.name}
                        onClick={() => loadDetail(view.team.id, 'invite')}
                      >
                        <UserPlus className="size-4" />
                      </Button>
                    )}
                    {view.canEditMetadata && (
                      <Button
                        variant="outline"
                        disabled={busy || !!unknown}
                        onClick={() => loadDetail(view.team.id, 'edit')}
                        title="Chỉnh sửa"
                        aria-label={'Chỉnh sửa ' + view.team.name}
                      >
                        Chỉnh sửa
                      </Button>
                    )}
                    <Button
                      variant="outline"
                      disabled
                      title="Chưa có quy trình giải thể có audit và bảo vệ dữ liệu phụ thuộc"
                      aria-label={'Giải thể chưa khả dụng ' + view.team.name}
                    >
                      <Trash2 className="size-4" />
                    </Button>
                  </div>
                </CardContent>
              </Card>
            ))}
          </div>
          {!list.data.content.length && (
            <Card className="rounded-2xl border-dashed">
              <CardContent className="p-8 text-center text-muted-foreground">
                Chưa có đội phù hợp bộ lọc.
              </CardContent>
            </Card>
          )}
          {list.data.totalElements > 5 && (
            <nav
              className="flex flex-wrap items-center justify-center gap-3"
              aria-label="Phân trang đội"
            >
              <Button variant="outline" disabled={page === 0} onClick={() => setPage((n) => n - 1)}>
                Trước
              </Button>
              <span>
                Trang {page + 1}/{Math.max(1, list.data.totalPages)} · {list.data.totalElements} đội
              </span>
              <Button
                variant="outline"
                disabled={page + 1 >= list.data.totalPages}
                onClick={() => setPage((n) => n + 1)}
              >
                Sau
              </Button>
            </nav>
          )}
        </>
      )}
      <AdminTeamCreateDialog
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        sports={sports}
        onSaved={() => {
          refresh((n) => n + 1);
          setNotice('Đã tạo đội và kiểm tra chủ đội.');
        }}
        onUnknown={() => setCreateUnknown(true)}
      />
      <Dialog
        open={selected !== null}
        onOpenChange={(open) => {
          if (!open) close();
        }}
      >
        <DialogContent
          className="flex max-h-[90dvh] flex-col gap-0 overflow-hidden p-0 sm:max-w-3xl"
          showCloseButton={!busy && !memberLocked}
        >
          <header className="shrink-0 border-b p-5 pr-12 sm:p-6">
            <DialogTitle className="text-xl font-bold">Quản lý đội</DialogTitle>
            <DialogDescription>
              {team
                ? team.sportName + ' · ' + statusText(team.status)
                : 'Đọc thông tin đội từ máy chủ.'}
            </DialogDescription>
          </header>
          <div data-inset-scroll className="min-h-0 space-y-5 overflow-y-auto p-5 sm:p-6">
            {detail.loading ? (
              <p role="status">Đang tải đội…</p>
            ) : detail.error ? (
              <div role="alert">
                {detail.error}
                <Button variant="outline" onClick={() => loadDetail(selected)}>
                  Thử tải lại đội
                </Button>
              </div>
            ) : (
              team && (
                <>
                  <section className="space-y-4">
                    <div className="flex items-start gap-4">
                      <div className="size-20 shrink-0 [&_button]:size-20 [&_img]:size-20 [&_button>div>div]:size-20">
                        <TeamLogo team={team} />
                      </div>
                      <div className="min-w-0 space-y-2">
                        <h2 className="break-words text-xl font-bold">{team.name}</h2>
                        <p className="text-sm text-muted-foreground">
                          {team.sportName} · {statusText(team.status)}
                        </p>
                        {team.createdAt && (
                          <p className="text-xs text-muted-foreground">
                            Ngày tạo: {teamCreatedDate(team.createdAt)}
                          </p>
                        )}
                      </div>
                    </div>
                    <p className="whitespace-pre-wrap break-words text-sm">
                      {team.description || 'Chưa có mô tả.'}
                    </p>
                  </section>
                  <section
                    aria-label="Chủ đội"
                    className="flex min-w-0 items-center gap-3 rounded-xl border bg-muted/20 p-4"
                  >
                    <AvatarPreview
                      pixels={230}
                      src={team.ownerAvatarUrl}
                      name={team.ownerName || String(team.ownerUserId)}
                      className="size-14"
                    />
                    <div className="min-w-0">
                      <p className="break-words font-semibold">
                        {team.ownerName || 'Tài khoản #' + team.ownerUserId}
                      </p>
                      <p className="mt-1 flex items-center gap-1.5 text-sm text-primary">
                        <Crown aria-hidden="true" className="size-4" />
                        Chủ đội
                      </p>
                    </div>
                  </section>
                  {error && (
                    <p role="alert" className="text-destructive">
                      {error}
                    </p>
                  )}
                  {notice && <p role="status">{notice}</p>}
                  {mode === 'edit' && detail.data.canEditMetadata ? (
                    <form className="space-y-4" onSubmit={submit}>
                      <h2 className="font-semibold">Chỉnh sửa đội</h2>
                      <TeamLogoPicker
                        file={file}
                        currentUrl={form.logoUrl}
                        name={form.name}
                        disabled={busy || !!unknown}
                        onChange={(f) => {
                          setFile(f);
                          uploaded.current = null;
                        }}
                      />
                      <label className="block space-y-1">
                        Tên đội
                        <Input
                          required
                          maxLength={150}
                          value={form.name}
                          disabled={busy || !!unknown}
                          onChange={(e) => setForm((f) => ({ ...f, name: e.target.value }))}
                        />
                      </label>
                      <label className="block space-y-1">
                        Mô tả
                        <Textarea
                          maxLength={4000}
                          value={form.description}
                          disabled={busy || !!unknown}
                          onChange={(e) => setForm((f) => ({ ...f, description: e.target.value }))}
                        />
                      </label>
                      <p className="text-xs text-muted-foreground">
                        Chỉ cập nhật tên, mô tả và URL logo. Không đổi chủ đội, môn hoặc trạng thái.
                      </p>
                      <div className="flex gap-2">
                        <Button type="submit" disabled={busy || !!unknown}>
                          {busy ? 'Đang lưu…' : 'Lưu thay đổi'}
                        </Button>
                        <Button
                          type="button"
                          variant="outline"
                          disabled={busy}
                          onClick={() => setMode('detail')}
                        >
                          Hủy chỉnh sửa
                        </Button>
                      </div>
                    </form>
                  ) : (
                    detail.data.canEditMetadata && (
                      <Button
                        variant="outline"
                        disabled={busy || !!unknown}
                        onClick={() => {
                          setFile(null);
                          uploaded.current = null;
                          setForm({
                            name: team.name,
                            description: team.description || '',
                            logoUrl: team.logoUrl || '',
                          });
                          setMode('edit');
                        }}
                      >
                        <Pencil aria-hidden="true" className="size-4" />
                        Chỉnh sửa thông tin đội
                      </Button>
                    )
                  )}
                  {!detail.data.canManageMembership && (
                    <p className="rounded-lg bg-muted p-3 text-sm">
                      Cần là chủ đội hoặc có quyền quản lý đội được cấp để mời, hủy lời mời và xóa
                      thành viên. Quyền sửa thông tin riêng không cấp quyền quản lý thành viên.
                    </p>
                  )}
                  <TeamMembersPanel
                    onRegistrationAllowed={setRegistrationAllowed}
                    key={team.id}
                    teamId={team.id}
                    adminView
                    requestInvite={mode === 'invite'}
                    onLockChange={setMemberLocked}
                  />
                </>
              )
            )}
          </div>
          <footer className="flex shrink-0 flex-wrap justify-end gap-3 border-t p-4">
            {registrationAllowed && (
              <Link to="/tournaments" className={buttonVariants()}>
                <Trophy aria-hidden="true" className="size-4" />
                Đăng ký giải
              </Link>
            )}
            <Button variant="outline" disabled={busy || memberLocked} onClick={close}>
              Đóng
            </Button>
          </footer>
        </DialogContent>
      </Dialog>
    </section>
  );
}
