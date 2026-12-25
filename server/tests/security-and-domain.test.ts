import test from "node:test";
import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import type { Server } from "node:http";
import jwt from "jsonwebtoken";
import { openDatabase, type WalletDb } from "../src/db.js";
import { readConfig, type ServerConfig } from "../src/config.js";
import { createApp, type CreateAppOptions } from "../src/app.js";
import { computeMinCashFlow } from "../src/minCashFlow.js";
import { PushService, type PushSender } from "../src/pushService.js";

interface SentPushRecord {
  tokens: string[];
  title: string;
  body: string;
  data: Record<string, string>;
}

interface TestServerContext {
  baseUrl: string;
  db: WalletDb;
  config: ServerConfig;
  server: Server;
  sentPushes: SentPushRecord[];
  close: () => Promise<void>;
}

async function startTestServer(
  options: {
    configOverrides?: Partial<ServerConfig>;
    appOptions?: CreateAppOptions;
  } = {},
): Promise<TestServerContext> {
  const db = openDatabase(":memory:");
  const config = readConfig({
    dbPath: ":memory:",
    jwtSecret: "test-secret-key",
    googleWebClientIds: ["test-web-client-id.apps.googleusercontent.com"],
    smtpUser: "",
    smtpPass: "",
    ...options.configOverrides,
  });

  const sentPushes: SentPushRecord[] = [];
  const pushSender: PushSender = options.appOptions?.pushSender ?? {
    async sendEachForMulticast(params) {
      sentPushes.push(params);
      return { successCount: params.tokens.length, invalidTokens: [], errorSummary: "" };
    },
  };

  const app = createApp(db, config, {
    ...options.appOptions,
    pushSender,
  });

  const server = app.listen(0);
  await new Promise<void>((resolve) => {
    if (server.listening) {
      resolve();
      return;
    }
    server.once("listening", () => resolve());
  });
  const { port } = server.address() as AddressInfo;
  const baseUrl = `http://127.0.0.1:${port}`;

  return {
    baseUrl,
    db,
    config,
    server,
    sentPushes,
    close: async () => {
      await new Promise<void>((resolve, reject) => {
        server.close((err) => (err ? reject(err) : resolve()));
      });
      db.close();
    },
  };
}

async function apiJson(
  baseUrl: string,
  path: string,
  options: { method?: string; token?: string; authHeader?: string; body?: unknown } = {},
) {
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
  };
  if (options.authHeader !== undefined) {
    headers.Authorization = options.authHeader;
  } else if (options.token) {
    headers.Authorization = `Bearer ${options.token}`;
  }

  const res = await fetch(`${baseUrl}${path}`, {
    method: options.method || "GET",
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  });
  const data = (await res.json()) as Record<string, any>;
  return { status: res.status, data };
}

async function registerUser(
  baseUrl: string,
  email: string,
  displayName: string,
): Promise<{ userId: number; token: string }> {
  const res = await apiJson(baseUrl, "/api/auth/register", {
    method: "POST",
    body: {
      email,
      password: "password123",
      displayName,
    },
  });
  assert.equal(res.status, 201);
  return {
    userId: res.data.user.id as number,
    token: res.data.token as string,
  };
}

test("JWT authentication enforcement returns 401 for missing, non-Bearer, wrong-secret, and expired tokens", async () => {
  const ctx = await startTestServer();
  try {
    // Missing Authorization header
    for (const [method, path, body] of [
      ["GET", "/api/auth/me", undefined],
      ["GET", "/api/groups", undefined],
      ["POST", "/api/groups", { name: "Test Group" }],
    ] as const) {
      const res = await apiJson(ctx.baseUrl, path, { method, body });
      assert.equal(res.status, 401, `${method} ${path} without auth should return 401`);
    }

    // Non-Bearer header
    const basicRes = await apiJson(ctx.baseUrl, "/api/groups", {
      authHeader: "Basic abc123",
    });
    assert.equal(basicRes.status, 401);

    // Token signed with a different secret
    const wrongSecretToken = jwt.sign(
      { userId: 1, email: "a@b.com" },
      "wrong-secret",
    );
    const wrongSecretRes = await apiJson(ctx.baseUrl, "/api/groups", {
      token: wrongSecretToken,
    });
    assert.equal(wrongSecretRes.status, 401);

    // Expired token
    const expiredToken = jwt.sign(
      { userId: 1, email: "a@b.com" },
      ctx.config.jwtSecret,
      { expiresIn: -10 },
    );
    const expiredRes = await apiJson(ctx.baseUrl, "/api/groups", {
      token: expiredToken,
    });
    assert.equal(expiredRes.status, 401);
  } finally {
    await ctx.close();
  }
});

