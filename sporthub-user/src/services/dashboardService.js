import axios from 'axios';
import axiosClient from '@/config/axiosClient';
const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
const session = (token) => ({ headers: { Authorization: 'Bearer ' + token } });
export function dashboardAccess(profile) {
  const roles = profile.roles || [], permissions = profile.permissions || [];
  if (roles.includes('ADMIN')) return permissions.includes('VIEW_ADMIN_DASHBOARD') ? 'admin' : null;
  if (roles.includes('OWNER')) return permissions.includes('VIEW_OWNER_DASHBOARD') ? 'owner' : null;
  return null;
}
export const dashboardApi = {
  profile: (token) => client.get('/users/me', session(token)).then((r) => r.data),
  summary: (scope, token) => {
    if (!['admin', 'owner'].includes(scope)) throw new Error('Phạm vi dashboard chưa hỗ trợ.');
    return client.get('/' + scope + '/dashboard', session(token)).then((r) => r.data);
  },
  top: (scope, token) => {
    if (!['admin', 'owner'].includes(scope)) throw new Error('Phạm vi dashboard chưa hỗ trợ.');
    return client.get('/' + scope + '/dashboard/top-courts', { ...session(token), params: { limit: 5 } }).then((r) => r.data);
  },
};
