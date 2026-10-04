const fs = require('fs');
let c = fs.readFileSync('sporthub-user/src/services/courtService.js', 'utf8');

c = c.replace('export const updateCourt = (id, data) => axiosClient.put(`/owner/courts/${id}`, data);', 'export const updateCourt = (id, data) => axiosClient.put(`/owner/courts/${id}`, data);\nexport const deleteCourt = (id) => axiosClient.delete(`/owner/courts/${id}`);');

fs.writeFileSync('sporthub-user/src/services/courtService.js', c);