test("Non-member IDOR protection returns 403 across all group-scoped endpoints", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "usera@student.edu.vn", "User A");
    const userB = await registerUser(ctx.baseUrl, "userb@student.edu.vn", "User B");
    const userC = await registerUser(ctx.baseUrl, "outsider@student.edu.vn", "User C");

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Phong 101", groupType: "ROOMMATE" },
    });
    assert.equal(groupRes.status, 201);
    const groupId = groupRes.data.group.id as number;
    const inviteCode = groupRes.data.group.inviteCode as string;

    const joinRes = await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: userB.token,
      body: { inviteCode },
    });
    assert.equal(joinRes.status, 200);

    const expenseRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: { title: "Tien nuoc", totalAmount: 100000, splitMode: "EQUAL" },
    });
    assert.equal(expenseRes.status, 201);

    const settlementRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 50000 },
    });
    assert.equal(settlementRes.status, 201);
    const settlementId = settlementRes.data.settlementId as number;

    const idorChecks: Array<{
      name: string;
      method: string;
      path: string;
      body?: unknown;
    }> = [
      { name: "GET group detail", method: "GET", path: `/api/groups/${groupId}` },
      {
        name: "POST guest",
        method: "POST",
        path: `/api/groups/${groupId}/guests`,
        body: { displayName: "Guest" },
      },
      {
        name: "POST expense",
        method: "POST",
        path: `/api/groups/${groupId}/expenses`,
        body: { title: "Hack", totalAmount: 50000, splitMode: "EQUAL" },
      },
      {
        name: "POST settlement",
        method: "POST",
        path: `/api/groups/${groupId}/settlements`,
        body: { toUserId: userA.userId, amount: 10000 },
      },
      {
        name: "POST settlement confirm",
        method: "POST",
        path: `/api/groups/${groupId}/settlements/${settlementId}/confirm`,
      },
      {
        name: "POST settlement reject",
        method: "POST",
        path: `/api/groups/${groupId}/settlements/${settlementId}/reject`,
        body: { reason: "No permission" },
      },
      {
        name: "GET settlement proof",
        method: "GET",
        path: `/api/groups/${groupId}/settlements/${settlementId}/proof`,
      },
    ];

    for (const check of idorChecks) {
      const res = await apiJson(ctx.baseUrl, check.path, {
        method: check.method,
        token: userC.token,
        body: check.body,
      });
      assert.equal(res.status, 403, `${check.name} should return 403 for outsider`);
    }
  } finally {
    await ctx.close();
  }
});

test("Settlement reject flow and 409 double-processing conflicts", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "alice@student.edu.vn", "Alice");
    const userB = await registerUser(ctx.baseUrl, "bob@student.edu.vn", "Bob");

    // Register FCM token for User B so SETTLEMENT_REJECTED push is dispatched
    const regPushB = await apiJson(ctx.baseUrl, "/api/auth/me/push-token", {
      method: "POST",
      token: userB.token,
      body: { fcmToken: "fcm-bob-token-123", deviceLabel: "Pixel" },
    });
    assert.equal(regPushB.status, 200);

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Nhom An Trua", groupType: "GENERAL" },
    });
    assert.equal(groupRes.status, 201);
    const groupId = groupRes.data.group.id as number;
    const inviteCode = groupRes.data.group.inviteCode as string;

    const joinRes = await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: userB.token,
      body: { inviteCode },
    });
    assert.equal(joinRes.status, 200);

    const expenseRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: { title: "Bua trua", totalAmount: 200000, splitMode: "EQUAL" },
    });
    assert.equal(expenseRes.status, 201);

    const submit1 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 100000 },
    });
    assert.equal(submit1.status, 201);
    const settlementId1 = submit1.data.settlementId as number;

    // Payer (User B) attempting reject -> 403
    const payerReject = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId1}/reject`,
      {
        method: "POST",
        token: userB.token,
        body: { reason: "test" },
      },
    );
    assert.equal(payerReject.status, 403);

    // Recipient (User A) attempting reject with blank reason -> 400
    const blankReasonReject = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId1}/reject`,
      {
        method: "POST",
        token: userA.token,
        body: { reason: "   " },
      },
    );
    assert.equal(blankReasonReject.status, 400);

    // Recipient (User A) rejects with valid reason -> 200, push sent, debt intact
    const pushCountBeforeReject = ctx.sentPushes.length;
    const validReject = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId1}/reject`,
      {
        method: "POST",
        token: userA.token,
        body: { reason: "Chua nhan duoc tien" },
      },
    );
    assert.equal(validReject.status, 200);
    assert.equal(validReject.data.status, "REJECTED");
    assert.equal(validReject.data.pushNotice.status, "SENT");
    assert.equal(ctx.sentPushes.length, pushCountBeforeReject + 1);
    const rejectPush = ctx.sentPushes[ctx.sentPushes.length - 1];
    assert.deepEqual(rejectPush.tokens, ["fcm-bob-token-123"]);
    assert.equal(rejectPush.data.eventType, "SETTLEMENT_REJECTED");
    assert.equal(validReject.data.detail.suggestedTransfers.length, 1);
    assert.equal(validReject.data.detail.suggestedTransfers[0].fromUserId, userB.userId);
    assert.equal(validReject.data.detail.suggestedTransfers[0].toUserId, userA.userId);
    assert.equal(validReject.data.detail.suggestedTransfers[0].amount, 100000);

    // Re-confirming already-rejected settlement -> 409
    const reconfirmRejected = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId1}/confirm`,
      {
        method: "POST",
        token: userA.token,
      },
    );
    assert.equal(reconfirmRejected.status, 409);

    // Re-rejecting already-rejected settlement -> 409
    const rerejectRejected = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId1}/reject`,
      {
        method: "POST",
        token: userA.token,
        body: { reason: "Duplicate reject" },
      },
    );
    assert.equal(rerejectRejected.status, 409);

    // Submit a second settlement, confirm it, then double-confirm and reject -> 409
    const submit2 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 100000 },
    });
    assert.equal(submit2.status, 201);
    const settlementId2 = submit2.data.settlementId as number;

    const confirm2 = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId2}/confirm`,
      {
        method: "POST",
        token: userA.token,
      },
    );
    assert.equal(confirm2.status, 200);
    assert.equal(confirm2.data.status, "CONFIRMED");

    const reconfirmConfirmed = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId2}/confirm`,
      {
        method: "POST",
        token: userA.token,
      },
    );
    assert.equal(reconfirmConfirmed.status, 409);

    const rejectConfirmed = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId2}/reject`,
      {
        method: "POST",
        token: userA.token,
        body: { reason: "Already confirmed" },
      },
    );
    assert.equal(rejectConfirmed.status, 409);
  } finally {
    await ctx.close();
  }
});

