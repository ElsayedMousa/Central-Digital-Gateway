# Backend security — ما تم تطبيقه وحدوده

## Threat model (summary)
Attackers: anonymous internet users, malicious/curious registered users (graduate/company), a modified or repackaged Android client, a stolen device/token.
Assets: personal data of graduates (CV, phone, documents, national-ID photos), accounts, institute-issued documents, audit trail.

## Controls implemented (and covered by `IntegrationTest.kt`, 275 checks)
| Area | Control |
|---|---|
| **Authority** | The server is the only authority. A modified app cannot change rules: every action re-checks role + ownership; unknown fields are ignored; notifications are server-generated. |
| Passwords | PBKDF2-HMAC-SHA256, 210 000 iterations, 16-byte random salt per user; policy ≥ 8 chars with letters + digits; constant-time compare; dummy hash for unknown e-mails (no timing oracle). |
| Sessions | 256-bit random opaque tokens, only the HMAC is stored; 12 h idle / 7 d absolute; revoked on logout, password change/reset, suspension, role change, user deletion. |
| Brute force | 5 failures → 15 min lock (per IP+e-mail, and 15 per e-mail across IPs); per-IP sliding-window rate limit; stricter limit for auth endpoints; reset codes: 6 digits, 10 min, 5 attempts, one per minute. |
| Enumeration | Same error for unknown e-mail / wrong password; `/auth/forgot` always 202. |
| Authorisation | RBAC per endpoint; row-level visibility in `/bootstrap`; DMs private even from admin; company sees only its applicants; institute sees applications without attachment ids; admin cannot delete self / last admin. |
| Input | Strict validation & length caps; control + bidi-override characters stripped; JSON depth/size limits (256 KB); malformed JSON → 400; 413 for oversize; no SQL anywhere (no injection surface); all output is JSON (never HTML). |
| Files | Magic-byte verification (never trust extension/Content-Type), 5 MB / 2 MB caps, random on-disk names (no user input in paths), served as `attachment` + `nosniff`, per-file access control, per-user quota. |
| Transport | TLS 1.2/1.3 via keystore or reverse proxy; HSTS when TLS; no CORS unless configured. |
| Headers | `X-Content-Type-Options`, `X-Frame-Options`, `CSP default-src 'none'`, `Referrer-Policy`, `Cache-Control: no-store`, `Permissions-Policy`. |
| Errors | Stack traces only in the server log, never to clients. |
| Audit | Append-only, hash-chained `audit.log` (login/failed login/role change/suspend/delete/verify/approve/document decisions/avatar…); `GET /admin/audit`. |
| Secrets | Only from environment variables / `DATA_DIR/server.key` (mode 600); nothing in the repository. |
| Data at rest | File mode: atomic writes (temp + fsync + rename) with `.bak`, mode 600/700. SQL mode: single transaction per save, rollback on failure; use a dedicated DB user and disk encryption. |

## Honest limits
* **No system is "unhackable".** These controls remove the common and the high-impact attack classes; they do not replace a penetration test or OS-level hardening/patching.
* Storage: atomic JSON file by default (fine for a pilot), or a real SQL database (PostgreSQL / MariaDB-MySQL / SQLite) by setting `DB_URL` — same code path, tables auto-created, only changed rows written in one transaction, only token hashes stored. The SQL layer is covered by tests with an in-memory JDBC driver; run `gradle integrationTest` plus a smoke test against your real database before go-live. Uploaded file bytes and `audit.log` stay in `DATA_DIR` (back them up with the database).
* Data at rest is protected by file permissions, not application-level encryption — use disk encryption on the institute server.
* Password-reset e-mail needs the institute's SMTP settings (`MAIL_MODE=smtp`); in `log` mode codes are printed to the server log.
* A single instance only (in-memory rate limiter / sessions cache). Use sticky sessions or move those to Redis if you scale out.
* Demo accounts (`SEED_DEMO=true`) have publicly known passwords — never enable on a real deployment.
