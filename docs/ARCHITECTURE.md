# Architecture

```
┌────────────────────────┐   HTTPS / JSON    ┌───────────────────────────────┐
│ Android (Compose UI)   │ ───────────────▶ │ Backend (Kotlin/JVM + SQL/JDBC) │
│ Screens / MainActivity │  Bearer token     │ Router → Auth/RBAC → Routes    │
│ Repo (state + actions) │ ◀─────────────── │ Store (atomic JSON) · Audit    │
│ ApiClient · Json       │   /bootstrap      │ Mailer · RateLimiter · Files   │
└────────────────────────┘                   └───────────────────────────────┘
```
* **Repo** هو مصدر الحالة الوحيد للواجهة. كل إجراء: `op(done, local, remote)` — محلي في وضع التجربة، أو طلب للسيرفر ثم `GET /bootstrap` لإعادة بناء الحالة (والـ polling كل 20 ثانية للإشعارات).
* **السيرفر هو المرجع**: الصلاحيات، الاعتماد، الإشعارات، وفلترة البيانات حسب الدور تتم عنده؛ الواجهة تعكس فقط.
* الأدوار: `graduate · company · institute · admin` — الشركة لا تنشر قبل اعتماد المعهد، والخريج لا يطلب وثيقة قبل الاعتماد.
* الخدمات الأكثر استخدامًا: `POST /usage {key}` يزيد عدّاد المستخدم؛ الرئيسية تعرض أعلى 6 مفاتيح ثم «كل الخدمات».
* الصورة الشخصية: Photo Picker → تحقق (نوع/حجم) → قص مركزي 512px JPEG → `PUT /me/avatar` (والسيرفر يتحقق من magic bytes).