test("FIXED split validation rejects mismatched sums with 400 and accepts valid splits with 201", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "fixeda@student.edu.vn", "Fixed A");
    const userB = await registerUser(ctx.baseUrl, "fixedb@student.edu.vn", "Fixed B");

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Fixed Split Group" },
    });
    assert.equal(groupRes.status, 201);
    const groupId = groupRes.data.group.id as number;
    const inviteCode = groupRes.data.group.inviteCode as string;

    const joinRes = await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: userB.token,
      body: { inviteCode },
    });
    assert.equal(joinRes.status, 200);

    // Mismatched FIXED split sum (60000 + 30000 = 90000 != 100000) -> 400
    const badFixed = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Sai tong tien",
        totalAmount: 100000,
        splitMode: "FIXED",
        customSplits: [
          { userId: userA.userId, shareAmount: 60000 },
          { userId: userB.userId, shareAmount: 30000 },
        ],
      },
    });
    assert.equal(badFixed.status, 400);

    // Valid FIXED split sum (70000 + 30000 = 100000) -> 201
    const goodFixed = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Chia co dinh chuan",
        totalAmount: 100000,
        splitMode: "FIXED",
        customSplits: [
          { userId: userA.userId, shareAmount: 70000 },
          { userId: userB.userId, shareAmount: 30000 },
        ],
      },
    });
    assert.equal(goodFixed.status, 201);
    assert.equal(goodFixed.data.suggestedTransfers.length, 1);
    assert.deepEqual(
      {
        fromUserId: goodFixed.data.suggestedTransfers[0].fromUserId,
        toUserId: goodFixed.data.suggestedTransfers[0].toUserId,
        amount: goodFixed.data.suggestedTransfers[0].amount,
      },
      {
        fromUserId: userB.userId,
        toUserId: userA.userId,
        amount: 30000,
      },
    );
  } finally {
    await ctx.close();
  }
});

