import { isActiveSport, requireActiveSport } from '@/services/sport-selection';
import { sortSportOptions } from '@/services/sport-options';
import AvatarPreview from '@/components/shared/avatar-preview';
import SearchableSelect from '@/components/shared/searchable-select';
import { useState, useRef } from 'react';
import { Dialog, DialogContent, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import TeamLogoPicker from '@/components/teams/TeamLogoPicker';
import UserAvatar from '@/components/auth/UserAvatar';
import { uploadTeamLogo } from '@/services/teamLogoService';
import { findTeamOwners, createAdminTeam, getAdminTeam } from '@/services/adminTeamService';
import { teamApiError, uncertainTeamMutation } from '@/services/teamService';
export default function AdminTeamCreateDialog({ open, onClose, sports, onSaved, onUnknown }) {
  const [name, setName] = useState(''),
    [description, setDescription] = useState(''),
    [sport, setSport] = useState(''),
    [query, setQuery] = useState(''),
    [options, setOptions] = useState([]),
    [owner, setOwner] = useState(null),
    [file, setFile] = useState(null),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false),
    [unknown, setUnknown] = useState(false);
  const lock = useRef(false),
    uploaded = useRef(null);
  async function search(e) {
    e.preventDefault();
    if (lock.current || unknown) return;
    lock.current = true;
    setBusy(true);
    setError('');
    setOptions([]);
    try {
      setOptions(await findTeamOwners(query));
    } catch (e) {
      setError(teamApiError(e));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function save(e) {
    e.preventDefault();
    if (lock.current || unknown || !owner) return;
    lock.current = true;
    setBusy(true);
    setError('');
    let started = false;
    if (!sports.some((s) => String(s.id) === sport && isActiveSport(s))) {
      setError('Chọn môn thể thao hợp lệ.');
      lock.current = false;
      setBusy(false);
      return;
    }
    try {
      await requireActiveSport(sport);
      if (file && !uploaded.current) uploaded.current = await uploadTeamLogo(file);
      const payload = {
        ownerUserId: owner.userId,
        sportId: Number(sport),
        name,
        description: description.trim() || null,
        logoUrl: uploaded.current || null,
      };
      started = true;
      const saved = await createAdminTeam(payload);
      const read = await getAdminTeam(saved.id);
      if (
        read.team.ownerUserId !== owner.userId ||
        read.team.sportId !== payload.sportId ||
        read.team.name !== name.trim() ||
        read.team.description !== payload.description ||
        read.team.logoUrl !== payload.logoUrl
      )
        throw Error('READBACK_MISMATCH');
      onSaved(read);
      setName('');
      setDescription('');
      setFile(null);
      uploaded.current = null;
      setOwner(null);
      onClose();
    } catch (e) {
      setError(teamApiError(e));
      if (started && uncertainTeamMutation(e)) {
        setUnknown(true);
        onUnknown();
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!next && !busy) onClose();
      }}
    >
      <DialogContent
        className="max-h-[90dvh] overflow-hidden p-5 sm:max-w-[540px] sm:p-6"
        showCloseButton={!busy}
      >
        <DialogTitle>Tạo đội mới</DialogTitle>
        <DialogDescription>
          Chọn chủ đội và tạo đội thay mặt người dùng. Chủ đội không tự động được tính là cầu thủ.
        </DialogDescription>
        <div className="max-h-[calc(90dvh-13rem)] space-y-4 overflow-y-auto pr-1">
        <form onSubmit={search} className="space-y-2">
          <label className="block text-sm font-medium">
            Tìm chủ đội
            <Input
              required
              minLength={2}
              maxLength={100}
              value={query}
              disabled={busy || unknown}
              onChange={(e) => {
                setQuery(e.target.value);
                setOwner(null);
                setOptions([]);
              }}
              placeholder="Tên hoặc username"
            />
          </label>
          <Button variant="outline" type="submit" disabled={busy || unknown}>
            Tìm tài khoản
          </Button>
          <ul>
            {options.map((u) => (
              <li key={u.userId} className="flex items-center gap-2">
                <AvatarPreview
                  src={u.avatarUrl}
                  name={u.fullName || u.username}
                  username={u.username}
                  className="size-9"
                />
                <Button
                  type="button"
                  variant={owner?.userId === u.userId ? 'secondary' : 'ghost'}
                  disabled={busy || unknown}
                  className="h-auto w-full justify-start py-3"
                  onClick={() => setOwner(u)}
                >
                  <span className="min-w-0 truncate">
                    {u.fullName || u.username} · @{u.username}
                  </span>
                </Button>
              </li>
            ))}
          </ul>
          {owner && (
            <div className="flex items-center gap-3 rounded-xl border bg-muted/30 p-3">
              <AvatarPreview src={owner.avatarUrl} name={owner.fullName || owner.username} username={owner.username} className="size-11 shrink-0" />
              <div className="min-w-0 text-sm">
                <p className="truncate font-semibold">{owner.fullName || owner.username}</p>
                <p className="truncate text-muted-foreground">@{owner.username}</p>
                <p className="truncate text-xs text-muted-foreground">{owner.email}</p>
              </div>
            </div>
          )}
        </form>
        <form onSubmit={save}>
          <fieldset disabled={busy || unknown} className="space-y-4">
            <TeamLogoPicker
              file={file}
              onChange={(f) => {
                setFile(f);
                uploaded.current = null;
              }}
              name={name}
              disabled={busy}
            />
            <label className="block space-y-2">
              Tên đội
              <Input
                required
                maxLength={150}
                value={name}
                onChange={(e) => setName(e.target.value)}
              />
            </label>
            <div className="block space-y-2">
              <SearchableSelect
                label="Môn thể thao"
                value={sport}
                onChange={setSport}
                disabled={busy || unknown}
                options={sortSportOptions(
                  sports.filter(isActiveSport),
                ).map((s) => ({ value: s.id, label: s.name }))}
              />
            </div>
            <label className="block space-y-2">
              Mô tả
              <Textarea
                maxLength={4000}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
              />
            </label>
            <div className="sticky bottom-0 flex justify-end gap-3 border-t bg-background pt-4">
              <Button variant="outline" type="button" onClick={onClose}>
                Hủy bỏ
              </Button>
              <Button disabled={!owner || busy || unknown} type="submit">
                {busy ? 'Đang lưu…' : 'Tạo đội'}
              </Button>
            </div>
          </fieldset>
        </form>
        {error && <p role="alert">{error}</p>}
        {unknown && (
          <p role="alert">
            Kết quả tạo đội chưa rõ. Không gửi lại. Kiểm tra danh sách và chủ đội với quản trị viên;
            chức năng tạo đang khóa để tránh trùng.
          </p>
        )}
        </div>
      </DialogContent>
    </Dialog>
  );
}
