const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', 'utf8');

c = c.replace('return <div className="mx-auto w-full max-w-6xl space-y-6">\n      <div className="flex flex-col gap-4">', 'return <>\n      <div className="flex flex-col gap-4">');

c = c.replace('  </div>;\n}', '  </>;\n}');

fs.writeFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', c);
