import os from "node:os";
import { readConfig } from "./config.js";
import { openDatabase } from "./db.js";
import { createApp } from "./app.js";

const config = readConfig();
const db = openDatabase(config.dbPath);
const app = createApp(db, config);

app.listen(config.port, "0.0.0.0", () => {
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
