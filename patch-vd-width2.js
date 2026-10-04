const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', 'utf8');

c = c.replace('if (loading) return <div className="mx-auto w-full max-w-7xl space-y-6">{back}<p role="status">Đang tải cơ sở...</p></div>;', 'if (loading) return <>{back}<p role="status">Đang tải cơ sở...</p></>;');

c = c.replace('return <>\n    <div className="flex flex-col gap-4">', 'return <div className="mx-auto w-full max-w-6xl space-y-6">\n    <div className="flex flex-col gap-4">');
c = c.replace('  </>;\n}', '  </div>;\n}');

fs.writeFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', c);
