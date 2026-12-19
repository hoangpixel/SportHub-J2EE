import { act, render, screen } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import { MapboxMap, MapboxMarker, fitMap } from './mapbox-map';

const state = vi.hoisted(() => ({ maps: [], markers: [], token: 'pk.fixture' }));
vi.mock('@/services/mapbox.mjs', () => ({
  get MAPBOX_TOKEN() {
    return state.token;
  },
  MAPBOX_STYLE: 'mapbox/streets-v12',
}));
vi.mock('./venue-map-labels', () => ({ VenueMapLabels: () => null }));
vi.mock('mapbox-gl', () => ({
  default: {
    Map: class {
      constructor(options) {
        this.options = options;
        this.events = {};
        this.remove = vi.fn();
        this.jumpTo = vi.fn();
        state.maps.push(this);
      }
      on(name, handler) {
        this.events[name] = handler;
      }
      setStyle = vi.fn();
      addControl() {}
      resize() {}
    },
    Marker: class {
      constructor(options) {
        this.options = options;
        this.events = {};
        this.remove = vi.fn();
        state.markers.push(this);
      }
      setLngLat(value) {
        this.position = value;
        return this;
      }
      addTo() {
        return this;
      }
      on(name, handler) {
        this.events[name] = handler;
      }
      getLngLat() {
        return { wrap: () => ({ lat: 11, lng: 107 }) };
      }
    },
    Popup: class {
      setDOMContent() {
        return this;
      }
      remove() {}
    },
    NavigationControl: class {},
  },
}));

beforeEach(() => {
  state.maps.length = 0;
  state.markers.length = 0;
  state.token = 'pk.fixture';
});

it('follows the page theme without recreating the map', async () => {
  const root = document.documentElement;
  root.classList.add('dark');
  const view = render(<MapboxMap />);
  try {
    const map = state.maps[0];
    expect(map.options.style).toBe('mapbox://styles/mapbox/dark-v11');
    await act(async () => root.classList.remove('dark'));
    expect(map.setStyle).toHaveBeenCalledWith('mapbox://styles/mapbox/streets-v12');
    await act(async () => root.classList.add('dark'));
    expect(map.setStyle).toHaveBeenLastCalledWith('mapbox://styles/mapbox/dark-v11');
    expect(state.maps).toHaveLength(1);
  } finally {
    view.unmount();
    root.classList.remove('dark');
  }
});

it('uses Mapbox streets, preserves longitude/latitude order, updates dragging and removes resources', async () => {
  const onMove = vi.fn();
  const view = render(
    <MapboxMap>
      <MapboxMarker position={[10, 106]} label="Cơ sở" draggable onMove={onMove} />
    </MapboxMap>,
  );
  const map = state.maps[0];
  expect(map.options.style).toBe('mapbox://styles/mapbox/streets-v12');
  expect(map.options.language).toBe('vi');
  await act(async () => map.events.load());
  const marker = state.markers[0];
  expect(marker.position).toEqual([106, 10]);
  act(() => marker.events.dragend());
  expect(onMove).toHaveBeenCalledWith({ latitude: 11, longitude: 107 });
  fitMap(map, [{ position: [12, 109] }]);
  expect(map.jumpTo).toHaveBeenCalledWith({ center: [109, 12], zoom: 15 });
  view.unmount();
  expect(map.remove).toHaveBeenCalledTimes(1);
  expect(marker.remove).toHaveBeenCalledTimes(1);
});
