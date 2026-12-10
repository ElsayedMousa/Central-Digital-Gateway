# Security policy / سياسة الأمان

## ما الذي تحميه هذه النسخة؟
**على السيرفر (المرجع الحقيقي):** كلمات المرور PBKDF2-HMAC-SHA256 (210k تكرار + salt لكل مستخدم) · جلسات برموز عشوائية 256-bit تُخزَّن مجزّأة، تنتهي بعد 12 ساعة خمول / 7 أيام، وتُلغى عند تغيير كلمة المرور أو الإيقاف أو تغيير الصلاحية · قفل الدخول بعد 5 محاولات فاشلة · تحديد معدل الطلبات · صلاحيات تُفحص في كل طلب (الواجهة لا تُصدّق) · التحقق من نوع الملف بالـ magic bytes وحجمه · الإشعارات يُنشئها السيرفر فقط · سجل تدقيق متسلسل بالتجزئة · ترويسات أمان وبدون تسريب أخطاء داخلية.
**في التطبيق:** HTTPS فقط (لا cleartext)، لا أسرار في الكود، R8/ProGuard، `allowBackup=false`، `FLAG_SECURE` في نسخة الإصدار، فحص توقيع الـ APK، الرمز في الذاكرة فقط، وإمكانية تثبيت الشهادة (Certificate Pinning) في `network_security_config.xml`.

## حدود صادقة
* لا يوجد نظام «غير قابل للاختراق». هذه الحماية تقلّل المخاطر لكنها لا تلغيها، وتحتاج مراجعة واختبار اختراق قبل الإنتاج الفعلي.
* **المستودع العام لا يخفي الكود**: أي شخص يستطيع قراءته. منع تعديله يتم بإعدادات GitHub (أدناه) وليس بالكود. الترخيص «جميع الحقوق محفوظة».
* التخزين: ملف JSON ذري للتجربة، أو قاعدة بيانات SQL حقيقية (PostgreSQL/MariaDB/SQLite) بضبط `DB_URL` للإنتاج — مدمجة ومختبرة بمحرك JDBC تجريبي؛ جرّبها على قاعدتك الفعلية قبل التشغيل.

## إعدادات GitHub المطلوبة من صاحب المستودع (لمنع أي تعديل غيرك)
1. **Settings → Branches → Add rule** على `main`: Require a pull request · Require review from Code Owners · Require status checks (Android build + Backend tests) · Require signed commits · Include administrators · Block force pushes · Restrict deletions.
2. **Settings → Collaborators**: لا تُضِف أحدًا بصلاحية Write. الدكتور يكفيه Read (أو الرابط العام).
3. ملف `.github/CODEOWNERS` مضبوط على صاحب المستودع `@ElsayedMousa` — تأكد أن هذا هو اسم المستخدم الفعلي على GitHub (الظاهر في رابط ملفك الشخصي)، وإلا عدّله. فعّل **2FA** على حسابك.
4. **Settings → Code security**: فعّل Dependabot alerts و Secret scanning و Push protection.
5. مفتاح التوقيع (`.jks`) وكلمات المرور: **GitHub Secrets** فقط (`RELEASE_KEYSTORE` وغيرها) — لا تُرفع للمستودع أبدًا.

## الإبلاغ عن ثغرة
افتح Security advisory خاصًا من تبويب Security في المستودع بدل نشرها علنًا.
