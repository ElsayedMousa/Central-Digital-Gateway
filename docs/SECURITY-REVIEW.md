# Security self-review — مراجعة أمان ذاتية
Scope: backend (≈2000 lines Kotlin) + Android config. Method: manual code review + 281 automated checks. **This is not a penetration test.**

## Checked and found sound
| Area | Result |
|---|---|
| Passwords | PBKDF2 (210k iterations), per-user salt, constant-time comparison |
| Sessions | random tokens, only **hashes** stored (file and SQL), idle + absolute expiry, revoked on password change/suspension |
| Brute force | per-IP rate limit, per-account lockout, reset-code attempt counter |
| Authorization | role checks on every route; data scoping (graduate = own data, company = own jobs/applicants) covered by tests |
| SQL injection | JDBC `PreparedStatement` only; table names come from a fixed whitelist validated by regex |
| Files | magic-byte type check, size/count limits, server-generated storage names (no path traversal), `nosniff`, `attachment` disposition |
| Headers/transport | CSP, `X-Frame-Options: DENY`, HSTS behind TLS, HTTPS-only Android network config |
| Errors/logs | no stack traces to clients; audit log is hash-chained |

## Issues found and fixed in this review
1. **Fat-jar JDBC drivers:** merging jars keeps only one `META-INF/services/java.sql.Driver`, so a second driver would silently not register → drivers are now registered explicitly by URL prefix.
2. **Signature files:** merged `*.SF/*.RSA/*.DSA` would corrupt the fat jar → excluded.
3. SQL persistence failures roll back and reopen the connection; verified with a simulated commit failure.

## Known limits (accepted for this project, fix before a large rollout)
- Each save diffs all rows in memory (fine for thousands of users; use per-row writes beyond that).
- Single server instance (rate limiter and session cache in memory).
- Data at rest relies on disk encryption + DB permissions, not application-level encryption.
- No 2FA yet; no CAPTCHA on registration.
- SQL layer is tested in CI against real PostgreSQL and SQLite (see `.github/workflows/backend.yml`); run the workflow once and confirm it is green.
- Android UI was not built or tested on a device in the authoring environment.
