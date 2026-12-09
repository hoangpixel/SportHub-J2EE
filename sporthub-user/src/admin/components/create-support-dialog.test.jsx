import { chooseDropdownOption, findDropdownOption } from '@/test/choose-dropdown-option';

vi.mock('@/components/shared/sweet-notice', () => ({
  default: ({ children, icon }) => (
    <div role={icon === 'success' ? 'status' : 'alert'}>{children}</div>
  ),
}));
import { StrictMode, useState } from 'react';
import { beforeEach, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import CreateSupportDialog from './create-support-dialog';
import { createStaffSupportConversation } from '@/services/supportService';
import api from '@/config/axiosClient';
import { hasRole } from '@/services/authz';
vi.mock('@/services/supportService', () => ({ createStaffSupportConversation: vi.fn() }));
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
vi.mock('@/services/authz', () => ({ hasRole: vi.fn() }));
vi.mock('./support-customer-select', () => ({
  default: ({ onChange, disabled }) => (
    <button type="button" disabled={disabled} onClick={() => onChange({ id: 100 })}>
      Synthetic customer
    </button>
  ),
}));
beforeEach(() => {
  createStaffSupportConversation.mockReset();
  api.get.mockReset();
  hasRole.mockReset().mockReturnValue(false);
});
function Harness() {
  const [open, setOpen] = useState(false);
  return (
    <>
      <button onClick={() => setOpen(true)}>Create trigger</button>
      {open && (
        <CreateSupportDialog onClose={() => setOpen(false)} onCreated={() => setOpen(false)} />
      )}
    </>
  );
}
async function setup() {
  render(
    <StrictMode>
      <Harness />
    </StrictMode>,
  );
  const trigger = screen.getByRole('button', { name: 'Create trigger' });
  trigger.getClientRects = () => (trigger.hidden ? [] : [{}]);
  await userEvent.click(trigger);
  return { trigger, dialog: screen.getByRole('dialog') };
}
it.each(['native Escape', 'Cancel'])(
  'restores the invoking visible trigger after %s dismissal in StrictMode',
  async (mode) => {
    const { trigger, dialog } = await setup();
    screen.getByLabelText('Nội dung tin nhắn').focus();
    if (mode === 'native Escape') fireEvent(dialog, new Event('cancel', { cancelable: true }));
    else await userEvent.click(screen.getByRole('button', { name: 'Hủy' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    expect(document.activeElement).toBe(trigger);
  },
);
it('blocks cancellation while creating and returns focus on successful dismissal', async () => {
  let finish;
  createStaffSupportConversation.mockReturnValue(
    new Promise((resolve) => {
      finish = resolve;
    }),
  );
  const { trigger, dialog } = await setup();
  await userEvent.click(screen.getByRole('button', { name: 'Synthetic customer' }));
  await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'), 'Synthetic first reply');
  await userEvent.click(screen.getByRole('button', { name: 'Tạo & gửi tin nhắn' }));
  fireEvent(dialog, new Event('cancel', { cancelable: true }));
  expect(screen.getByRole('dialog')).toBe(dialog);
  expect(screen.getByRole('button', { name: 'Hủy' }).disabled).toBe(true);
  expect(createStaffSupportConversation).toHaveBeenCalledTimes(1);
  await act(async () => finish({ data: { id: 1 } }));
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(document.activeElement).toBe(trigger);
});
it('does not focus an invoking control that has become hidden', async () => {
  const { trigger, dialog } = await setup();
  trigger.hidden = true;
  const focus = vi.spyOn(trigger, 'focus');
  fireEvent(dialog, new Event('cancel', { cancelable: true }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(focus).not.toHaveBeenCalled();
});
it('retains the dialog and draft when creation fails', async () => {
  createStaffSupportConversation.mockRejectedValue({
    response: { status: 403, data: { message: 'Synthetic permission revoked' } },
  });
  await setup();
  await userEvent.click(screen.getByRole('button', { name: 'Synthetic customer' }));
  await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'), 'Synthetic draft');
  await userEvent.click(screen.getByRole('button', { name: 'Tạo & gửi tin nhắn' }));
  expect(await screen.findByRole('alert')).toBeTruthy();
  expect(screen.getByRole('dialog')).toBeTruthy();
  expect(screen.getByLabelText('Nội dung tin nhắn').value).toBe('Synthetic draft');
  expect(screen.getByRole('button', { name: 'Hủy' }).disabled).toBe(false);
});

it('opens the topic list inside the modal and submits the last selected topic', async () => {
  createStaffSupportConversation.mockResolvedValue({ data: { id: 1 } });
  const { dialog } = await setup();
  const topic = screen.getByLabelText('Chủ đề');
  const firstOption = await findDropdownOption(topic, 'Thanh toán');
  expect(dialog.contains(firstOption)).toBe(true);
  await userEvent.click(firstOption);
  await chooseDropdownOption(topic, 'Giải đấu');
  expect(topic.getAttribute('aria-expanded')).toBe('false');

  await userEvent.click(screen.getByRole('button', { name: 'Synthetic customer' }));
  await userEvent.type(screen.getByLabelText('Tiêu đề chi tiết (tùy chọn)'), 'Kiểm tra');
  await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'), 'Tin nhắn thử');
  await userEvent.click(screen.getByRole('button', { name: 'Tạo & gửi tin nhắn' }));
  expect(createStaffSupportConversation).toHaveBeenCalledWith({
    customerUserId: 100,
    subject: 'Giải đấu · Kiểm tra',
    initialMessage: 'Tin nhắn thử',
  });
});

it('requires a venue choice when the selected customer booked at two assigned venues', async () => {
  hasRole.mockImplementation((roles) => roles.includes('ROLE_STAFF'));
  api.get.mockResolvedValue({
    data: [
      { id: 1, name: 'Cơ sở A' },
      { id: 2, name: 'Cơ sở B' },
    ],
  });
  createStaffSupportConversation.mockResolvedValue({ data: { id: 1 } });
  await setup();
  await userEvent.click(screen.getByRole('button', { name: 'Synthetic customer' }));
  const venue = await screen.findByLabelText('Cơ sở');
  await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'), 'Kiểm tra đặt sân');
  const submit = screen.getByRole('button', { name: 'Tạo & gửi tin nhắn' });
  expect(submit.disabled).toBe(true);
  expect(screen.getByRole('dialog').contains(await findDropdownOption(venue, 'Cơ sở B'))).toBe(true);
  await chooseDropdownOption(venue, '2');
  await userEvent.click(submit);
  expect(api.get).toHaveBeenCalledWith(
    '/staff/support/conversations/customers/100/venues',
    expect.any(Object),
  );
  expect(createStaffSupportConversation).toHaveBeenCalledWith(
    expect.objectContaining({ customerUserId: 100, venueId: 2 }),
  );
});
