import { inactiveSportError, inactiveSportMessage, requireActiveSport } from '@/services/sport-selection';
import { sortSportOptions } from '@/services/sport-options';
import AvatarPreview from '@/components/shared/avatar-preview';
import SearchableSelect from '@/components/shared/searchable-select';
import TeamLogo from '@/components/teams/TeamLogo';
import TeamMembersPanel from '@/components/teams/TeamMembersPanel';
import TeamLogoPicker from '@/components/teams/TeamLogoPicker';
import { uploadTeamLogo } from '@/services/teamLogoService';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import { useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Plus, ArrowLeft, Edit, Search, SlidersHorizontal } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import RankPanel from '../components/rank-panel';
import {
  getOwnTeams,
  getTeam,
  getTeamSports,
  createTeam,
  updateTeam,
  uncertainTeamMutation,
  teamApiError,
} from '@/services/teamService';

const blank = { name: '', description: '', logoUrl: '', sportId: '' };
export default function UserMyTeamsPage() {
  const [params, setParams] = useSearchParams();
  const routeValue = params.get('team');
  const routeId =
    routeValue && /^[1-9][0-9]*$/.test(routeValue) && Number.isSafeInteger(Number(routeValue))
      ? Number(routeValue)
      : null;
  const [query, setQuery] = useState(''),
    [sportFilter, setSportFilter] = useState(''),
    [statusFilter, setStatusFilter] = useState('');
  const [page, setPage] = useState(0),
    [revision, setRevision] = useState(0);
  const [view, setView] = useState(routeId == null ? 'list' : 'detail'),
    [selectedId, setSelectedId] = useState(routeId);
  const [list, setList] = useState({ key: null }),
    [detail, setDetail] = useState({ key: null });
  const [sports, setSports] = useState({ key: null }),
    [sportPage, setSportPage] = useState(0);
  const [form, setForm] = useState(blank),
    [busy, setBusy] = useState(false),
    [uncertain, setUncertain] = useState(false);
  const [feedback, setFeedback] = useState(''),
    [formError, setFormError] = useState('');
  const lock = useRef(false);
  const [editableTeam, setEditableTeam] = useState(null),
    [memberLocked, setMemberLocked] = useState(false);
  const [logoFile, setLogoFile] = useState(null),
    [uploading, setUploading] = useState(false);
  const uploaded = useRef(null);
  const unknownEpoch = useRef(0);
  useEffect(() => {
    if (selectedId !== routeId) {
      setSelectedId(routeId);
      setView(routeId == null ? 'list' : 'detail');
      setFormError('');
    }
  }, [routeId]);
  const listKey = `${page}:${revision}`,
    detailKey = `${selectedId}:${revision}`,
    sportKey = `${sportPage}:${revision}`;
  useEffect(() => {
    let active = true;
    const startedEpoch = unknownEpoch.current;
    getOwnTeams(page).then(
      (data) => {
        if (active) setList({ key: listKey, data, epoch: startedEpoch });
      },
      (error) => {
        if (active) setList({ key: listKey, error });
      },
    );
    return () => {
      active = false;
    };
  }, [page, revision]);
  useEffect(() => {
    if (selectedId == null) return;
    let active = true;
    getTeam(selectedId).then(
      (data) => {
        if (active) setDetail({ key: detailKey, data });
      },
      (error) => {
        if (active) setDetail({ key: detailKey, error });
      },
    );
    return () => {
      active = false;
    };
  }, [selectedId, revision]);
  useEffect(() => {
    if (view !== 'create') return;
    let active = true;
    getTeamSports(sportPage).then(
      (data) => {
        if (active) setSports({ key: sportKey, data });
      },
      (error) => {
        if (active) setSports({ key: sportKey, error });
      },
    );
    return () => {
      active = false;
    };
  }, [view, sportPage, revision]);
  const listing = list.key === listKey ? list : null;
  const current = detail.key === detailKey ? detail : null;
  const sportList = sports.key === sportKey ? sports : null;
  const team = current?.data;
  const visibleTeams = (listing?.data?.content || []).filter(
    (t) =>
      t.name.toLocaleLowerCase('vi').includes(query.toLocaleLowerCase('vi')) &&
      (!sportFilter || String(t.sportId) === sportFilter) &&
      (!statusFilter || t.status === statusFilter),
  );
  const canAcknowledge =
    uncertain &&
    !busy &&
    view === 'list' &&
    !!listing?.data &&
    listing.epoch === unknownEpoch.current;
  function acknowledge() {
    if (!canAcknowledge) return;
    setUncertain(false);
    setFeedback('Đã mở lại biểu mẫu theo xác nhận của bạn; không tự gửi lại yêu cầu cũ.');
  }
  function openCreate() {
    setForm(blank);
    setLogoFile(null);
    uploaded.current = null;
    setFormError('');
    setSportPage(0);
    setView('create');
  }
  function edit() {
    setLogoFile(null);
    uploaded.current = null;
    setForm({
      name: team.name,
      description: team.description ?? '',
      logoUrl: team.logoUrl ?? '',
    });
    setFormError('');
    setView('edit');
  }
  function reconcile() {
    setView('list');
    setSelectedId(null);
    setParams({});
    setRevision((n) => n + 1);
    setFormError('');

  }
  async function submit(event) {
    event.preventDefault();
    if (lock.current || uncertain) return;
    const creating = view === 'create';
    let request = { name: form.name, description: form.description, logoUrl: form.logoUrl };
    if (creating) {
      const sportId = Number(form.sportId);
      if (
        !sportList?.data?.content.some((sport) => sport.id === sportId && sport.status === 'ACTIVE')
      ) {
        setFormError('Chọn môn ACTIVE từ danh sách máy chủ trên trang hiện tại.');
        return;
      }
      request.sportId = sportId;
    } else if (!team) {
      setFormError('Tải lại chi tiết đội trước khi sửa.');
      return;
    }
    lock.current = true;
    setBusy(true);
    setFormError('');
    setFeedback('');
    let metadataStarted = false;
    try {
      if (creating) {
        try {
          await requireActiveSport(request.sportId);
        } catch (error) {
          if (inactiveSportError(error)) {
            setForm((current) => ({ ...current, sportId: '' }));
            setSports((current) => current.data
              ? { ...current, data: { ...current.data, content: current.data.content.filter((item) => item.id !== request.sportId) } }
              : current);
          }
          setFormError(inactiveSportError(error) ? inactiveSportMessage : teamApiError(error));
          return;
        }
      }
      if (logoFile) {
        setUploading(true);
        if (!uploaded.current)
          uploaded.current = await uploadTeamLogo(logoFile, creating ? null : team.id);
        request.logoUrl = uploaded.current;
        setUploading(false);
      }
      metadataStarted = true;
      const saved = creating ? await createTeam(request) : await updateTeam(team.id, request);
      setFeedback('Máy chủ đã xác nhận lưu thông tin đội. Đang tải lại dữ liệu để đối chiếu.');
      setSelectedId(saved.id);
      setParams({ team: String(saved.id) });
      setView('detail');
      setPage(0);
      setDetail({ key: `${saved.id}:${revision}`, data: saved });
      setRevision((n) => n + 1);
    } catch (error) {
      if (metadataStarted && uncertainTeamMutation(error)) {
        unknownEpoch.current += 1;
        setUncertain(true);
        setFeedback(
          'Chưa xác định yêu cầu đã được lưu hay chưa. Không tự gửi lại. Hãy tải lại danh sách để đối soát trước khi mở biểu mẫu mới.',
        );
      } else
        setFormError(
          metadataStarted
            ? teamApiError(error)
            : 'Không tải được logo. Kiểm tra ảnh, kết nối hoặc dịch vụ lưu trữ; thông tin đội chưa được gửi lưu.',
        );
    } finally {
      lock.current = false;
      setBusy(false);
      setUploading(false);
    }
  }
  function field(key, label, multiline = false) {
    const Control = multiline ? Textarea : Input;
    return (
      <label className="block space-y-2 text-sm font-medium" key={key}>
        {label}
        <Control
          aria-label={label}
          value={form[key]}
          required={key === 'name'}
          maxLength={key === 'name' ? 150 : key === 'description' ? 4000 : 500}
          onChange={(event) => setForm((previous) => ({ ...previous, [key]: event.target.value }))}
        />
      </label>
    );
  }
  const statusText = (value) =>
    value === 'ACTIVE' ? 'Hoạt động' : value === 'INACTIVE' ? 'Vô hiệu hóa' : value;
  const membersPanel = (
    <TeamMembersPanel
      key={view === 'detail' ? (team?.id ?? 'loading') : 'inbox'}
      teamId={view === 'detail' ? (team?.id ?? null) : null}
      onOwnerTeam={setEditableTeam}
      onLockChange={setMemberLocked}
    />
  );
  return (
    <div className="py-8">
      <div className="mx-auto max-w-7xl space-y-6 px-4 sm:px-6 lg:px-8">
        <section aria-label="Đội của tôi" className="space-y-6">
          <header className="flex flex-wrap items-center justify-between gap-4 border-b border-border pb-6">
            <div>
              <span className="text-[11px] font-bold uppercase tracking-widest text-muted-foreground">
                ĐỘI CỦA TÔI
              </span>
              <h1 className="text-2xl font-black sm:text-3xl">Cùng đồng đội, tiến xa hơn.</h1>
              <p className="mt-1 text-xs text-muted-foreground">
                Tạo đội và cập nhật thông tin đội của bạn.
              </p>
            </div>
            <div className="flex flex-wrap gap-2">
              {view !== 'list' && (
                <Button
                  variant="outline"
                  disabled={busy || memberLocked}
                  onClick={() => {
                    setView('list');
                    setSelectedId(null);
                    setParams({});
                    setFormError('');
                  }}
                >
                  <ArrowLeft className="size-4" />
                  Danh sách đội
                </Button>
              )}
              <Button variant="outline" disabled={busy || memberLocked} onClick={reconcile}>
                {uncertain ? 'Tải lại để đối soát' : 'Làm mới'}
              </Button>
              {view === 'list' && (
                <Button disabled={busy || uncertain} onClick={openCreate}>
                  <Plus className="size-4" />
                  Tạo đội mới
                </Button>
              )}
            </div>
          </header>
          {feedback && view === 'list' && (
            <p role="status" className="rounded-lg border bg-muted p-3 text-sm">
              {feedback}
            </p>
          )}
          {uncertain && view === 'list' && (
            <div
              role="alert"
              className="space-y-3 rounded-lg border border-amber-500/50 p-4 text-sm"
            >
              <p>
                Kết quả chưa xác định; biểu mẫu đang khóa để tránh gửi trùng. Vui lòng tải lại danh
                sách và kiểm tra trước khi thao tác tiếp.
              </p>
              <p>
                Một trang không chứng minh không có đội trùng; hãy kiểm tra các trang khác và chi
                tiết liên quan trước khi gửi yêu cầu mới.
              </p>
              <Button variant="outline" disabled={!canAcknowledge} onClick={acknowledge}>
                Tôi đã kiểm tra danh sách, mở lại biểu mẫu
              </Button>
            </div>
          )}
          <section className="space-y-6" aria-label="Danh sách đội sở hữu">
            {!listing ? (
              <p role="status">Đang tải danh sách đội…</p>
            ) : listing.error ? (
              <p
                role="alert"
                className="rounded-lg border border-destructive p-3 text-sm text-destructive"
              >
                {teamApiError(listing.error)}
              </p>
            ) : (
              <>
                <div
                  className="rounded-2xl border border-border bg-card p-4 sm:p-5"
                  aria-label="Bộ lọc đội của tôi"
                >
                  <div className="mb-4 flex items-center gap-2 text-xs font-semibold text-muted-foreground">
                    <SlidersHorizontal className="size-4" aria-hidden="true" />
                    Tìm đội của bạn
                  </div>
                  <div
                    className="grid items-end gap-4 md:grid-cols-3 lg:grid-cols-3"
                    role="group"
                    aria-label="Bộ lọc đội"
                  >
                    <div className="min-w-0 space-y-2">
                      <label
                        htmlFor="my-team-search"
                        className="block text-xs font-semibold text-muted-foreground"
                      >
                        Tìm kiếm đội
                      </label>
                      <div className="relative">
                        <Search
                          className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground"
                          aria-hidden="true"
                        />
                        <Input
                          id="my-team-search"
                          aria-label="Tìm tên đội trên trang"
                          className="h-11 w-full rounded-xl pl-10 text-sm"
                          placeholder="Nhập tên đội cần tìm…"
                          maxLength={150}
                          value={query}
                          onChange={(event) => setQuery(event.target.value)}
                        />
                      </div>
                    </div>
                    <div className="min-w-0 space-y-2">
                      <span
                        className="block text-xs font-semibold text-muted-foreground"
                        aria-hidden="true"
                      >
                        Môn thể thao
                      </span>
                      <SearchableSelect
                        compact
                        hideLabel
                        label="Lọc môn trên trang"
                        value={sportFilter}
                        onChange={setSportFilter}
                        options={[
                          { value: '', label: 'Tất cả môn thể thao' },
                          ...sortSportOptions(
                            new Map(listing.data.content.map((item) => [item.sportId, item])).values(),
                            (item) => item.sportId,
                          ).map((item) => ({ value: item.sportId, label: item.sportName })),
                        ]}
                      />
                    </div>
                    <div className="min-w-0 space-y-2">
                      <span
                        className="block text-xs font-semibold text-muted-foreground"
                        aria-hidden="true"
                      >
                        Trạng thái
                      </span>
                      <SearchableSelect
                        compact
                        hideLabel
                        label="Lọc trạng thái trên trang"
                        value={statusFilter}
                        onChange={setStatusFilter}
                        options={[
                          { value: '', label: 'Tất cả trạng thái' },
                          ...[...new Set(listing.data.content.map((item) => item.status))].map(
                            (status) => ({ value: status, label: statusText(status) }),
                          ),
                        ]}
                      />
                    </div>
                  </div>
                  <div className="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-border pt-3 text-xs text-muted-foreground">
                    <p>Bộ lọc áp dụng cho trang đang xem.</p>
                    <span className="rounded-full bg-muted px-3 py-1 font-medium">
                      {listing.data.totalElements} đội sở hữu
                    </span>
                  </div>
                </div>
                <TeamMembersPanel
                  unified
                  teamQuery={query}
                  ownedTotal={listing.data.totalElements}
                  ownedCards={visibleTeams.map((item) => (
                    <Card
                      key={item.id}
                      className="h-full rounded-2xl transition-shadow hover:shadow-md"
                    >
                      <CardContent className="flex h-full flex-col gap-4 p-6 text-center">
                        <div className="flex justify-center">
                          <TeamLogo team={item} />
                        </div>
                        <div>
                          <h2 className="break-words font-bold">{item.name}</h2>
                          <p className="mt-1 text-xs text-muted-foreground">
                            {item.sportName} · {statusText(item.status)}
                          </p>
                        </div>
                        <p className="text-sm">Bạn là chủ đội</p>
                        {item.description && (
                          <p className="line-clamp-2 text-sm text-muted-foreground">
                            {item.description}
                          </p>
                        )}
                        <Button
                          className="mt-auto w-full"
                          variant="outline"
                          aria-label={`Xem đội ${item.name}`}
                          onClick={() => {
                            setSelectedId(item.id);
                            setParams({ team: String(item.id) });
                            setFormError('');
                            setView('detail');
                          }}
                        >
                          Xem đội →
                        </Button>
                      </CardContent>
                    </Card>
                  ))}
                />
                {!visibleTeams.length && (
                  <p className="text-sm text-muted-foreground">
                    {listing.data.content.length
                      ? 'Chưa có đội phù hợp. Bạn có thể thay đổi bộ lọc.'
                      : 'Bạn chưa có đội sở hữu trên trang này.'}
                  </p>
                )}
                {listing.data.totalElements > 5 && (
                  <nav
                    aria-label="Phân trang đội"
                    className="flex flex-wrap items-center justify-center gap-3"
                  >
                    <Button
                      variant="outline"
                      disabled={page === 0}
                      onClick={() => setPage((number) => number - 1)}
                    >
                      Trước
                    </Button>
                    <span className="text-sm">
                      Trang {page + 1}/{Math.max(1, listing.data.totalPages)}
                    </span>
                    <Button
                      variant="outline"
                      disabled={page + 1 >= listing.data.totalPages}
                      onClick={() => setPage((number) => number + 1)}
                    >
                      Sau
                    </Button>
                  </nav>
                )}
              </>
            )}
          </section>
          {view !== 'list' && (
            <Dialog
              open
              onOpenChange={(open) => {
                if (!open && !busy && !memberLocked) {
                  setView('list');
                  setSelectedId(null);
                  setParams({});
                }
              }}
            >
              <DialogContent
                className={
                  view === 'detail'
                    ? 'max-h-[90dvh] overflow-y-auto sm:max-w-5xl'
                    : 'max-h-[90dvh] gap-5 overflow-y-auto p-5 sm:max-w-[540px] sm:p-6'
                }
                showCloseButton={!busy && !memberLocked}
              >
                <DialogTitle className="pr-8 text-xl font-bold">
                  {view === 'create'
                    ? 'Tạo đội mới'
                    : view === 'edit'
                      ? 'Chỉnh sửa đội'
                      : 'Chi tiết và quản lý đội'}
                </DialogTitle>
                <DialogDescription className={view === 'detail' ? undefined : 'sr-only'}>
                  Thông tin và thành viên của đội được cập nhật từ máy chủ.
                </DialogDescription>
                {view === 'detail' ? (
                  !current ? (
                    <p role="status">Đang tải đội…</p>
                  ) : current.error ? (
                    <p
                      role="alert"
                      className="rounded-lg border border-destructive p-3 text-sm text-destructive"
                    >
                      {teamApiError(current.error)}
                    </p>
                  ) : (
                    <div className="grid gap-6 lg:grid-cols-3" data-testid="team-detail-layout">
                      <Card className="rounded-2xl">
                        <CardContent className="space-y-4 p-6">
                          <TeamLogo team={team} />
                          <h2 className="break-words text-xl font-bold">{team.name}</h2>
                          <p className="text-sm text-muted-foreground">
                            {team.sportName} · {statusText(team.status)}
                          </p>
                          <div className="flex items-center gap-2">
                            <AvatarPreview
                              src={team.ownerAvatarUrl}
                              name={team.ownerName || String(team.ownerUserId)}
                              className="size-9"
                            />
                            <p className="text-sm">
                              Chủ đội: {team.ownerName || `#${team.ownerUserId}`}
                            </p>
                          </div>
                          <p className="whitespace-pre-wrap break-words text-sm">
                            {team.description || 'Chưa có mô tả.'}
                          </p>
                          {(editableTeam === team.id ||
                            listing?.data?.content.some(
                              (t) => t.id === team.id && t.ownerUserId === team.ownerUserId,
                            )) && (
                            <div className="flex flex-wrap gap-2">
                              <Button
                                variant="outline"
                                aria-label="Sửa thông tin đội"
                                disabled={
                                  busy || memberLocked || uncertain || team.status !== 'ACTIVE'
                                }
                                onClick={edit}
                              >
                                <Edit className="size-4" />
                                Chỉnh sửa đội
                              </Button>
                            </div>
                          )}
                          {team.status !== 'ACTIVE' && (
                            <p className="text-sm text-muted-foreground">
                              Đội đang vô hiệu hóa. Thông tin được giữ lại; chỉnh sửa tạm dừng.
                            </p>
                          )}
                        </CardContent>
                      </Card>
                      {membersPanel}
                    </div>
                  )
                ) : (
                  <div className="min-w-0 w-full">
                    <form onSubmit={submit} className="space-y-4" aria-busy={busy}>
                      <fieldset disabled={busy || uncertain} className="space-y-4 min-w-0">
                        <TeamLogoPicker
                          file={logoFile}
                          currentUrl={form.logoUrl}
                          name={form.name}
                          disabled={busy}
                          onChange={(file) => {
                            setLogoFile(file);
                            uploaded.current = null;
                          }}
                        />

                        {field('name', 'Tên đội')}
                        {view === 'create' && (
                          <div className="space-y-2">
                            <SearchableSelect
                              label="Môn thể thao của đội"
                              value={form.sportId}
                              onChange={(value) =>
                                setForm((previous) => ({ ...previous, sportId: value }))
                              }
                              disabled={busy || uncertain}
                              loading={!sportList}
                              options={sortSportOptions(
                                (sportList?.data?.content || []).filter((sport) => sport.status === 'ACTIVE'),
                              ).map((sport) => ({ value: sport.id, label: sport.name }))}
                            />
                            {!sportList && <p role="status">Đang tải môn thể thao…</p>}
                            {sportList?.error && (
                              <p role="alert">{teamApiError(sportList.error)}</p>
                            )}
                            {sportList?.data && sportList.data.totalPages > 1 && (
                              <div className="flex gap-2">
                                <Button
                                  type="button"
                                  variant="outline"
                                  disabled={sportPage === 0}
                                  onClick={() => {
                                    setForm((previous) => ({ ...previous, sportId: '' }));
                                    setSportPage((number) => number - 1);
                                  }}
                                >
                                  Môn trước
                                </Button>
                                <Button
                                  type="button"
                                  variant="outline"
                                  disabled={sportPage + 1 >= sportList.data.totalPages}
                                  onClick={() => {
                                    setForm((previous) => ({ ...previous, sportId: '' }));
                                    setSportPage((number) => number + 1);
                                  }}
                                >
                                  Môn sau
                                </Button>
                              </div>
                            )}
                          </div>
                        )}
                        {uploading && <p role="status">Đang tải logo lên…</p>}
                        {field('description', 'Mô tả', true)}
                        <div className="flex justify-end gap-3 border-t pt-5">
                          <Button
                            type="button"
                            variant="outline"
                            disabled={busy}
                            onClick={() => {
                              setFormError('');
                              setView(selectedId == null ? 'list' : 'detail');
                            }}
                          >
                            Hủy bỏ
                          </Button>
                          <Button
                            type="submit"
                            disabled={busy || uncertain || (view === 'create' && !sportList?.data)}
                          >
                            {busy
                              ? 'Đang chờ máy chủ…'
                              : view === 'create'
                                ? 'Tạo đội'
                                : 'Lưu thay đổi'}
                          </Button>
                        </div>
                      </fieldset>
                    </form>
                  </div>
                )}
                {formError && (
                  <p
                    role="alert"
                    className="rounded-lg border border-destructive/40 p-3 text-sm text-destructive"
                  >
                    {formError}
                  </p>
                )}
                {feedback && (view === 'detail' || uncertain) && (
                  <p role="status" className="text-sm">
                    {feedback}
                  </p>
                )}
                {uncertain && (
                  <div
                    role="alert"
                    className="space-y-2 rounded-xl border border-amber-500/50 p-3 text-sm"
                  >
                    <p>Kết quả chưa xác định; biểu mẫu đang khóa để tránh gửi trùng.</p>
                    <p>
                      Một trang không chứng minh không có đội trùng; hãy kiểm tra các trang khác và
                      chi tiết liên quan trước khi gửi yêu cầu mới.
                    </p>
                    <Button variant="outline" disabled={busy} onClick={reconcile}>
                      Tải lại để đối soát
                    </Button>
                    <Button variant="outline" disabled={!canAcknowledge} onClick={acknowledge}>
                      Tôi đã kiểm tra danh sách, mở lại biểu mẫu
                    </Button>
                  </div>
                )}
                {(view === 'detail' || uncertain) && (
                  <Button
                    variant="outline"
                    disabled={busy || memberLocked}
                    onClick={() => {
                      setView('list');
                      setSelectedId(null);
                      setParams({});
                      setFormError('');
                    }}
                  >
                    Danh sách đội
                  </Button>
                )}
              </DialogContent>
            </Dialog>
          )}
        </section>
        <section aria-label="Hạng cá nhân từ máy chủ" className="space-y-3">
          <h2 className="font-semibold">Hạng cá nhân — độc lập với đội</h2>
          <RankPanel variant="team" />
        </section>
      </div>
    </div>
  );
}
