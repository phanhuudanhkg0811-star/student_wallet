import crypto from "node:crypto";
import express from "express";
import cors from "cors";
import type { ServerConfig } from "./config.js";
import type { WalletDb } from "./db.js";
import { EmailService } from "./emailService.js";
import { GoogleOidcService, type GoogleTokenVerifier } from "./googleOidc.js";
import { PushService, type PushSender } from "./pushService.js";
import { createAuthRouter } from "./routes/authRoutes.js";
import { createGroupRouter } from "./routes/groupRoutes.js";
import { renderDemoPageHtml } from "./demoPage.js";

export interface CreateAppOptions {
  googleVerifier?: GoogleTokenVerifier;
  pushSender?: PushSender;
  enableRequestLogging?: boolean;
}

const SAFE_REQUEST_ID = /^[A-Za-z0-9._-]{1,64}$/;

export function createApp(
  db: WalletDb,
  config: ServerConfig,
  options: CreateAppOptions = {},
): express.Express {
  const app = express();
  app.set("trust proxy", config.trustProxy);
  const logRequests = options.enableRequestLogging ?? process.env.NODE_ENV !== "test";
  app.use((req, res, next) => {
    const incoming = req.header("X-Request-Id")?.trim();
    const requestId = incoming && SAFE_REQUEST_ID.test(incoming) ? incoming : crypto.randomUUID();
    res.setHeader("X-Request-Id", requestId);
    res.locals.requestId = requestId;
    const startedAt = Date.now();
    if (logRequests) {
      res.on("finish", () => {
        console.log(
          JSON.stringify({
            level: "info",
            requestId,
            method: req.method,
            path: req.path,
            status: res.statusCode,
            durationMs: Date.now() - startedAt,
          }),
        );
      });
    }
    next();
  });
  const emailService = new EmailService(config, db);
  const googleOidc = new GoogleOidcService(config, options.googleVerifier);
  const pushService = new PushService(config, db, options.pushSender);

  app.use((_req, res, next) => {
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("X-Frame-Options", "DENY");
    res.setHeader("Referrer-Policy", "no-referrer");
    res.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
    next();
  });

  app.use(
    cors({
      origin(origin, callback) {
        if (!origin) return callback(null, true);
        if (config.corsAllowedOrigins.includes(origin)) return callback(null, true);
        return callback(null, false);
      },
    }),
  );
  app.use(express.json({ limit: "6mb" }));

  const htmlCsp =
    "default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'";

  app.get("/", (_req, res) => {
    res.setHeader("Content-Security-Policy", htmlCsp);
    const demoLinkHtml = config.enableDemoPage
      ? `<p><a href="/demo" style="display:inline-block;margin-top:6px;padding:8px 14px;background:#00654c;color:#fff;text-decoration:none;border-radius:8px;font-weight:600;">Mở trang Giả lập Người B (/demo) để test FCM 2 chiều →</a></p>`
      : "";
    res.type("html").send(`<!doctype html>
<html lang="vi">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Student Wallet Sync Server</title>
  <style>
    body { font-family: system-ui, sans-serif; max-width: 780px; margin: 32px auto; padding: 0 16px; color: #142820; background: #f5faf6; }
    .card { background: #fff; border: 1px solid #dbe7df; border-radius: 14px; padding: 20px; margin-bottom: 16px; }
    h1 { color: #00654c; margin-top: 0; }
    code { background: #edf4ee; padding: 2px 6px; border-radius: 6px; font-size: 0.92em; }
    .badge { display: inline-block; padding: 4px 10px; border-radius: 99px; font-size: 12px; font-weight: 700; background: #d6f5e5; color: #00654c; }
    ul { line-height: 1.75; }
  </style>
</head>
<body>
  <div class="card">
    <span class="badge">ONLINE</span>
    <h1>Student Wallet — Linked Groups &amp; Settlement Server</h1>
    <p>Server đồng bộ nhóm liên kết, đăng nhập Google OpenID Connect (OIDC), hồ sơ ngân hàng VietQR, xác nhận tất toán 2 chiều (SHA-256 Audit Proof), Remote Push FCM và biên nhận Gmail tùy chọn cho tất toán offline.</p>
    <p>Google OpenID Connect: <code>${googleOidc.isConfigured ? "Active" : "Set GOOGLE_WEB_CLIENT_ID in .env"}</code></p>
    <p>FCM Remote Push: <code>${pushService.isFcmConfigured ? "Active" : "Log-only mode (set FIREBASE_SERVICE_ACCOUNT_PATH or FIREBASE_SERVICE_ACCOUNT_JSON in .env)"}</code></p>
    <p>Offline Gmail SMTP: <code>${emailService.isSmtpConfigured ? "Active" : "Log-only mode (optional, for unlinked offline settlements)"}</code></p>
    ${demoLinkHtml}
  </div>
  <div class="card">
    <h2>API Endpoints</h2>
    <ul>
      <li><code>GET /health</code> &amp; <code>GET /api/auth/config</code> — Kiểm tra trạng thái server &amp; cấu hình Google OIDC / FCM</li>
      <li><code>POST /api/auth/google</code> — Đăng nhập bằng Google OpenID Connect ID Token</li>
      <li><code>POST /api/auth/register</code> &amp; <code>POST /api/auth/login</code> — Đăng ký / Đăng nhập Email (dự phòng)</li>
      <li><code>GET /api/auth/me</code> &amp; <code>PUT /api/auth/me/bank-profile</code> — Cập nhật Ngân hàng / STK VietQR</li>
      <li><code>POST /api/auth/me/push-token</code> &amp; <code>DELETE /api/auth/me/push-token</code> — Đăng ký / gỡ FCM Remote Push token</li>
      <li><code>GET /api/auth/push/stream</code> — Kênh đẩy trực tiếp (SSE) thời gian thực cho máy đã đăng nhập</li>
      <li><code>GET /api/auth/me/push-status</code> &amp; <code>POST /api/auth/me/test-push</code> — Kiểm tra trạng thái &amp; bắn thử Remote Push</li>
      <li><code>GET /api/groups</code> &amp; <code>POST /api/groups</code> — Danh sách &amp; tạo nhóm liên kết (sinh mã mời <code>SW-XXXXXX</code> + QR)</li>
      <li><code>POST /api/groups/join</code> — Liên kết tài khoản vào nhóm bằng mã mời / QR</li>
      <li><code>POST /api/groups/:groupId/guests</code> — Thêm thành viên Offline (Khách không dùng app) vào chung nhóm</li>
      <li><code>GET /api/groups/:groupId</code> — Chi tiết nhóm (hỗ trợ cả thành viên Online &amp; Offline), Min-Cash Flow kèm VietQR &amp; lịch sử kiểm chứng</li>
      <li><code>POST /api/groups/:groupId/expenses</code> — Ghi khoản chi chia chung (+ Remote Push tới thành viên Online)</li>
      <li><code>POST /api/groups/:groupId/remind</code> — Gửi thông báo nhắc thanh toán VietQR tới thành viên Online đang nợ</li>
      <li><code>POST /api/groups/:groupId/settlements</code> — Báo đã chuyển tiền 2 chiều giữa 2 thành viên Online (+ Remote Push)</li>
      <li><code>POST /api/groups/:groupId/settlements/offline-confirm</code> — Xác nhận tất toán tại chỗ cho thành viên Offline (+ gửi Gmail biên nhận tùy chọn &amp; Remote Push tới thành viên Online)</li>
      <li><code>POST /api/groups/:groupId/settlements/:settlementId/confirm</code> — Người nhận xác nhận &amp; niêm phong SHA-256 (+ Remote Push)</li>
      <li><code>POST /api/groups/:groupId/settlements/:settlementId/reject</code> — Từ chối xác nhận nếu chưa nhận được tiền (+ Remote Push)</li>
      <li><code>GET /api/groups/:groupId/settlements/:settlementId/proof</code> — Xem ảnh biên lai &amp; mã kiểm chứng</li>
      <li><code>POST /api/notifications/settlement-email</code> — Gửi biên nhận Gmail tùy chọn riêng cho tất toán tại chỗ (Offline)</li>
    </ul>
  </div>
</body>
</html>`);
  });

  app.get("/demo", (_req, res) => {
    if (!config.enableDemoPage) {
      res.status(404).json({ error: "Demo page is disabled." });
      return;
    }
    res.setHeader("Content-Security-Policy", htmlCsp);
    res.type("html").send(
      renderDemoPageHtml({
        fcmConfigured: pushService.isFcmConfigured,
        googleOidcConfigured: googleOidc.isConfigured,
      }),
    );
  });

  app.get("/health", (_req, res) => {
    res.json({
      status: "ok",
      service: "student-wallet-server",
      googleOidcConfigured: googleOidc.isConfigured,
      fcmConfigured: pushService.isFcmConfigured,
      smtpConfigured: emailService.isSmtpConfigured,
      timestamp: Date.now(),
    });
  });

  app.locals.shutdown = () => {
    pushService.closeAllStreams();
  };

  app.use("/api/auth", createAuthRouter(db, config, googleOidc, pushService));
  app.use("/api", createGroupRouter(db, config, emailService, pushService));

  app.use(
    (
      err: unknown,
      _req: express.Request,
      res: express.Response,
      _next: express.NextFunction,
    ) => {
      const errObj =
        typeof err === "object" && err !== null
          ? (err as { type?: unknown; status?: unknown })
          : undefined;
      if (
        errObj?.type === "entity.parse.failed" ||
        (err instanceof SyntaxError && errObj?.status === 400 && "body" in err)
      ) {
        res.status(400).json({ error: "Dữ liệu JSON gửi lên không hợp lệ." });
        return;
      }
      if (errObj?.type === "entity.too.large" || errObj?.status === 413) {
        res.status(413).json({ error: "Dữ liệu gửi lên vượt quá giới hạn cho phép." });
        return;
      }
      const requestId = typeof res.locals.requestId === "string" ? res.locals.requestId : undefined;
      console.error("[server error]", { requestId, err });
      res.status(500).json({ error: "Lỗi hệ thống nội bộ trên server.", requestId });
    },
  );

  return app;
}
