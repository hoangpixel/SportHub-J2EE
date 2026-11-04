// Run only against the disposable verification database described in docs/auth-support-implementation.md.
import assert from "node:assert/strict";
import { Client } from "@stomp/stompjs";
if (process.env.SPORTHUB_SMOKE_TEST !== "1")
  throw Error("Set SPORTHUB_SMOKE_TEST=1 only for the isolated test database.");
const base = process.env.SPORTHUB_SMOKE_API || "http://localhost:8080/api";
async function call(path, token, method = "GET", body, status = 200) {
  const r = await fetch(base + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: "Bearer " + token } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
  });
  const text = await r.text();
  let data;
  try {
    data = JSON.parse(text);
  } catch {
    data = text;
  }
  assert.equal(r.status, status, path + ": " + JSON.stringify(data));
  return data;
}
const admin = await call("/auth/login", null, "POST", {
  username: "admin01",
  password: "12345678",
});
const fixture = await call("/support/conversations/900001", admin.accessToken);
assert.equal(
  fixture.customer.username,
  "migrationfixture",
  "Refusing to run outside synthetic test database",
);
const user = await call("/auth/login", null, "POST", {
  username: "user01",
  password: "12345678",
});
const staffName = "smokestaff" + Date.now();
await call("/admin/users", admin.accessToken, "POST", {
  username: staffName,
  email: staffName + "@example.invalid",
  password: "12345678",
  roles: ["STAFF"],
  status: "ACTIVE",
  fullName: "Synthetic staff",
});
const staff = await call("/auth/login", null, "POST", {
  username: staffName,
  password: "12345678",
});
await call("/auth/google", null, "POST", { idToken: "forged-token" }, 401);
await call(
  "/auth/google/link",
  null,
  "POST",
  { idToken: "forged-token", currentPassword: "wrong" },
  401,
);
const wsUrl = new URL(base);
wsUrl.protocol = wsUrl.protocol === "https:" ? "wss:" : "ws:";
wsUrl.pathname = "/ws-support";
const socket = new Client({
  brokerURL: wsUrl.toString(),
  connectHeaders: { Authorization: "Bearer " + user.accessToken },
  reconnectDelay: 0,
  debug: () => {},
});
let notifications = [];
const connected = new Promise((resolve, reject) => {
  socket.onConnect = () => {
    socket.subscribe("/user/queue/support", (m) =>
      notifications.push(JSON.parse(m.body)),
    );
    resolve();
  };
  socket.onStompError = (f) => reject(Error(f.headers.message));
  socket.onWebSocketError = reject;
});
socket.activate();
await Promise.race([
  connected,
  new Promise((_, reject) =>
    setTimeout(() => reject(Error("WebSocket connect timeout")), 10000),
  ),
]);
try {
  const c = await call(
    "/support/conversations",
    user.accessToken,
    "POST",
    { subject: "Smoke support " + Date.now(), initialMessage: "First message" },
    201,
  );
  const messages = await call(
    "/support/conversations/" + c.id + "/messages",
    user.accessToken,
  );
  assert.equal(messages.content.length, 1);
  assert.equal(messages.content[0].sender.id, user.userId);
  await call(
    "/support/conversations/" + c.id + "/messages",
    staff.accessToken,
    "GET",
    undefined,
    403,
  );
  await call(
    "/staff/support/conversations/contact-grants",
    admin.accessToken,
    "POST",
    {
      operatorId: staff.userId,
      customerUserId: user.userId,
      reason: "Synthetic smoke test responsibility",
    },
    201,
  );
  const assigned = await call(
    "/staff/support/conversations/" + c.id + "/assign",
    staff.accessToken,
    "PUT",
    { staffId: staff.userId },
  );
  assert.equal(assigned.assignedStaff.id, staff.userId);
  await call(
    "/staff/support/conversations/" + c.id + "/status",
    staff.accessToken,
    "PUT",
    { status: "RESOLVED" },
  );
  await call(
    "/support/conversations/" + c.id + "/messages",
    user.accessToken,
    "POST",
    { content: "Still need help" },
    201,
  );
  assert.equal(
    (await call("/support/conversations/" + c.id, user.accessToken)).status,
    "OPEN",
  );
  await call(
    "/staff/support/conversations/" + c.id + "/status",
    staff.accessToken,
    "PUT",
    { status: "CLOSED" },
  );
  await call(
    "/support/conversations/" + c.id + "/messages",
    user.accessToken,
    "POST",
    { content: "blocked" },
    409,
  );
  await call(
    "/staff/support/conversations/" + c.id + "/messages",
    staff.accessToken,
    "POST",
    { content: "blocked" },
    409,
  );
  await call(
    "/support/conversations/" + c.id + "/reopen",
    user.accessToken,
    "PUT",
    {},
    409,
  );
  const history = await call(
    "/support/conversations/" + c.id + "/events",
    user.accessToken,
  );
  assert.deepEqual(
    new Set(history.content.map((e) => e.eventType)),
    new Set(["CREATED", "ASSIGNED", "RESOLVED", "REOPENED", "CLOSED"]),
  );
  const proactive = await call(
    "/staff/support/conversations",
    admin.accessToken,
    "POST",
    {
      customerUserId: user.userId,
      subject: "Staff initiated",
      initialMessage: "Hello from support",
    },
    201,
  );
  assert.equal(proactive.assignedStaff.id, admin.userId);
  const search = await call(
    "/staff/support/conversations/customers?keyword=user01&page=0&size=1",
    staff.accessToken,
  );
  assert.equal(search.size, 1);
  assert.equal(search.content[0].id, user.userId);
  await new Promise((resolve) => setTimeout(resolve, 300));
  assert.ok(
    notifications.some((e) => e.conversationId === c.id),
    "Private STOMP notifications missing",
  );
  console.log(
    JSON.stringify({
      result: "PASS",
      checks: [
        "password login",
        "invalid Google rejected",
        "safe link authentication",
        "atomic first message",
        "scope enforced",
        "assignment",
        "resolved reopen",
        "closed enforced for both senders",
        "audit history",
        "staff initiation",
        "paginated contact search",
        "private STOMP invalidation",
      ],
      notifications: notifications.length,
    }),
  );
} finally {
  await socket.deactivate();
}
