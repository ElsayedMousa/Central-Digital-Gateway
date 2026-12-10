package gateway

/**
 * Demo data — created ONLY when SEED_DEMO=true and the database is empty.
 * بيانات تجريبية للعرض فقط (لا تُفعَّل في الإنتاج). الحسابات مطابقة لفولدر credentials/ في المستودع.
 */
object Seed {
    const val GRAD_EMAIL = "grad@gateway.test"; const val GRAD_PASS = "Grad@2026"
    const val COMPANY_EMAIL = "company@gateway.test"; const val COMPANY_PASS = "Comp@2026"
    const val INSTITUTE_EMAIL = "institute@gateway.test"; const val INSTITUTE_PASS = "Inst@2026"
    const val ADMIN_EMAIL = "admin@gateway.test"; const val ADMIN_PASS = "Admin@2026"

    fun run(app: App) = app.store.write {
        val s = app.store
        s.insert(s.users, app.newUser("مدير النظام", ADMIN_EMAIL, ADMIN_PASS, R.ADMIN, verified = true))
        val co = s.insert(s.users, app.newUser("شركة النيل للبرمجة", COMPANY_EMAIL, COMPANY_PASS, R.COMPANY, verified = true,
            extra = mapOf("field" to "تكنولوجيا المعلومات", "loc" to "المنصورة", "desc" to "شركة برمجيات متخصصة في تطوير الويب والتطبيقات")))
        s.insert(s.users, app.newUser("معهد مصر العالي للتجارة والحاسبات بالمنصورة", INSTITUTE_EMAIL, INSTITUTE_PASS, R.INSTITUTE, verified = true,
            extra = mapOf("loc" to "المنصورة")))
        s.insert(s.users, app.newUser("السيد محمد محمد احمد محمد موسي", GRAD_EMAIL, GRAD_PASS, R.GRADUATE, verified = true,
            extra = mapOf("skills" to "html, css, javascript, sql", "cv" to "خريج علوم حاسب أبحث عن فرصة في تطوير الواجهات", "cvFile" to "cv-mohamed.pdf",
                "phone" to "01021435570", "major" to "علوم الحاسب", "year" to "2026")))
        val cid = co.long("id")!!
        s.insert(s.jobs, obj("companyId" to cid, "title" to "مطور واجهات أمامية", "desc" to "تطوير واجهات ويب حديثة", "loc" to "المنصورة", "skills" to "html, css, javascript", "createdAt" to app.clock.now()))
        s.insert(s.jobs, obj("companyId" to cid, "title" to "محلل أنظمة", "desc" to "تحليل المتطلبات ورسم المخططات", "loc" to "القاهرة", "skills" to "uml, sql, تحليل", "createdAt" to app.clock.now()))
        s.insert(s.initiatives, obj("kind" to "مبادرة", "cat" to "اجتماعي", "title" to "حملة تنظيف المعهد", "desc" to "مبادرة تطوعية لتنظيف المعهد وزراعة الأشجار", "date" to "الأسبوع القادم", "by" to 3L, "parts" to ArrayList<Any?>()))
        s.insert(s.initiatives, obj("kind" to "فعالية", "cat" to "اجتماعي", "title" to "ملتقى التوظيف السنوي", "desc" to "فعالية تجمع الخريجين بالشركات", "date" to "الشهر القادم", "by" to 3L, "parts" to ArrayList<Any?>()))
        s.insert(s.partners, obj("name" to "شركة الدلتا للتقنية", "kind" to "شركة", "field" to "تكنولوجيا المعلومات", "contact" to "info@delta.example", "status" to "نشط"))
        s.insert(s.partners, obj("name" to "جمعية خريجي المنصورة", "kind" to "جمعية خاصة", "field" to "تنمية مجتمعية", "contact" to "01000000000", "status" to "نشط"))
        s.insert(s.announcements, obj("title" to "بدء التسجيل لملتقى التوظيف السنوي", "body" to "يسر المعهد الإعلان عن فتح باب التسجيل لملتقى التوظيف السنوي. سجّل مشاركتك من المبادرات والفعاليات.", "audience" to "all", "by" to 3L, "ts" to app.clock.now()))
        s.insert(s.announcements, obj("title" to "مواعيد استخراج الوثائق", "body" to "يمكن للخريجين المعتمدين طلب بيان الحالة وشهادة التخرج إلكترونيًا من خدمة «طلب وثيقة»، ويتم الاستلام من شؤون الخريجين بالمعهد.", "audience" to "graduate", "by" to 3L, "ts" to app.clock.now() - 3_600_000))
    }
}
