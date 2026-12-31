import test from "node:test";
import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import type { Server } from "node:http";
import jwt from "jsonwebtoken";
import { openDatabase, runInTransaction, type WalletDb } from "../src/db.js";
import { readConfig, type ServerConfig } from "../src/config.js";
import { createApp, type CreateAppOptions } from "../src/app.js";
import { computeMinCashFlow } from "../src/minCashFlow.js";
import {
  FCM_MULTICAST_MAX_TOKENS,
  MAX_STREAMS_PER_USER,
  PushService,
  type PushSender,
} from "../src/pushService.js";
import { GoogleOidcService } from "../src/googleOidc.js";
import { EmailService } from "../src/emailService.js";
import {
  createGroupQueries,
  encodeHistoryCursor,
  PAGED_RESPONSE_MAX_BYTES,
  PagedResponseTooLargeError,
} from "../src/routes/groupQueries.js";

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
    jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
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
    assert.equal(rejectPush.data.eventType, "GROUP_ACTIVITY");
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
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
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

test("FCM envelope excludes financial details", async () => {
  const db = openDatabase(":memory:");
  try {
    const config = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
      firebaseServiceAccountPath: "",
      firebaseServiceAccountJson: "",
    });
    const userId = Number(
      db.prepare("INSERT INTO users (email, password_hash, display_name, created_at) VALUES (?, ?, ?, ?)")
        .run("private-push@student.edu.vn", "hash", "Private Push User", Date.now()).lastInsertRowid,
    );
    const sentPushes: SentPushRecord[] = [];
    const pushService = new PushService(config, db, {
      async sendEachForMulticast(params) {
        sentPushes.push(JSON.parse(JSON.stringify(params)) as SentPushRecord);
        const invalidTokens = params.tokens.filter((token) => token === "invalid-token");
        return {
          successCount: params.tokens.length - invalidTokens.length,
          invalidTokens,
          errorSummary: invalidTokens.length > 0 ? "not registered" : "",
        };
      },
    });
    // A device whose owner logged out offline can still have a registered token.
    pushService.registerToken(userId, "offline-logout-token", "android", "Offline device");
    pushService.registerToken(userId, "invalid-token", "android", "Invalid device");
    const otherTokens = Array.from({ length: 499 }, (_, index) => `other-token-${index}`);
    for (const token of otherTokens) {
      pushService.registerToken(userId, token, "android", "Other device");
    }

    const payload = {
      groupId: 731,
      eventType: "SETTLEMENT_SUBMITTED",
      title: "Synthetic Lake Trip",
      body: "Synthetic Alex paid 123,456 VND",
      data: { paymentReference: "synthetic-payment-812", amount: "123456" },
    };
    const result = await pushService.sendToUsers([userId], payload);
    assert.equal(result.status, "SENT");
    assert.equal(result.deliveredTokens, 500);
    assert.deepEqual(sentPushes.map(({ tokens }) => tokens.length), [500, 1]);
    assert.deepEqual(
      new Set(sentPushes.flatMap(({ tokens }) => tokens)),
      new Set(["offline-logout-token", "invalid-token", ...otherTokens]),
    );
    const inboxRows = db.prepare(
      "SELECT group_id, event_type, title, body FROM push_notifications WHERE user_id = ?",
    ).all(userId).map((row) => ({ ...row }));
    assert.deepEqual(inboxRows, [{
      group_id: payload.groupId,
      event_type: payload.eventType,
      title: payload.title,
      body: payload.body,
    }]);
    assert.deepEqual(
      sentPushes.map(({ tokens: _tokens, ...envelope }) => envelope),
      sentPushes.map(() => ({
        title: "Student Wallet",
        body: "There is new group activity.",
        data: {
          pushId: result.pushId,
          eventType: "GROUP_ACTIVITY",
          title: "Student Wallet",
          body: "There is new group activity.",
        },
      })),
    );
  } finally {
    db.close();
  }
});

test("readConfig fails closed when JWT_SECRET is unset, placeholder, or shorter than 32 chars", () => {
  const prevSecret = process.env.JWT_SECRET;
  try {
    delete process.env.JWT_SECRET;
    assert.throws(() => readConfig({ dbPath: ":memory:" }), /must be configured/);
    assert.throws(
      () => readConfig({ dbPath: ":memory:", jwtSecret: "student-wallet-dev-secret-change-me" }),
      /placeholder/,
    );
    assert.throws(
      () => readConfig({ dbPath: ":memory:", jwtSecret: "short-secret-under-32" }),
      /at least 32 characters/,
    );

    const valid = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
    });
    assert.equal(valid.jwtSecret, "test-jwt-secret-key-at-least-32-chars!");
  } finally {
    if (prevSecret === undefined) {
      delete process.env.JWT_SECRET;
    } else {
      process.env.JWT_SECRET = prevSecret;
    }
  }
});

test("JWT middleware rejects non-HS256 algorithms, deleted users, and guest users with 401", async () => {
  const ctx = await startTestServer();
  try {
    const user = await registerUser(ctx.baseUrl, "jwttest@student.edu.vn", "JWT User");

    // HS384 token signed with the same secret must be rejected (HS256 pinned)
    const hs384Token = jwt.sign(
      { userId: user.userId, email: "jwttest@student.edu.vn" },
      ctx.config.jwtSecret,
      { algorithm: "HS384", expiresIn: "1h" },
    );
    const hs384Res = await apiJson(ctx.baseUrl, "/api/auth/me", { token: hs384Token });
    assert.equal(hs384Res.status, 401);

    // Unsigned alg:none token must be rejected
    const headerB64 = Buffer.from(JSON.stringify({ alg: "none", typ: "JWT" })).toString("base64url");
    const payloadB64 = Buffer.from(
      JSON.stringify({ userId: user.userId, email: "jwttest@student.edu.vn" }),
    ).toString("base64url");
    const noneRes = await apiJson(ctx.baseUrl, "/api/auth/me", {
      token: `${headerB64}.${payloadB64}.`,
    });
    assert.equal(noneRes.status, 401);

    // Token for a guest user row must be rejected
    const guestInsert = ctx.db
      .prepare(
        `INSERT INTO users (email, password_hash, display_name, is_guest, created_at)
         VALUES (?, ?, ?, 1, ?)`,
      )
      .run("guest@offline.local", "hash", "Guest User", Date.now());
    const guestToken = jwt.sign(
      { userId: Number(guestInsert.lastInsertRowid), email: "guest@offline.local" },
      ctx.config.jwtSecret,
      { algorithm: "HS256", expiresIn: "1h" },
    );
    const guestRes = await apiJson(ctx.baseUrl, "/api/auth/me", { token: guestToken });
    assert.equal(guestRes.status, 401);

    // Token whose userId has been deleted from SQLite must be rejected
    ctx.db.prepare("DELETE FROM users WHERE id = ?").run(user.userId);
    const deletedRes = await apiJson(ctx.baseUrl, "/api/auth/me", { token: user.token });
    assert.equal(deletedRes.status, 401);
  } finally {
    await ctx.close();
  }
});

test("Google OIDC takeover regression invalidates pre-registered local password login", async () => {
  const ctx = await startTestServer({
    appOptions: {
      googleVerifier: async (idToken) => {
        if (idToken === "valid-google-oidc-victim-token-123456") {
          return {
            sub: "google-sub-victim-001",
            email: "victim@gmail.com",
            displayName: "Victim User",
            avatarUrl: "",
          };
        }
        throw new Error("Invalid token");
      },
    },
  });
  try {
    // Attacker pre-registers victim's email with attacker-controlled password
    const regRes = await apiJson(ctx.baseUrl, "/api/auth/register", {
      method: "POST",
      body: {
        email: "victim@gmail.com",
        password: "attacker-pass",
        displayName: "Pre-registered",
      },
    });
    assert.equal(regRes.status, 201);

    // Victim signs in via Google OIDC
    const googleRes = await apiJson(ctx.baseUrl, "/api/auth/google", {
      method: "POST",
      body: { idToken: "valid-google-oidc-victim-token-123456" },
    });
    assert.equal(googleRes.status, 200);
    assert.equal(googleRes.data.user.authProvider, "google");

    // Attacker's old local password must no longer work
    const attackerLogin = await apiJson(ctx.baseUrl, "/api/auth/login", {
      method: "POST",
      body: {
        email: "victim@gmail.com",
        password: "attacker-pass",
      },
    });
    assert.equal(attackerLogin.status, 401);
  } finally {
    await ctx.close();
  }
});

test("GoogleOidcService rejects tokens when email_verified is not strictly true", async () => {
  const config = readConfig({
    dbPath: ":memory:",
    jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
    googleWebClientIds: ["test-web-client-id.apps.googleusercontent.com"],
  });
  const service = new GoogleOidcService(config);

  (service as any).oauthClient = {
    verifyIdToken: async () => ({
      getPayload: () => ({
        sub: "sub-unverified",
        email: "unverified@gmail.com",
        email_verified: undefined,
      }),
    }),
  };

  await assert.rejects(
    () => service.verifyIdToken("mock-id-token"),
    /chưa xác minh địa chỉ email/,
  );

  (service as any).oauthClient = {
    verifyIdToken: async () => ({
      getPayload: () => ({
        sub: "sub-verified",
        email: "verified@gmail.com",
        name: "Verified User",
        email_verified: true,
      }),
    }),
  };

  const identity = await service.verifyIdToken("mock-id-token");
  assert.equal(identity.email, "verified@gmail.com");
});

test("Settlement authorization blocks 2-way guest settlements and enforces offline-confirm roles and notifyEmail", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "admina@student.edu.vn", "Admin A");
    const userB = await registerUser(ctx.baseUrl, "memberb@student.edu.vn", "Member B");

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Authz Test Group" },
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

    const addGuest = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: userA.token,
      body: {
        displayName: "Guest Chi",
        contactEmail: "chi.offline@gmail.com",
      },
    });
    assert.equal(addGuest.status, 201);
    const guestChi = addGuest.data.members.find((m: any) => m.isGuest === true);
    assert.ok(guestChi);

    // 2-way settlement targeting offline guest returns 400
    const guestTwoWay = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: guestChi.userId, amount: 50000 },
    });
    assert.equal(guestTwoWay.status, 400);

    // Uninvolved non-admin member (User B confirming between Guest Chi and User A) -> 403
    const uninvolvedConfirm = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/offline-confirm`,
      {
        method: "POST",
        token: userB.token,
        body: {
          fromUserId: guestChi.userId,
          toUserId: userA.userId,
          amount: 50000,
        },
      },
    );
    assert.equal(uninvolvedConfirm.status, 403);

    // Involved non-admin member (User B) sending to arbitrary notifyEmail different from Chi's contactEmail -> 403
    const arbitraryEmailConfirm = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/offline-confirm`,
      {
        method: "POST",
        token: userB.token,
        body: {
          fromUserId: guestChi.userId,
          toUserId: userB.userId,
          amount: 50000,
          notifyEmail: "spam.target@gmail.com",
        },
      },
    );
    assert.equal(arbitraryEmailConfirm.status, 403);

    // Involved non-admin member (User B) with matching contactEmail -> 201
    const matchingEmailConfirm = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/offline-confirm`,
      {
        method: "POST",
        token: userB.token,
        body: {
          fromUserId: guestChi.userId,
          toUserId: userB.userId,
          amount: 50000,
          notifyEmail: "chi.offline@gmail.com",
        },
      },
    );
    assert.equal(matchingEmailConfirm.status, 201);
    assert.equal(matchingEmailConfirm.data.status, "CONFIRMED");

    // Admin (User A) confirming between Guest Chi and User B -> 201
    const adminConfirm = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/offline-confirm`,
      {
        method: "POST",
        token: userA.token,
        body: {
          fromUserId: guestChi.userId,
          toUserId: userB.userId,
          amount: 25000,
          notifyEmail: "admin.override@gmail.com",
        },
      },
    );
    assert.equal(adminConfirm.status, 201);
    assert.equal(adminConfirm.data.status, "CONFIRMED");
  } finally {
    await ctx.close();
  }
});

test("POST /notifications/settlement-email requires auth, blocks external relay, allows self/member, and rate-limits after 5 requests", async () => {
  const ctx = await startTestServer();
  try {
    const basePayload = {
      groupName: "Nhom An Trua",
      fromName: "An",
      toName: "Binh",
      amount: 50000,
      note: "Com trua",
    };

    const unauth = await apiJson(ctx.baseUrl, "/api/notifications/settlement-email", {
      method: "POST",
      body: { ...basePayload, recipientEmail: "victim@external.example" },
    });
    assert.equal(unauth.status, 401);

    const user = await registerUser(ctx.baseUrl, "ratelimit@student.edu.vn", "Rate User");
    const external = await apiJson(ctx.baseUrl, "/api/notifications/settlement-email", {
      method: "POST",
      token: user.token,
      body: { ...basePayload, recipientEmail: "victim@external.example" },
    });
    assert.equal(external.status, 403);
    const mailCount = ctx.db.prepare("SELECT COUNT(*) AS cnt FROM email_notifications").get() as { cnt: number };
    assert.equal(Number(mailCount.cnt), 0);

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: user.token,
      body: { name: "Relay Test Group" },
    });
    const groupId = Number(groupRes.data.group.id);
    await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: user.token,
      body: { displayName: "Offline Guest", contactEmail: "guest.member@student.edu.vn" },
    });
    const guestOk = await apiJson(ctx.baseUrl, "/api/notifications/settlement-email", {
      method: "POST",
      token: user.token,
      body: { ...basePayload, recipientEmail: "guest.member@student.edu.vn" },
    });
    assert.equal(guestOk.status, 200);

    const selfPayload = { ...basePayload, recipientEmail: "ratelimit@student.edu.vn" };
    for (let i = 0; i < 4; i++) {
      const ok = await apiJson(ctx.baseUrl, "/api/notifications/settlement-email", {
        method: "POST",
        token: user.token,
        body: selfPayload,
      });
      assert.equal(ok.status, 200, `Request ${i + 2} should succeed`);
    }

    const throttled = await apiJson(ctx.baseUrl, "/api/notifications/settlement-email", {
      method: "POST",
      token: user.token,
      body: selfPayload,
    });
    assert.equal(throttled.status, 429);
  } finally {
    await ctx.close();
  }
});

test("EmailService sanitizes SMTP errors in response detail while recording raw error in DB", async () => {
  const db = openDatabase(":memory:");
  try {
    const config = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
      smtpUser: "sender@gmail.com",
      smtpPass: "app-password",
    });
    const emailService = new EmailService(config, db);
    (emailService as any).transporter = {
      sendMail: async () => {
        throw new Error("535 auth failed internal.host");
      },
    };

    const result = await emailService.sendSettlementNotice({
      to: "recipient@gmail.com",
      subject: "Test",
      bodyText: "Body",
    });
    assert.equal(result.status, "FAILED");
    assert.equal(result.detail.includes("internal.host"), false);
    assert.equal(result.detail.includes("535"), false);

    const row = db
      .prepare("SELECT delivery_status, error_message FROM email_notifications ORDER BY id DESC LIMIT 1")
      .get() as { delivery_status: string; error_message: string };
    assert.equal(row.delivery_status, "FAILED");
    assert.equal(row.error_message, "535 auth failed internal.host");
  } finally {
    db.close();
  }
});

