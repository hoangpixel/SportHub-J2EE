import { it, expect, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import TeamLogo from '@/components/teams/TeamLogo';
import AvatarPreview from './avatar-preview';
import { RankEmblem } from './rank-emblem';
import PlayerPreview from './player-preview';
import SearchableSelect from './searchable-select';
import { Dialog, DialogContent, DialogTitle } from '@/components/ui/dialog';
const team = { name: 'Đội tên đầy đủ', logoUrl: 'https://example.invalid/logo.png' };
it.each([
  ['team', <TeamLogo team={team} />, 'Xem logo Đội tên đầy đủ', 'Đội tên đầy đủ', 175],
  [
    'avatar',
    <AvatarPreview name="Người thật" username="actual" className="size-10" />,
    'Xem ảnh Người thật',
    'Người thật',
    175,
  ],
  [
    'avatar with explicit size',
    <AvatarPreview name="Người thật" pixels={230} />,
    'Xem ảnh Người thật',
    'Người thật',
    230,
  ],
  ['rank', <RankEmblem tier="IRON" />, 'Bậc Sắt', 'Bậc Sắt', 175],
  [
    'player',
    <PlayerPreview player={{ fullName: 'Người chơi', username: 'player' }} current />,
    'Xem người chơi Người chơi',
    'Người chơi',
    175,
  ],
])(
  '%s opens correctly sized responsive popup and closes on leave',
  async (kind, node, label, title, pixels) => {
    const user = userEvent.setup();
    render(node);
    await user.hover(screen.getByRole('button', { name: label }));
    await screen.findByText(title);
    await waitFor(() => expect(document.querySelector('[data-image-preview]')).toBeTruthy());
    const box = document.querySelector(`[data-image-preview="${pixels}"]`);
    expect(box).toBeTruthy();
    expect(box.parentElement.style.getPropertyValue('--image-preview-size')).toBe(
      `min(${pixels}px, calc(100vw - 72px), calc(100dvh - 180px))`,
    );
    expect(box.parentElement.classList.contains('w-[240px]')).toBe(
      kind === 'avatar' || kind === 'player',
    );
    await user.unhover(screen.getByRole('button', { name: label }));
    await waitFor(() => expect(document.querySelector('[data-image-preview]')).toBeNull());
  },
);
it.each([
  { name: 'Người chơi', username: 'user06', field: 'username', overflows: false },
  {
    name: 'Người chơi',
    username: 'google_12345678901234567890123456789012345678901234567890',
    field: 'username',
    overflows: true,
  },
  {
    name: 'Nguyễn Thị Minh Anh Nguyễn Trần Phương Thảo Lê Hoàng Minh',
    username: 'user06',
    field: 'name',
    overflows: true,
  },
])('keeps a fixed player preview for $field $username', async ({ name, username, field, overflows }) => {
  const user = userEvent.setup();
  render(<PlayerPreview player={{ fullName: name, username }} />);
  await user.click(screen.getByRole('button', { name: `Xem người chơi ${name}` }));
  const popup = await screen.findByRole('dialog');
  const usernameLine = within(popup).getByText(`@${username}`);
  const nameLine = within(popup).getByText(name);
  const clippedLine = field === 'name' ? nameLine : usernameLine;
  const fullText = field === 'name' ? name : `@${username}`;

  expect(popup.classList.contains('w-[240px]')).toBe(true);
  expect(popup.classList.contains('max-w-[calc(100vw-24px)]')).toBe(true);
  expect(popup.querySelector('[data-image-preview="175"] img')).toBeNull();
  expect(within(popup).getByRole('img', { name: `Ảnh đại diện của ${name}` })).toBeTruthy();
  for (const line of [nameLine, usernameLine]) {
    expect(line.classList.contains('truncate')).toBe(true);
    expect(line.classList.contains('min-w-0')).toBe(true);
  }
  // jsdom has no layout. Simulate the browser's overflow measurement for this line.
  Object.defineProperties(clippedLine, {
    clientWidth: { value: 206 },
    scrollWidth: { value: overflows ? 360 : 206 },
  });

  if (field === 'name' || !overflows) {
    await user.tab();
    if (field === 'username') await user.tab();
    expect(document.activeElement).toBe(clippedLine);
  } else {
    await user.hover(usernameLine);
  }
  if (overflows) {
    const tooltip = await screen.findByRole('tooltip');
    expect(tooltip.textContent).toBe(fullText);
    expect(clippedLine.getAttribute('aria-describedby')).toBe(tooltip.id);
  } else {
    expect(screen.queryByRole('tooltip')).toBeNull();
  }
});
it('preview is portalled above modal and opens by keyboard and touch with fallback', async () => {
  const user = userEvent.setup();
  render(
    <Dialog open>
      <DialogContent>
        <DialogTitle>Team dialog</DialogTitle>
        <AvatarPreview name="Full Name" className="size-10" />
      </DialogContent>
    </Dialog>,
  );
  const trigger = screen.getByRole('button', { name: 'Xem ảnh Full Name' });
  await user.click(trigger);
  await screen.findByText('Full Name');
  const image = document.querySelector('[data-image-preview]');
  expect(image.querySelector('img')).toBeNull();
  expect(image.closest('.z-\\[100\\]')).toBeTruthy();
  expect(image.parentElement.className).toContain('bg-popover');
  await user.keyboard('{Escape}');
  await waitFor(() => expect(document.querySelector('[data-image-preview]')).toBeNull());
  trigger.focus();
  await user.keyboard('{Enter}');
  expect(await screen.findByText('Full Name')).toBeTruthy();
});
it('search matches Vietnamese without accents and returns only a real option ID', async () => {
  const user = userEvent.setup(),
    change = vi.fn();
  render(
    <SearchableSelect
      label="Môn thể thao"
      value=""
      onChange={change}
      options={[
        { value: '6', label: 'Bóng đá' },
        { value: '8', label: 'Cầu lông' },
      ]}
    />,
  );
  await user.click(screen.getByRole('combobox', { name: 'Môn thể thao' }));
  await user.type(await screen.findByLabelText('Tìm môn thể thao'), 'bong da');
  expect(screen.queryByRole('option', { name: 'Cầu lông' })).toBeNull();
  await user.click(screen.getByRole('option', { name: 'Bóng đá' }));
  expect(change).toHaveBeenCalledExactlyOnceWith('6');
});
it('unknown text never becomes a value, Escape closes and disabled stays locked', async () => {
  const user = userEvent.setup(),
    change = vi.fn();
  const { rerender } = render(
    <SearchableSelect
      label="Trạng thái"
      value="ACTIVE"
      onChange={change}
      options={[{ value: 'ACTIVE', label: 'Hoạt động' }]}
    />,
  );
  await user.click(screen.getByRole('combobox', { name: 'Trạng thái' }));
  await user.type(await screen.findByLabelText('Tìm trạng thái'), 'xyz');
  await screen.findByText('Không tìm thấy lựa chọn phù hợp.');
  await user.keyboard('{Enter}{Escape}');
  expect(change).not.toHaveBeenCalled();
  rerender(
    <SearchableSelect
      disabled
      label="Trạng thái"
      value="ACTIVE"
      onChange={change}
      options={[{ value: 'ACTIVE', label: 'Hoạt động' }]}
    />,
  );
  expect(screen.getByRole('combobox', { name: 'Trạng thái' }).disabled).toBe(true);
});
