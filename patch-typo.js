const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', 'utf8');

c = c.replace('Lỉch sân chưa được tích hợp trên trang n`y.', 'Lịch sân chưa được tích hợp trên trang này.');

fs.writeFileSync('sporthub-user/src/admin/pages/venue-detail.jsx', c);
