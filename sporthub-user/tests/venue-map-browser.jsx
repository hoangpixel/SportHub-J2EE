import React, { useState } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { VenueAreaMap } from '../src/user/components/venue-area-map';
import { VenueLocationsMap } from '../src/components/shared/venue-map';
import VenueEditor from '../src/admin/components/venue-editor';
import '../src/index.css';
import '../src/admin/venue-module.css';

const venues = [
  {
    id: 90001,
    name: 'Test venue A',
    status: 'ACTIVE',
    address: 'Test address A',
    city: 'Test city',
    district: 'Test district',
    latitude: 10.77,
    longitude: 106.7,
  },
  {
    id: 90002,
    name: 'Test venue B',
    status: 'ACTIVE',
    address: 'Test address B',
    city: 'Test city',
    district: 'Test district',
    latitude: 21.03,
    longitude: 105.85,
  },
  {
    id: 90003,
    name: 'Test venue without coordinates',
    status: 'ACTIVE',
    city: 'Test city',
    district: 'Test district',
    latitude: null,
    longitude: null,
  },
];

function MapBrowserTest() {
  const [mode, setMode] = useState('public');
  const [editor, setEditor] = useState(null);
  return (
    <main
      className="mx-auto max-w-5xl space-y-4 p-4"
      onSubmitCapture={(event) => {
        event.preventDefault();
        event.stopPropagation();
      }}
    >
      <h1>Isolated map UI test — synthetic fixtures, saving disabled</h1>
      <nav className="flex flex-wrap gap-3">
        <button onClick={() => setMode('public')}>Public map</button>
        <button onClick={() => setMode('admin')}>Admin map</button>
        <button onClick={() => setMode('empty')}>Empty map</button>
        <button onClick={() => setEditor({ venue: null })}>Create venue test</button>
        <button onClick={() => setEditor({ venue: venues[0] })}>Edit venue test</button>
      </nav>
      {mode === 'public' && <VenueAreaMap venues={venues} />}
      {mode === 'admin' && <VenueLocationsMap venues={venues} />}
      {mode === 'empty' && <VenueAreaMap venues={[]} />}
      {editor && (
        <VenueEditor
          key={editor.venue?.id || 'new'}
          venue={editor.venue}
          onClose={() => setEditor(null)}
          onSaved={() => {}}
        />
      )}
    </main>
  );
}

createRoot(document.getElementById('root')).render(
  <BrowserRouter>
    <MapBrowserTest />
  </BrowserRouter>,
);
