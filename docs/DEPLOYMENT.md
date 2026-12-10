# Deployment — ربط التطبيق بسيرفر المعهد

1. **السيرفر**: انسخ `backend/.env.example` واضبط `SEED_DEMO=false`، `SERVER_SECRET` (عشوائي ≥ 32 بايت)، `BOOTSTRAP_ADMIN_EMAIL/PASSWORD` (يُستخدم مرة لإنشاء أول مدير ثم غيّر كلمة المرور)، بيانات SMTP لإرسال رمز الاسترداد، و`TRUST_PROXY=true` خلف Nginx.
2. شغّله بـ Docker (`backend/Dockerfile`) أو systemd (`backend/deploy/gateway-backend.service`) خلف Nginx بشهادة TLS (`backend/deploy/nginx.conf`). اضبط `DB_URL` لقاعدة PostgreSQL (أو استخدم `backend/deploy/docker-compose.yml` الذي يشغّل القاعدة والسيرفر معًا) وخذ نسخًا احتياطية دورية من القاعدة (`pg_dump`) ومن `DATA_DIR` (الملفات والصور وسجل التدقيق).
3. **التطبيق**: `gradle assembleRelease -PAPI_BASE_URL=https://gateway.<domain>/api/v1 -PCERT_SHA256=<بصمة شهادة توقيعك>` مع متغيرات التوقيع `RELEASE_KEYSTORE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD` (من Secrets، لا من المستودع).
4. فعّل Certificate Pinning في `network_security_config.xml` بعد معرفة بصمة مفتاح الشهادة.
5. راجع قائمة `SECURITY.md` لإعدادات حماية المستودع.
