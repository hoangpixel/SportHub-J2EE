import { expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Dialog, DialogContent, DialogDescription, DialogTitle } from '@/components/ui/dialog';
import NativeSearchableSelect from './native-searchable-select';

function Form({ onSubmit, modal = false }) {
  const form = (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        onSubmit(new FormData(event.currentTarget).get('venueId'));
      }}
    >
      <label htmlFor="venue">Cơ sở</label>
      <NativeSearchableSelect id="venue" name="venueId" required defaultValue="">
        <option value="">Chọn cơ sở</option>
        <option value="9007199254740993">Đà Nẵng</option>
        <option value="2">Đắk Lắk</option>
        <option value="3" disabled>
          Hà Nội
        </option>
      </NativeSearchableSelect>
      <button type="submit">Lưu</button>
      <button type="reset">Đặt lại</button>
    </form>
  );
  return modal ? (
    <Dialog open>
      <DialogContent>
        <DialogTitle>Chọn địa điểm</DialogTitle>
        <DialogDescription>Chọn cơ sở để đặt sân.</DialogDescription>
        {form}
      </DialogContent>
    </Dialog>
  ) : (
    form
  );
}

it('preserves required validation, exact FormData IDs and reset in a modal', async () => {
  const submit = vi.fn();
  const user = userEvent.setup();
  render(<Form onSubmit={submit} modal />);
  const trigger = screen.getByRole('combobox', { name: 'Cơ sở' });
  await user.click(screen.getByRole('button', { name: 'Lưu' }));
  expect(submit).not.toHaveBeenCalled();
  expect(screen.getByRole('alert').textContent).toContain('Vui lòng chọn');
  expect(document.activeElement).toBe(trigger);
  await user.click(trigger);
  await user.type(await screen.findByPlaceholderText('Nhập để tìm…'), 'DA NANG');
  expect(screen.getByRole('option', { name: 'Đà Nẵng' })).toBeTruthy();
  expect(screen.queryByRole('option', { name: 'Đắk Lắk' })).toBeNull();
  await user.keyboard('{ArrowDown}{Enter}');
  expect(trigger.textContent).toContain('Đà Nẵng');
  expect(submit).not.toHaveBeenCalled();
  await user.click(screen.getByRole('button', { name: 'Lưu' }));
  expect(submit).toHaveBeenCalledWith('9007199254740993');
  await user.click(screen.getByRole('button', { name: 'Đặt lại' }));
  await waitFor(() => expect(trigger.textContent).toContain('Chọn cơ sở'));
});

it('shows an empty search, supports Escape, and skips disabled options', async () => {
  const user = userEvent.setup();
  render(<Form onSubmit={vi.fn()} />);
  const trigger = screen.getByRole('combobox', { name: 'Cơ sở' });
  await user.click(trigger);
  const search = await screen.findByPlaceholderText('Nhập để tìm…');
  await user.type(search, 'khong co');
  expect(screen.getByText('Không tìm thấy lựa chọn phù hợp.')).toBeTruthy();
  await user.clear(search);
  const disabled = await screen.findByRole('option', { name: 'Hà Nội' });
  expect(disabled.getAttribute('aria-disabled')).toBe('true');
  await user.keyboard('{Escape}');
  await waitFor(() => expect(trigger.getAttribute('aria-expanded')).toBe('false'));
  expect(trigger.textContent).toContain('Chọn cơ sở');
  await user.tab();
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Lưu' }));
});
