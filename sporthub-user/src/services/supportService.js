import axiosClient from '@/config/axiosClient';

export const getMySupportConversations = (page = 0, size = 10) =>
  axiosClient.get('/support/conversations/my', { params: { page, size } });
export const createSupportConversation = (subject, initialMessage) =>
  axiosClient.post('/support/conversations', { subject, initialMessage });
export const getSupportMessages = (conversationId, page = 0, size = 30) =>
  axiosClient.get(`/support/conversations/${conversationId}/messages`, {
    params: { page, size },
  });
export const sendSupportMessage = (conversationId, content) =>
  axiosClient.post(`/support/conversations/${conversationId}/messages`, {
    content,
  });
export const getStaffSupportConversations = (status, page = 0, size = 20, operationalQueue = false) =>
  axiosClient.get('/staff/support/conversations', {
    params: { status: status || undefined, page, size, operationalQueue: operationalQueue || undefined },
  });
export const deleteSupportConversation = (id, operator = false) =>
  axiosClient.delete(`${operator ? '/staff' : ''}/support/conversations/${id}`);
export const assignSupportConversation = (conversationId, staffId, reason) =>
  axiosClient.put(`/staff/support/conversations/${conversationId}/assign`, {
    staffId,
    reason,
  });
export const sendStaffSupportMessage = (conversationId, content) =>
  axiosClient.post(`/staff/support/conversations/${conversationId}/messages`, {
    content,
  });
export const updateSupportConversationStatus = (conversationId, status, reason) =>
  axiosClient.put(`/staff/support/conversations/${conversationId}/status`, {
    status,
    reason,
  });
export const reopenSupportConversation = (conversationId) =>
  axiosClient.put(`/support/conversations/${conversationId}/reopen`);
export const getSupportConversation = (id) => axiosClient.get('/support/conversations/' + id);
export const getSupportEvents = (id, page = 0, size = 30) =>
  axiosClient.get('/support/conversations/' + id + '/events', {
    params: { page, size },
  });
export const searchSupportCustomers = (keyword, page = 0, size = 10, signal) =>
  axiosClient.get('/staff/support/conversations/customers', {
    params: { keyword, page, size },
    signal,
  });
export const createStaffSupportConversation = (data) =>
  axiosClient.post('/staff/support/conversations', data);
