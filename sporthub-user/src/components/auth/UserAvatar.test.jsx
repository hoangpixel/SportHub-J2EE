import { it, expect } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import UserAvatar from './UserAvatar';

it('loads an image with no-referrer and no overflowing alt text, then falls back on failure', () => {
  const { rerender } = render(
    <UserAvatar src="https://lh3.googleusercontent.com/picture" name="Phạm Minh Hoàng" />,
  );
  const root = screen.getByRole('img', { name: 'Ảnh đại diện của Phạm Minh Hoàng' });
  let img = root.querySelector('img');
  expect(img.getAttribute('alt')).toBe('');
  expect(img.getAttribute('referrerpolicy')).toBe('no-referrer');
  fireEvent.load(img);
  expect(img.className).not.toContain('invisible');
  fireEvent.error(img);
  expect(img.className).toContain('invisible');
  expect(screen.getByText('MH')).not.toBeNull();
  rerender(
    <UserAvatar src="https://fixture.blob.core.windows.net/new.png" name="Phạm Minh Hoàng" />,
  );
  img = root.querySelector('img');
  fireEvent.load(img);
  expect(img.getAttribute('src')).toContain('new.png');
  expect(img.className).not.toContain('invisible');
});

it('uses bounded initials when there is no image', () => {
  render(<UserAvatar name="Nguyễn Thị Minh Anh" />);
  expect(screen.getByText('MA')).not.toBeNull();
  expect(screen.getByRole('img').querySelector('img')).toBeNull();
});
