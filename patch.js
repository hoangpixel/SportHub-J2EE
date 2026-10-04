const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venues.jsx', 'utf8');
c = c.replace('return <>', 'return <div className="mx-auto w-full max-w-7xl space-y-6">');
c = c.replace('</>;', '</div>;');
c = c.replace('className="grid gap-4 md:grid-cols-2 xl:grid-cols-3"', 'className="grid gap-6 grid-cols-1 sm:grid-cols-2 lg:grid-cols-3"');
fs.writeFileSync('sporthub-user/src/admin/pages/venues.jsx', c);