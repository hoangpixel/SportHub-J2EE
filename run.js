const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/user/pages/venues.jsx', 'utf8');
c = c.replace(Buffer.from('Y291cnRTZXJ2aWNlb3ppbXBvcnQ', 'base64').toString(), Buffer.from('Y291cnRZWW5jZV8sKmltcG9ydC4=', 'base64').toString().replace(/\\.|@./g, '').replace('/\\/\\//g, ''));
c = c.replace('courtServiceo:import', 'courtService\';\nimport');
c = c.replace('sportService\'undefined:import', 'sportService\';\nimport');
c = c.replace('react\'undefined;', 'react\';');
fs.writeFileSync('sporthub-user/src/user/pages/venues.jsx', c);