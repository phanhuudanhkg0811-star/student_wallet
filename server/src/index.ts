import os from "node:os";
import path from "node:path";
import { readConfig } from "./config.js";
import { openDatabase } from "./db.js";
import { createApp } from "./app.js";

function checkEphemeralDbWarning(
  dbPath: string,
  env: NodeJS.ProcessEnv = process.env,
): string | null {
  if (env.RENDER !== "true") {
    return null;
  }
  const resolved = path.resolve(dbPath);
  const onRenderDiskMount = resolved === "/var/data" || resolved.startsWith("/var/data/");
  const isEphemeral =
    dbPath === ":memory:" ||
    (env.RENDER_PERSISTENT_DISK_MOUNTED !== "true" && !onRenderDiskMount);
  if (!isEphemeral) {
    return null;
  }
  return (
    `[db] WARNING: Running on Render with DB_PATH=${dbPath} on an ephemeral container filesystem. ` +
    `SQLite data will reset on every redeploy or free-tier spin-down. ` +
    `Attach a Render Persistent Disk (e.g. /var/data) and set DB_PATH=/var/data/student_wallet_sync.db for durable storage.`
  );
}

const config = readConfig();
const ephemeralWarning = checkEphemeralDbWarning(config.dbPath);
if (ephemeralWarning) {
  console.warn(ephemeralWarning);
  if (process.env.REQUIRE_PERSISTENT_DB === "true") {
    console.error("[db] ERROR: REQUIRE_PERSISTENT_DB=true is set; refusing to start on an ephemeral disk.");
    process.exit(1);
  }
}

const db = openDatabase(config.dbPath);
const RETENTION_MS = 90 * 24 * 60 * 60 * 1000;
function pruneExpiredPushNotifications(): void {
  try {
    const cutoff = Date.now() - RETENTION_MS;
    const res = db.prepare("DELETE FROM push_notifications WHERE created_at < ?").run(cutoff);
    if (Number(res.changes || 0) > 0) {
      console.log(`[db] Pruned ${Number(res.changes)} expired push_notifications older than 90 days.`);
    }
  } catch (err) {
    console.warn("[db] Failed to prune push_notifications:", err instanceof Error ? err.message : String(err));
  }
}
pruneExpiredPushNotifications();
const pruneTimer = setInterval(pruneExpiredPushNotifications, 24 * 60 * 60 * 1000);
pruneTimer.unref();

const app = createApp(db, config);

const server = app.listen(config.port, "0.0.0.0", () => {
  console.log(`\n🚀 Student Wallet Sync Server running on port ${config.port}`);
  console.log(`   Local:    http://localhost:${config.port}`);
  console.log(`   Emulator: http://10.0.2.2:${config.port}`);
  const nets = os.networkInterfaces();
  for (const entries of Object.values(nets)) {
    for (const info of entries || []) {
      if (info.family === "IPv4" && !info.internal) {
        console.log(`   LAN WiFi: http://${info.address}:${config.port}`);
      }
    }
  }
  console.log(`   DB Path:  ${config.dbPath}\n`);
});

let shuttingDown = false;
function gracefulShutdown(signal: string): void {
  if (shuttingDown) return;
  shuttingDown = true;
  clearInterval(pruneTimer);
  console.log(`[server] Received ${signal}, shutting down gracefully...`);
  (app.locals.shutdown as (() => void) | undefined)?.();
  const forceTimer = setTimeout(() => {
    try {
      db.close();
    } catch {
      // ignore double-close errors
    }
    process.exit(1);
  }, 5_000);
  forceTimer.unref();
  server.close(() => {
    clearTimeout(forceTimer);
    try {
      db.close();
    } catch {
      // ignore double-close errors
    }
    process.exit(0);
  });
}

process.on("SIGINT", () => gracefulShutdown("SIGINT"));
process.on("SIGTERM", () => gracefulShutdown("SIGTERM"));