test("Malformed JSON body returns 400 without leaking SyntaxError or stack details", async () => {
  const ctx = await startTestServer();
  try {
    const res = await fetch(`${ctx.baseUrl}/api/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: "{bad json",
    });
    const text = await res.text();
    const json = JSON.parse(text) as Record<string, unknown>;
    assert.equal(res.status, 400);
    assert.equal(typeof json.error, "string");
    assert.equal(text.includes("SyntaxError"), false);
    assert.equal(text.includes("stack"), false);
    assert.equal(text.includes("JSON.parse"), false);
  } finally {
    await ctx.close();
  }
});

test("FIXED split mode rejects omitted or empty customSplits without inserting rows", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "fixedempty@student.edu.vn", "Fixed Empty");
    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Empty Fixed Group" },
    });
    assert.equal(groupRes.status, 201);
    const groupId = groupRes.data.group.id as number;

    const omitted = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Missing customSplits",
        totalAmount: 100000,
        splitMode: "FIXED",
      },
    });
    assert.equal(omitted.status, 400);

    const empty = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Empty customSplits",
        totalAmount: 100000,
        splitMode: "FIXED",
        customSplits: [],
      },
    });
    assert.equal(empty.status, 400);

    const expenseCount = ctx.db
      .prepare("SELECT COUNT(*) AS cnt FROM linked_expenses WHERE group_id = ?")
      .get(groupId) as { cnt: number };
    const splitCount = ctx.db
      .prepare("SELECT COUNT(*) AS cnt FROM linked_expense_splits")
      .get() as { cnt: number };
    assert.equal(Number(expenseCount.cnt), 0);
    assert.equal(Number(splitCount.cnt), 0);
  } finally {
    await ctx.close();
  }
});

test("FIXED split mode rejects duplicate userId entries with 400", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "dupfixa@student.edu.vn", "Dup Fix A");
    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Dup Fixed Group" },
    });
    assert.equal(groupRes.status, 201);
    const groupId = groupRes.data.group.id as number;

    const dupFixed = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Duplicate fixed user",
        totalAmount: 100000,
        splitMode: "FIXED",
        customSplits: [
          { userId: userA.userId, shareAmount: 50000 },
          { userId: userA.userId, shareAmount: 50000 },
        ],
      },
    });
    assert.equal(dupFixed.status, 400);
  } finally {
    await ctx.close();
  }
});

test("EQUAL split mode rejects duplicate and non-member participantUserIds with 400", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "eqa@student.edu.vn", "Eq A");
    const outsider = await registerUser(ctx.baseUrl, "eqout@student.edu.vn", "Eq Out");
    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Equal Validation Group" },
    });
    assert.equal(groupRes.status, 201);
    const groupId = groupRes.data.group.id as number;

    const dupParticipants = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Duplicate participants",
        totalAmount: 100000,
        splitMode: "EQUAL",
        participantUserIds: [userA.userId, userA.userId],
      },
    });
    assert.equal(dupParticipants.status, 400);

    const nonMemberParticipant = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Non-member participant",
        totalAmount: 100000,
        splitMode: "EQUAL",
        participantUserIds: [userA.userId, outsider.userId],
      },
    });
    assert.equal(nonMemberParticipant.status, 400);
  } finally {
    await ctx.close();
  }
});

test("runInTransaction rolls back prior inserts when an inner operation throws", () => {
  const db = openDatabase(":memory:");
  try {
    assert.throws(() => {
      runInTransaction(db, () => {
        db.prepare(
          `INSERT INTO users (email, password_hash, display_name, created_at)
           VALUES (?, ?, ?, ?)`,
        ).run("rollback@student.edu.vn", "hash", "Rollback User", Date.now());
        throw new Error("Simulated failure");
      });
    }, /Simulated failure/);

    const countRow = db
      .prepare("SELECT COUNT(*) AS cnt FROM users WHERE email = ?")
      .get("rollback@student.edu.vn") as { cnt: number };
    assert.equal(Number(countRow.cnt), 0);
  } finally {
    db.close();
  }
});

test("Concurrent POST /api/auth/register with identical email returns one 201 and one 409", async () => {
  const ctx = await startTestServer();
  try {
    const body = {
      email: "race@student.edu.vn",
      password: "password123",
      displayName: "Race User",
    };
    const [r1, r2] = await Promise.all([
      apiJson(ctx.baseUrl, "/api/auth/register", { method: "POST", body }),
      apiJson(ctx.baseUrl, "/api/auth/register", { method: "POST", body }),
    ]);
    const statuses = [r1.status, r2.status].sort((a, b) => a - b);
    assert.deepEqual(statuses, [201, 409]);
  } finally {
    await ctx.close();
  }
});

test("Concurrent POST /api/auth/google for same new sub returns two 200s with the same user.id", async () => {
  const ctx = await startTestServer({
    appOptions: {
      googleVerifier: async () => ({
        sub: "google-sub-race-001",
        email: "googlerace@gmail.com",
        displayName: "Google Race",
        avatarUrl: "https://example.com/avatar.png",
      }),
    },
  });
  try {
    const body = { idToken: "valid-google-race-token-1234567890" };
    const [r1, r2] = await Promise.all([
      apiJson(ctx.baseUrl, "/api/auth/google", { method: "POST", body }),
      apiJson(ctx.baseUrl, "/api/auth/google", { method: "POST", body }),
    ]);
    assert.equal(r1.status, 200);
    assert.equal(r2.status, 200);
    assert.equal(r1.data.user.id, r2.data.user.id);
  } finally {
    await ctx.close();
  }
});

test("Rate limits enforce 429 with Retry-After on POST /api/auth/login and POST /api/groups/join", async () => {
  const ctx = await startTestServer();
  try {
    // 21st failed login for same IP + email -> 429 with Retry-After
    for (let i = 0; i < 20; i++) {
      const res = await fetch(`${ctx.baseUrl}/api/auth/login`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ email: "brute@student.edu.vn", password: "wrong" }),
      });
      assert.equal(res.status, 401, `Login attempt ${i + 1} should return 401`);
    }
    const loginThrottled = await fetch(`${ctx.baseUrl}/api/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: "brute@student.edu.vn", password: "wrong" }),
    });
    assert.equal(loginThrottled.status, 429);
    assert.ok(Number(loginThrottled.headers.get("retry-after")) >= 1);

    // 16th invalid join code for same user -> 429 with Retry-After
    const user = await registerUser(ctx.baseUrl, "joinbrute@student.edu.vn", "Join Brute");
    for (let i = 0; i < 15; i++) {
      const res = await fetch(`${ctx.baseUrl}/api/groups/join`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${user.token}`,
        },
        body: JSON.stringify({ inviteCode: `SW-BAD${String(i).padStart(2, "0")}` }),
      });
      assert.equal(res.status, 404, `Join attempt ${i + 1} should return 404`);
    }
    const joinThrottled = await fetch(`${ctx.baseUrl}/api/groups/join`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${user.token}`,
      },
      body: JSON.stringify({ inviteCode: "SW-BAD99" }),
    });
    assert.equal(joinThrottled.status, 429);
    assert.ok(Number(joinThrottled.headers.get("retry-after")) >= 1);
  } finally {
    await ctx.close();
  }
});

test("Double-confirm settlement guard returns 409 and writes no duplicate SETTLEMENT_CONFIRMED audit log", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "confirma@student.edu.vn", "Confirm A");
    const userB = await registerUser(ctx.baseUrl, "confirmb@student.edu.vn", "Confirm B");

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Double Confirm Group" },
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

    const submit = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 50000 },
    });
    assert.equal(submit.status, 201);
    const settlementId = submit.data.settlementId as number;

    const firstConfirm = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId}/confirm`,
      { method: "POST", token: userA.token },
    );
    assert.equal(firstConfirm.status, 200);
    assert.equal(firstConfirm.data.status, "CONFIRMED");

    const secondConfirm = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId}/confirm`,
      { method: "POST", token: userA.token },
    );
    assert.equal(secondConfirm.status, 409);

    const auditCount = ctx.db
      .prepare(
        `SELECT COUNT(*) AS cnt FROM audit_logs
         WHERE group_id = ? AND reference_id = ? AND event_type = 'SETTLEMENT_CONFIRMED'`,
      )
      .get(groupId, settlementId) as { cnt: number };
    assert.equal(Number(auditCount.cnt), 1);
  } finally {
    await ctx.close();
  }
});

test("GET /api/groups batched summaries match GET /api/groups/:groupId exactly across multiple groups", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "batcha@student.edu.vn", "Batch A");
    const userB = await registerUser(ctx.baseUrl, "batchb@student.edu.vn", "Batch B");
    const userC = await registerUser(ctx.baseUrl, "batchc@student.edu.vn", "Batch C");
    const userZero = await registerUser(ctx.baseUrl, "batchzero@student.edu.vn", "Batch Zero");

    // User with 0 groups receives empty list
    const emptyList = await apiJson(ctx.baseUrl, "/api/groups", { token: userZero.token });
    assert.equal(emptyList.status, 200);
    assert.deepEqual(emptyList.data, { groups: [] });

    const sleepMs = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

    // Group 1: userA + userB + offline guest, EQUAL + FIXED expenses, CONFIRMED + PENDING + REJECTED settlements
    const g1Res = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Group One", groupType: "ROOMMATE", description: "First" },
    });
    assert.equal(g1Res.status, 201);
    const g1Id = g1Res.data.group.id as number;
    assert.equal(
      (
        await apiJson(ctx.baseUrl, "/api/groups/join", {
          method: "POST",
          token: userB.token,
          body: { inviteCode: g1Res.data.group.inviteCode },
        })
      ).status,
      200,
    );
    const guestAddRes = await apiJson(ctx.baseUrl, `/api/groups/${g1Id}/guests`, {
      method: "POST",
      token: userA.token,
      body: { displayName: "Offline Guest" },
    });
    assert.equal(guestAddRes.status, 201);
    const guestMember = (guestAddRes.data.members as Array<{ userId: number; isGuest: boolean }>).find(
      (m) => m.isGuest,
    );
    assert.ok(guestMember);

    assert.equal(
      (
        await apiJson(ctx.baseUrl, `/api/groups/${g1Id}/expenses`, {
          method: "POST",
          token: userA.token,
          body: { title: "Groceries", totalAmount: 300000, splitMode: "EQUAL" },
        })
      ).status,
      201,
    );
    assert.equal(
      (
        await apiJson(ctx.baseUrl, `/api/groups/${g1Id}/expenses`, {
          method: "POST",
          token: userB.token,
          body: {
            title: "Utilities",
            totalAmount: 90000,
            splitMode: "FIXED",
            customSplits: [
              { userId: userA.userId, shareAmount: 50000 },
              { userId: userB.userId, shareAmount: 10000 },
              { userId: guestMember.userId, shareAmount: 30000 },
            ],
          },
        })
      ).status,
      201,
    );

    const g1ConfirmSettle = await apiJson(ctx.baseUrl, `/api/groups/${g1Id}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 50000 },
    });
    assert.equal(g1ConfirmSettle.status, 201);
    assert.equal(
      (
        await apiJson(
          ctx.baseUrl,
          `/api/groups/${g1Id}/settlements/${g1ConfirmSettle.data.settlementId}/confirm`,
          { method: "POST", token: userA.token },
        )
      ).status,
      200,
    );

    const g1PendingSettle = await apiJson(ctx.baseUrl, `/api/groups/${g1Id}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 20000 },
    });
    assert.equal(g1PendingSettle.status, 201);

    const g1RejectSettle = await apiJson(ctx.baseUrl, `/api/groups/${g1Id}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 10000 },
    });
    assert.equal(g1RejectSettle.status, 201);
    assert.equal(
      (
        await apiJson(
          ctx.baseUrl,
          `/api/groups/${g1Id}/settlements/${g1RejectSettle.data.settlementId}/reject`,
          { method: "POST", token: userA.token, body: { reason: "Wrong amount" } },
        )
      ).status,
      200,
    );

    await sleepMs(5);

    // Group 2: userA + userB + userC, pending settlement to userC (pendingConfirmationsForMe == 0 for userA)
    const g2Res = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Group Two", groupType: "TRIP", description: "Second" },
    });
    assert.equal(g2Res.status, 201);
    const g2Id = g2Res.data.group.id as number;
    for (const joiner of [userB, userC]) {
      assert.equal(
        (
          await apiJson(ctx.baseUrl, "/api/groups/join", {
            method: "POST",
            token: joiner.token,
            body: { inviteCode: g2Res.data.group.inviteCode },
          })
        ).status,
        200,
      );
    }
    assert.equal(
      (
        await apiJson(ctx.baseUrl, `/api/groups/${g2Id}/expenses`, {
          method: "POST",
          token: userC.token,
          body: { title: "Hotel", totalAmount: 150000, splitMode: "EQUAL" },
        })
      ).status,
      201,
    );
    assert.equal(
      (
        await apiJson(ctx.baseUrl, `/api/groups/${g2Id}/settlements`, {
          method: "POST",
          token: userA.token,
          body: { toUserId: userC.userId, amount: 50000 },
        })
      ).status,
      201,
    );

    await sleepMs(5);

    // Group 3: userB + userA, zero expenses/settlements
    const g3Res = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userB.token,
      body: { name: "Group Three", groupType: "GENERAL" },
    });
    assert.equal(g3Res.status, 201);
    const g3Id = g3Res.data.group.id as number;
    assert.equal(
      (
        await apiJson(ctx.baseUrl, "/api/groups/join", {
          method: "POST",
          token: userA.token,
          body: { inviteCode: g3Res.data.group.inviteCode },
        })
      ).status,
      200,
    );

    // Verify userA list order (created_at DESC) and exact field parity against GET /api/groups/:groupId
    const listA = await apiJson(ctx.baseUrl, "/api/groups", { token: userA.token });
    assert.equal(listA.status, 200);
    const groupsA = listA.data.groups as Array<Record<string, any>>;
    assert.deepEqual(
      groupsA.map((g) => g.id),
      [g3Id, g2Id, g1Id],
    );

    for (const summary of groupsA) {
      const detailRes = await apiJson(ctx.baseUrl, `/api/groups/${summary.id}`, {
        token: userA.token,
      });
      assert.equal(detailRes.status, 200);
      const expected = {
        ...detailRes.data.group,
        memberCount: detailRes.data.members.length,
        expenseCount: detailRes.data.expenses.length,
        pendingSettlementCount: (detailRes.data.settlements as Array<{ status: string }>).filter(
          (s) => s.status === "PENDING_CONFIRMATION",
        ).length,
        suggestedTransferCount: detailRes.data.suggestedTransfers.length,
      };
      assert.deepEqual(summary, expected);
    }

    // Verify userC only sees Group 2 and matches detail
    const listC = await apiJson(ctx.baseUrl, "/api/groups", { token: userC.token });
    assert.equal(listC.status, 200);
    assert.equal(listC.data.groups.length, 1);
    const detailC2 = await apiJson(ctx.baseUrl, `/api/groups/${g2Id}`, { token: userC.token });
    assert.equal(detailC2.status, 200);
    assert.deepEqual(listC.data.groups[0], {
      ...detailC2.data.group,
      memberCount: detailC2.data.members.length,
      expenseCount: detailC2.data.expenses.length,
      pendingSettlementCount: (detailC2.data.settlements as Array<{ status: string }>).filter(
        (s) => s.status === "PENDING_CONFIRMATION",
      ).length,
      suggestedTransferCount: detailC2.data.suggestedTransfers.length,
    });
  } finally {
    await ctx.close();
  }
});

test("PushService.sendToUsers chunks >500 tokens into <=500 batches and prunes invalid tokens across all chunks", async () => {
  assert.equal(FCM_MULTICAST_MAX_TOKENS, 500);
  const db = openDatabase(":memory:");
  try {
    const config = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
      firebaseServiceAccountPath: "",
      firebaseServiceAccountJson: "",
    });

    const insertUser = db.prepare(
      `INSERT INTO users (email, password_hash, display_name, created_at)
       VALUES (?, ?, ?, ?)`,
    );
    const userIds = [1, 2, 3].map((i) =>
      Number(
        insertUser.run(`chunk${i}@student.edu.vn`, "hash", `Chunk User ${i}`, Date.now())
          .lastInsertRowid,
      ),
    );

    const batchSizes: number[] = [];
    const invalidMarked: string[] = [];
    let callIndex = 0;

    const pushService = new PushService(config, db, {
      async sendEachForMulticast(params) {
        assert.ok(
          params.tokens.length <= FCM_MULTICAST_MAX_TOKENS,
          `Chunk size ${params.tokens.length} exceeded ${FCM_MULTICAST_MAX_TOKENS}`,
        );
        batchSizes.push(params.tokens.length);
        const invalidTokens: string[] = [];
        if (callIndex === 0) {
          invalidTokens.push(params.tokens[0]);
        } else if (callIndex === 2) {
          invalidTokens.push(params.tokens[params.tokens.length - 1]);
        }
        invalidMarked.push(...invalidTokens);
        callIndex++;
        return {
          successCount: params.tokens.length - invalidTokens.length,
          invalidTokens,
          errorSummary: invalidTokens.length > 0 ? "not registered" : "",
        };
      },
    });

    for (let i = 0; i < 1205; i++) {
      pushService.registerToken(
        userIds[i % userIds.length],
        `fcm-token-${String(i).padStart(4, "0")}`,
        "android",
        `Device ${i}`,
      );
    }

    const result = await pushService.sendToUsers(userIds, {
      groupId: 99,
      eventType: "EXPENSE_ADDED",
      title: "Batch Push",
      body: "Testing 500-token chunking",
    });

    assert.deepEqual(batchSizes, [500, 500, 205]);
    assert.equal(result.status, "SENT");
    assert.equal(result.targetedUsers, 3);
    assert.equal(result.deliveredTokens, 1203);
    assert.equal(invalidMarked.length, 2);

    const remainingRows = db
      .prepare("SELECT fcm_token FROM device_push_tokens")
      .all() as Array<{ fcm_token: string }>;
    assert.equal(remainingRows.length, 1203);
    const remainingSet = new Set(remainingRows.map((r) => r.fcm_token));
    for (const bad of invalidMarked) {
      assert.equal(remainingSet.has(bad), false, `Invalid token ${bad} should have been pruned`);
    }
  } finally {
    db.close();
  }
});

test("offline-confirm enforces emailLimiter and returns 429 on 6th emailed confirmation", async () => {
  const ctx = await startTestServer();
  try {
    const admin = await registerUser(ctx.baseUrl, "offline-limit@student.edu.vn", "Admin Limit");
    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: admin.token,
      body: { name: "Offline Limit Group", groupType: "GENERAL" },
    });
    assert.equal(groupRes.status, 201);
    const groupId = groupRes.data.group.id as number;

    const guestRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: admin.token,
      body: { displayName: "Khach A", contactEmail: "guest-limit@example.com" },
    });
    assert.equal(guestRes.status, 201);
    const guestId = (guestRes.data.members as Array<{ userId: number; isGuest: boolean }>).find(
      (m) => m.isGuest,
    )!.userId;

    for (let i = 0; i < 5; i++) {
      const res = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements/offline-confirm`, {
        method: "POST",
        token: admin.token,
        body: {
          fromUserId: guestId,
          toUserId: admin.userId,
          amount: 10000,
          notifyEmail: "other@example.com",
        },
      });
      assert.equal(res.status, 201, `Request ${i + 1} should succeed`);
    }

    const blocked = await fetch(`${ctx.baseUrl}/api/groups/${groupId}/settlements/offline-confirm`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${admin.token}`,
      },
      body: JSON.stringify({
        fromUserId: guestId,
        toUserId: admin.userId,
        amount: 10000,
        notifyEmail: "other@example.com",
      }),
    });
    assert.equal(blocked.status, 429);
    assert.ok(Number(blocked.headers.get("retry-after")) >= 1);
    const emailLogs = ctx.db
      .prepare("SELECT COUNT(*) AS cnt FROM email_notifications")
      .get() as { cnt: number };
    assert.equal(Number(emailLogs.cnt), 5);
  } finally {
    await ctx.close();
  }
});

test("/remind enforces creditor-debtor balance, bounds amount, and rate-limits after 5 requests", async () => {
  const ctx = await startTestServer();
  try {
    const creditor = await registerUser(ctx.baseUrl, "creditor@student.edu.vn", "Creditor");
    const debtor = await registerUser(ctx.baseUrl, "debtor@student.edu.vn", "Debtor");

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: creditor.token,
      body: { name: "Remind Guard Group", groupType: "GENERAL" },
    });
    const groupId = groupRes.data.group.id as number;
    const inviteCode = groupRes.data.group.inviteCode as string;

    await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: debtor.token,
      body: { inviteCode },
    });

    // Zero balance -> 400
    const zeroBalance = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
      method: "POST",
      token: creditor.token,
      body: { toUserId: debtor.userId, amount: 50000 },
    });
    assert.equal(zeroBalance.status, 400);

    // Add 200k expense paid by creditor -> debtor owes 100k
    const expRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: creditor.token,
      body: { title: "An trua", totalAmount: 200000, splitMode: "EQUAL" },
    });
    assert.equal(expRes.status, 201);

    // Debtor trying to remind creditor -> 400
    const reverse = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
      method: "POST",
      token: debtor.token,
      body: { toUserId: creditor.userId, amount: 50000 },
    });
    assert.equal(reverse.status, 400);

    // Amount exceeding owed balance -> 400
    const excessive = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
      method: "POST",
      token: creditor.token,
      body: { toUserId: debtor.userId, amount: 150000 },
    });
    assert.equal(excessive.status, 400);

    // 5 valid reminders succeed, 6th returns 429 with Retry-After
    for (let i = 0; i < 5; i++) {
      const ok = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
        method: "POST",
        token: creditor.token,
        body: { toUserId: debtor.userId, amount: 100000 },
      });
      assert.equal(ok.status, 200);
    }
    const limited = await fetch(`${ctx.baseUrl}/api/groups/${groupId}/remind`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${creditor.token}`,
      },
      body: JSON.stringify({ toUserId: debtor.userId, amount: 100000 }),
    });
    assert.equal(limited.status, 429);
    assert.ok(Number(limited.headers.get("retry-after")) >= 1);
  } finally {
    await ctx.close();
  }
});

