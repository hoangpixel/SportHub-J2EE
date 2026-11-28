import { expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Button } from './button';
import { Dialog, DialogContent, DialogDescription, DialogTitle, DialogTrigger } from './dialog';

function TestDialog({ trigger }) {
  return (
    <Dialog>
      {trigger}
      <DialogContent>
        <DialogTitle>Dialog title</DialogTitle>
        <DialogDescription>Dialog description</DialogDescription>
      </DialogContent>
    </Dialog>
  );
}

it('lets SweetAlert render above a scrolling form without closing the form', async () => {
  const { default: Swal } = await import('sweetalert2');
  const user = userEvent.setup();
  render(<TestDialog trigger={<DialogTrigger>Open form</DialogTrigger>} />);
  await user.click(screen.getByRole('button', { name: 'Open form' }));
  const originalDialog = screen.getByRole('dialog');
  const alert = Swal.fire({ title: 'Lỗi thử nghiệm', text: 'Kiểm tra lại ngày chốt lương.', confirmButtonText: 'Đã hiểu', heightAuto: false });
  try {
    const confirm = await screen.findByRole('button', { name: 'Đã hiểu' });
    expect(document.body.querySelector(':scope > .swal2-container')).not.toBeNull();
    expect(originalDialog.contains(confirm)).toBe(false);
    await user.click(confirm);
    await alert;
    await waitFor(() => expect(screen.getByRole('dialog')).toBe(originalDialog));
    await user.click(screen.getByRole('button', { name: 'Close' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  } finally { Swal.close(); }
});

it('renders asChild as one button and preserves click handlers, styling and dialog state', async () => {
  const user = userEvent.setup();
  const onClick = vi.fn();
  const onTriggerClick = vi.fn();
  const { container } = render(<TestDialog trigger={
    <DialogTrigger asChild onClick={onTriggerClick}>
      <Button size="lg" className="custom-trigger" onClick={onClick}>Open dialog</Button>
    </DialogTrigger>
  } />);
  const trigger = screen.getByRole('button', { name: 'Open dialog' });
  expect(container.querySelectorAll('button').length).toBe(1);
  expect(container.querySelector('button button')).toBeNull();
  expect(trigger.classList.contains('custom-trigger')).toBe(true);
  expect(trigger.getAttribute('aria-haspopup')).toBe('dialog');
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
  await user.click(trigger);
  expect(onClick).toHaveBeenCalledTimes(1);
  expect(onTriggerClick).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('dialog')).not.toBeNull();
  expect(trigger.getAttribute('aria-expanded')).toBe('true');
  await user.click(screen.getByRole('button', { name: 'Close' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  await waitFor(() => expect(document.activeElement).toBe(trigger));
});

it.each(['{Enter}', ' '])('supports keyboard opening with %s and Escape closing', async (key) => {
  const user = userEvent.setup();
  render(<TestDialog trigger={<DialogTrigger asChild><Button>Open dialog</Button></DialogTrigger>} />);
  const trigger = screen.getByRole('button', { name: 'Open dialog' });
  await user.tab();
  expect(document.activeElement).toBe(trigger);
  await user.keyboard(key);
  expect(screen.getByRole('dialog')).not.toBeNull();
  await user.keyboard('{Escape}');
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  await waitFor(() => expect(document.activeElement).toBe(trigger));
});

it('keeps default and render-prop triggers working', async () => {
  const user = userEvent.setup();
  const { unmount } = render(<TestDialog trigger={<DialogTrigger>Default trigger</DialogTrigger>} />);
  await user.click(screen.getByRole('button', { name: 'Default trigger' }));
  expect(screen.getByRole('dialog')).not.toBeNull();
  unmount();
  render(<TestDialog trigger={<DialogTrigger render={<Button />}>Rendered trigger</DialogTrigger>} />);
  await user.click(screen.getByRole('button', { name: 'Rendered trigger' }));
  expect(screen.getByRole('dialog')).not.toBeNull();
});

it('does not open a disabled asChild trigger', async () => {
  const user = userEvent.setup();
  render(<TestDialog trigger={<DialogTrigger asChild disabled><Button>Open dialog</Button></DialogTrigger>} />);
  const trigger = screen.getByRole('button', { name: 'Open dialog' });
  expect(trigger.disabled).toBe(true);
  await user.click(trigger);
  expect(screen.queryByRole('dialog')).toBeNull();
});
