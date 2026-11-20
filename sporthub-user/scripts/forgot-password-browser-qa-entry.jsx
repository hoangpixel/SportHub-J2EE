// Browser-QA entry only. Not imported by the production application.
import React from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import ModernAuthSlider from '../src/user/components/ModernAuthSlider';
import '../src/index.css';

createRoot(document.getElementById('root')).render(
  <React.StrictMode><MemoryRouter initialEntries={['/login']}><ModernAuthSlider /></MemoryRouter></React.StrictMode>,
);
