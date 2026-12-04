import { useEffect } from 'react';
import mapboxgl from 'mapbox-gl';
import { useMapbox } from './mapbox-map';
import './venue-map-labels.css';

const archipelagoLabels = [
  { name: 'Quần đảo Hoàng Sa', position: [16.5, 112] },
  { name: 'Quần đảo Trường Sa', position: [9.5, 114.5] },
];

export function VenueMapLabels() {
  const map = useMapbox();

  useEffect(() => {
    const labels = archipelagoLabels.map(({ name, position }) => {
      const content = document.createElement('div');
      content.className = 'venue-archipelago-label';
      content.textContent = name;
      const country = document.createElement('small');
      content.append(country);
      country.textContent = 'Việt Nam';
      return new mapboxgl.Marker({ element: content })
        .setLngLat([position[1], position[0]])
        .addTo(map);
    });

    const update = () => {
      const visible = map.getZoom() >= 4 && map.getZoom() <= 9;
      labels.forEach((label) => {
        label.getElement().style.display = visible ? '' : 'none';
      });
    };
    update();
    map.on('zoomend', update);
    return () => {
      map.off('zoomend', update);
      labels.forEach((label) => label.remove());
    };
  }, [map]);

  return null;
}
