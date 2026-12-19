import { fitMap } from '@/components/shared/mapbox-map';
import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { VenueExplorerMap } from './venue-explorer-map';
const state = vi.hoisted(() => ({
  markers: [],
  map: { on: vi.fn(), off: vi.fn(), flyTo: vi.fn(), project: vi.fn(), getZoom: () => 14 },
}));
vi.mock('@/components/shared/mapbox-map', () => ({
  MapboxMap: ({ children }) => <div>{children}</div>,
  MapboxMarker: () => null,
  useMapbox: () => state.map,
  lngLat: (p) => [p[1], p[0]],
  fitMap: vi.fn(),
}));
vi.mock('mapbox-gl', () => ({
  default: {
    Marker: class {
      constructor(options) {
        this.options = options;
        this.remove = vi.fn();
        state.markers.push(this);
      }
      setLngLat(point) {
        this.point = point;
        return this;
      }
      addTo() {
        return this;
      }
    },
  },
}));
beforeEach(() => {
  state.markers.length = 0;
  state.map.flyTo.mockClear();
  fitMap.mockClear();
});
const props = { markers: [], venues: [], onFit: vi.fn() };
it('does not display or request user location until a permitted position is passed', () => {
  render(
    <MemoryRouter>
      <VenueExplorerMap {...props} />
    </MemoryRouter>,
  );
  expect(state.markers).toHaveLength(0);
  expect(screen.queryByRole('button', { name: 'Về vị trí hiện tại của tôi' })).toBeNull();
  expect(state.map.flyTo).not.toHaveBeenCalled();
});
it('shows current location, centers on it and removes it when nearest is disabled', () => {
  const view = render(
    <MemoryRouter>
      <VenueExplorerMap {...props} userPosition={{ latitude: 10.76, longitude: 106.68 }} />
    </MemoryRouter>,
  );
  expect(state.markers[0].point).toEqual([106.68, 10.76]);
  expect(state.markers[0].options.element.textContent).toBe('');
  expect(state.markers[0].options.element.getAttribute('aria-label')).toBe(
    'Vị trí hiện tại của bạn',
  );
  expect(state.map.flyTo).toHaveBeenCalledWith(
    expect.objectContaining({ center: [106.68, 10.76], zoom: 14 }),
  );
  state.map.flyTo.mockClear();
  fireEvent.click(screen.getByRole('button', { name: 'Về vị trí hiện tại của tôi' }));
  expect(state.map.flyTo).toHaveBeenCalledOnce();
  view.rerender(
    <MemoryRouter>
      <VenueExplorerMap {...props} userPosition={null} />
    </MemoryRouter>,
  );
  expect(state.markers[0].remove).toHaveBeenCalledOnce();
  expect(screen.queryByRole('button', { name: 'Về vị trí hiện tại của tôi' })).toBeNull();
});

it('fits the selected area without pulling the viewport back to the user', () => {
  const first = [{ id: 1, position: [10.7, 106.6] }],
    next = [{ id: 2, position: [11.2, 107.1] }];
  const view = render(
    <MemoryRouter>
      <VenueExplorerMap
        {...props}
        markers={first}
        fitRequest={0}
        userPosition={{ latitude: 10.76, longitude: 106.68 }}
      />
    </MemoryRouter>,
  );
  state.map.flyTo.mockClear();
  fitMap.mockClear();
  view.rerender(
    <MemoryRouter>
      <VenueExplorerMap
        {...props}
        markers={next}
        fitRequest={1}
        userPosition={{ latitude: 10.76, longitude: 106.68 }}
      />
    </MemoryRouter>,
  );
  expect(fitMap).toHaveBeenLastCalledWith(state.map, next);
  expect(state.map.flyTo).not.toHaveBeenCalled();
  expect(state.markers).toHaveLength(1);
  fireEvent.click(screen.getByRole('button', { name: 'Về vị trí hiện tại của tôi' }));
  expect(state.map.flyTo).toHaveBeenCalledWith(
    expect.objectContaining({ center: [106.68, 10.76] }),
  );
});
