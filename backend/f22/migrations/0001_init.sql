CREATE TABLE requests (
  owner_id       TEXT    NOT NULL,
  request_id     TEXT    NOT NULL,
  bank           TEXT    NOT NULL,
  account_number TEXT    NOT NULL,
  payment_code   TEXT    NOT NULL,
  amount_vnd     INTEGER NOT NULL CHECK (amount_vnd > 0),
  created_at     INTEGER NOT NULL,
  expires_at     INTEGER NOT NULL CHECK (expires_at > created_at),
  closed_at      INTEGER,
  PRIMARY KEY (owner_id, request_id),
  UNIQUE (bank, account_number, payment_code)
);

CREATE INDEX requests_expiry ON requests (expires_at);

-- One row per provider transaction. The status of a request is always derived from these rows.
CREATE TABLE events (
  provider       TEXT    NOT NULL,
  transaction_id INTEGER NOT NULL,
  owner_id       TEXT    NOT NULL,
  request_id     TEXT    NOT NULL,
  amount_vnd     INTEGER NOT NULL CHECK (amount_vnd > 0),
  occurred_at    INTEGER NOT NULL,
  received_at    INTEGER NOT NULL,
  fingerprint    TEXT    NOT NULL,
  -- Last time the same transaction ID arrived with different business data.
  conflict_at    INTEGER,
  PRIMARY KEY (provider, transaction_id),
  FOREIGN KEY (owner_id, request_id) REFERENCES requests (owner_id, request_id) ON DELETE CASCADE
);

CREATE INDEX events_request ON events (owner_id, request_id);