test("POST /api/auth/me/test-push rate-limits after 5 requests", async () => {
  const ctx = await startTestServer();
  try {
    const user = await registerUser(ctx.baseUrl, "testpush-limit@student.edu.vn", "Push Tester");
    for (let i = 0; i < 5; i++) {
      const res = await apiJson(ctx.baseUrl, "/api/auth/me/test-push", {
        method: "POST",
        token: user.token,
      });
      assert.equal(res.status, 200);
    }
    const blocked = await fetch(`${ctx.baseUrl}/api/auth/me/test-push`, {
      method: "POST",
      headers: { Authorization: `Bearer ${user.token}` },
    });
    assert.equal(blocked.status, 429);
    assert.ok(Number(blocked.headers.get("retry-after")) >= 1);
  } finally {
    await ctx.close();
  }
});

test("trustProxy: 1 isolates loginLimiter buckets by X-Forwarded-For client IP", async () => {
  const ctx = await startTestServer({ configOverrides: { trustProxy: 1 } });
  try {
    const hitLogin = async (forwardedIp: string) => {
      const res = await fetch(`${ctx.baseUrl}/api/auth/login`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-Forwarded-For": forwardedIp,
        },
        body: JSON.stringify({ email: "nobody@student.edu.vn", password: "wrong-password" }),
      });
      return res.status;
    };

    for (let i = 0; i < 20; i++) {
      assert.equal(await hitLogin("203.0.113.10"), 401);
    }
    assert.equal(await hitLogin("203.0.113.10"), 429);
    assert.equal(await hitLogin("203.0.113.20"), 401);
  } finally {
    await ctx.close();
  }
});

test("PushService caps per-user SSE streams at 5, evicts oldest, cleans dead sockets, and preserves ?hasFcm=0 banners", async () => {
  const db = openDatabase(":memory:");
  try {
    const config = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
    });
    const uid = Number(
      db
        .prepare("INSERT INTO users (email, password_hash, display_name, created_at) VALUES (?, ?, ?, ?)")
        .run("sse-cap@student.edu.vn", "hash", "SSE Cap", Date.now()).lastInsertRowid,
    );

    const pushService = new PushService(config, db, {
      async sendEachForMulticast(params) {
        return { successCount: params.tokens.length, invalidTokens: [], errorSummary: "" };
      },
    });
    pushService.registerToken(uid, "fcm-primary", "android", "Primary");

    const makeFakeRes = (opts: { throwOnWrite?: boolean } = {}) => {
      const chunks: string[] = [];
      let ended = false;
      const res = {
        writableEnded: false,
        destroyed: false,
        write(data: string) {
          if (opts.throwOnWrite) throw new Error("socket closed");
          chunks.push(data);
          return true;
        },
        end() {
          ended = true;
          res.writableEnded = true;
        },
      };
      return { res: res as unknown as import("express").Response, chunks, isEnded: () => ended };
    };

    const opened = Array.from({ length: 6 }, (_, i) => makeFakeRes({ throwOnWrite: i === 2 }));
    opened.forEach((entry, idx) => {
      const unsub = pushService.subscribeStream(uid, entry.res, { hasFcm: idx === 5 ? false : undefined });
      assert.ok(unsub);
    });

    assert.equal(pushService.getLiveStreamCountForUser(uid), MAX_STREAMS_PER_USER);
    assert.equal(opened[0].isEnded(), true, "Oldest stream must be evicted on 6th subscribe");

    // Sending push removes dead stream (index 2) and delivers skipSystemBanner="false" to ?hasFcm=0 client (index 5)
    await pushService.sendToUsers([uid], {
      groupId: 1,
      eventType: "TEST_PUSH",
      title: "Hi",
      body: "Body",
    });

    assert.equal(pushService.getLiveStreamCountForUser(uid), 4);
    assert.equal(opened[2].isEnded(), true);
    assert.match(opened[1].chunks.join(""), /"skipSystemBanner":"true"/);
    assert.match(opened[5].chunks.join(""), /"skipSystemBanner":"false"/);

    pushService.closeAllStreams();
    assert.equal(pushService.getLiveStreamCountForUser(uid), 0);
  } finally {
    db.close();
  }
});

test("PushService SSE falls back to skipSystemBanner=false when FCM is unconfigured or fails", async () => {
  const db = openDatabase(":memory:");
  try {
    const config = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
      firebaseServiceAccountPath: "",
      firebaseServiceAccountJson: "",
    });
    const uid = Number(
      db
        .prepare("INSERT INTO users (email, password_hash, display_name, created_at) VALUES (?, ?, ?, ?)")
        .run("sse-fallback@student.edu.vn", "hash", "SSE Fallback", Date.now()).lastInsertRowid,
    );
    const makeFakeRes = () => {
      const chunks: string[] = [];
      const res = {
        writableEnded: false,
        destroyed: false,
        write(data: string) {
          chunks.push(data);
          return true;
        },
        end() {
          res.writableEnded = true;
        },
      };
      return { res: res as unknown as import("express").Response, chunks };
    };

    // Case 1: FCM unconfigured
    const unconfigured = new PushService(config, db);
    const c1 = makeFakeRes();
    unconfigured.subscribeStream(uid, c1.res);
    const r1 = await unconfigured.sendToUsers([uid], {
      groupId: 1,
      eventType: "EXPENSE_ADDED",
      title: "T1",
      body: "B1",
    });
    assert.equal(r1.status, "SENT");
    assert.match(c1.chunks.join(""), /"skipSystemBanner":"false"/);
    unconfigured.closeAllStreams();

    // Case 2: FCM configured but returns 0 successes
    const failing = new PushService(config, db, {
      async sendEachForMulticast() {
        return { successCount: 0, invalidTokens: [], errorSummary: "fcm down" };
      },
    });
    failing.registerToken(uid, "fcm-failing", "android", "Phone");
    const c2 = makeFakeRes();
    failing.subscribeStream(uid, c2.res);
    const r2 = await failing.sendToUsers([uid], {
      groupId: 1,
      eventType: "PAYMENT_REMINDER",
      title: "T2",
      body: "B2",
    });
    assert.equal(r2.status, "SENT");
    assert.match(c2.chunks.join(""), /"skipSystemBanner":"false"/);
    failing.closeAllStreams();
  } finally {
    db.close();
  }
});

test("/remind returns 403 for non-member and 400 for self, non-member target, guest target, and invalid amount", async () => {
  const ctx = await startTestServer();
  try {
    const owner = await registerUser(ctx.baseUrl, "rem-owner@student.edu.vn", "Owner");
    const member = await registerUser(ctx.baseUrl, "rem-member@student.edu.vn", "Member");
    const outsider = await registerUser(ctx.baseUrl, "rem-outsider@student.edu.vn", "Outsider");

    const gRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: owner.token,
      body: { name: "Remind Edge Cases", groupType: "GENERAL" },
    });
    const groupId = gRes.data.group.id as number;
    const inviteCode = gRes.data.group.inviteCode as string;
    await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: member.token,
      body: { inviteCode },
    });
    const guestRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: owner.token,
      body: { displayName: "Offline Guest" },
    });
    const guestId = (guestRes.data.members as Array<{ userId: number; isGuest: boolean }>).find(
      (m) => m.isGuest,
    )!.userId;

    assert.equal(
      (await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
        method: "POST",
        token: outsider.token,
        body: { toUserId: member.userId, amount: 10000 },
      })).status,
      403,
    );
    assert.equal(
      (await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
        method: "POST",
        token: owner.token,
        body: { toUserId: owner.userId, amount: 10000 },
      })).status,
      400,
    );
    assert.equal(
      (await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
        method: "POST",
        token: owner.token,
        body: { toUserId: outsider.userId, amount: 10000 },
      })).status,
      400,
    );
    assert.equal(
      (await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
        method: "POST",
        token: owner.token,
        body: { toUserId: guestId, amount: 10000 },
      })).status,
      400,
    );
    assert.equal(
      (await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
        method: "POST",
        token: owner.token,
        body: { toUserId: member.userId, amount: 0 },
      })).status,
      400,
    );
  } finally {
    await ctx.close();
  }
});

test("X-Request-Id echoes safe custom IDs and sanitizes missing or invalid headers", async () => {
  const ctx = await startTestServer({ appOptions: { enableRequestLogging: false } });
  try {
    const generated = await fetch(`${ctx.baseUrl}/health`);
    const genId = generated.headers.get("x-request-id");
    assert.ok(genId && genId.length >= 16, `Expected generated UUID, got ${genId}`);

    const echoed = await fetch(`${ctx.baseUrl}/health`, {
      headers: { "X-Request-Id": "req_trace-123.ok" },
    });
    assert.equal(echoed.headers.get("x-request-id"), "req_trace-123.ok");

    const invalid = await fetch(`${ctx.baseUrl}/health`, {
      headers: { "X-Request-Id": "x".repeat(80) },
    });
    const sanitizedId = invalid.headers.get("x-request-id");
    assert.ok(sanitizedId && sanitizedId !== "x".repeat(80) && sanitizedId.length <= 64);
  } finally {
    await ctx.close();
  }
});