test("computeMinCashFlow handles empty, zero, 2-way, 3-way, tie-break, and conservation invariants", () => {
  // Empty input
  assert.deepEqual(computeMinCashFlow([]), []);

  // All zero balances
  assert.deepEqual(
    computeMinCashFlow([
      { userId: 1, netAmount: 0 },
      { userId: 2, netAmount: 0 },
    ]),
    [],
  );

  // Single pair
  assert.deepEqual(
    computeMinCashFlow([
      { userId: 1, netAmount: 100000 },
      { userId: 2, netAmount: -100000 },
    ]),
    [{ fromUserId: 2, toUserId: 1, amount: 100000 }],
  );

  // 3-person chain (A: +150000, B: -50000, C: -100000)
  assert.deepEqual(
    computeMinCashFlow([
      { userId: 1, netAmount: 150000 },
      { userId: 2, netAmount: -50000 },
      { userId: 3, netAmount: -100000 },
    ]),
    [
      { fromUserId: 3, toUserId: 1, amount: 100000 },
      { fromUserId: 2, toUserId: 1, amount: 50000 },
    ],
  );

  // Tie-breaking determinism: ascending userId when remaining amounts tie
  assert.deepEqual(
    computeMinCashFlow([
      { userId: 10, netAmount: 50000 },
      { userId: 2, netAmount: 50000 },
      { userId: 20, netAmount: -50000 },
      { userId: 5, netAmount: -50000 },
    ]),
    [
      { fromUserId: 5, toUserId: 2, amount: 50000 },
      { fromUserId: 20, toUserId: 10, amount: 50000 },
    ],
  );

  // Conservation invariant for a 5-person imbalanced set summing to 0
  const balances = [
    { userId: 1, netAmount: 120000 },
    { userId: 2, netAmount: 80000 },
    { userId: 3, netAmount: -30000 },
    { userId: 4, netAmount: -70000 },
    { userId: 5, netAmount: -100000 },
  ];
  const transfers = computeMinCashFlow(balances);
  const netFlows = new Map<number, number>(balances.map((b) => [b.userId, 0]));
  for (const t of transfers) {
    assert.ok(t.amount > 0, "Every transfer amount must be > 0");
    netFlows.set(t.fromUserId, (netFlows.get(t.fromUserId) ?? 0) + t.amount);
    netFlows.set(t.toUserId, (netFlows.get(t.toUserId) ?? 0) - t.amount);
  }
  for (const b of balances) {
    assert.equal(netFlows.get(b.userId), -b.netAmount);
  }
});

test("PushService handles LOGGED_ONLY, NO_TOKENS, and invalid FCM token pruning", async () => {
  const db = openDatabase(":memory:");
  try {
    const config = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-secret-key",
      firebaseServiceAccountPath: "",
      firebaseServiceAccountJson: "",
    });

    const insertUser = db.prepare(
      `INSERT INTO users (email, password_hash, display_name, created_at)
       VALUES (?, ?, ?, ?)`,
    );
    const userId1 = Number(
      insertUser.run("push1@student.edu.vn", "hash", "Push User 1", Date.now()).lastInsertRowid,
    );
    const userId2 = Number(
      insertUser.run("push2@student.edu.vn", "hash", "Push User 2", Date.now()).lastInsertRowid,
    );

    // 1. Unconfigured PushService -> LOGGED_ONLY + inserts push_notifications row
    const unconfiguredPush = new PushService(config, db);
    const loggedResult = await unconfiguredPush.sendToUsers([userId1], {
      groupId: 1,
      eventType: "EXPENSE_ADDED",
      title: "Test title",
      body: "Test body",
    });
    assert.equal(loggedResult.status, "LOGGED_ONLY");
    const logRows = db
      .prepare("SELECT user_id, delivery_status, event_type FROM push_notifications WHERE user_id = ?")
      .all(userId1) as Array<{ user_id: number; delivery_status: string; event_type: string }>;
    assert.equal(logRows.length, 1);
    assert.equal(logRows[0].delivery_status, "LOGGED_ONLY");
    assert.equal(logRows[0].event_type, "EXPENSE_ADDED");

    // 2. Configured PushService with no registered tokens -> NO_TOKENS without calling customSender
    let senderCalls = 0;
    const noTokenPush = new PushService(config, db, {
      async sendEachForMulticast() {
        senderCalls++;
        return { successCount: 0, invalidTokens: [], errorSummary: "" };
      },
    });
    const noTokenResult = await noTokenPush.sendToUsers([userId2], {
      groupId: 1,
      eventType: "MEMBER_JOINED",
      title: "No tokens",
      body: "Should not call sender",
    });
    assert.equal(noTokenResult.status, "NO_TOKENS");
    assert.equal(senderCalls, 0);

    // 3. Configured PushService prunes invalidTokens while retaining valid tokens
    const pruningPush = new PushService(config, db, {
      async sendEachForMulticast() {
        return {
          successCount: 1,
          invalidTokens: ["stale-token-1"],
          errorSummary: "not registered",
        };
      },
    });
    pruningPush.registerToken(userId1, "good-token-1", "android", "Device A");
    pruningPush.registerToken(userId1, "stale-token-1", "android", "Device B");

    const sentResult = await pruningPush.sendToUsers([userId1], {
      groupId: 1,
      eventType: "SETTLEMENT_SUBMITTED",
      title: "Prune check",
      body: "Prunes stale token",
    });
    assert.equal(sentResult.status, "SENT");

    const remainingTokens = (
      db
        .prepare("SELECT fcm_token FROM device_push_tokens WHERE user_id = ? ORDER BY fcm_token ASC")
        .all(userId1) as Array<{ fcm_token: string }>
    ).map((r) => r.fcm_token);
    assert.deepEqual(remainingTokens, ["good-token-1"]);
  } finally {
    db.close();
  }
});
