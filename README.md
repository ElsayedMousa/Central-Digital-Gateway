# البوابة الرقمية المركزية — Central Digital Gateway
**Project 00 · CS312 Mobile Apps (Kotlin native) · معهد مصر العالي للتجارة والحاسبات بالمنصورة**

تطبيق أندرويد (**Kotlin + Jetpack Compose**) مع **سيرفر Kotlin/JVM كامل** يربط أربعة أدوار: **خريج · شركة · المعهد / الإدارة · مدير النظام**.
Android app (Kotlin + Jetpack Compose) with a complete Kotlin/JVM REST backend — ready to connect to the institute's server.

## فريق العمل / Team
1. السيد محمد محمد احمد محمد موسي
2. اسامه هشام عبدالفتاح راغب سيد احمد
3. معاذ عبده زغلول
4. احمد هاني الإمام هاشم

## أهم المميزات
* **دور المعهد** قوي: يعتمد الخريجين والشركات (الشركة لا تنشر وظائف قبل الاعتماد)، يراجع طلبات الوثائق، ينشر الإعلانات، التقارير، المبادرات، الشركاء، المقترحات.
* **خدمات أكثر استخدامًا ديناميكية** تتغير لكل مستخدم حسب استخدامه الفعلي.
* **صورة شخصية** (JPG/PNG/WEBP ≤ 2MB، قص دائري 512px، بدون صلاحيات تخزين) + تحقق كامل من الملفات.
* مطابقة ذكية للوظائف، إشعارات، محادثات خاصة، دعم فني، مساعد، عربي/إنجليزي، وضع داكن.
* أمان: انظر [`SECURITY.md`](SECURITY.md) و [`docs/SECURITY-BACKEND.md`](docs/SECURITY-BACKEND.md).

## هيكل المشروع / Structure
```
android-app/   تطبيق Kotlin + Jetpack Compose  (Models, Api, Repo, Screens, MainActivity, Platform, Integrity, Tr)
backend/       سيرفر REST بـ Kotlin/JVM + طبقة قاعدة بيانات (ملف أو PostgreSQL/MariaDB/SQLite عبر JDBC) + 275 اختبار تكاملي
docs/          API.md · SECURITY-BACKEND.md · ARCHITECTURE.md · DEPLOYMENT.md · ui/ (نظرة عامة على الشاشات PNG/PDF) · preview/ (معاينة HTML)
credentials/   حسابات التجربة للأدوار الأربعة (البريد وكلمة المرور)
.github/       CI (بناء الأندرويد + اختبارات السيرفر) و CODEOWNERS و قالب Pull Request
```

## حسابات التجربة / Demo accounts  → [`credentials/ACCOUNTS.md`](credentials/ACCOUNTS.md)
| الدور | البريد | كلمة المرور |
|---|---|---|
| خريج | grad@gateway.test | Grad@2026 |
| شركة | company@gateway.test | Comp@2026 |
| المعهد / الإدارة | institute@gateway.test | Inst@2026 |
| مدير النظام | admin@gateway.test | Admin@2026 |

## التشغيل / Run
**1) وضع التجربة (بدون سيرفر):** افتح `android-app` في Android Studio ثم Run — تظهر لوحة «حسابات التجربة» في شاشة الدخول.
**2) مع السيرفر:**
```bash
cd backend && SEED_DEMO=true DEV_EXPOSE_RESET_CODE=true gradle run          # http://localhost:8080/api/v1
cd android-app && gradle assembleDebug -PAPI_BASE_URL=https://YOUR-SERVER/api/v1
```
(التطبيق يمنع HTTP العادي؛ استخدم HTTPS أو أضف استثناء debug في `network_security_config.xml` للتجارب المحلية.)
**3) الإنتاج:** [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) و[دليل النشر خطوة بخطوة](docs/DEPLOYMENT-RUNBOOK.md) • [سياسة الخصوصية](docs/PRIVACY-POLICY.md) • [شروط الاستخدام](docs/TERMS-OF-USE.md) • [مراجعة الأمان](docs/SECURITY-REVIEW.md) • نسخ احتياطي: `backend/deploy/backup.sh` / `restore.sh`.

## معاينة الواجهات
* [`docs/ui/Central-Digital-Gateway-UI-Overview.pdf`](docs/ui/Central-Digital-Gateway-UI-Overview.pdf) و`.png` — كل الشاشات (بما فيها شاشة حسابات الأدوار الأربعة).
* [`docs/preview/index.html`](docs/preview/index.html) — معاينة تفاعلية (أضف `#board` للرابط لعرض كل الشاشات).
* [`docs/Mobile App Projects Booklet Template 2.docx`](docs/Mobile%20App%20Projects%20Booklet%20Template%202.docx) — تقرير المشروع (قالب الدكتور) • [`CONTRIBUTING.md`](CONTRIBUTING.md) — لا يُدمج أي تعديل بدون موافقة صاحب المستودع.

## حالة الاختبار بصدق
* السيرفر: 275 فحصًا ناجحًا (`gradle integrationTest`).
* طبقة بيانات التطبيق (Repo/Api/Json) اختُبرت على JVM مقابل السيرفر الحقيقي.
* **واجهات Compose لم تُبنَ داخل بيئة التطوير هذه (لا يوجد Android SDK)** — يتحقق منها GitHub Actions (`android.yml`) أو Android Studio. إن ظهر خطأ بناء فهو على الأرجح تفصيلة صياغة صغيرة.