test("GET /api/auth/me/notifications and POST /read enforce scoping, limit clamp, no error leak, and IDOR isolation", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "inbox-a@student.edu.vn", "User A");
    const userB = await registerUser(ctx.baseUrl, "inbox-b@student.edu.vn", "User B");

    const insert = ctx.db.prepare(
      `INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, error_message, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    );
    const base = Date.now() - 100_000;
    for (let i = 1; i <= 55; i++) {
      insert.run(userA.userId, 1, "EXPENSE_ADDED", `Title ${i}`, `Body ${i}`, "LOGGED_ONLY", "secret-stack", base + i * 1000);
    }
    insert.run(userB.userId, 2, "PAYMENT_REMINDER", "B Title", "B Body", "SENT", "", base + 99_000);

    // Limit clamp (999 -> 50) and descending order + no error_message leak
    const listA = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=999", { token: userA.token });
    assert.equal(listA.status, 200);
    assert.equal(listA.data.notifications.length, 50);
    assert.equal(listA.data.unreadCount, 55);
    assert.equal(listA.data.notifications[0].title, "Title 55");
    assert.equal(listA.data.notifications[0].error_message, undefined);
    assert.equal(listA.data.notifications[0].errorMessage, undefined);

    // Invalid limit defaults to 30
    const listDefault = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=abc", { token: userA.token });
    assert.equal(listDefault.status, 200);
    assert.equal(listDefault.data.notifications.length, 30);

    // IDOR: User B cannot mark User A's notification read or see User A's rows
    const userANotifId = listA.data.notifications[0].id as number;
    const idorRead = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: userB.token,
      body: { notificationIds: [userANotifId] },
    });
    assert.equal(idorRead.status, 200);
    assert.equal(idorRead.data.updatedCount, 0);
    assert.equal(idorRead.data.unreadCount, 1);

    const listB = await apiJson(ctx.baseUrl, "/api/auth/me/notifications", { token: userB.token });
    assert.equal(listB.status, 200);
    assert.equal(listB.data.notifications.length, 1);
    assert.equal(listB.data.notifications[0].title, "B Title");

    // User A marks one read, then marks all remaining read
    const readOne = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: userA.token,
      body: { notificationIds: [userANotifId] },
    });
    assert.equal(readOne.status, 200);
    assert.equal(readOne.data.updatedCount, 1);
    assert.equal(readOne.data.unreadCount, 54);

    const readAll = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: userA.token,
      body: {},
    });
    assert.equal(readAll.status, 200);
    assert.equal(readAll.data.updatedCount, 54);
    assert.equal(readAll.data.unreadCount, 0);
  } finally {
    await ctx.close();
  }
});

test("Idempotency-Key / clientMutationId replays return 200 without duplicating expenses or settlements", async () => {
  const ctx = await startTestServer();
  try {
    const a = await registerUser(ctx.baseUrl, "idem-a@student.edu.vn", "Alice");
    const b = await registerUser(ctx.baseUrl, "idem-b@student.edu.vn", "Bob");
    const g = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: a.token,
      body: { name: "Idem Group", groupType: "GENERAL" },
    });
    const groupId = g.data.group.id as number;
    const inviteCode = g.data.group.inviteCode as string;
    await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: b.token,
      body: { inviteCode },
    });
    const guestRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: a.token,
      body: { displayName: "Offline Charlie" },
    });
    const guestId = (guestRes.data.members as Array<{ userId: number; isGuest: boolean }>).find(
      (m) => m.isGuest,
    )!.userId;

    // Expense replay
    const exp1 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: a.token,
      body: { title: "Lunch", totalAmount: 90000, splitMode: "EQUAL", clientMutationId: "mut-exp-0001" },
    });
    const exp2 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: a.token,
      body: { title: "Lunch", totalAmount: 90000, splitMode: "EQUAL", clientMutationId: "mut-exp-0001" },
    });
    assert.equal(exp1.status, 201);
    assert.equal(exp2.status, 200);
    assert.equal(exp2.data.deduplicated, true);
    assert.equal((exp2.data.expenses as unknown[]).length, 1);

    // Online settlement replay
    const st1 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: b.token,
      body: { toUserId: a.userId, amount: 30000, clientMutationId: "mut-st-0001" },
    });
    const st2 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: b.token,
      body: { toUserId: a.userId, amount: 30000, clientMutationId: "mut-st-0001" },
    });
    assert.equal(st1.status, 201);
    assert.equal(st2.status, 200);
    assert.equal(st2.data.deduplicated, true);
    assert.equal(st2.data.settlementId, st1.data.settlementId);

    // Offline confirm replay
    const off1 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements/offline-confirm`, {
      method: "POST",
      token: a.token,
      body: { fromUserId: guestId, toUserId: a.userId, amount: 30000, clientMutationId: "mut-off-0001" },
    });
    const off2 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements/offline-confirm`, {
      method: "POST",
      token: a.token,
      body: { fromUserId: guestId, toUserId: a.userId, amount: 30000, clientMutationId: "mut-off-0001" },
    });
    assert.equal(off1.status, 201);
    assert.equal(off2.status, 200);
    assert.equal(off2.data.deduplicated, true);
    assert.equal(off2.data.settlementId, off1.data.settlementId);

    const stCount = ctx.db.prepare("SELECT COUNT(*) AS cnt FROM linked_settlements WHERE group_id = ?").get(groupId) as { cnt: number };
    assert.equal(Number(stCount.cnt), 2);
  } finally {
    await ctx.close();
  }
});

test("security headers, CORS allowlist, and /demo gating + XSS hardening", async () => {
  const disabledCtx = await startTestServer({
    configOverrides: {
      enableDemoPage: false,
      corsAllowedOrigins: ["https://allowed.example"],
    },
  });
  try {
    const healthRes = await fetch(`${disabledCtx.baseUrl}/health`);
    assert.equal(healthRes.status, 200);
    assert.equal(healthRes.headers.get("x-content-type-options"), "nosniff");
    assert.equal(healthRes.headers.get("x-frame-options"), "DENY");
    assert.equal(healthRes.headers.get("referrer-policy"), "no-referrer");
    assert.match(healthRes.headers.get("content-security-policy") ?? "", /default-src 'none'/);

    const evilCors = await fetch(`${disabledCtx.baseUrl}/health`, {
      headers: { Origin: "https://evil.example" },
    });
    assert.equal(evilCors.headers.get("access-control-allow-origin"), null);

    const allowedCors = await fetch(`${disabledCtx.baseUrl}/health`, {
      headers: { Origin: "https://allowed.example" },
    });
    assert.equal(allowedCors.headers.get("access-control-allow-origin"), "https://allowed.example");

    const rootRes = await fetch(`${disabledCtx.baseUrl}/`);
    assert.equal(rootRes.status, 200);
    assert.equal(rootRes.headers.get("x-content-type-options"), "nosniff");
    assert.match(rootRes.headers.get("content-security-policy") ?? "", /frame-ancestors 'none'/);
    const rootHtml = await rootRes.text();
    assert.doesNotMatch(rootHtml, /href="\/demo"/);

    const demoOffRes = await fetch(`${disabledCtx.baseUrl}/demo`);
    assert.equal(demoOffRes.status, 404);
  } finally {
    await disabledCtx.close();
  }

  const enabledCtx = await startTestServer({
    configOverrides: { enableDemoPage: true },
  });
  try {
    const demoOnRes = await fetch(`${enabledCtx.baseUrl}/demo`);
    assert.equal(demoOnRes.status, 200);
    const html = await demoOnRes.text();
    assert.doesNotMatch(html, /localStorage/);
    assert.doesNotMatch(html, /innerHTML/);
  } finally {
    await enabledCtx.close();
  }
});

test("Google OIDC takeover revokes pre-seeded local JWT, push tokens, and bank/profile fields", async () => {
  const ctx = await startTestServer({
    appOptions: {
      googleVerifier: async () => ({
        sub: "google-sub-victim",
        email: "victim@gmail.com",
        displayName: "Real Victim",
        avatarUrl: "https://example.com/avatar.png",
      }),
    },
  });
  try {
    const reg = await apiJson(ctx.baseUrl, "/api/auth/register", {
      method: "POST",
      body: {
        email: "victim@gmail.com",
        password: "attacker-password-1",
        displayName: "Attacker Seeded Name",
        bankBin: "970422",
        bankName: "MB Bank",
        accountNumber: "9999999999",
        accountName: "ATTACKER ACCOUNT",
      },
    });
    assert.equal(reg.status, 201);
    const attackerToken = String(reg.data.token);

    const pushReg = await apiJson(ctx.baseUrl, "/api/auth/me/push-token", {
      method: "POST",
      token: attackerToken,
      body: { fcmToken: "attacker-fcm-token-123456", platform: "android", deviceLabel: "Attacker Phone" },
    });
    assert.equal(pushReg.status, 200);

    const googleRes = await apiJson(ctx.baseUrl, "/api/auth/google", {
      method: "POST",
      body: { idToken: "valid-google-id-token-for-victim" },
    });
    assert.equal(googleRes.status, 200);
    const victimToken = String(googleRes.data.token);

    const attackerMe = await apiJson(ctx.baseUrl, "/api/auth/me", { token: attackerToken });
    assert.equal(attackerMe.status, 401);

    const victimMe = await apiJson(ctx.baseUrl, "/api/auth/me", { token: victimToken });
    assert.equal(victimMe.status, 200);
    const victimUser = victimMe.data.user as {
      displayName: string;
      bankProfile: { accountNumber: string; bankBin: string };
    };
    assert.equal(victimUser.displayName, "Real Victim");
    assert.equal(victimUser.bankProfile.accountNumber, "");
    assert.equal(victimUser.bankProfile.bankBin, "");

    const pushStatus = await apiJson(ctx.baseUrl, "/api/auth/me/push-status", { token: victimToken });
    assert.equal(pushStatus.status, 200);
    assert.equal(pushStatus.data.registeredFcmDevices, 0);
  } finally {
    await ctx.close();
  }
});

test("clientMutationId fingerprint enforces 409 on actor/payload/route mismatch and replays bypass emailLimiter", async () => {
  const ctx = await startTestServer();
  try {
    const a = await registerUser(ctx.baseUrl, "idem-a@student.edu.vn", "Alice");
    const b = await registerUser(ctx.baseUrl, "idem-b@student.edu.vn", "Bob");
    const grp = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: a.token,
      body: { name: "Idem Test" },
    });
    const groupId = Number(grp.data.group.id);
    await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: b.token,
      body: { inviteCode: grp.data.group.inviteCode },
    });
    const guestRes = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: a.token,
      body: { displayName: "Offline Guest", contactEmail: "guest-idem@student.edu.vn" },
    });
    const guestId = (guestRes.data.members as Array<{ userId: number; isGuest: boolean }>).find(
      (m) => m.isGuest,
    )!.userId;

    const expOk = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: a.token,
      body: { title: "Lunch", totalAmount: 90000, splitMode: "EQUAL", clientMutationId: "fp-exp-0001" },
    });
    assert.equal(expOk.status, 201);

    const expReplay = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: a.token,
      body: { title: "Lunch", totalAmount: 90000, splitMode: "EQUAL", clientMutationId: "fp-exp-0001" },
    });
    assert.equal(expReplay.status, 200);
    assert.equal(expReplay.data.deduplicated, true);

    const expDifferentAmount = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: a.token,
      body: { title: "Lunch", totalAmount: 99000, splitMode: "EQUAL", clientMutationId: "fp-exp-0001" },
    });
    assert.equal(expDifferentAmount.status, 409);

    const expDifferentActor = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: b.token,
      body: { title: "Lunch", totalAmount: 90000, splitMode: "EQUAL", clientMutationId: "fp-exp-0001" },
    });
    assert.equal(expDifferentActor.status, 409);

    const stSubmit = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: b.token,
      body: { toUserId: a.userId, amount: 30000, clientMutationId: "fp-st-shared" },
    });
    assert.equal(stSubmit.status, 201);

    const crossRoute = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements/offline-confirm`, {
      method: "POST",
      token: a.token,
      body: { fromUserId: guestId, toUserId: a.userId, amount: 30000, clientMutationId: "fp-st-shared" },
    });
    assert.equal(crossRoute.status, 409);

    // 6 identical offline-confirm calls with email must NOT trigger 429 on retries
    for (let i = 0; i < 6; i++) {
      const res = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements/offline-confirm`, {
        method: "POST",
        token: a.token,
        body: {
          fromUserId: guestId,
          toUserId: a.userId,
          amount: 20000,
          notifyEmail: "guest-idem@student.edu.vn",
          clientMutationId: "fp-off-email-01",
        },
      });
      assert.equal(res.status, i === 0 ? 201 : 200, `Attempt ${i + 1} failed`);
      if (i > 0) assert.equal(res.data.deduplicated, true);
    }
  } finally {
    await ctx.close();
  }
});

test("IP login spray cap, unread push partial index, 50-guest cap, and bounded push dispatch", async () => {
  let releasePush!: () => void;
  const slowPushGate = new Promise<void>((resolve) => {
    releasePush = resolve;
  });
  const ctx = await startTestServer({
    appOptions: {
      pushSender: {
        async sendEachForMulticast(params) {
          await slowPushGate;
          return { successCount: params.tokens.length, invalidTokens: [], errorSummary: "" };
        },
      },
    },
  });
  try {
    // 1. Partial index exists
    const idxRow = ctx.db
      .prepare(
        "SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'idx_push_notifications_user_unread'",
      )
      .get() as { name: string } | undefined;
    assert.equal(idxRow?.name, "idx_push_notifications_user_unread");

    // 2. 50-guest cap
    const owner = await registerUser(ctx.baseUrl, "cap-owner@student.edu.vn", "Owner");
    const grp = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: owner.token,
      body: { name: "Guest Cap Group" },
    });
    const groupId = Number(grp.data.group.id);
    for (let i = 0; i < 50; i++) {
      const g = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
        method: "POST",
        token: owner.token,
        body: { displayName: `Guest ${i + 1}` },
      });
      assert.equal(g.status, 201, `Guest ${i + 1} should succeed`);
    }
    const overCap = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: owner.token,
      body: { displayName: "Guest 51" },
    });
    assert.equal(overCap.status, 400);

    // 3. Slow push on /expenses is bounded (does not hang)
    const member = await registerUser(ctx.baseUrl, "slow-push@student.edu.vn", "Member");
    await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: member.token,
      body: { inviteCode: grp.data.group.inviteCode },
    });
    await apiJson(ctx.baseUrl, "/api/auth/me/push-token", {
      method: "POST",
      token: member.token,
      body: { fcmToken: "slow-fcm-token-123456789", platform: "android" },
    });
    const start = Date.now();
    const exp = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: owner.token,
      body: {
        title: "Slow Push Meal",
        totalAmount: 50000,
        splitMode: "EQUAL",
        participantUserIds: [owner.userId, member.userId],
      },
    });
    const elapsed = Date.now() - start;
    assert.equal(exp.status, 201);
    assert.ok(elapsed < 4000, `Expected bounded push dispatch, took ${elapsed}ms`);

    // 4. IP login spray cap (30/15m across distinct emails)
    let hit429 = false;
    for (let i = 0; i < 32; i++) {
      const r = await apiJson(ctx.baseUrl, "/api/auth/login", {
        method: "POST",
        body: { email: `spray-${i}@example.com`, password: "wrong-password" },
      });
      if (r.status === 429) {
        hit429 = true;
        break;
      }
    }
    assert.equal(hit429, true);
  } finally {
    releasePush();
    await ctx.close();
  }
});

test("POST /me/notifications/read treats empty array as no-op, enforces IDOR & schema bounds, and /demo sets CSP", async () => {
  const ctx = await startTestServer({ configOverrides: { enableDemoPage: true } });
  try {
    const a = await registerUser(ctx.baseUrl, "inbox-a@student.edu.vn", "Alice");
    const b = await registerUser(ctx.baseUrl, "inbox-b@student.edu.vn", "Bob");

    const now = Date.now();
    const insertNotif = ctx.db.prepare(
      `INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, created_at)
       VALUES (?, 1, 'EXPENSE_ADDED', ?, 'Body', 'SENT', ?)`,
    );
    const aIds: number[] = [];
    for (let i = 1; i <= 55; i++) {
      aIds.push(Number(insertNotif.run(a.userId, `Notif A ${i}`, now + i).lastInsertRowid));
    }
    const bNotifId = Number(insertNotif.run(b.userId, "Notif B 1", now + 100).lastInsertRowid);

    // limit=999 clamps to 50; invalid limits fall back to 30
    const clamped = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=999", { token: a.token });
    assert.equal(clamped.status, 200);
    assert.equal((clamped.data.notifications as unknown[]).length, 50);
    assert.equal(clamped.data.unreadCount, 55);

    for (const badLimit of ["-5", "abc"]) {
      const fallback = await apiJson(ctx.baseUrl, `/api/auth/me/notifications?limit=${badLimit}`, {
        token: a.token,
      });
      assert.equal(fallback.status, 200);
      assert.equal((fallback.data.notifications as unknown[]).length, 30);
    }

    // Empty array MUST be a no-op
    const emptyRead = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: a.token,
      body: { notificationIds: [] },
    });
    assert.equal(emptyRead.status, 200);
    assert.equal(emptyRead.data.updatedCount, 0);
    assert.equal(emptyRead.data.unreadCount, 55);

    // IDOR: A cannot mark B's notification read
    const idorRead = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: a.token,
      body: { notificationIds: [bNotifId] },
    });
    assert.equal(idorRead.status, 200);
    assert.equal(idorRead.data.updatedCount, 0);
    const bInbox = await apiJson(ctx.baseUrl, "/api/auth/me/notifications", { token: b.token });
    assert.equal(bInbox.data.unreadCount, 1);

    // Invalid schema returns 400
    const negId = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: a.token,
      body: { notificationIds: [-1] },
    });
    assert.equal(negId.status, 400);
    const tooMany = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: a.token,
      body: { notificationIds: Array.from({ length: 101 }, (_, i) => i + 1) },
    });
    assert.equal(tooMany.status, 400);

    // Omitted notificationIds marks all of A's unread as read
    const markAll = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: a.token,
      body: {},
    });
    assert.equal(markAll.status, 200);
    assert.equal(markAll.data.updatedCount, 55);
    assert.equal(markAll.data.unreadCount, 0);

    // /demo enabled returns 200 HTML with CSP header
    const demoRes = await fetch(`${ctx.baseUrl}/demo`);
    assert.equal(demoRes.status, 200);
    assert.match(demoRes.headers.get("content-type") ?? "", /text\/html/);
    assert.match(demoRes.headers.get("content-security-policy") ?? "", /frame-ancestors 'none'/);
  } finally {
    await ctx.close();
  }
});

test("has_proof column is maintained on insert and app.locals.shutdown closes cleanly", async () => {
  const ctx = await startTestServer();
  try {
    const a = await registerUser(ctx.baseUrl, "proof-a@student.edu.vn", "Alice");
    const b = await registerUser(ctx.baseUrl, "proof-b@student.edu.vn", "Bob");
    const grp = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: a.token,
      body: { name: "Proof Group" },
    });
    const groupId = Number(grp.data.group.id);
    await apiJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: b.token,
      body: { inviteCode: grp.data.group.inviteCode },
    });
    await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: a.token,
      body: { title: "Dinner", totalAmount: 100000, splitMode: "EQUAL" },
    });

    const noProof = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: b.token,
      body: { toUserId: a.userId, amount: 20000 },
    });
    assert.equal(noProof.status, 201);
    const withProof = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: b.token,
      body: { toUserId: a.userId, amount: 30000, proofImageBase64: "data:image/png;base64,iVBORw0KGgo=" },
    });
    assert.equal(withProof.status, 201);

    const detail = await apiJson(ctx.baseUrl, `/api/groups/${groupId}`, { token: a.token });
    const settlements = detail.data.settlements as Array<{ id: number; hasProofImage: boolean }>;
    assert.equal(settlements.find((s) => s.id === noProof.data.settlementId)?.hasProofImage, false);
    assert.equal(settlements.find((s) => s.id === withProof.data.settlementId)?.hasProofImage, true);

    const dbRows = ctx.db
      .prepare("SELECT id, has_proof FROM linked_settlements WHERE group_id = ?")
      .all(groupId) as Array<{ id: number; has_proof: number }>;
    assert.equal(dbRows.find((r) => Number(r.id) === noProof.data.settlementId)?.has_proof, 0);
    assert.equal(dbRows.find((r) => Number(r.id) === withProof.data.settlementId)?.has_proof, 1);

    const summaries = await apiJson(ctx.baseUrl, "/api/groups", { token: a.token });
    const sum = (summaries.data.groups as Array<{ id: number; totalSpend: number; currentUserNetBalance: number; pendingConfirmationsForMe: number }>).find(
      (g) => g.id === groupId,
    )!;
    assert.equal(sum.totalSpend, 100000);
    assert.equal(sum.currentUserNetBalance, 50000);
    assert.equal(sum.pendingConfirmationsForMe, 2);
  } finally {
    await ctx.close();
  }
});

test("PushService.pruneOldNotifications deletes rows older than 90 days and retains newer rows", () => {
  const db = openDatabase(":memory:");
  try {
    const config = readConfig({
      dbPath: ":memory:",
      jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
    });
    const now = Date.now();
    const dayMs = 24 * 60 * 60 * 1000;
    const userId = Number(
      db
        .prepare(
          "INSERT INTO users (email, password_hash, display_name, created_at) VALUES ('p@test.local', '!disabled!', 'P', ?)",
        )
        .run(now).lastInsertRowid,
    );
    const ins = db.prepare(
      "INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, created_at) VALUES (?, 1, 'EXPENSE_ADDED', 'T', 'B', 'SENT', ?)",
    );
    ins.run(userId, now - 91 * dayMs);
    ins.run(userId, now - 89 * dayMs);

    const pushService = new PushService(config, db);
    const deleted = pushService.pruneOldNotifications(90, now);
    assert.equal(deleted, 1);
    const remaining = db.prepare("SELECT COUNT(*) AS cnt FROM push_notifications").get() as { cnt: number };
    assert.equal(Number(remaining.cnt), 1);
  } finally {
    db.close();
  }
});

test("Linked settlement contract keeps 1.2B suggested balance while capping each action at 999M", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "cap-creditor@student.edu.vn", "Creditor");
    const userB = await registerUser(ctx.baseUrl, "cap-debtor@student.edu.vn", "Debtor");

    const regPushB = await apiJson(ctx.baseUrl, "/api/auth/me/push-token", {
      method: "POST",
      token: userB.token,
      body: { fcmToken: "fcm-cap-debtor-token", deviceLabel: "Pixel" },
    });
    assert.equal(regPushB.status, 200);

    const groupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Large Debt Group", groupType: "GENERAL" },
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

    // Two valid FIXED-split expenses each under 999M yielding a 1,200,000,000 debt (700M + 500M)
    const exp1 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Deposit 1",
        totalAmount: 800_000_000,
        splitMode: "FIXED",
        customSplits: [
          { userId: userA.userId, shareAmount: 100_000_000 },
          { userId: userB.userId, shareAmount: 700_000_000 },
        ],
      },
    });
    assert.equal(exp1.status, 201);

    const exp2 = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Deposit 2",
        totalAmount: 600_000_000,
        splitMode: "FIXED",
        customSplits: [
          { userId: userA.userId, shareAmount: 100_000_000 },
          { userId: userB.userId, shareAmount: 500_000_000 },
        ],
      },
    });
    assert.equal(exp2.status, 201);

    const detail = await apiJson(ctx.baseUrl, `/api/groups/${groupId}`, { token: userB.token });
    assert.equal(detail.status, 200);
    const balances = (
      detail.data.members as Array<{ userId: number; netBalance: number }>
    ).map((m) => ({ userId: m.userId, netAmount: m.netBalance }));
    assert.equal(balances.find((b) => b.userId === userA.userId)?.netAmount, 1_200_000_000);
    assert.equal(balances.find((b) => b.userId === userB.userId)?.netAmount, -1_200_000_000);

    const transfers = computeMinCashFlow(balances);
    assert.deepEqual(transfers, [
      { fromUserId: userB.userId, toUserId: userA.userId, amount: 1_200_000_000 },
    ]);
    assert.equal(detail.data.suggestedTransfers.length, 1);
    assert.equal(detail.data.suggestedTransfers[0].fromUserId, userB.userId);
    assert.equal(detail.data.suggestedTransfers[0].toUserId, userA.userId);
    assert.equal(detail.data.suggestedTransfers[0].amount, 1_200_000_000);

    // Remind endpoint enforces 999,000,000 action cap
    const remindOverCap = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
      method: "POST",
      token: userA.token,
      body: { toUserId: userB.userId, amount: 999_000_001 },
    });
    assert.equal(remindOverCap.status, 400);

    const remindAtCap = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/remind`, {
      method: "POST",
      token: userA.token,
      body: { toUserId: userB.userId, amount: 999_000_000 },
    });
    assert.equal(remindAtCap.status, 200);
    assert.equal(remindAtCap.data.ok, true);
    assert.equal(remindAtCap.data.pushNotice.status, "SENT");
    const lastPush = ctx.sentPushes[ctx.sentPushes.length - 1];
    assert.equal(lastPush.data.eventType, "GROUP_ACTIVITY");
    assert.equal(lastPush.data.amount, undefined);
    const inboxAfterRemind = await apiJson(ctx.baseUrl, "/api/auth/me/notifications", {
      token: userB.token,
    });
    assert.equal(inboxAfterRemind.status, 200);
    const remindNotification = (
      inboxAfterRemind.data.notifications as Array<{ eventType: string; body: string }>
    ).find((n) => n.eventType === "PAYMENT_REMINDER");
    assert.ok(remindNotification);
    assert.match(remindNotification.body, /999[.,]000[.,]000/);

    // Settlement submit rejects 999,000,001 and accepts 999,000,000
    const submitOverCap = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 999_000_001 },
    });
    assert.equal(submitOverCap.status, 400);

    const submitAtCap = await apiJson(ctx.baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: userB.token,
      body: { toUserId: userA.userId, amount: 999_000_000 },
    });
    assert.equal(submitAtCap.status, 201);
    const settlementId = submitAtCap.data.settlementId as number;

    // Before confirmation, the full 1,200,000,000 debt remains unchanged
    assert.equal(submitAtCap.data.detail.suggestedTransfers.length, 1);
    assert.equal(submitAtCap.data.detail.suggestedTransfers[0].amount, 1_200_000_000);
    assert.equal(
      (submitAtCap.data.detail.members as Array<{ userId: number; netBalance: number }>).find(
        (m) => m.userId === userB.userId,
      )?.netBalance,
      -1_200_000_000,
    );
    const pendingRow = (
      submitAtCap.data.detail.settlements as Array<{ id: number; amount: number; status: string }>
    ).find((s) => s.id === settlementId);
    assert.ok(pendingRow);
    assert.equal(pendingRow.amount, 999_000_000);
    assert.equal(pendingRow.status, "PENDING_CONFIRMATION");

    // After confirmation, remaining balance drops to 201,000,000
    const confirmRes = await apiJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId}/confirm`,
      {
        method: "POST",
        token: userA.token,
      },
    );
    assert.equal(confirmRes.status, 200);
    assert.equal(confirmRes.data.status, "CONFIRMED");
    assert.equal(
      (confirmRes.data.detail.members as Array<{ userId: number; netBalance: number }>).find(
        (m) => m.userId === userA.userId,
      )?.netBalance,
      201_000_000,
    );
    assert.equal(
      (confirmRes.data.detail.members as Array<{ userId: number; netBalance: number }>).find(
        (m) => m.userId === userB.userId,
      )?.netBalance,
      -201_000_000,
    );
    assert.equal(confirmRes.data.detail.suggestedTransfers.length, 1);
    assert.equal(confirmRes.data.detail.suggestedTransfers[0].fromUserId, userB.userId);
    assert.equal(confirmRes.data.detail.suggestedTransfers[0].toUserId, userA.userId);
    assert.equal(confirmRes.data.detail.suggestedTransfers[0].amount, 201_000_000);

    // Offline-confirm endpoint enforces the same 999,000,000 cap and settles immediately
    const guestGroupRes = await apiJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: userA.token,
      body: { name: "Large Debt Guest Group", groupType: "GENERAL" },
    });
    assert.equal(guestGroupRes.status, 201);
    const guestGroupId = guestGroupRes.data.group.id as number;

    const addGuestRes = await apiJson(ctx.baseUrl, `/api/groups/${guestGroupId}/guests`, {
      method: "POST",
      token: userA.token,
      body: { displayName: "Offline Debtor" },
    });
    assert.equal(addGuestRes.status, 201);
    const guestId = (
      addGuestRes.data.members as Array<{ userId: number; isGuest: boolean }>
    ).find((m) => m.isGuest)!.userId;

    const guestExp1 = await apiJson(ctx.baseUrl, `/api/groups/${guestGroupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Guest Deposit 1",
        totalAmount: 700_000_000,
        splitMode: "FIXED",
        customSplits: [
          { userId: userA.userId, shareAmount: 0 },
          { userId: guestId, shareAmount: 700_000_000 },
        ],
      },
    });
    assert.equal(guestExp1.status, 201);

    const guestExp2 = await apiJson(ctx.baseUrl, `/api/groups/${guestGroupId}/expenses`, {
      method: "POST",
      token: userA.token,
      body: {
        title: "Guest Deposit 2",
        totalAmount: 500_000_000,
        splitMode: "FIXED",
        customSplits: [
          { userId: userA.userId, shareAmount: 0 },
          { userId: guestId, shareAmount: 500_000_000 },
        ],
      },
    });
    assert.equal(guestExp2.status, 201);
    assert.equal(guestExp2.data.suggestedTransfers[0].amount, 1_200_000_000);

    const offlineOverCap = await apiJson(
      ctx.baseUrl,
      `/api/groups/${guestGroupId}/settlements/offline-confirm`,
      {
        method: "POST",
        token: userA.token,
        body: { fromUserId: guestId, toUserId: userA.userId, amount: 999_000_001 },
      },
    );
    assert.equal(offlineOverCap.status, 400);

    const offlineAtCap = await apiJson(
      ctx.baseUrl,
      `/api/groups/${guestGroupId}/settlements/offline-confirm`,
      {
        method: "POST",
        token: userA.token,
        body: { fromUserId: guestId, toUserId: userA.userId, amount: 999_000_000 },
      },
    );
    assert.equal(offlineAtCap.status, 201);
    assert.equal(offlineAtCap.data.status, "CONFIRMED");
    assert.equal(offlineAtCap.data.detail.suggestedTransfers.length, 1);
    assert.equal(offlineAtCap.data.detail.suggestedTransfers[0].amount, 201_000_000);
  } finally {
    await ctx.close();
  }
});

