import { Client } from '@stomp/stompjs';

export function createSupportSocket(token, onConnect, onError) {
  return new Client({
    brokerURL: 'ws://localhost:8080/ws-support',
    connectHeaders: { Authorization: `Bearer ${token}` },
    reconnectDelay: 3000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    debug: () => {},
    onConnect,
    onStompError: (frame) => onError?.(frame),
    onWebSocketError: (error) => onError?.(error),
  });
}

export function subscribeSupportConversation(client, conversationId, callback) {
  return client.subscribe(`/topic/support/${conversationId}`, (frame) => callback(JSON.parse(frame.body)));
}

export function subscribeSupportInbox(client, callback) {
  return client.subscribe('/topic/support-inbox', (frame) => callback(JSON.parse(frame.body)));
}