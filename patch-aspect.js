const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', 'utf8');

c = c.replace('className="relative aspect-video overflow-hidden rounded-lg bg-muted lg:col-span-2 lg:aspect-video"', 'className="relative aspect-[16/9] overflow-hidden rounded-lg bg-muted lg:col-span-2 lg:aspect-[21/9]"');

fs.writeFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', c);
