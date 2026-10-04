const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', 'utf8');

c = c.replace(
  "import CourtEditor from '@/admin/components/court-editor';",
  "import CourtEditor from '@/admin/components/court-editor';\nimport CourtDeleteButton from '@/admin/components/court-delete-button';"
);

c = c.replace(
  "<TableCell>{court.status}</TableCell><TableCell>{hasPermission('MANAGE_OWN_COURTS') && venue.ownerUsername === username && <Button size=\"sm\" variant=\"outline\" onClick={() => setCourtEditor({ court })}><Edit className=\"size-3 mr-1\" /> Sửa</Button>}</TableCell>",
  "<TableCell>{court.status}</TableCell><TableCell className=\"space-x-2\">\n  {hasPermission('MANAGE_OWN_COURTS') && venue.ownerUsername === username && <Button size=\"sm\" variant=\"outline\" onClick={() => setCourtEditor({ court })}><Edit className=\"size-3 mr-1\" /> Sửa</Button>}\n  <CourtDeleteButton venue={venue} court={court} onDeleted={() => { if (courts.content.length === 1 && page > 0) setPage(p => p - 1); setRevision(r => r + 1); }} />\n</TableCell>"
);

fs.writeFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', c);