async function apiRawJson(
  baseUrl: string,
  path: string,
  options: { method?: string; token?: string; body?: unknown } = {},
): Promise<{ status: number; bytes: number; data: any }> {
  const res = await fetch(`${baseUrl}${path}`, {
    method: options.method ?? "GET",
    headers: {
      ...(options.body !== undefined ? { "Content-Type": "application/json" } : {}),
      ...(options.token ? { Authorization: `Bearer ${options.token}` } : {}),
    },
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  });
  const text = await res.text();
  return {
    status: res.status,
    bytes: Buffer.byteLength(text, "utf8"),
    data: text ? JSON.parse(text) : null,
  };
}

test("paged detail stays bounded across mutations and replays", async () => {
  const ctx = await startTestServer();
  try {
    const alice = await registerUser(ctx.baseUrl, "paged-large-a@student.edu.vn", "Nguyễn An");
    const bob = await registerUser(ctx.baseUrl, "paged-large-b@student.edu.vn", "Trần Bình");

    const createRes = await apiRawJson(ctx.baseUrl, "/api/groups?history=paged", {
      method: "POST",
      token: alice.token,
      body: { name: "Large History Group", groupType: "TRAVEL" },
    });
    assert.equal(createRes.status, 201);
    assert.equal(createRes.data.historyPaging?.mode, "paged");
    const groupId = Number(createRes.data.group.id);
    const inviteCode = String(createRes.data.group.inviteCode);

    const joinRes = await apiRawJson(ctx.baseUrl, "/api/groups/join?history=paged", {
      method: "POST",
      token: bob.token,
      body: { inviteCode },
    });
    assert.equal(joinRes.status, 200);
    assert.equal(joinRes.data.historyPaging?.mode, "paged");

    const guestRes = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/guests?history=paged`, {
      method: "POST",
      token: alice.token,
      body: { displayName: "Khách Offline" },
    });
    assert.equal(guestRes.status, 201);
    assert.equal(guestRes.data.historyPaging?.mode, "paged");
    const guestId = (guestRes.data.members as Array<{ userId: number; isGuest: boolean }>).find(
      (m) => m.isGuest,
    )!.userId;

    // Seed synthetic expenses with valid multibyte titles/notes & real splits so legacy detail exceeds 8 MiB.
    const EXPENSE_COUNT = 7_000;
    const CONFIRMED_SETTLEMENT_COUNT = 60;
    const EXPENSE_AMOUNT = 90_000;
    const SPLIT_SHARE = 30_000;
    const CONFIRMED_AMOUNT = 10_000;
    const OLD_PENDING_AMOUNT = 12_345;
    const baseTs = 1_700_000_000_000;
    const multibyteTitle = "Ăn tối liên hoan nhóm ".repeat(5).slice(0, 110); // <= 120 chars, multibyte UTF-8
    const multibyteNote = "ễ".repeat(240); // 240 chars = 720 UTF-8 bytes

    let olderPendingId = 0;
    runInTransaction(ctx.db, () => {
      const insertExp = ctx.db.prepare(
        `INSERT INTO linked_expenses (group_id, title, payer_user_id, total_amount, split_mode, note, created_by_user_id, created_at)
         VALUES (?, ?, ?, ?, 'EQUAL', ?, ?, ?)`,
      );
      const insertSplit = ctx.db.prepare(
        `INSERT INTO linked_expense_splits (expense_id, user_id, share_amount)
         VALUES (?, ?, ?)`,
      );
      for (let i = 0; i < EXPENSE_COUNT; i++) {
        const expRes = insertExp.run(
          groupId,
          `${multibyteTitle} #${i}`,
          alice.userId,
          EXPENSE_AMOUNT,
          multibyteNote,
          alice.userId,
          baseTs + i,
        );
        const expId = Number(expRes.lastInsertRowid);
        insertSplit.run(expId, alice.userId, SPLIT_SHARE);
        insertSplit.run(expId, bob.userId, SPLIT_SHARE);
        insertSplit.run(expId, guestId, SPLIT_SHARE);
      }

      const insertSettlement = ctx.db.prepare(
        `INSERT INTO linked_settlements
         (group_id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
          proof_image_base64, has_proof, status, submitted_at, confirmed_at, verification_hash, notify_email)
         VALUES (?, ?, ?, ?, ?, '', ?, '', 0, ?, ?, ?, ?, '')`,
      );
      // Older pending payment submitted BEFORE the 60 confirmed settlements.
      const pendingRes = insertSettlement.run(
        groupId,
        bob.userId,
        alice.userId,
        OLD_PENDING_AMOUNT,
        `SW G${groupId} OLD`,
        "Chờ xác nhận cũ",
        "PENDING_CONFIRMATION",
        baseTs,
        null,
        "hash-old-pending",
      );
      olderPendingId = Number(pendingRes.lastInsertRowid);

      for (let i = 1; i <= CONFIRMED_SETTLEMENT_COUNT; i++) {
        insertSettlement.run(
          groupId,
          bob.userId,
          alice.userId,
          CONFIRMED_AMOUNT,
          `SW G${groupId} C${i}`,
          `Đã xác nhận #${i}`,
          "CONFIRMED",
          baseTs + 10_000 + i,
          baseTs + 20_000 + i,
          `hash-confirmed-${i}`,
        );
      }
    });

    const EIGHT_MIB = 8 * 1024 * 1024;
    const legacyGet = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}`, {
      token: alice.token,
    });
    assert.equal(legacyGet.status, 200);
    assert.ok(
      legacyGet.bytes > EIGHT_MIB,
      `Expected legacy GET > 8 MiB (${EIGHT_MIB}), got ${legacyGet.bytes} bytes`,
    );
    assert.equal("historyPaging" in legacyGet.data, false);
    assert.equal("pendingSettlementsForMe" in legacyGet.data, false);
    assert.equal("expenseCount" in legacyGet.data.group, false);
    assert.equal("confirmedSettlementTotal" in legacyGet.data.group, false);

    const pagedGet = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}?history=paged`, {
      token: alice.token,
    });
    assert.equal(pagedGet.status, 200);
    assert.ok(
      pagedGet.bytes <= PAGED_RESPONSE_MAX_BYTES,
      `Expected paged GET <= ${PAGED_RESPONSE_MAX_BYTES}, got ${pagedGet.bytes} bytes`,
    );
    assert.ok(pagedGet.bytes < EIGHT_MIB);
    assert.equal(pagedGet.data.historyPaging.mode, "paged");
    assert.equal(pagedGet.data.historyPaging.pageSize, 50);
    assert.equal(pagedGet.data.expenses.length, 50);
    assert.equal(pagedGet.data.settlements.length, 50);
    assert.ok(pagedGet.data.historyPaging.expensesNextCursor);
    assert.ok(pagedGet.data.historyPaging.settlementsNextCursor);
    assert.equal(pagedGet.data.historyPaging.pendingForMeNextCursor, null);

    // Older pending payment is absent from settlements page 1, yet present in pendingSettlementsForMe.
    assert.equal(
      (pagedGet.data.settlements as Array<{ id: number }>).some((s) => s.id === olderPendingId),
      false,
    );
    assert.equal(pagedGet.data.pendingSettlementsForMe.length, 1);
    assert.equal(pagedGet.data.pendingSettlementsForMe[0].id, olderPendingId);

    // Exact all-history aggregates.
    const expectedTotalSpend = EXPENSE_COUNT * EXPENSE_AMOUNT;
    const expectedConfirmedTotal = CONFIRMED_SETTLEMENT_COUNT * CONFIRMED_AMOUNT;
    assert.equal(pagedGet.data.group.totalSpend, expectedTotalSpend);
    assert.equal(pagedGet.data.group.expenseCount, EXPENSE_COUNT);
    assert.equal(pagedGet.data.group.confirmedSettlementTotal, expectedConfirmedTotal);
    assert.equal(pagedGet.data.group.pendingConfirmationsForMe, 1);
    assert.deepEqual(pagedGet.data.members, legacyGet.data.members);
    const aliceBobTransfer = (
      pagedGet.data.suggestedTransfers as Array<{
        fromUserId: number;
        toUserId: number;
        hasPendingSettlement: boolean;
      }>
    ).find((t) => t.fromUserId === bob.userId && t.toUserId === alice.userId);
    assert.ok(aliceBobTransfer);
    assert.equal(aliceBobTransfer.hasPendingSettlement, true);

    // Invalid history param on mutation MUST fail with 400 BEFORE side effects.
    const auditBeforeBad = Number(
      (ctx.db.prepare("SELECT COUNT(*) AS cnt FROM audit_logs WHERE group_id = ?").get(groupId) as { cnt: number }).cnt,
    );
    const badMut = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/expenses?history=bad`, {
      method: "POST",
      token: alice.token,
      body: { title: "Should fail", totalAmount: 10_000, splitMode: "EQUAL" },
    });
    assert.equal(badMut.status, 400);
    const expCountAfterBad = Number(
      (ctx.db.prepare("SELECT COUNT(*) AS cnt FROM linked_expenses WHERE group_id = ?").get(groupId) as { cnt: number }).cnt,
    );
    const auditAfterBad = Number(
      (ctx.db.prepare("SELECT COUNT(*) AS cnt FROM audit_logs WHERE group_id = ?").get(groupId) as { cnt: number }).cnt,
    );
    assert.equal(expCountAfterBad, EXPENSE_COUNT);
    assert.equal(auditAfterBad, auditBeforeBad);

    // Paged expense mutation + replay (root detail + deduplicated flag).
    const expMut = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/expenses?history=paged`, {
      method: "POST",
      token: alice.token,
      body: {
        title: "New Expense",
        totalAmount: 30_000,
        splitMode: "EQUAL",
        clientMutationId: "paged-exp-mut-0001",
      },
    });
    assert.equal(expMut.status, 201);
    assert.ok(expMut.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(expMut.data.expenses.length, 50);
    assert.equal(expMut.data.expenses[0].title, "New Expense");
    assert.equal(expMut.data.group.expenseCount, EXPENSE_COUNT + 1);
    assert.equal(expMut.data.historyPaging.mode, "paged");

    const expReplay = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/expenses?history=paged`, {
      method: "POST",
      token: alice.token,
      body: {
        title: "New Expense",
        totalAmount: 30_000,
        splitMode: "EQUAL",
        clientMutationId: "paged-exp-mut-0001",
      },
    });
    assert.equal(expReplay.status, 200);
    assert.equal(expReplay.data.deduplicated, true);
    assert.ok(expReplay.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(expReplay.data.group.expenseCount, EXPENSE_COUNT + 1);
    assert.equal(expReplay.data.expenses[0].title, "New Expense");

    // Paged settlement mutation + replay (nested detail envelope).
    const stMut = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/settlements?history=paged`, {
      method: "POST",
      token: bob.token,
      body: {
        toUserId: alice.userId,
        amount: 25_000,
        clientMutationId: "paged-st-mut-0001",
      },
    });
    assert.equal(stMut.status, 201);
    assert.ok(stMut.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(typeof stMut.data.settlementId, "number");
    assert.equal(typeof stMut.data.verificationHash, "string");
    assert.equal(stMut.data.detail.historyPaging.mode, "paged");
    assert.equal(stMut.data.detail.settlements.length, 50);
    assert.equal(stMut.data.detail.settlements[0].id, stMut.data.settlementId);

    const stReplay = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/settlements?history=paged`, {
      method: "POST",
      token: bob.token,
      body: {
        toUserId: alice.userId,
        amount: 25_000,
        clientMutationId: "paged-st-mut-0001",
      },
    });
    assert.equal(stReplay.status, 200);
    assert.equal(stReplay.data.deduplicated, true);
    assert.equal(stReplay.data.settlementId, stMut.data.settlementId);
    assert.equal(stReplay.data.verificationHash, stMut.data.verificationHash);
    assert.equal(stReplay.data.pushNotice, null);
    assert.ok(stReplay.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(stReplay.data.detail.historyPaging.mode, "paged");

    // Confirm and reject with ?history=paged (nested detail envelope).
    const confirmRes = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${stMut.data.settlementId}/confirm?history=paged`,
      { method: "POST", token: alice.token },
    );
    assert.equal(confirmRes.status, 200);
    assert.equal(confirmRes.data.status, "CONFIRMED");
    assert.ok(confirmRes.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(confirmRes.data.detail.historyPaging.mode, "paged");
    assert.equal(
      confirmRes.data.detail.group.confirmedSettlementTotal,
      expectedConfirmedTotal + 25_000,
    );

    const rejectRes = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${olderPendingId}/reject?history=paged`,
      {
        method: "POST",
        token: alice.token,
        body: { reason: "Chưa nhận được tiền" },
      },
    );
    assert.equal(rejectRes.status, 200);
    assert.equal(rejectRes.data.status, "REJECTED");
    assert.ok(rejectRes.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(rejectRes.data.detail.historyPaging.mode, "paged");
    assert.equal(rejectRes.data.detail.group.pendingConfirmationsForMe, 0);
    assert.equal(rejectRes.data.detail.pendingSettlementsForMe.length, 0);

    // Offline confirm + replay with ?history=paged (nested detail envelope).
    const offMut = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/offline-confirm?history=paged`,
      {
        method: "POST",
        token: alice.token,
        body: {
          fromUserId: guestId,
          toUserId: alice.userId,
          amount: 15_000,
          clientMutationId: "paged-off-mut-0001",
        },
      },
    );
    assert.equal(offMut.status, 201);
    assert.equal(offMut.data.status, "CONFIRMED");
    assert.ok(offMut.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(offMut.data.detail.historyPaging.mode, "paged");
    assert.equal(
      offMut.data.detail.group.confirmedSettlementTotal,
      expectedConfirmedTotal + 40_000,
    );

    const offReplay = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/offline-confirm?history=paged`,
      {
        method: "POST",
        token: alice.token,
        body: {
          fromUserId: guestId,
          toUserId: alice.userId,
          amount: 15_000,
          clientMutationId: "paged-off-mut-0001",
        },
      },
    );
    assert.equal(offReplay.status, 200);
    assert.equal(offReplay.data.deduplicated, true);
    assert.equal(offReplay.data.settlementId, offMut.data.settlementId);
    assert.ok(offReplay.bytes <= PAGED_RESPONSE_MAX_BYTES);
    assert.equal(offReplay.data.detail.historyPaging.mode, "paged");

    // Verify UTF-8 byte-budget tail shrinking & error when summary/single row cannot fit.
    const queries = createGroupQueries(ctx.db);
    const shrunk = queries.buildGroupDetail(groupId, alice.userId, {
      mode: "paged",
      limit: 50,
      maxResponseBytes: 40_000,
    }) as any;
    assert.ok(Buffer.byteLength(JSON.stringify(shrunk), "utf8") <= 40_000);
    assert.ok(shrunk.expenses.length < 50 || shrunk.settlements.length < 50);
    assert.ok(shrunk.expenses.length >= 1);
    assert.ok(shrunk.settlements.length >= 1);
    assert.ok(shrunk.historyPaging.expensesNextCursor);
    assert.ok(shrunk.historyPaging.settlementsNextCursor);
    assert.equal(shrunk.group.expenseCount, EXPENSE_COUNT + 1);
    assert.throws(
      () =>
        queries.buildGroupDetail(groupId, alice.userId, {
          mode: "paged",
          limit: 50,
          maxResponseBytes: 100,
        }),
      PagedResponseTooLargeError,
    );

    console.log(
      `[plan-097-bytes] legacyGET=${legacyGet.bytes} pagedGET=${pagedGet.bytes} ` +
        `expMut=${expMut.bytes} expReplay=${expReplay.bytes} ` +
        `stMut=${stMut.bytes} stReplay=${stReplay.bytes} ` +
        `confirm=${confirmRes.bytes} reject=${rejectRes.bytes} ` +
        `offMut=${offMut.bytes} offReplay=${offReplay.bytes}`,
    );
  } finally {
    await ctx.close();
  }
});

test("paged history preserves balances and pending actions", async () => {
  const ctx = await startTestServer();
  try {
    const alice = await registerUser(ctx.baseUrl, "ph-a@student.edu.vn", "Alice");
    const bob = await registerUser(ctx.baseUrl, "ph-b@student.edu.vn", "Bob");
    const carol = await registerUser(ctx.baseUrl, "ph-c@student.edu.vn", "Carol");

    const grp = await apiRawJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: alice.token,
      body: { name: "Parity Group", groupType: "GENERAL" },
    });
    const groupId = Number(grp.data.group.id);
    const inviteCode = String(grp.data.group.inviteCode);
    await apiRawJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: bob.token,
      body: { inviteCode },
    });
    await apiRawJson(ctx.baseUrl, "/api/groups/join", {
      method: "POST",
      token: carol.token,
      body: { inviteCode },
    });

    const otherGrp = await apiRawJson(ctx.baseUrl, "/api/groups", {
      method: "POST",
      token: alice.token,
      body: { name: "Other Group" },
    });
    const otherGroupId = Number(otherGrp.data.group.id);

    // Seed expenses with timestamp ties and equal creditor/debtor balances (Alice == Bob == +30k, Carol == -60k? Let's set Bob & Carol equal debtors).
    const tieTs = 1_700_000_500_000;
    runInTransaction(ctx.db, () => {
      const insExp = ctx.db.prepare(
        `INSERT INTO linked_expenses (group_id, title, payer_user_id, total_amount, split_mode, note, created_by_user_id, created_at)
         VALUES (?, ?, ?, ?, 'EQUAL', '', ?, ?)`,
      );
      const insSplit = ctx.db.prepare(
        `INSERT INTO linked_expense_splits (expense_id, user_id, share_amount) VALUES (?, ?, ?)`,
      );
      // 5 expenses; 3 share exact same created_at (timestamp tie).
      const expSpecs = [
        { title: "Exp 1 (tie)", payer: alice.userId, amount: 60_000, shares: [20_000, 20_000, 20_000], ts: tieTs },
        { title: "Exp 2 (tie)", payer: alice.userId, amount: 60_000, shares: [20_000, 20_000, 20_000], ts: tieTs },
        { title: "Exp 3 (tie)", payer: alice.userId, amount: 60_000, shares: [20_000, 20_000, 20_000], ts: tieTs },
        { title: "Exp 4 (old)", payer: bob.userId, amount: 30_000, shares: [10_000, 10_000, 10_000], ts: tieTs - 100 },
        { title: "Exp 5 (new)", payer: carol.userId, amount: 30_000, shares: [10_000, 10_000, 10_000], ts: tieTs + 100 },
      ];
      for (const spec of expSpecs) {
        const expId = Number(
          insExp.run(groupId, spec.title, spec.payer, spec.amount, spec.payer, spec.ts).lastInsertRowid,
        );
        insSplit.run(expId, alice.userId, spec.shares[0]);
        insSplit.run(expId, bob.userId, spec.shares[1]);
        insSplit.run(expId, carol.userId, spec.shares[2]);
      }

      // Settlements with timestamp ties, mixed statuses, and 5 PENDING_CONFIRMATION for Alice (multi-page at limit=2).
      const insSt = ctx.db.prepare(
        `INSERT INTO linked_settlements
         (group_id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
          proof_image_base64, has_proof, status, submitted_at, confirmed_at, rejected_at, reject_reason, verification_hash, notify_email)
         VALUES (?, ?, ?, ?, 'SW TEST', '', '', '', 0, ?, ?, ?, ?, ?, ?, '')`,
      );
      insSt.run(groupId, bob.userId, alice.userId, 5_000, "CONFIRMED", tieTs, tieTs + 10, null, "", "h1");
      insSt.run(groupId, carol.userId, alice.userId, 4_000, "REJECTED", tieTs, null, tieTs + 10, "nope", "h2");
      insSt.run(groupId, bob.userId, alice.userId, 1_000, "PENDING_CONFIRMATION", tieTs, null, null, "", "h3");
      insSt.run(groupId, bob.userId, alice.userId, 2_000, "PENDING_CONFIRMATION", tieTs, null, null, "", "h4");
      insSt.run(groupId, carol.userId, alice.userId, 3_000, "PENDING_CONFIRMATION", tieTs - 50, null, null, "", "h5");
      insSt.run(groupId, bob.userId, alice.userId, 6_000, "PENDING_CONFIRMATION", tieTs + 50, null, null, "", "h6");
      insSt.run(groupId, carol.userId, alice.userId, 7_000, "PENDING_CONFIRMATION", tieTs + 50, null, null, "", "h7");
      // One pending NOT for Alice (to Bob) — must NOT appear in Alice's pendingForMe.
      insSt.run(groupId, carol.userId, bob.userId, 8_000, "PENDING_CONFIRMATION", tieTs + 60, null, null, "", "h8");
    });

    const queries = createGroupQueries(ctx.db);
    const legacy = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}`, { token: alice.token });
    assert.equal(legacy.status, 200);
    assert.equal("historyPaging" in legacy.data, false);
    assert.equal("expenseCount" in legacy.data.group, false);
    assert.equal("confirmedSettlementTotal" in legacy.data.group, false);
    assert.equal("pendingSettlementsForMe" in legacy.data, false);

    // Check computeGroupNetBalances matches legacy exactly.
    const computedNet = queries.computeGroupNetBalances(groupId);
    for (const m of legacy.data.members as Array<{ userId: number; netBalance: number }>) {
      assert.equal(computedNet.get(m.userId), m.netBalance);
    }

    const page1 = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}?history=paged&limit=2`, {
      token: alice.token,
    });
    assert.equal(page1.status, 200);
    const rev = page1.data.historyPaging.revision as string;
    assert.equal(page1.data.group.totalSpend, legacy.data.group.totalSpend);
    assert.equal(page1.data.group.currentUserNetBalance, legacy.data.group.currentUserNetBalance);
    assert.equal(page1.data.group.pendingConfirmationsForMe, 5);
    assert.equal(page1.data.group.expenseCount, 5);
    assert.equal(page1.data.group.confirmedSettlementTotal, 5_000);
    assert.deepEqual(page1.data.members, legacy.data.members);
    const strippedTransfers = (page1.data.suggestedTransfers as Array<Record<string, unknown>>).map(
      ({ hasPendingSettlement: _flag, ...rest }) => rest,
    );
    assert.deepEqual(strippedTransfers, legacy.data.suggestedTransfers);

    // Drain all pages for each collection independently.
    const drain = async (
      collection: "expenses" | "settlements" | "pendingForMe",
      initialItems: any[],
      initialCursor: string | null,
    ) => {
      const collected = [...initialItems];
      let nextCursor = initialCursor;
      while (nextCursor) {
        const res = await apiRawJson(
          ctx.baseUrl,
          `/api/groups/${groupId}?history=paged&collection=${collection}&cursor=${encodeURIComponent(nextCursor)}&revision=${encodeURIComponent(rev)}&limit=2`,
          { token: alice.token },
        );
        assert.equal(res.status, 200);
        assert.deepEqual(res.data.auditLogs, []);
        assert.equal(res.data.group.expenseCount, 5);
        assert.equal(res.data.group.confirmedSettlementTotal, 5_000);
        if (collection === "expenses") {
          assert.deepEqual(res.data.settlements, []);
          assert.deepEqual(res.data.pendingSettlementsForMe, []);
          assert.equal(res.data.historyPaging.settlementsNextCursor, null);
          assert.equal(res.data.historyPaging.pendingForMeNextCursor, null);
          collected.push(...res.data.expenses);
          nextCursor = res.data.historyPaging.expensesNextCursor;
        } else if (collection === "settlements") {
          assert.deepEqual(res.data.expenses, []);
          assert.deepEqual(res.data.pendingSettlementsForMe, []);
          assert.equal(res.data.historyPaging.expensesNextCursor, null);
          assert.equal(res.data.historyPaging.pendingForMeNextCursor, null);
          collected.push(...res.data.settlements);
          nextCursor = res.data.historyPaging.settlementsNextCursor;
        } else {
          assert.deepEqual(res.data.expenses, []);
          assert.deepEqual(res.data.settlements, []);
          assert.equal(res.data.historyPaging.expensesNextCursor, null);
          assert.equal(res.data.historyPaging.settlementsNextCursor, null);
          collected.push(...res.data.pendingSettlementsForMe);
          nextCursor = res.data.historyPaging.pendingForMeNextCursor;
        }
      }
      return collected;
    };

    const allExpenses = await drain(
      "expenses",
      page1.data.expenses,
      page1.data.historyPaging.expensesNextCursor,
    );
    const allSettlements = await drain(
      "settlements",
      page1.data.settlements,
      page1.data.historyPaging.settlementsNextCursor,
    );
    const allPending = await drain(
      "pendingForMe",
      page1.data.pendingSettlementsForMe,
      page1.data.historyPaging.pendingForMeNextCursor,
    );

    // Exact sets, no duplicates, deterministic (ts DESC, id DESC) ordering.
    const expIds = allExpenses.map((e) => e.id as number);
    assert.equal(new Set(expIds).size, 5);
    assert.deepEqual(
      allExpenses.map((e) => e.id).sort((a, b) => a - b),
      (legacy.data.expenses as Array<{ id: number }>).map((e) => e.id).sort((a, b) => a - b),
    );
    for (let i = 1; i < allExpenses.length; i++) {
      const prev = allExpenses[i - 1];
      const curr = allExpenses[i];
      assert.ok(prev.createdAt > curr.createdAt || (prev.createdAt === curr.createdAt && prev.id > curr.id));
    }

    const stIds = allSettlements.map((s) => s.id as number);
    assert.equal(new Set(stIds).size, 8);
    assert.deepEqual(
      [...stIds].sort((a, b) => a - b),
      (legacy.data.settlements as Array<{ id: number }>).map((s) => s.id).sort((a, b) => a - b),
    );
    for (let i = 1; i < allSettlements.length; i++) {
      const prev = allSettlements[i - 1];
      const curr = allSettlements[i];
      assert.ok(prev.submittedAt > curr.submittedAt || (prev.submittedAt === curr.submittedAt && prev.id > curr.id));
    }

    const pendIds = allPending.map((s) => s.id as number);
    assert.equal(new Set(pendIds).size, 5);
    const expectedPendIds = (
      legacy.data.settlements as Array<{ id: number; status: string; toUserId: number }>
    )
      .filter((s) => s.status === "PENDING_CONFIRMATION" && s.toUserId === alice.userId)
      .map((s) => s.id)
      .sort((a, b) => a - b);
    assert.deepEqual([...pendIds].sort((a, b) => a - b), expectedPendIds);

    // Query validation errors (all 400).
    const firstExpCursor = page1.data.historyPaging.expensesNextCursor as string;
    const badQueries = [
      `/api/groups/${groupId}?history=legacy`,
      `/api/groups/${groupId}?history=`,
      `/api/groups/${groupId}?history=paged&history=paged`,
      `/api/groups/${groupId}?collection=expenses`,
      `/api/groups/${groupId}?history=paged&cursor=${encodeURIComponent(firstExpCursor)}&revision=${encodeURIComponent(rev)}`,
      `/api/groups/${groupId}?history=paged&collection=expenses&cursor=${encodeURIComponent(firstExpCursor)}`,
      `/api/groups/${groupId}?history=paged&collection=bogus`,
      `/api/groups/${groupId}?history=paged&limit=0`,
      `/api/groups/${groupId}?history=paged&limit=51`,
      `/api/groups/${groupId}?history=paged&limit=abc`,
      `/api/groups/${groupId}?history=paged&limit=-1`,
      `/api/groups/${groupId}?history=paged&limit=1.5`,
      `/api/groups/${groupId}?history=paged&collection=expenses&cursor=!!!bad!!!&revision=${encodeURIComponent(rev)}`,
      `/api/groups/${groupId}?history=paged&collection=expenses&cursor=${encodeURIComponent(Buffer.from("{}").toString("base64url"))}&revision=${encodeURIComponent(rev)}`,
      `/api/groups/${groupId}?history=paged&collection=expenses&cursor=${encodeURIComponent(firstExpCursor)}&revision=tampered`,
      `/api/groups/${groupId}?history=paged&collection=settlements&cursor=${encodeURIComponent(firstExpCursor)}&revision=${encodeURIComponent(rev)}`,
    ];
    for (const q of badQueries) {
      const r = await apiRawJson(ctx.baseUrl, q, { token: alice.token });
      assert.equal(r.status, 400, `Expected 400 for ${q}, got ${r.status}`);
    }

    // Wrong group cursor -> 400.
    const wrongGroup = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${otherGroupId}?history=paged&collection=expenses&cursor=${encodeURIComponent(firstExpCursor)}&revision=${encodeURIComponent(rev)}`,
      { token: alice.token },
    );
    assert.equal(wrongGroup.status, 400);

    // Wrong actor cursor -> 400.
    const wrongActor = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}?history=paged&collection=expenses&cursor=${encodeURIComponent(firstExpCursor)}&revision=${encodeURIComponent(rev)}`,
      { token: bob.token },
    );
    assert.equal(wrongActor.status, 400);

    // Cross-mode idempotent replay shares fingerprint (no duplicate writes).
    const expLegacy = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: alice.token,
      body: { title: "Cross mode", totalAmount: 30_000, splitMode: "EQUAL", clientMutationId: "cross-mode-mut-01" },
    });
    assert.equal(expLegacy.status, 201);
    const expPagedReplay = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}/expenses?history=paged`, {
      method: "POST",
      token: alice.token,
      body: { title: "Cross mode", totalAmount: 30_000, splitMode: "EQUAL", clientMutationId: "cross-mode-mut-01" },
    });
    assert.equal(expPagedReplay.status, 200);
    assert.equal(expPagedReplay.data.deduplicated, true);
    assert.equal(expPagedReplay.data.group.expenseCount, 6);

    // Stale revision after status change -> 409 HISTORY_REVISION_CHANGED with currentRevision.
    const beforeConfirmPage = await apiRawJson(ctx.baseUrl, `/api/groups/${groupId}?history=paged&limit=2`, {
      token: alice.token,
    });
    const staleRev = beforeConfirmPage.data.historyPaging.revision as string;
    const staleCursor = beforeConfirmPage.data.historyPaging.pendingForMeNextCursor as string;
    const pendingToConfirmId = beforeConfirmPage.data.pendingSettlementsForMe[0].id as number;
    const confirm = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/settlements/${pendingToConfirmId}/confirm?history=paged`,
      { method: "POST", token: alice.token },
    );
    assert.equal(confirm.status, 200);
    const afterConfirmRev = confirm.data.detail.historyPaging.revision as string;
    assert.notEqual(afterConfirmRev, staleRev);

    const staleRes = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}?history=paged&collection=pendingForMe&cursor=${encodeURIComponent(staleCursor)}&revision=${encodeURIComponent(staleRev)}&limit=2`,
      { token: alice.token },
    );
    assert.equal(staleRes.status, 409);
    assert.equal(staleRes.data.code, "HISTORY_REVISION_CHANGED");
    assert.equal(staleRes.data.currentRevision, afterConfirmRev);

    // POST rejects follow-up paging params with 400.
    const badPostParam = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}/expenses?history=paged&collection=expenses`,
      {
        method: "POST",
        token: alice.token,
        body: { title: "Bad", totalAmount: 10_000, splitMode: "EQUAL" },
      },
    );
    assert.equal(badPostParam.status, 400);

    // Removed membership -> 403 even with valid cursor structure.
    const carolCursor = encodeHistoryCursor({
      g: groupId,
      u: carol.userId,
      c: "expenses",
      r: afterConfirmRev,
      t: tieTs,
      id: 1,
    });
    ctx.db
      .prepare("DELETE FROM linked_group_members WHERE group_id = ? AND user_id = ?")
      .run(groupId, carol.userId);
    const removedRes = await apiRawJson(
      ctx.baseUrl,
      `/api/groups/${groupId}?history=paged&collection=expenses&cursor=${encodeURIComponent(carolCursor)}&revision=${encodeURIComponent(afterConfirmRev)}`,
      { token: carol.token },
    );
    assert.equal(removedRes.status, 403);
  } finally {
    await ctx.close();
  }
});

test("ADR-011: notification inbox cursor pagination covers 31-oldest-unread, 51-unread, timestamp ties, and no error_message leak", async () => {
  const ctx = await startTestServer();
  try {
    const userA = await registerUser(ctx.baseUrl, "adr011-a@student.edu.vn", "Alice");
    const insert = ctx.db.prepare(
      `INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, error_message, created_at, read_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );

    // Case 1: 31 notifications where only the oldest (row 1) is unread.
    const baseTs = Date.now() - 200_000;
    const insertedIds: number[] = [];
    for (let i = 1; i <= 31; i++) {
      const readAt = i === 1 ? null : baseTs + i * 1000 + 50;
      const res = insert.run(
        userA.userId,
        10,
        "PAYMENT_REMINDER",
        `Notice ${i}`,
        `Body ${i}`,
        "FAILED",
        "internal-fcm-secret-stack",
        baseTs + i * 1000,
        readAt,
      );
      insertedIds.push(Number(res.lastInsertRowid));
    }

    const page1 = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=30", { token: userA.token });
    assert.equal(page1.status, 200);
    assert.equal(page1.data.notifications.length, 30);
    assert.equal(page1.data.unreadCount, 1);
    assert.equal(typeof page1.data.nextCursor, "string");
    assert.equal(page1.data.notifications[0].id, insertedIds[30]);
    assert.equal(page1.data.notifications[29].id, insertedIds[1]);
    assert.ok(page1.data.notifications.every((n: Record<string, unknown>) => n.readAt !== null));
    assert.ok(page1.data.notifications.every((n: Record<string, unknown>) => !("error_message" in n) && !("errorMessage" in n)));

    const page2 = await apiJson(
      ctx.baseUrl,
      `/api/auth/me/notifications?limit=30&cursor=${encodeURIComponent(page1.data.nextCursor)}`,
      { token: userA.token },
    );
    assert.equal(page2.status, 200);
    assert.equal(page2.data.notifications.length, 1);
    assert.equal(page2.data.notifications[0].id, insertedIds[0]);
    assert.equal(page2.data.notifications[0].readAt, null);
    assert.equal(page2.data.unreadCount, 1);
    assert.equal(page2.data.nextCursor, null);
    assert.equal(page2.data.notifications[0].error_message, undefined);
    assert.equal(page2.data.notifications[0].errorMessage, undefined);

    // Reading only row 1 marks row 1 read and drops unreadCount to 0.
    const markOldest = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: userA.token,
      body: { notificationIds: [insertedIds[0]] },
    });
    assert.equal(markOldest.status, 200);
    assert.equal(markOldest.data.updatedCount, 1);
    assert.equal(markOldest.data.unreadCount, 0);

    // Case 2: 51 unread across pages with limit=30 and limit=50.
    const user51 = await registerUser(ctx.baseUrl, "adr011-51@student.edu.vn", "Bob51");
    const ids51: number[] = [];
    for (let i = 1; i <= 51; i++) {
      const r = insert.run(
        user51.userId,
        11,
        "EXPENSE_ADDED",
        `Unread ${i}`,
        `Body ${i}`,
        "SENT",
        "secret-err",
        baseTs + i * 1000,
        null,
      );
      ids51.push(Number(r.lastInsertRowid));
    }

    const p51_1 = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=30", { token: user51.token });
    assert.equal(p51_1.status, 200);
    assert.equal(p51_1.data.notifications.length, 30);
    assert.equal(p51_1.data.unreadCount, 51);
    assert.equal(typeof p51_1.data.nextCursor, "string");

    const p51_2 = await apiJson(
      ctx.baseUrl,
      `/api/auth/me/notifications?limit=30&cursor=${encodeURIComponent(p51_1.data.nextCursor)}`,
      { token: user51.token },
    );
    assert.equal(p51_2.status, 200);
    assert.equal(p51_2.data.notifications.length, 21);
    assert.equal(p51_2.data.unreadCount, 51);
    assert.equal(p51_2.data.nextCursor, null);
    const seen51 = [
      ...p51_1.data.notifications.map((n: { id: number }) => n.id),
      ...p51_2.data.notifications.map((n: { id: number }) => n.id),
    ];
    assert.deepEqual(seen51, [...ids51].reverse());

    // Limit=50 returns 50 then 1.
    const lim50_1 = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=50", { token: user51.token });
    assert.equal(lim50_1.status, 200);
    assert.equal(lim50_1.data.notifications.length, 50);
    assert.equal(lim50_1.data.unreadCount, 51);
    assert.equal(typeof lim50_1.data.nextCursor, "string");
    const lim50_2 = await apiJson(
      ctx.baseUrl,
      `/api/auth/me/notifications?limit=50&cursor=${encodeURIComponent(lim50_1.data.nextCursor)}`,
      { token: user51.token },
    );
    assert.equal(lim50_2.status, 200);
    assert.equal(lim50_2.data.notifications.length, 1);
    assert.equal(lim50_2.data.notifications[0].id, ids51[0]);
    assert.equal(lim50_2.data.unreadCount, 51);
    assert.equal(lim50_2.data.nextCursor, null);

    // Case 3: Timestamp ties (32 rows with identical created_at = 1000).
    const userTie = await registerUser(ctx.baseUrl, "adr011-tie@student.edu.vn", "TieUser");
    const tieIds: number[] = [];
    for (let i = 1; i <= 32; i++) {
      const r = insert.run(
        userTie.userId,
        12,
        "EXPENSE_ADDED",
        `Tie ${i}`,
        `Body ${i}`,
        "SENT",
        "",
        1000,
        null,
      );
      tieIds.push(Number(r.lastInsertRowid));
    }

    const tie1 = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=30", { token: userTie.token });
    assert.equal(tie1.status, 200);
    assert.equal(tie1.data.notifications.length, 30);
    assert.equal(typeof tie1.data.nextCursor, "string");

    const tie2 = await apiJson(
      ctx.baseUrl,
      `/api/auth/me/notifications?limit=30&cursor=${encodeURIComponent(tie1.data.nextCursor)}`,
      { token: userTie.token },
    );
    assert.equal(tie2.status, 200);
    assert.equal(tie2.data.notifications.length, 2);
    assert.equal(tie2.data.nextCursor, null);
    const allTieIds = [
      ...tie1.data.notifications.map((n: { id: number }) => n.id),
      ...tie2.data.notifications.map((n: { id: number }) => n.id),
    ];
    assert.deepEqual(allTieIds, [...tieIds].reverse());
    assert.equal(new Set(allTieIds).size, 32);
  } finally {
    await ctx.close();
  }
});

