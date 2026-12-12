# دليل نشر السيرفر خطوة بخطوة — Deployment Runbook
موجّه لموظف IT في المعهد. الوقت المتوقع: ساعة تقريبًا. المتطلبات: سيرفر Linux (Ubuntu 22.04+) بـ 2 GB RAM، دومين، وصلاحية root.

## 0. ما الذي سننشره
`backend` = سيرفر REST + قاعدة بيانات PostgreSQL. التطبيق على الموبايل يتصل بـ `https://gateway.<domain>/api/v1`.

## 1. التجهيز
```bash
sudo apt update && sudo apt install -y docker.io docker-compose-v2 nginx certbot python3-certbot-nginx git
git clone https://github.com/<USER>/Central-Digital-Gateway.git && cd Central-Digital-Gateway/backend
cp .env.example .env
```
## 2. ضبط `.env` (إلزامي)
| المتغير | القيمة |
|---|---|
| `SEED_DEMO` | `false` (لا حسابات تجريبية في الإنتاج) |
| `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` | أول مدير نظام (8+ أحرف وأرقام) — غيّر كلمة المرور بعد أول دخول |
| `SERVER_SECRET` | نص عشوائي طويل: `openssl rand -base64 48` |
| `DB_PASSWORD` | كلمة مرور قوية لقاعدة PostgreSQL |
| `MAIL_MODE=smtp` + `SMTP_HOST/PORT/USER/PASSWORD/FROM` | بريد المعهد لإرسال رمز استرداد كلمة المرور |
| `TRUST_PROXY=true` | لأن Nginx أمام السيرفر |
| `DEV_EXPOSE_RESET_CODE` | `false` دائمًا |
## 3. التشغيل
```bash
docker compose -f deploy/docker-compose.yml up -d --build
curl http://127.0.0.1:8080/api/v1/health      # يجب أن يرجع {"status":"ok"}
```
## 4. HTTPS (Nginx + Let's Encrypt)
```bash
sudo cp deploy/nginx.conf /etc/nginx/sites-available/gateway   # عدّل server_name إلى دومينك
sudo ln -s /etc/nginx/sites-available/gateway /etc/nginx/sites-enabled/ && sudo nginx -t
sudo certbot --nginx -d gateway.<domain> && sudo systemctl reload nginx
curl https://gateway.<domain>/api/v1/health
```
## 5. النسخ الاحتياطي (يوميًا)
```bash
sudo install -m 750 deploy/backup.sh /opt/gateway-backup.sh
echo '15 2 * * * root ENV_FILE=/path/to/.env /opt/gateway-backup.sh /var/backups/gateway' | sudo tee /etc/cron.d/gateway-backup
```
الأرشيف يحتوي مفتاح السيرفر، فانسخه أيضًا خارج السيرفر. **جرّب الاستعادة مرة** (`deploy/restore.sh`) على جهاز اختبار قبل الاعتماد عليه.
## 6. بناء التطبيق وربطه
```bash
cd ../android-app && gradle assembleRelease -PAPI_BASE_URL=https://gateway.<domain>/api/v1 -PCERT_SHA256=<بصمة شهادة التوقيع>
```
التوقيع من `RELEASE_KEYSTORE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD` (متغيرات بيئة أو GitHub Secrets، لا في المستودع).
## 7. فحص ما بعد النشر
- [ ] `/health` يعمل عبر HTTPS • [ ] الدخول بحساب المدير • [ ] إنشاء مستخدم وتسجيل خروجه • [ ] وصول رمز الاسترداد للبريد
- [ ] رفع ملف PDF صغير وتنزيله • [ ] `docker compose logs api` بلا أخطاء • [ ] أخذ نسخة احتياطية واستعادتها على بيئة اختبار
## 8. الصيانة
تحديث: `git pull && docker compose -f deploy/docker-compose.yml up -d --build`. راقب `audit.log` عبر `GET /admin/audit`. غيّر أسرار `.env` عند خروج أي مسؤول من الفريق.
