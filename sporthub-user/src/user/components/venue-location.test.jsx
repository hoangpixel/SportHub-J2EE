import { it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, cleanup } from '@testing-library/react';
import VenueLocation, { venueLocation } from './venue-location';
afterEach(cleanup);
const venue = {
  address: '273 An Dương Vương',
  ward: 'Phường 5',
  district: 'Quận 5',
  city: 'Thành phố Hồ Chí Minh',
};
it('uses verified coordinates before the written address and leaves origin to Maps', () => {
  const result = venueLocation({ ...venue, latitude: '10.762', longitude: '106.681' });
  const url = new URL(result.directionsUrl);
  expect(url.searchParams.get('destination')).toBe('10.762,106.681');
  expect(url.searchParams.has('origin')).toBe(false);
});
it('falls back to the full encoded address when coordinates are absent or invalid', () => {
  for (const coordinates of [
    {},
    { latitude: '', longitude: '' },
    { latitude: 100, longitude: 106 },
  ]) {
    const result = venueLocation({ ...venue, ...coordinates });
    expect(new URL(result.searchUrl).searchParams.get('query')).toBe(
      '273 An Dương Vương, Phường 5, Quận 5, Thành phố Hồ Chí Minh',
    );
  }
});
it('opens maps in a new tab and copies the human readable full address', async () => {
  const writeText = vi.fn().mockResolvedValue();
  Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
  render(<VenueLocation venue={venue} />);
  expect(screen.getByRole('link', { name: 'Chỉ đường' }).getAttribute('target')).toBe('_blank');
  fireEvent.click(screen.getByRole('button', { name: 'Sao chép địa chỉ' }));
  await screen.findByRole('status');
  expect(writeText).toHaveBeenCalledWith(venueLocation(venue).address);
});
it('reports clipboard failure without claiming success', async () => {
  Object.defineProperty(navigator, 'clipboard', {
    value: { writeText: vi.fn().mockRejectedValue(new Error('Denied')) },
    configurable: true,
  });
  render(<VenueLocation venue={venue} />);
  fireEvent.click(screen.getByRole('button', { name: 'Sao chép địa chỉ' }));
  expect((await screen.findByRole('alert')).textContent).toContain('Không sao chép được');
  expect(screen.queryByRole('status')).toBeNull();
});
it('does not create a misleading map link when location is unavailable', () => {
  render(<VenueLocation venue={{}} />);
  expect(screen.getByText('Chưa cập nhật địa chỉ')).toBeTruthy();
  expect(screen.queryByRole('link')).toBeNull();
  expect(screen.queryByRole('button')).toBeNull();
});
