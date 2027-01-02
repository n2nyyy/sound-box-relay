CREATE TABLE messages (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    event_key TEXT NOT NULL UNIQUE,
    message TEXT NOT NULL,
    received_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL
);

CREATE INDEX messages_received_at ON messages (received_at);
CREATE INDEX messages_expires_at ON messages (expires_at);
