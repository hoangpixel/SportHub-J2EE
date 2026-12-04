import { it, expect, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import TeamLogo from '@/components/teams/TeamLogo';
import AvatarPreview from './avatar-preview';
import { RankEmblem } from './rank-emblem';
import PlayerPreview from './player-preview';
import SearchableSelect from './searchable-select';
import { Dialog, DialogContent, DialogTitle } from '@/components/ui/dialog';
const team = { name: 'Đội tên đầy đủ', logoUrl: 'https://example.invalid/logo.png' };
it.each([
  ['team', <TeamLogo team={team} />, 'Xem logo Đội tên đầy đủ', 'Đội tên đầy đủ'],
  [
    'avatar',
    <AvatarPreview name="Người thật" username="actual" className="size-10" />,
    'Xem ảnh Người thật',
    'Người thật',
  ],
  ['rank', <RankEmblem tier="IRON" />, 'Bậc Sắt', 'Bậc Sắt'],
  [
    'player',
    <PlayerPreview player={{ fullName: 'Người chơi', username: 'player' }} current />,
    'Xem người chơi Người chơi',
    'Người chơi',
  ],
])(
  '%s opens correctly sized responsive popup and closes on leave',
  async (_, node, label, title) => {
    const user = userEvent.setup();
    render(node);
    await user.hover(screen.getByRole('button', { name: label }));
    await screen.findByText(title);
    await waitFor(() => expect(document.querySelector('[data-image-preview]')).toBeTruthy());
    const box = document.querySelector(`[data-image-preview="${230}"]`);
    expect(box).toBeTruthy();
    expect(box.parentElement.style.getPropertyValue('--image-preview-size')).toContain(`${230}px`);
    expect(box.parentElement.style.getPropertyValue('--image-preview-size')).toContain('100vw');
    await user.unhover(screen.getByRole('button', { name: label }));
    await waitFor(() => expect(document.querySelector('[data-image-preview]')).toBeNull());
  },
);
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
