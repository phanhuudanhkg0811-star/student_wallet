import test from "node:test";
import assert from "node:assert/strict";
import type { AddressInfo } from "node:net";
import { openDatabase } from "../src/db.js";
import { readConfig } from "../src/config.js";
import { createApp } from "../src/app.js";

interface SentPushRecord {
  tokens: string[];
  title: string;
  body: string;
  data: Record<string, string>;
}

async function apiJson(
  baseUrl: string,
  path: string,
  options: { method?: string; token?: string; body?: unknown } = {},
) {
  const res = await fetch(`${baseUrl}${path}`, {
    method: options.method || "GET",
    headers: {
      "Content-Type": "application/json",
      ...(options.token ? { Authorization: `Bearer ${options.token}` } : {}),
    },
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  });
  const data = (await res.json()) as Record<string, any>;
  return { status: res.status, data };
}

test("end-to-end linked group flow: Google OIDC, FCM remote push, VietQR profile, invite join, split & 2-way proof", async () => {
  const db = openDatabase(":memory:");
  const config = readConfig({
    dbPath: ":memory:",
    jwtSecret: "test-jwt-secret-key-at-least-32-chars!",
    googleWebClientIds: ["test-web-client-id.apps.googleusercontent.com"],
    smtpUser: "",
    smtpPass: "",
  });

  const sentPushes: SentPushRecord[] = [];
  const app = createApp(db, config, {
    googleVerifier: async (idToken) => {
      if (idToken === "valid-google-oidc-token-an-1234567890") {
        return {
          sub: "google-sub-an-001",
          email: "an.google@gmail.com",
          displayName: "Nguyen Van An",
          avatarUrl: "https://example.com/an.png",
        };
      }
      throw new Error("Invalid Google ID Token");
    },
    pushSender: {
      async sendEachForMulticast(params) {
        sentPushes.push(params);
        return { successCount: params.tokens.length, invalidTokens: [], errorSummary: "" };
      },
    },
  });

  const server = app.listen(0);
  const { port } = server.address() as AddressInfo;
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // 1. Auth config discovery exposes Google OIDC Web Client ID & FCM capability
    const cfgRes = await apiJson(baseUrl, "/api/auth/config");
    assert.equal(cfgRes.status, 200);
    assert.equal(cfgRes.data.googleOidcEnabled, true);
    assert.equal(cfgRes.data.googleWebClientId, "test-web-client-id.apps.googleusercontent.com");
    assert.equal(cfgRes.data.fcmEnabled, true);

    // 2. Invalid Google OIDC token rejected with 401
    const badOidc = await apiJson(baseUrl, "/api/auth/google", {
      method: "POST",
      body: { idToken: "invalid-google-oidc-token-0000000000" },
    });
    assert.equal(badOidc.status, 401);

    // 3. User A (An) signs in via Google OpenID Connect (OIDC)
    const anAuth = await apiJson(baseUrl, "/api/auth/google", {
      method: "POST",
      body: { idToken: "valid-google-oidc-token-an-1234567890" },
    });
    assert.equal(anAuth.status, 200);
    assert.equal(anAuth.data.user.authProvider, "google");
    assert.equal(anAuth.data.user.email, "an.google@gmail.com");
    const anToken = anAuth.data.token as string;
    const anId = anAuth.data.user.id as number;

    // 4. An updates full personal profile & VietQR bank profile + registers FCM push token
    const profileUpdate = await apiJson(baseUrl, "/api/auth/me/profile", {
      method: "PUT",
      token: anToken,
      body: {
        displayName: "Nguyen Van An",
        phoneNumber: "0912345678",
        schoolName: "HCMUS - CNTT",
        studentId: "24120224",
        bio: "Sinh vien nam 2",
        bankBin: "970436",
        bankName: "Vietcombank",
        accountNumber: "1029384756",
        accountName: "NGUYEN VAN AN",
      },
    });
    assert.equal(profileUpdate.status, 200);
    assert.equal(profileUpdate.data.user.bankProfile.bankBin, "970436");
    assert.equal(profileUpdate.data.user.personalProfile.schoolName, "HCMUS - CNTT");
    assert.equal(profileUpdate.data.user.personalProfile.studentId, "24120224");

    const anPushReg = await apiJson(baseUrl, "/api/auth/me/push-token", {
      method: "POST",
      token: anToken,
      body: { fcmToken: "fcm-token-device-an-1111111111", deviceLabel: "Pixel 8" },
    });
    assert.equal(anPushReg.status, 200);

    // 4b. Verify push status & test-push endpoint + SSE live stream delivery
    const sseController = new AbortController();
    const sseRes = await fetch(`${baseUrl}/api/auth/push/stream`, {
      headers: { Authorization: `Bearer ${anToken}` },
      signal: sseController.signal,
    });
    assert.equal(sseRes.status, 200);
    const reader = sseRes.body!.getReader();
    const decoder = new TextDecoder();
    const firstChunk = await reader.read();
    assert.match(decoder.decode(firstChunk.value), /event: connected/);

    const statusRes = await apiJson(baseUrl, "/api/auth/me/push-status", { token: anToken });
    assert.equal(statusRes.status, 200);
    assert.equal(statusRes.data.fcmConfigured, true);
    assert.equal(statusRes.data.registeredFcmDevices, 1);
    assert.equal(statusRes.data.liveStreamsConnected, 1);

    const testPushRes = await apiJson(baseUrl, "/api/auth/me/test-push", {
      method: "POST",
      token: anToken,
    });
    assert.equal(testPushRes.status, 200);
    assert.equal(testPushRes.data.ok, true);
    assert.equal(testPushRes.data.pushNotice.deliveredTokens, 1);
    assert.equal(testPushRes.data.pushNotice.deliveredLiveStreams, 1);
    const pushChunk = await reader.read();
    const pushChunkText = decoder.decode(pushChunk.value);
    assert.match(pushChunkText, /TEST_PUSH/);
    // Because FCM already delivered to An, SSE sets skipSystemBanner="true" to guarantee 0 duplicate banners!
    assert.match(pushChunkText, /"skipSystemBanner":"true"/);
    sseController.abort();
    sentPushes.length = 0;

    // 5. User B (Binh) registers with email/password fallback & registers FCM push token
    const binhReg = await apiJson(baseUrl, "/api/auth/register", {
      method: "POST",
      body: {
        email: "binh@student.edu.vn",
        password: "password123",
        displayName: "Tran Thi Binh",
      },
    });
    assert.equal(binhReg.status, 201);
    const binhToken = binhReg.data.token as string;

    const binhPushReg = await apiJson(baseUrl, "/api/auth/me/push-token", {
      method: "POST",
      token: binhToken,
      body: { fcmToken: "fcm-token-device-binh-2222222222", deviceLabel: "OPPO Reno" },
    });
    assert.equal(binhPushReg.status, 200);

    // 6. An creates a linked group -> gets SW-XXXXXX invite code
    const createGroup = await apiJson(baseUrl, "/api/groups", {
      method: "POST",
      token: anToken,
      body: { name: "Phong Tro 302", groupType: "ROOMMATE" },
    });
    assert.equal(createGroup.status, 201);
    const groupId = createGroup.data.group.id as number;
    const inviteQr = createGroup.data.group.inviteQrPayload as string;
    assert.match(createGroup.data.group.inviteCode, /^SW-[A-Z0-9]{6}$/);

    // 7. Binh joins via scanned QR URI -> triggers Remote Push to An
    const joinRes = await apiJson(baseUrl, "/api/groups/join", {
      method: "POST",
      token: binhToken,
      body: { inviteCode: inviteQr },
    });
    assert.equal(joinRes.status, 200);
    assert.equal(joinRes.data.members.length, 2);
    assert.equal(sentPushes.length, 1);
    assert.deepEqual(sentPushes[0].tokens, ["fcm-token-device-an-1111111111"]);
    assert.equal(sentPushes[0].data.eventType, "MEMBER_JOINED");

    // 8. An adds a 200,000 VND shared expense -> triggers Remote Push to Binh
    const expenseRes = await apiJson(baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: anToken,
      body: { title: "Tien dien thang 12", totalAmount: 200000, splitMode: "EQUAL" },
    });
    assert.equal(expenseRes.status, 201);
    assert.equal(expenseRes.data.suggestedTransfers.length, 1);
    assert.equal(expenseRes.data.suggestedTransfers[0].amount, 100000);
    assert.equal(expenseRes.data.suggestedTransfers[0].recipientBankProfile.bankBin, "970436");
    assert.equal(sentPushes.length, 2);
    assert.deepEqual(sentPushes[1].tokens, ["fcm-token-device-binh-2222222222"]);
    assert.equal(sentPushes[1].data.eventType, "EXPENSE_ADDED");

    // 8b. An sends a 1-tap Payment Reminder push to debtor Binh
    const binhUserId = expenseRes.data.suggestedTransfers[0].fromUserId as number;
    const remindRes = await apiJson(baseUrl, `/api/groups/${groupId}/remind`, {
      method: "POST",
      token: anToken,
      body: { toUserId: binhUserId, amount: 100000 },
    });
    assert.equal(remindRes.status, 200);
    assert.equal(remindRes.data.ok, true);
    assert.equal(sentPushes.length, 3);
    assert.deepEqual(sentPushes[2].tokens, ["fcm-token-device-binh-2222222222"]);
    assert.equal(sentPushes[2].data.eventType, "PAYMENT_REMINDER");

    // 9. Binh submits settlement with receipt photo -> triggers Remote Push to An (NO Gmail!)
    const submitSt = await apiJson(baseUrl, `/api/groups/${groupId}/settlements`, {
      method: "POST",
      token: binhToken,
      body: {
        toUserId: anId,
        amount: 100000,
        transactionRef: "FT251220999",
        proofImageBase64: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB",
      },
    });
    assert.equal(submitSt.status, 201);
    assert.equal(submitSt.data.pushNotice.status, "SENT");
    assert.equal(submitSt.data.emailNotice, undefined);
    assert.equal(sentPushes.length, 4);
    assert.deepEqual(sentPushes[3].tokens, ["fcm-token-device-an-1111111111"]);
    assert.equal(sentPushes[3].data.eventType, "SETTLEMENT_SUBMITTED");
    const settlementId = submitSt.data.settlementId as number;

    // 10. Binh cannot self-confirm (403)
    const forbiddenConfirm = await apiJson(
      baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId}/confirm`,
      { method: "POST", token: binhToken },
    );
    assert.equal(forbiddenConfirm.status, 403);

    // 11. An inspects proof & confirms -> seals hash, clears debt, pushes back to Binh
    const proofRes = await apiJson(
      baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId}/proof`,
      { token: anToken },
    );
    assert.equal(proofRes.status, 200);
    assert.equal(proofRes.data.proofImageBase64, "iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB");

    const confirmRes = await apiJson(
      baseUrl,
      `/api/groups/${groupId}/settlements/${settlementId}/confirm`,
      { method: "POST", token: anToken },
    );
    assert.equal(confirmRes.status, 200);
    assert.equal(confirmRes.data.status, "CONFIRMED");
    assert.equal(confirmRes.data.pushNotice.status, "SENT");
    assert.equal(confirmRes.data.detail.suggestedTransfers.length, 0);
    assert.equal(sentPushes.length, 5);
    assert.deepEqual(sentPushes[4].tokens, ["fcm-token-device-binh-2222222222"]);
    assert.equal(sentPushes[4].data.eventType, "SETTLEMENT_CONFIRMED");

    // 12. Logout unregisters device push token
    const unregRes = await apiJson(baseUrl, "/api/auth/me/push-token", {
      method: "DELETE",
      token: binhToken,
      body: { fcmToken: "fcm-token-device-binh-2222222222" },
    });
    assert.equal(unregRes.status, 200);

    // 13. Offline/unlinked optional Gmail receipt endpoint requires authentication
    const unauthOfflineMail = await apiJson(baseUrl, "/api/notifications/settlement-email", {
      method: "POST",
      body: {
        recipientEmail: "friend@gmail.com",
        groupName: "Nhom An Trua Offline",
        fromName: "Toi",
        toName: "Minh",
        amount: 55000,
        note: "Tra tien com trua",
      },
    });
    assert.equal(unauthOfflineMail.status, 401);

    const strangerMail = await apiJson(baseUrl, "/api/notifications/settlement-email", {
      method: "POST",
      token: anToken,
      body: {
        recipientEmail: "stranger@gmail.com",
        groupName: "Nhom An Trua Offline",
        fromName: "Toi",
        toName: "Minh",
        amount: 55000,
        note: "Tra tien com trua",
      },
    });
    assert.equal(strangerMail.status, 403);

    const offlineMail = await apiJson(baseUrl, "/api/notifications/settlement-email", {
      method: "POST",
      token: anToken,
      body: {
        recipientEmail: "binh@student.edu.vn",
        groupName: "Nhom An Trua Offline",
        fromName: "Toi",
        toName: "Minh",
        amount: 55000,
        note: "Tra tien com trua",
      },
    });
    assert.equal(offlineMail.status, 200);
    assert.equal(offlineMail.data.emailNotice.status, "LOGGED_ONLY");

    // 14. Hybrid group: add an Offline (Guest) member "Chi" into the SAME group with An & Binh
    const addGuest = await apiJson(baseUrl, `/api/groups/${groupId}/guests`, {
      method: "POST",
      token: anToken,
      body: {
        displayName: "Le Thi Chi (Offline)",
        contactEmail: "chi.offline@gmail.com",
      },
    });
    assert.equal(addGuest.status, 201);
    assert.equal(addGuest.data.members.length, 3);
    const guestChi = addGuest.data.members.find((m: any) => m.isGuest === true);
    assert.ok(guestChi);
    assert.equal(guestChi.contactEmail, "chi.offline@gmail.com");

    // 15. An adds 300,000 VND split equally among An (Online), Binh (Online), and Chi (Offline)
    const hybridExpense = await apiJson(baseUrl, `/api/groups/${groupId}/expenses`, {
      method: "POST",
      token: anToken,
      body: { title: "Lau bo 3 nguoi", totalAmount: 300000, splitMode: "EQUAL" },
    });
    assert.equal(hybridExpense.status, 201);
    const chiTransfer = hybridExpense.data.suggestedTransfers.find(
      (t: any) => t.fromUserId === guestChi.userId,
    );
    assert.ok(chiTransfer);
    assert.equal(chiTransfer.fromIsGuest, true);
    assert.equal(chiTransfer.toIsGuest, false);
    assert.equal(chiTransfer.guestContactEmail, "chi.offline@gmail.com");
    assert.equal(chiTransfer.amount, 100000);
    assert.equal(chiTransfer.recipientBankProfile.bankBin, "970436");

    // 16. An shows VietQR to Chi on-the-spot, Chi pays, An confirms immediately + sends optional Gmail receipt
    const offlineConfirm = await apiJson(
      baseUrl,
      `/api/groups/${groupId}/settlements/offline-confirm`,
      {
        method: "POST",
        token: anToken,
        body: {
          fromUserId: guestChi.userId,
          toUserId: anId,
          amount: 100000,
          note: "Chi da quet VietQR chuyen tai cho",
          notifyEmail: "chi.offline@gmail.com",
        },
      },
    );
    assert.equal(offlineConfirm.status, 201);
    assert.equal(offlineConfirm.data.status, "CONFIRMED");
    assert.equal(offlineConfirm.data.emailNotice.recipient, "chi.offline@gmail.com");
    // Chi's debt is cleared immediately, only Binh's 100,000 transfer remains
    assert.equal(offlineConfirm.data.detail.suggestedTransfers.length, 1);
    assert.equal(offlineConfirm.data.detail.suggestedTransfers[0].fromIsGuest, false);
  } finally {
    server.close();
    db.close();
  }
});
