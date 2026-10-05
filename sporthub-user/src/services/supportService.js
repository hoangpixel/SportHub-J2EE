import axiosClient from '@/config/axiosClient';

export const getMySupportConversations = (page = 0, size = 10) => axiosClient.get('/support/conversations/my', { params: { page, size } });
export const createSupportConversation = (subject) => axiosClient.post('/support/conversations', { subject });
export const getSupportMessages = (conversationId, page = 0, size = 30) => axiosClient.get(`/support/conversations/${conversationId}/messages`, { params: { page, size } });
export const sendSupportMessage = (conversationId, content) => axiosClient.post(`/support/conversations/${conversationId}/messages`, { content });
export const getStaffSupportConversations = (status, page = 0, size = 20) => axiosClient.get('/staff/support/conversations', { params: { status: status || undefined, page, size } });
export const assignSupportConversation = (conversationId, staffId) => axiosClient.put(`/staff/support/conversations/${conversationId}/assign`, { staffId });
export const sendStaffSupportMessage = (conversationId, content) => axiosClient.post(`/staff/support/conversations/${conversationId}/messages`, { content });
export const updateSupportConversationStatus = (conversationId, status) => axiosClient.put(`/staff/support/conversations/${conversationId}/status`, { status });
export const reopenSupportConversation = (conversationId) => axiosClient.put(`/support/conversations/${conversationId}/reopen`);