import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

export type WalletDb = DatabaseSync;

export function openDatabase(dbPath: string): WalletDb {
  if (dbPath !== ":memory:") {
    const resolved = path.resolve(dbPath);
    fs.mkdirSync(path.dirname(resolved), { recursive: true });
    const db = new DatabaseSync(resolved);
    initSchema(db);
    return db;
  }
  const db = new DatabaseSync(":memory:");
  initSchema(db);
  return db;
}

function ensureColumn(db: WalletDb, table: string, column: string, definition: string): boolean {
  const cols = db.prepare(`PRAGMA table_info(${table})`).all() as Array<{ name: string }>;
  if (!cols.some((c) => c.name === column)) {
    db.exec(`ALTER TABLE ${table} ADD COLUMN ${column} ${definition}`);
    return true;
  }
  return false;
}

function initSchema(db: WalletDb): void {
  db.exec(`
    PRAGMA journal_mode = WAL;
    PRAGMA foreign_keys = ON;

    CREATE TABLE IF NOT EXISTS users (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      email TEXT NOT NULL UNIQUE,
      password_hash TEXT NOT NULL,
      display_name TEXT NOT NULL,
      auth_provider TEXT NOT NULL DEFAULT 'local',
      google_sub TEXT,
      avatar_url TEXT NOT NULL DEFAULT '',
      is_guest INTEGER NOT NULL DEFAULT 0,
      contact_email TEXT NOT NULL DEFAULT '',
      phone_number TEXT NOT NULL DEFAULT '',
      school_name TEXT NOT NULL DEFAULT '',
      student_id TEXT NOT NULL DEFAULT '',
      bio TEXT NOT NULL DEFAULT '',
      bank_bin TEXT NOT NULL DEFAULT '',
      bank_name TEXT NOT NULL DEFAULT '',
      account_number TEXT NOT NULL DEFAULT '',
      account_name TEXT NOT NULL DEFAULT '',
      token_version INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS device_push_tokens (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      user_id INTEGER NOT NULL,
      fcm_token TEXT NOT NULL UNIQUE,
      platform TEXT NOT NULL DEFAULT 'android',
      device_label TEXT NOT NULL DEFAULT '',
      updated_at INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS linked_groups (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      name TEXT NOT NULL,
      group_type TEXT NOT NULL DEFAULT 'GENERAL',
      description TEXT NOT NULL DEFAULT '',
      invite_code TEXT NOT NULL UNIQUE,
      creator_user_id INTEGER NOT NULL,
      created_at INTEGER NOT NULL,
      FOREIGN KEY (creator_user_id) REFERENCES users(id) ON DELETE RESTRICT
    );

    CREATE TABLE IF NOT EXISTS linked_group_members (
      group_id INTEGER NOT NULL,
      user_id INTEGER NOT NULL,
      role TEXT NOT NULL DEFAULT 'MEMBER',
      joined_at INTEGER NOT NULL,
      PRIMARY KEY (group_id, user_id),
      FOREIGN KEY (group_id) REFERENCES linked_groups(id) ON DELETE CASCADE,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS linked_expenses (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      group_id INTEGER NOT NULL,
      title TEXT NOT NULL,
      payer_user_id INTEGER NOT NULL,
      total_amount INTEGER NOT NULL,
      split_mode TEXT NOT NULL DEFAULT 'EQUAL',
      note TEXT NOT NULL DEFAULT '',
      created_by_user_id INTEGER NOT NULL,
      created_at INTEGER NOT NULL,
      FOREIGN KEY (group_id) REFERENCES linked_groups(id) ON DELETE CASCADE,
      FOREIGN KEY (payer_user_id) REFERENCES users(id) ON DELETE RESTRICT,
      FOREIGN KEY (created_by_user_id) REFERENCES users(id) ON DELETE RESTRICT
    );

    CREATE TABLE IF NOT EXISTS linked_expense_splits (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      expense_id INTEGER NOT NULL,
      user_id INTEGER NOT NULL,
      share_amount INTEGER NOT NULL,
      FOREIGN KEY (expense_id) REFERENCES linked_expenses(id) ON DELETE CASCADE,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT
    );

    CREATE TABLE IF NOT EXISTS linked_settlements (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      group_id INTEGER NOT NULL,
      from_user_id INTEGER NOT NULL,
      to_user_id INTEGER NOT NULL,
      amount INTEGER NOT NULL,
      transfer_memo TEXT NOT NULL,
      transaction_ref TEXT NOT NULL DEFAULT '',
      note TEXT NOT NULL DEFAULT '',
      proof_image_base64 TEXT NOT NULL DEFAULT '',
      has_proof INTEGER NOT NULL DEFAULT 0,
      status TEXT NOT NULL DEFAULT 'PENDING_CONFIRMATION',
      submitted_at INTEGER NOT NULL,
      confirmed_at INTEGER,
      rejected_at INTEGER,
      reject_reason TEXT NOT NULL DEFAULT '',
      verification_hash TEXT NOT NULL,
      notify_email TEXT NOT NULL DEFAULT '',
      FOREIGN KEY (group_id) REFERENCES linked_groups(id) ON DELETE CASCADE,
      FOREIGN KEY (from_user_id) REFERENCES users(id) ON DELETE RESTRICT,
      FOREIGN KEY (to_user_id) REFERENCES users(id) ON DELETE RESTRICT
    );

    CREATE TABLE IF NOT EXISTS audit_logs (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      group_id INTEGER NOT NULL,
      event_type TEXT NOT NULL,
      actor_user_id INTEGER,
      summary TEXT NOT NULL,
      reference_id INTEGER,
      verification_hash TEXT NOT NULL DEFAULT '',
      created_at INTEGER NOT NULL,
      FOREIGN KEY (group_id) REFERENCES linked_groups(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS email_notifications (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      recipient_email TEXT NOT NULL,
      subject TEXT NOT NULL,
      body_text TEXT NOT NULL,
      delivery_status TEXT NOT NULL,
      error_message TEXT NOT NULL DEFAULT '',
      created_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS push_notifications (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      user_id INTEGER NOT NULL,
      group_id INTEGER,
      event_type TEXT NOT NULL,
      title TEXT NOT NULL,
      body TEXT NOT NULL,
      delivery_status TEXT NOT NULL,
      error_message TEXT NOT NULL DEFAULT '',
      created_at INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_linked_members_user ON linked_group_members(user_id);
    CREATE INDEX IF NOT EXISTS idx_linked_expenses_group ON linked_expenses(group_id, created_at DESC);
    CREATE INDEX IF NOT EXISTS idx_linked_splits_expense ON linked_expense_splits(expense_id);
    CREATE INDEX IF NOT EXISTS idx_linked_settlements_group ON linked_settlements(group_id, submitted_at DESC);
    CREATE INDEX IF NOT EXISTS idx_audit_logs_group ON audit_logs(group_id, created_at DESC);
    CREATE INDEX IF NOT EXISTS idx_push_tokens_user ON device_push_tokens(user_id);
    CREATE INDEX IF NOT EXISTS idx_push_notifications_user ON push_notifications(user_id, created_at DESC);
  `);

  // Safe schema upgrades for existing SQLite databases created prior to Google OIDC / Offline Guest support.
  ensureColumn(db, "users", "auth_provider", "TEXT NOT NULL DEFAULT 'local'");
  ensureColumn(db, "users", "google_sub", "TEXT");
  ensureColumn(db, "users", "avatar_url", "TEXT NOT NULL DEFAULT ''");
  ensureColumn(db, "users", "is_guest", "INTEGER NOT NULL DEFAULT 0");
  ensureColumn(db, "users", "contact_email", "TEXT NOT NULL DEFAULT ''");
  ensureColumn(db, "users", "phone_number", "TEXT NOT NULL DEFAULT ''");
  ensureColumn(db, "users", "school_name", "TEXT NOT NULL DEFAULT ''");
  ensureColumn(db, "users", "student_id", "TEXT NOT NULL DEFAULT ''");
  ensureColumn(db, "users", "bio", "TEXT NOT NULL DEFAULT ''");
  ensureColumn(db, "users", "token_version", "INTEGER NOT NULL DEFAULT 0");
  ensureColumn(db, "push_notifications", "read_at", "INTEGER");
  db.exec(
    `CREATE INDEX IF NOT EXISTS idx_push_notifications_user_unread
       ON push_notifications (user_id, created_at DESC)
       WHERE read_at IS NULL;`,
  );
  ensureColumn(db, "linked_expenses", "client_mutation_id", "TEXT");
  ensureColumn(db, "linked_settlements", "client_mutation_id", "TEXT");
  ensureColumn(db, "linked_expenses", "client_mutation_fingerprint", "TEXT NOT NULL DEFAULT ''");
  ensureColumn(db, "linked_settlements", "client_mutation_fingerprint", "TEXT NOT NULL DEFAULT ''");
  if (ensureColumn(db, "linked_settlements", "has_proof", "INTEGER NOT NULL DEFAULT 0")) {
    db.exec(
      `UPDATE linked_settlements
       SET has_proof = CASE WHEN proof_image_base64 <> '' THEN 1 ELSE 0 END
       WHERE has_proof = 0 AND proof_image_base64 <> '';`,
    );
  }
  db.exec(
    `CREATE UNIQUE INDEX IF NOT EXISTS idx_linked_expenses_group_mutation
       ON linked_expenses (group_id, client_mutation_id)
       WHERE client_mutation_id IS NOT NULL;
     CREATE UNIQUE INDEX IF NOT EXISTS idx_linked_settlements_group_mutation
       ON linked_settlements (group_id, client_mutation_id)
       WHERE client_mutation_id IS NOT NULL;`,
  );
  db.exec(
    "CREATE UNIQUE INDEX IF NOT EXISTS idx_users_google_sub ON users(google_sub) WHERE google_sub IS NOT NULL",
  );
}

export function runInTransaction<T>(db: WalletDb, fn: () => T): T {
  db.exec("BEGIN IMMEDIATE");
  try {
    const result = fn();
    db.exec("COMMIT");
    return result;
  } catch (err) {
    try {
      db.exec("ROLLBACK");
    } catch {
      // Ignore rollback errors if SQLite already rolled back the transaction.
    }
    throw err;
  }
}

export function isSqliteUniqueConstraintError(err: unknown): boolean {
  if (!(err instanceof Error)) return false;
  const msg = err.message || "";
  return msg.includes("UNIQUE constraint failed");
}
