# Backend — البوابة الرقمية المركزية

سيرفر **Kotlin / JVM** كامل (REST + JSON) لتطبيق البوابة الرقمية المركزية — معهد مصر العالي للتجارة والحاسبات بالمنصورة.
الكود نفسه يعتمد على JDK + Kotlin stdlib فقط (بدون Frameworks)، والتخزين إما ملف JSON ذري (افتراضي للتجربة) أو **قاعدة بيانات SQL** (PostgreSQL / MariaDB‏‏-MySQL / SQLite) عبر JDBC — فقط اضبط `DB_URL`.
A complete Kotlin/JVM REST backend: plain JDK code (no frameworks), storage = atomic JSON file **or a real SQL database via JDBC** (`DB_URL`).

## تشغيل سريع للتجربة / Quick demo
```bash
cd backend
SEED_DEMO=true DEV_EXPOSE_RESET_CODE=true PORT=8080 gradle run        # or: gradle fatJar && java -jar build/libs/gateway-backend.jar
curl localhost:8080/api/v1/health
```
`SEED_DEMO=true` ينشئ الحسابات الأربعة الموجودة في `../credentials/` (للعرض فقط).

## الإنتاج / Production (ربط بسيرفر المعهد)
1. `cp .env.example /etc/gateway/backend.env` واضبط: `SEED_DEMO=false` + `BOOTSTRAP_ADMIN_EMAIL/PASSWORD` + `SERVER_SECRET` + بيانات SMTP.
2. شغّل خلف Nginx بشهادة TLS (انظر `deploy/nginx.conf` و`deploy/gateway-backend.service`) أو باستخدام Docker (`Dockerfile`) أو اضبط `TLS_KEYSTORE`.
3. في تطبيق أندرويد ابنِ بالعنوان: `gradle assembleRelease -PAPI_BASE_URL=https://gateway.your-institute-domain.edu.eg/api/v1`
4. **قاعدة البيانات**: للإنتاج اضبط `DB_URL` / `DB_USER` / `DB_PASSWORD` (مثال PostgreSQL: `jdbc:postgresql://db:5432/gateway`). الجداول تُنشأ تلقائيًا عند أول تشغيل (نفس الأوامر في `deploy/schema.sql`)، ويمكن تشغيل PostgreSQL + السيرفر معًا بـ `docker compose -f deploy/docker-compose.yml up`.
5. خُذ نسخة احتياطية دورية: قاعدة البيانات (`pg_dump`) **و** `DATA_DIR` (مجلدات `files` و`avatars` + `audit.log`؛ وملف `store.json` إن لم تستخدم قاعدة بيانات).

## الاختبارات / Tests
`gradle integrationTest` — يشغّل السيرفر الحقيقي ويختبر كل الـ API (275 فحصًا: الصلاحيات، الخصوصية، الملفات، الأمان، الاستمرارية، وطبقة قاعدة البيانات SQL…).

## التوثيق
* `../docs/API.md` — كل نقاط الـ API.
* `../docs/SECURITY-BACKEND.md` — نموذج التهديدات وما تم تطبيقه وحدوده.

## الهيكل / Structure
| File | Role |
|---|---|
| `Main.kt` | entry point |
| `Config.kt` | env-var configuration |
| `Http.kt` | HTTP(S) server, router, limits, security headers |
| `Security.kt` | PBKDF2, tokens, rate limiter, lockout |
| `Store.kt` / `Persistence.kt` / `Audit.kt` | in-memory tables / file or SQL (JDBC) persistence / hash-chained audit log |
| `Validation.kt` | input validation + file magic-byte checks |
| `AuthRoutes.kt` `DataRoutes.kt` `OtherRoutes.kt` | endpoints |
| `Seed.kt` | demo data |
