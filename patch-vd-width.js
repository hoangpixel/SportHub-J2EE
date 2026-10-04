const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', 'utf8');

c = c.replace('return <>', 'return <div className="mx-auto w-full max-w-7xl space-y-6">');
c = c.replace('</>;', '</div>;');

fs.writeFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', c);