test("ADR-011: two-owner cursor isolation, invalid cursors return 400 safely, pruned 90-day rows, and empty vs omitted notificationIds", async () => {
  const ctx = await startTestServer();
  try {
    const ownerA = await registerUser(ctx.baseUrl, "adr011-own-a@student.edu.vn", "Owner A");
    const ownerB = await registerUser(ctx.baseUrl, "adr011-own-b@student.edu.vn", "Owner B");

    const insert = ctx.db.prepare(
      `INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, error_message, created_at, read_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );

    const now = Date.now();
    const ninetyOneDaysAgo = now - 91 * 24 * 60 * 60 * 1000;
    // Row 1 for Owner A is older than 90 days and unread; rows 2..31 are recent and read.
    const prunedRowId = Number(
      insert.run(ownerA.userId, 999, "PAYMENT_REMINDER", "Ancient A", "Old unread", "SENT", "secret", ninetyOneDaysAgo, null)
        .lastInsertRowid,
    );
    for (let i = 2; i <= 31; i++) {
      insert.run(ownerA.userId, 1, "EXPENSE_ADDED", `A-${i}`, `Body A-${i}`, "SENT", "secret", now - (40 - i) * 1000, now);
    }
    // Owner B has 2 unread notifications (1 very old, 1 recent).
    const bOldId = Number(
      insert.run(ownerB.userId, 2, "PAYMENT_REMINDER", "B-old", "Body B-old", "SENT", "secret", now - 500_000, null)
        .lastInsertRowid,
    );
    const bNewId = Number(
      insert.run(ownerB.userId, 2, "PAYMENT_REMINDER", "B-new", "Body B-new", "SENT", "secret", now + 500_000, null)
        .lastInsertRowid,
    );

    // Owner A fetches page 1 -> gets cursor pointing at A-2.
    const aPage1 = await apiJson(ctx.baseUrl, "/api/auth/me/notifications?limit=30", { token: ownerA.token });
    assert.equal(aPage1.status, 200);
    assert.equal(aPage1.data.notifications.length, 30);
    assert.equal(aPage1.data.unreadCount, 1);
    assert.equal(typeof aPage1.data.nextCursor, "string");

    // Two-owner isolation: Owner B replays Owner A's cursor -> sees ONLY Owner B's rows older than that boundary (B-old), never A's rows.
    const bReplay = await apiJson(
      ctx.baseUrl,
      `/api/auth/me/notifications?limit=30&cursor=${encodeURIComponent(aPage1.data.nextCursor)}`,
      { token: ownerB.token },
    );
    assert.equal(bReplay.status, 200);
    assert.equal(bReplay.data.unreadCount, 2);
    assert.deepEqual(
      bReplay.data.notifications.map((n: { id: number }) => n.id),
      [bOldId],
    );
    assert.ok(bReplay.data.notifications.every((n: { title: string }) => !n.title.startsWith("A-") && n.title !== "Ancient A"));
    assert.notEqual(bReplay.data.notifications[0].id, bNewId);

    // Invalid / malformed / truncated / wrong-version / non-canonical / extra-key / duplicate cursors -> HTTP 400 with safe error.
    const wrongVersion = Buffer.from(JSON.stringify({ v: 2, createdAt: now, id: 10 }), "utf8").toString("base64url");
    const negativeTs = Buffer.from(JSON.stringify({ v: 1, createdAt: -1, id: 10 }), "utf8").toString("base64url");
    const zeroId = Buffer.from(JSON.stringify({ v: 1, createdAt: now, id: 0 }), "utf8").toString("base64url");
    const extraKey = Buffer.from(JSON.stringify({ v: 1, createdAt: now, id: 10, userId: ownerA.userId }), "utf8").toString("base64url");
    const truncated = (aPage1.data.nextCursor as string).slice(0, -3);
    const badCursors = [
      "",
      "not-valid-json",
      "!!!bad-base64!!!",
      truncated,
      wrongVersion,
      negativeTs,
      zeroId,
      extraKey,
    ];
    for (const bad of badCursors) {
      const res = await apiJson(
        ctx.baseUrl,
        `/api/auth/me/notifications?limit=30&cursor=${encodeURIComponent(bad)}`,
        { token: ownerA.token },
      );
      assert.equal(res.status, 400, `Expected 400 for cursor ${JSON.stringify(bad)}, got ${res.status}`);
      assert.equal(typeof res.data.error, "string");
      assert.ok(!/SQL|SyntaxError|JSON|stack|push_notifications|Buffer/i.test(res.data.error));
      assert.equal(res.data.notifications, undefined);
    }
    // Duplicate cursor query parameter (?cursor=a&cursor=b) -> 400.
    const dupCursor = await apiJson(
      ctx.baseUrl,
      `/api/auth/me/notifications?limit=30&cursor=${encodeURIComponent(aPage1.data.nextCursor)}&cursor=${encodeURIComponent(aPage1.data.nextCursor)}`,
      { token: ownerA.token },
    );
    assert.equal(dupCursor.status, 400);

    // Pruned 90-day row between page 1 and page 2.
    const ninetyDaysCutoff = now - 90 * 24 * 60 * 60 * 1000;
    ctx.db.prepare("DELETE FROM push_notifications WHERE created_at < ?").run(ninetyDaysCutoff);
    const aPage2AfterPrune = await apiJson(
      ctx.baseUrl,
      `/api/auth/me/notifications?limit=30&cursor=${encodeURIComponent(aPage1.data.nextCursor)}`,
      { token: ownerA.token },
    );
    assert.equal(aPage2AfterPrune.status, 200);
    assert.deepEqual(aPage2AfterPrune.data.notifications, []);
    assert.equal(aPage2AfterPrune.data.nextCursor, null);
    assert.equal(aPage2AfterPrune.data.unreadCount, 0);

    // Marking the now-pruned ID read updates 0 rows cleanly without error.
    const markPruned = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: ownerA.token,
      body: { notificationIds: [prunedRowId] },
    });
    assert.equal(markPruned.status, 200);
    assert.equal(markPruned.data.updatedCount, 0);
    assert.equal(markPruned.data.unreadCount, 0);

    // Empty notificationIds: [] performs no write and returns real unreadCount; omitted marks all.
    const emptyReadB = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: ownerB.token,
      body: { notificationIds: [] },
    });
    assert.equal(emptyReadB.status, 200);
    assert.equal(emptyReadB.data.updatedCount, 0);
    assert.equal(emptyReadB.data.unreadCount, 2);

    const markAllB = await apiJson(ctx.baseUrl, "/api/auth/me/notifications/read", {
      method: "POST",
      token: ownerB.token,
      body: {},
    });
    assert.equal(markAllB.status, 200);
    assert.equal(markAllB.data.updatedCount, 2);
    assert.equal(markAllB.data.unreadCount, 0);
  } finally {
    await ctx.close();
  }
});
