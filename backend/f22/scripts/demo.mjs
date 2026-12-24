// Runs the Worker locally with throwaway secrets and an empty database, then plays the F22 flow.
import { spawn, spawnSync } from "node:child_process";
import { createHmac, randomBytes, randomUUID } from "node:crypto";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("..", import.meta.url));
const wrangler = join(root, "node_modules", "wrangler", "bin", "wrangler.js");
const state = mkdtempSync(join(root, "node_modules", ".f22-demo-"));
const port = 8799;
const base = `http://127.0.0.1:${port}`;
const token = randomBytes(24).toString("hex");
const secret = randomBytes(24).toString("hex");
const code = `SW${randomBytes(4).toString("hex").toUpperCase()}`;
const requestId = randomUUID();
const bankBin = "970436";
const fixture = JSON.parse(readFileSync(join(root, "tests", "fixtures", "credit.json"), "utf8"));
const options = { cwd: root, env: { ...process.env, CI: "1", WRANGLER_SEND_METRICS: "false" } };
let server;

async function call(method, path, body) {
  const response = await fetch(base + path, {
    method,
    headers: { Authorization: `Bearer ${token}`, ...(body ? { "Content-Type": "application/json" } : {}) },
    body: body && JSON.stringify(body),
  });
  if (!response.ok) throw new Error(`${method} ${path}: ${response.status}`);
  return response.json();
}

async function webhook(id, signingSecret = secret) {
  const transactionDate = new Date(Date.now() + 7 * 3_600_000).toISOString().slice(0, 19).replace("T", " ");
  const body = JSON.stringify({ ...fixture, id, transactionDate, code, content: `${code} CHIA TIEN` });
  const timestamp = String(Math.floor(Date.now() / 1000));
  const signature = createHmac("sha256", signingSecret).update(`${timestamp}.${body}`).digest("hex");
  const response = await fetch(`${base}/webhooks/sepay`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json", "X-SePay-Timestamp": timestamp, "X-SePay-Signature": `sha256=${signature}`,
    },
    body,
  });
  return response.status;
}

async function step(label, expected) {
  const { status, transactionCount } = await call("GET", `/v1/requests/${requestId}`);
  console.log(`${label.padEnd(34)} ${status} · ${transactionCount} giao dịch`);
  if (status !== expected) throw new Error(`Expected ${expected}, got ${status}`);
}

try {
  const migrated = spawnSync(process.execPath,
    [wrangler, "d1", "migrations", "apply", "DB", "--local", "--persist-to", state], { ...options, encoding: "utf8" });
  if (migrated.status !== 0) throw new Error(migrated.stderr || migrated.stdout);

  const vars = {
    OWNER_ID: "demo-owner", BANK_GATEWAY: fixture.gateway, BANK_BIN: bankBin, ACCOUNT_NUMBER: fixture.accountNumber,
    CLIENT_TOKEN: token, SEPAY_WEBHOOK_SECRET: secret,
  };
  server = spawn(process.execPath, [
    wrangler, "dev", "--local", "--ip", "127.0.0.1", "--port", String(port), "--persist-to", state,
    ...Object.entries(vars).flatMap(([name, value]) => ["--var", `${name}:${value}`]),
  ], { ...options, stdio: "ignore", detached: process.platform !== "win32" });

  const deadline = Date.now() + 40_000;
  while (!(await fetch(`${base}/health`).then((r) => r.ok, () => false))) {
    if (Date.now() > deadline || server.exitCode !== null) throw new Error("The local Worker did not start");
    await new Promise((resolve) => setTimeout(resolve, 250));
  }

  await call("POST", "/v1/requests", {
    requestId, paymentCode: code, amountVnd: fixture.transferAmount, bankBin, accountNumber: fixture.accountNumber,
  });
  await step("Đăng ký yêu cầu 120.000 đ", "PENDING");
  const rejected = await webhook(10001, "x".repeat(48));
  if (rejected !== 401) throw new Error(`Expected 401, got ${rejected}`);
  await step("Webhook sai chữ ký (401)", "PENDING");
  await webhook(10001);
  await step("Webhook đúng mã và số tiền", "MATCHED");
  await webhook(10001);
  await step("Gửi lại cùng ID", "MATCHED");
  await webhook(10002);
  await step("ID thứ hai cùng mã", "REVIEW");
  await webhook(10001);
  await step("Gửi lại ID đầu tiên", "REVIEW");
  console.log("Demo đạt. Chỉ dùng dữ liệu giả trên máy này.");
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
} finally {
  if (server?.pid && server.exitCode === null) {
    const stopped = new Promise((resolve) => server.once("exit", resolve));
    if (process.platform === "win32") spawnSync("taskkill", ["/PID", String(server.pid), "/T", "/F"], { stdio: "ignore" });
    else process.kill(-server.pid, "SIGTERM");
    await stopped;
  }
  rmSync(state, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 });
}
