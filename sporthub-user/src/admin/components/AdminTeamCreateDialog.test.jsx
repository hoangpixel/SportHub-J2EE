vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Dialog from './AdminTeamCreateDialog';
import * as api from '@/services/adminTeamService';
vi.mock('@/services/adminTeamService', () => ({
  findTeamOwners: vi.fn(),
  createAdminTeam: vi.fn(),
  getAdminTeam: vi.fn(),
}));
vi.mock('@/services/teamLogoService', () => ({
  uploadTeamLogo: vi.fn(),
  validateTeamLogo: vi.fn(),
}));
const saved = {
  id: 8,
  ownerUserId: 7,
  sportId: 3,
  name: 'New Team',
  description: null,
  logoUrl: null,
};
let onClose, onSaved, onUnknown;
beforeEach(() => {
  vi.resetAllMocks();
  onClose = vi.fn();
  onSaved = vi.fn();
  onUnknown = vi.fn();
  api.findTeamOwners.mockResolvedValue([{ userId: 7, username: 'owner', fullName: 'Owner' }]);
  api.createAdminTeam.mockResolvedValue(saved);
  api.getAdminTeam.mockResolvedValue({ team: saved });
});
async function setup() {
  render(
    <Dialog
      open
      onClose={onClose}
      onSaved={onSaved}
      onUnknown={onUnknown}
      sports={[{ id: 3, name: 'Tennis', status: 'ACTIVE' }]}
    />,
  );
  expect(api.findTeamOwners).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Tìm chủ đội'), { target: { value: 'owner' } });
  fireEvent.click(screen.getByRole('button', { name: 'Tìm tài khoản' }));
  fireEvent.click(await screen.findByRole('button', { name: /Owner.*@owner/ }));
  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'New Team' } });
  await pickOption('Môn thể thao', 'Tennis');
  return screen.getByRole('button', { name: 'Tạo đội' }).closest('form');
}
it('sends selected owner rather than actor and reads back before success', async () => {
  const form = await setup();
  fireEvent.submit(form);
  fireEvent.submit(form);
  await waitFor(() => expect(onSaved).toHaveBeenCalledTimes(1));
  expect(api.createAdminTeam).toHaveBeenCalledExactlyOnceWith({
    ownerUserId: 7,
    sportId: 3,
    name: 'New Team',
    description: null,
    logoUrl: null,
  });
  expect(api.getAdminTeam).toHaveBeenCalledWith(8);
  expect(onClose).toHaveBeenCalledTimes(1);
});
it('unknown POST stays locked without replay or fake success', async () => {
  const form = await setup();
  api.createAdminTeam.mockRejectedValue(Error('timeout'));
  fireEvent.submit(form);
  await waitFor(() => expect(onUnknown).toHaveBeenCalledTimes(1));
  fireEvent.submit(form);
  expect(api.createAdminTeam).toHaveBeenCalledTimes(1);
  expect(onSaved).not.toHaveBeenCalled();
  expect(screen.getByLabelText('Tên đội').value).toBe('New Team');
});
it('revoked grant keeps inputs and no success/readback', async () => {
  const form = await setup();
  api.createAdminTeam.mockRejectedValue({ response: { status: 403 } });
  fireEvent.submit(form);
  await screen.findByRole('alert');
  expect(onSaved).not.toHaveBeenCalled();
  expect(api.getAdminTeam).not.toHaveBeenCalled();
  expect(onUnknown).not.toHaveBeenCalled();
  expect(screen.getByLabelText('Tên đội').value).toBe('New Team');
});

async function pickOption(label, name) {
  await waitFor(() => expect(screen.getByRole('combobox', { name: label }).disabled).toBe(false));
  fireEvent.click(screen.getByRole('combobox', { name: label }));
  fireEvent.click(await screen.findByRole('option', { name, exact: true }));
  await waitFor(() => expect(screen.queryByRole('option', { name, exact: true })).toBeNull());
}
