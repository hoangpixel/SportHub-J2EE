import { it, expect, vi, afterEach } from 'vitest';
import { renderHook, act, cleanup } from '@testing-library/react';
import { useNearby, distanceKm, sortNearby, distanceLabel } from './nearby';
import { fetchVenueMapPages } from './venue-map-api.mjs';
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});
function geo() {
  const getCurrentPosition = vi.fn();
  Object.defineProperty(navigator, 'geolocation', {
    value: { getCurrentPosition },
    configurable: true,
  });
  return getCurrentPosition;
}
it('requests location only when explicitly enabled, stores it only in hook state', () => {
  const request = geo();
  const { result } = renderHook(() => useNearby());
  expect(request).not.toHaveBeenCalled();
  act(() => result.current.toggle(true));
  expect(request).toHaveBeenCalledOnce();
  expect(result.current.loading).toBe(true);
  act(() => request.mock.calls[0][0]({ coords: { latitude: 10, longitude: 106 } }));
  expect(result.current.position).toEqual({ latitude: 10, longitude: 106 });
  act(() => result.current.toggle(false));
  expect(result.current.position).toBeNull();
  expect(result.current.enabled).toBe(false);
});
it('clears selection and explains permission denial without repeated prompts', () => {
  const request = geo();
  const { result } = renderHook(() => useNearby());
  act(() => result.current.toggle(true));
  act(() => request.mock.calls[0][1]({ code: 1 }));
  expect(result.current.enabled).toBe(false);
  expect(result.current.error).toContain('chưa cho phép');
  expect(request).toHaveBeenCalledOnce();
});
it('does not restore location after user turns the option off while waiting', () => {
  const request = geo();
  const { result } = renderHook(() => useNearby());
  act(() => result.current.toggle(true));
  act(() => result.current.toggle(false));
  act(() => request.mock.calls[0][0]({ coords: { latitude: 10, longitude: 106 } }));
  expect(result.current.position).toBeNull();
  expect(result.current.enabled).toBe(false);
});
it('handles unsupported geolocation and timeout', () => {
  Object.defineProperty(navigator, 'geolocation', { value: undefined, configurable: true });
  const { result } = renderHook(() => useNearby());
  act(() => result.current.toggle(true));
  expect(result.current.error).toContain('chưa hỗ trợ');
  const request = geo();
  act(() => result.current.toggle(true));
  act(() => request.mock.calls[0][1]({ code: 3 }));
  expect(result.current.error).toContain('quá lâu');
});
it('sorts nearest first and keeps unknown coordinates last with stable ties', () => {
  const origin = { latitude: 10, longitude: 106 };
  const rows = [
    { id: 1 },
    { id: 2, latitude: 11, longitude: 106 },
    { id: 3, latitude: 10.01, longitude: 106 },
    { id: 4, latitude: 10.01, longitude: 106 },
    { id: 5, latitude: '', longitude: '' },
  ];
  expect(sortNearby(rows, origin).map((r) => r.id)).toEqual([3, 4, 2, 1, 5]);
  expect(rows[0].id).toBe(1);
  expect(distanceKm(origin, { latitude: 10, longitude: 106 })).toBe(0);
  expect(distanceKm(origin, { latitude: 100, longitude: 106 })).toBeNull();
  expect(distanceLabel(null)).toBe('Chưa có tọa độ');
  expect(distanceLabel(0.5)).toBe('Khoảng 500 m');
});
it('includes later pages before global proximity ordering and pagination', async () => {
  const load = vi
    .fn()
    .mockResolvedValueOnce({
      data: { totalPages: 2, content: [{ id: 1, latitude: 20, longitude: 106 }] },
    })
    .mockResolvedValueOnce({
      data: { totalPages: 2, content: [{ id: 2, latitude: 10.001, longitude: 106 }] },
    });
  const rows = await fetchVenueMapPages(load, { keyword: 'sân' });
  expect(sortNearby(rows, { latitude: 10, longitude: 106 })[0].id).toBe(2);
  expect(load.mock.calls[1][0]).toMatchObject({ page: 1, keyword: 'sân' });
});
it('ignores a late callback from an earlier permission request', () => {
  const request = geo();
  const { result } = renderHook(() => useNearby());
  act(() => result.current.toggle(true));
  act(() => result.current.toggle(false));
  act(() => result.current.toggle(true));
  act(() => request.mock.calls[0][1]({ code: 1 }));
  expect(result.current.loading).toBe(true);
  act(() => request.mock.calls[1][0]({ coords: { latitude: 10, longitude: 106 } }));
  expect(result.current.error).toBe('');
  expect(result.current.position).toEqual({ latitude: 10, longitude: 106 });
});
