-- Staging database only. Existing accounts are not migrated by this script.
CREATE UNIQUE INDEX IF NOT EXISTS auth_email_unique ON accounts(lower(username));
CREATE TABLE IF NOT EXISTS mail_requests(id TEXT PRIMARY KEY,email TEXT NOT NULL,issued INTEGER NOT NULL,proof TEXT NOT NULL,attempts INTEGER NOT NULL DEFAULT 0,used INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS mail_window ON mail_requests(email,issued);
CREATE TABLE IF NOT EXISTS app_logins(userId TEXT PRIMARY KEY, fingerprint TEXT UNIQUE NOT NULL, untilMs INTEGER NOT NULL);
