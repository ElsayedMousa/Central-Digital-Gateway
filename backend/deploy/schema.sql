-- Central Digital Gateway — SQL schema (PostgreSQL syntax; MariaDB/MySQL: replace TEXT with LONGTEXT; SQLite works as is).
-- The server runs these statements itself on first start (CREATE TABLE IF NOT EXISTS), so applying this file by hand is OPTIONAL —
-- keep it for DBAs who want to create the tables with a privileged account and give the app user only SELECT/INSERT/DELETE.
-- Every entity table stores one JSON document per row; the server writes only rows that changed, inside one transaction.
-- ملاحظة: السيرفر ينشئ هذه الجداول تلقائيًا؛ الملف للمراجعة أو للإنشاء اليدوي بصلاحيات مدير القاعدة.

CREATE TABLE IF NOT EXISTS gw_meta     (k VARCHAR(64) PRIMARY KEY, v VARCHAR(255) NOT NULL);              -- id counters
CREATE TABLE IF NOT EXISTS gw_sessions (id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, hash VARCHAR(128) NOT NULL,
                                        created BIGINT NOT NULL, last_seen BIGINT NOT NULL);              -- token HASHES only
CREATE INDEX IF NOT EXISTS gw_sessions_user ON gw_sessions (user_id);

CREATE TABLE IF NOT EXISTS gw_users         (id BIGINT PRIMARY KEY, data TEXT NOT NULL);  -- password hashes (PBKDF2), never plain text
CREATE TABLE IF NOT EXISTS gw_jobs          (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_applications  (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_notifications (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_documents     (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_suggestions   (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_messages      (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_tickets       (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_feedback      (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_initiatives   (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_partners      (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_announcements (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_enrollments   (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS gw_files         (id BIGINT PRIMARY KEY, data TEXT NOT NULL);  -- metadata only; file bytes live in DATA_DIR/files
CREATE TABLE IF NOT EXISTS gw_usage         (id BIGINT PRIMARY KEY, data TEXT NOT NULL);
