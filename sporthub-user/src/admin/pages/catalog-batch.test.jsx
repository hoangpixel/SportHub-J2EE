import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import VenuesPage from './venues';
const state = vi.hoisted(() => ({ permissions: new Set(), role: true, props: [] }));
vi.mock('@/services/authz', () => ({
  hasPermission: (key) => state.permissions.has(key),
  hasRole: () => state.role,
  getAuthClaims: () => ({ username: 'owner' }),
  canManageVenue: () => false,
}));
vi.mock('@/components/shared/owner-operations', () => ({
  useOwnerOperations: () => ({ allowed: true }),
}));
vi.mock('@/components/batch/BatchImportExportButton', () => ({
  default: (props) => {
    state.props.push(props);
    return <button onClick={props.onImportComplete}>Batch {props.resource}</button>;
  },
}));
vi.mock('@/services/venueService', () => ({
  getManagementVenues: vi.fn(),
  getManagementVenueCourts: vi.fn(),
  venueError: () => 'Lỗi',
}));
vi.mock('@/services/sportService', () => ({ getSports: vi.fn() }));
vi.mock('@/admin/components/venue-editor', () => ({ default: () => null }));
vi.mock('@/admin/components/venue-delete-button', () => ({ default: () => null }));
import { getManagementVenues } from '@/services/venueService';
import { getSports } from '@/services/sportService';
beforeEach(() => {
  vi.clearAllMocks();
  state.permissions = new Set(['VIEW_VENUES']);
  state.role = true;
  state.props = [];
  getManagementVenues.mockResolvedValue({ data: { content: [], totalPages: 0, totalElements: 0 } });
  getSports.mockResolvedValue({ data: { content: [], totalPages: 0 } });
});
it('passes applied filters and refreshes catalog after shared import', async () => {
  render(
    <MemoryRouter>
      <VenuesPage />
    </MemoryRouter>,
  );
  await screen.findByRole('button', { name: 'Batch VENUE' });
  fireEvent.change(screen.getByLabelText('Tìm cơ sở'), { target: { value: 'ABC' } });
  await chooseDropdownOption(screen.getByLabelText('Lọc trạng thái'), 'ACTIVE');
  await waitFor(() =>
    expect(state.props.at(-1).filters).toEqual({ keyword: 'ABC', status: 'ACTIVE', sportId: '' }),
  );
  const count = getManagementVenues.mock.calls.length;
  fireEvent.click(screen.getByRole('button', { name: 'Batch VENUE' }));
  await waitFor(() => expect(getManagementVenues.mock.calls.length).toBeGreaterThan(count));
});
it('hides Batch without catalog permission or operational role', async () => {
  state.permissions.clear();
  const view = render(
    <MemoryRouter>
      <VenuesPage />
    </MemoryRouter>,
  );
  await screen.findByText('Không tìm thấy cơ sở nào phù hợp.');
  expect(screen.queryByRole('button', { name: 'Batch VENUE' })).toBeNull();
  view.unmount();
  state.permissions.add('VIEW_VENUES');
  state.role = false;
  render(
    <MemoryRouter>
      <VenuesPage />
    </MemoryRouter>,
  );
  expect(screen.queryByRole('button', { name: 'Batch VENUE' })).toBeNull();
});
