import { expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import UserHomePage from './home';

vi.mock('@/services/use-venue-directory', () => ({
  useVenueDirectory: () => ({
    data: [
      {
        id: 901,
        name: 'Integrated Venue',
        status: 'ACTIVE',
        city: 'Test City',
        address: 'Test Address',
        openTime: '06:00',
        closeTime: '22:00',
      },
    ],
    loading: false,
    error: '',
    retry: vi.fn(),
  }),
  useSportDirectory: () => ({
    data: [{ id: 902, name: 'Integrated Sport', status: 'ACTIVE', description: 'Sport from API' }],
    loading: false,
    error: '',
    retry: vi.fn(),
  }),
}));
vi.mock('@/user/components/venue-area-map-resource', () => ({
  VenueAreaMapResource: () => <div data-testid="venue-map" />,
}));
vi.mock('../components/OpenPlayMarquee', () => ({ OpenPlayMarquee: () => null }));
vi.mock('@/components/shared/AddressFilters', () => ({ default: () => null }));
vi.mock('@/components/shared/ScrollReveal', () => ({
  ScrollReveal: ({ children }) => <div>{children}</div>,
  AnimatedCounter: ({ to }) => <span>{to}</span>,
  TypewriterText: ({ text }) => <span>{text}</span>,
  ScrollProgressBar: () => null,
  ScrollToTopButton: () => null,
}));

it('retains real venue/sport directories and the venue map after develop integration', () => {
  render(
    <MemoryRouter>
      <UserHomePage />
    </MemoryRouter>,
  );
  expect(screen.getByText('Integrated Venue')).not.toBeNull();
  expect(screen.getAllByText('Integrated Sport').length).toBeGreaterThan(0);
  expect(screen.getByTestId('venue-map')).not.toBeNull();
  expect(document.querySelector('a[href="/venues/901"]')).not.toBeNull();
});
