const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', 'utf8');

c = c.replace('return <div className="mx-auto w-full max-w-6xl space-y-6">', 'return <>');

const lastClose = c.lastIndexOf('</div>;');
if (lastClose !== -1) {
  c = c.substring(0, lastClose) + '</>;\n}' + c.substring(lastClose + '</div>;\n}'.length);
}

fs.writeFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', c);
