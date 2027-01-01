-- Sensei Share Wormhole signaling schema (zero file bytes stored — metadata & WebRTC handshake only)
CREATE TABLE IF NOT EXISTS rooms (
    code TEXT PRIMARY KEY,
    sender_id TEXT NOT NULL,
    sender_name TEXT NOT NULL,
    host_token TEXT NOT NULL,
    files_json TEXT NOT NULL,
    total_bytes INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'waiting',
    offer_sdp TEXT NOT NULL,
    answer_sdp TEXT,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_rooms_expires ON rooms(expires_at);

CREATE TABLE IF NOT EXISTS signals (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT NOT NULL,
    sender_role TEXT NOT NULL,
    type TEXT NOT NULL,
    payload TEXT NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_signals_room_id ON signals(code, id);
CREATE INDEX IF NOT EXISTS idx_signals_created ON signals(created_at);
