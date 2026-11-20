import { Client } from "@stomp/stompjs";
export function createSupportSocket(token, onConnect, onError) {
  const api = import.meta.env.VITE_API_URL || "http://localhost:8080/api";
  const url = new URL(api, window.location.origin);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  url.pathname = "/ws-support";
  return new Client({
    brokerURL: url.toString(),
    connectHeaders: { Authorization: "Bearer " + token },
    reconnectDelay: 3000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    debug: () => {},
    onConnect,
    onStompError: onError,
    onWebSocketError: onError,
  });
}
// Payloads only invalidate REST data. Private user queues prevent cross-account subscriptions.
export function subscribeSupportConversation(client, conversationId, callback) {
  return client.subscribe("/user/queue/support", (frame) => {
    const event = JSON.parse(frame.body);
    if (event.conversationId === conversationId) callback(event);
  });
}
export function subscribeSupportInbox(client, callback) {
  return client.subscribe("/user/queue/support", (frame) =>
    callback(JSON.parse(frame.body)),
  );
}
