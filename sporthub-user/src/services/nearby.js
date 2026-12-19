import { useEffect, useRef, useState } from 'react';
import { venuePosition } from './venue-map.mjs';
export function distanceKm(origin, venue) {
  const point = venuePosition(venue);
  if (!origin || !point) return null;
  const rad = (n) => (n * Math.PI) / 180;
  const dlat = rad(point[0] - origin.latitude),
    dlng = rad(point[1] - origin.longitude);
  const a =
    Math.sin(dlat / 2) ** 2 +
    Math.cos(rad(origin.latitude)) * Math.cos(rad(point[0])) * Math.sin(dlng / 2) ** 2;
  return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
}
export function sortNearby(rows, origin, location = (row) => row) {
  return rows
    .map((row, index) => ({ row, index, distance: distanceKm(origin, location(row)) }))
    .sort((a, b) => (a.distance ?? Infinity) - (b.distance ?? Infinity) || a.index - b.index)
    .map((item) => item.row);
}
export function distanceLabel(distance) {
  return distance === null
    ? 'Chưa có tọa độ'
    : distance < 1
      ? `Khoảng ${Math.round(distance * 1000)} m`
      : `Khoảng ${distance.toLocaleString('vi-VN', { maximumFractionDigits: 1 })} km`;
}
export function useNearby() {
  const [state, setState] = useState({ enabled: false, loading: false, position: null, error: '' });
  const epoch = useRef(0);
  useEffect(
    () => () => {
      epoch.current++;
    },
    [],
  );
  function toggle(enabled) {
    const generation = ++epoch.current;
    if (!enabled) {
      setState({ enabled: false, loading: false, position: null, error: '' });
      return;
    }
    if (!navigator.geolocation) {
      setState({
        enabled: false,
        loading: false,
        position: null,
        error: 'Trình duyệt chưa hỗ trợ vị trí. Hãy dùng HTTPS hoặc localhost.',
      });
      return;
    }
    setState({ enabled: true, loading: true, position: null, error: '' });
    navigator.geolocation.getCurrentPosition(
      (result) => {
        if (epoch.current !== generation) return;
        const position = { latitude: result.coords.latitude, longitude: result.coords.longitude };
        if (!venuePosition(position)) {
          setState({
            enabled: false,
            loading: false,
            position: null,
            error: 'Vị trí trả về không hợp lệ.',
          });
          return;
        }
        setState({ enabled: true, loading: false, position, error: '' });
      },
      (failure) => {
        if (epoch.current !== generation) return;
        setState({
          enabled: false,
          loading: false,
          position: null,
          error:
            {
              1: 'Bạn chưa cho phép dùng vị trí. Hãy cấp quyền vị trí trong trình duyệt rồi chọn Gần bạn lần nữa.',
              2: 'Chưa xác định được vị trí. Hãy thử lại hoặc kiểm tra dịch vụ vị trí.',
              3: 'Lấy vị trí quá lâu. Hãy chọn Gần bạn để thử lại.',
            }[failure.code] || 'Không lấy được vị trí hiện tại.',
        });
      },
      { enableHighAccuracy: false, timeout: 10000, maximumAge: 60000 },
    );
  }
  return { ...state, toggle };
}
