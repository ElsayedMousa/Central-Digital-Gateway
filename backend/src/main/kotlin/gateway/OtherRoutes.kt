package gateway

import java.net.URLDecoder
import java.nio.file.Files

/** Community, institute, messaging, files and administration endpoints. */
class OtherRoutes(private val app: App) {
    private val st get() = app.store

    fun register(r: Router) {
        r.post("initiatives") { createInit(it) }
        r.delete("initiatives/{id}") { deleteInit(it) }
        r.post("initiatives/{id}/join") { joinInit(it, true) }
        r.post("initiatives/{id}/leave") { joinInit(it, false) }
        r.post("partners") { createPartner(it) }
        r.put("partners/{id}/status") { partnerStatus(it) }
        r.delete("partners/{id}") { deletePartner(it) }
        r.post("announcements") { createAnnouncement(it) }
        r.delete("announcements/{id}") { deleteAnnouncement(it) }
        r.put("institute/graduates/{id}/verify") { verifyGraduate(it) }
        r.put("institute/companies/{id}/approval") { approveCompany(it) }
        r.put("institute/graduates/{id}") { editGraduate(it) }
        r.post("notifications/read-all") { c -> st.write { st.notifications.values.filter { it.long("userId") == c.myId }.forEach { it["read"] = true } }; noContent() }
        r.post("notifications/{id}/read") { c -> st.write { st.notifications[c.id()]?.takeIf { it.long("userId") == c.myId }?.set("read", true) }; noContent() }
        r.delete("notifications/{id}") { c -> st.write { val n = st.notifications[c.id()]; if (n != null && n.long("userId") == c.myId) st.notifications.remove(n.long("id")) }; noContent() }
        r.delete("notifications") { c -> st.write { st.notifications.values.removeIf { it.long("userId") == c.myId } }; noContent() }
        r.post("enrollments") { enroll(it) }
        r.post("usage") { usage(it) }
        r.post("assistant") { assistant(it) }
        r.post("messages") { sendMessage(it) }
        r.get("messages") { listMessages(it) }
        r.post("files", maxBody = app.cfg.maxFileBytes) { upload(it) }
        r.get("files/{id}") { download(it) }
        r.put("admin/users/{id}") { adminUpdateUser(it) }
        r.delete("admin/users/{id}") { adminDeleteUser(it) }
        r.get("admin/audit") { c -> if (c.role != R.ADMIN) throw forbidden(); ok(app.audit.recent((c.req.query["limit"]?.toIntOrNull() ?: 100).coerceIn(1, 500))) }
    }

    private fun staff(c: Ctx) { if (!R.isStaff(c.role)) throw forbidden() }

    // =============================================================== initiatives
    private fun createInit(c: Ctx): Response {
        if (c.role == R.GRADUATE) throw forbidden()
        val b = c.json()
        val kind = V.oneOf(b, "kind", INIT_KINDS, "النوع"); val cat = V.oneOf(b, "cat", INIT_CATS, "التصنيف")
        val title = V.str(b, "title", 3, 120, "العنوان"); val desc = V.str(b, "desc", 0, 1000, "الوصف"); val date = V.str(b, "date", 0, 60, "الموعد")
        return st.write {
            val i = st.insert(st.initiatives, obj("kind" to kind, "cat" to cat, "title" to title, "desc" to desc, "date" to date, "by" to c.myId, "parts" to ArrayList<Any?>()))
            for (u in st.users.values) if ((u.str("role") == R.GRADUATE || u.str("role") == R.COMPANY) && u.long("id") != c.myId && u.bool("suspended") != true) app.notify(u.long("id")!!, "مبادرة جديدة", title, "init")
            ok(i, 201)
        }
    }

    private fun deleteInit(c: Ctx): Response { staff(c); st.write { st.initiatives.remove(c.id()) ?: throw notFound() }; return noContent() }

    @Suppress("UNCHECKED_CAST")
    private fun joinInit(c: Ctx, join: Boolean): Response {
        if (R.isStaff(c.role)) throw forbidden()
        return st.write {
            val i = st.initiatives[c.id()] ?: throw notFound()
            val parts = i["parts"] as MutableList<Any?>
            if (join) { if (parts.none { it == c.myId }) { parts.add(c.myId); app.notify(c.myId, "تم تسجيل مشاركتك", "«${i.str("title")}»") } }
            else if (parts.removeIf { it == c.myId }) app.notify(c.myId, "تم إلغاء مشاركتك", "«${i.str("title")}»")
            noContent()
        }
    }

    // =============================================================== partners
    private fun createPartner(c: Ctx): Response {
        staff(c); val b = c.json()
        val row = obj("name" to V.str(b, "name", 2, 120, "الاسم"), "kind" to V.oneOf(b, "kind", PARTNER_KINDS, "النوع"), "field" to V.str(b, "field", 0, 100, "مجال العمل"),
            "contact" to V.str(b, "contact", 0, 120, "وسيلة التواصل"), "status" to "نشط")
        return st.write { ok(st.insert(st.partners, row), 201) }
    }
    private fun partnerStatus(c: Ctx): Response {
        staff(c); val s = V.oneOf(c.json(), "status", S.PARTNER, "الحالة")
        return st.write { val p = st.partners[c.id()] ?: throw notFound(); p["status"] = s; ok(p) }
    }
    private fun deletePartner(c: Ctx): Response { staff(c); st.write { st.partners.remove(c.id()) ?: throw notFound() }; return noContent() }

    // =============================================================== announcements (institute)
    private fun createAnnouncement(c: Ctx): Response {
        staff(c); val b = c.json()
        val title = V.str(b, "title", 3, 140, "العنوان"); val body = V.str(b, "body", 3, 3000, "النص"); val aud = V.oneOf(b, "audience", setOf("all", "graduate", "company"), "الجمهور")
        return st.write {
            val a = st.insert(st.announcements, obj("title" to title, "body" to body, "audience" to aud, "by" to c.myId, "ts" to app.clock.now()))
            for (u in st.users.values) {
                val r = u.str("role")!!
                if (u.long("id") == c.myId || u.bool("suspended") == true || R.isStaff(r)) continue
                if (aud == "all" || aud == r) app.notify(u.long("id")!!, "إعلان جديد من المعهد", title, "announce")
            }
            app.audit.log(c.myId, "announcement_create", "ann:${a.long("id")}", c.req.ip, title)
            ok(a, 201)
        }
    }
    private fun deleteAnnouncement(c: Ctx): Response { staff(c); st.write { st.announcements.remove(c.id()) ?: throw notFound() }; return noContent() }

    // =============================================================== institute actions
    private fun verifyGraduate(c: Ctx): Response {
        staff(c); val v = c.json().bool("verified") ?: throw badRequest("invalid_verified", "القيمة مطلوبة")
        return st.write {
            val u = st.users[c.id()]?.takeIf { it.str("role") == R.GRADUATE } ?: throw notFound()
            u["verified"] = v
            app.notify(u.long("id")!!, if (v) "تم اعتماد حسابك من المعهد" else "تم إلغاء اعتماد حسابك", if (v) "يمكنك الآن طلب الوثائق من المعهد" else "تواصل مع المعهد للاستفسار")
            app.audit.log(c.myId, if (v) "graduate_verify" else "graduate_unverify", "user:${u.long("id")}", c.req.ip)
            ok(app.userFull(u))
        }
    }
    private fun approveCompany(c: Ctx): Response {
        staff(c); val v = c.json().bool("approved") ?: throw badRequest("invalid_approved", "القيمة مطلوبة")
        return st.write {
            val u = st.users[c.id()]?.takeIf { it.str("role") == R.COMPANY } ?: throw notFound()
            u["verified"] = v
            app.notify(u.long("id")!!, if (v) "تم اعتماد شركتك من المعهد" else "تم إلغاء اعتماد شركتك", if (v) "يمكنك الآن نشر الوظائف" else "تواصل مع المعهد للاستفسار")
            app.audit.log(c.myId, if (v) "company_approve" else "company_unapprove", "user:${u.long("id")}", c.req.ip)
            ok(app.userFull(u))
        }
    }
    private fun editGraduate(c: Ctx): Response {
        staff(c); val b = c.json()
        val upd = obj("name" to V.str(b, "name", 3, 80, "الاسم"), "phone" to V.str(b, "phone", 0, 11, "رقم الهاتف"), "major" to V.str(b, "major", 0, 80, "القسم"),
            "year" to V.str(b, "year", 0, 4, "سنة التخرج"), "skills" to V.str(b, "skills", 0, 300, "المهارات"))
        if ((upd.str("phone") ?: "").isNotEmpty() && !V.PHONE.matches(upd.str("phone")!!)) throw badRequest("invalid_phone", "رقم الهاتف غير صحيح")
        if ((upd.str("year") ?: "").isNotEmpty() && !V.YEAR.matches(upd.str("year")!!)) throw badRequest("invalid_year", "سنة التخرج غير صحيحة")
        return st.write {
            val u = st.users[c.id()]?.takeIf { it.str("role") == R.GRADUATE } ?: throw notFound()
            u.putAll(upd); app.notify(u.long("id")!!, "تم تحديث بياناتك من المعهد", "راجع بياناتك من «حسابي»")
            ok(app.userFull(u))
        }
    }

    // =============================================================== enrollments / usage
    private fun enroll(c: Ctx): Response {
        if (c.role != R.GRADUATE) throw forbidden()
        val perk = V.oneOf(c.json(), "perkId", PERKS, "الدورة")
        return st.write {
            if (app.completeness(c.me) < 80) throw ApiError(403, "profile_incomplete", "أكمل بياناتك لفتح الميزات الحصرية")
            if (st.enrollments.values.none { it.long("userId") == c.myId && it.str("perkId") == perk }) {
                st.insert(st.enrollments, obj("userId" to c.myId, "perkId" to perk)); app.notify(c.myId, "تم التسجيل", "تم تسجيلك في الدورة")
            }
            noContent()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun usage(c: Ctx): Response {
        val key = (c.json()["key"] as? String ?: "").also { if (!V.KEY.matches(it)) throw badRequest("invalid_key", "مفتاح الخدمة غير صحيح") }
        return st.write {
            val row = st.usage.values.firstOrNull { it.long("userId") == c.myId } ?: st.insert(st.usage, obj("userId" to c.myId, "counts" to Obj()))
            val counts = row["counts"] as Obj
            if (counts.size < 60 || counts.containsKey(key)) counts[key] = ((counts.long(key) ?: 0L) + 1L).coerceAtMost(1_000_000L)
            ok(obj("usage" to counts))
        }
    }

    // =============================================================== assistant (rule based)
    private fun reply(s: String): String? {
        val t = s.lowercase(); fun has(vararg w: String) = w.any { t.contains(it) }
        return when {
            has("مرحبا", "اهلا", "أهلا", "السلام", "hello") -> "أهلًا بك! اسألني عن التسجيل، التقديم على الوظائف، الوثائق، المبادرات أو الدعم."
            has("كلمة المرور", "نسيت", "password") -> "من شاشة الدخول اضغط «نسيت كلمة المرور؟» وأدخل بريدك ثم رمز التأكيد. ولتغييرها من «حسابي» ثم «تغيير كلمة المرور»."
            has("وثيقة", "وثائق", "شهادة", "بيان حالة", "document") -> "من الرئيسية اختر «طلب وثيقة» (متاح للخريج المعتمد من المعهد)، حدد النوع وارفع المستندات المطلوبة، وتابع الحالة من تفاصيل الطلب."
            has("اعتماد", "معتمد") -> "اعتماد الحسابات يتم من المعهد: الخريج المعتمد يمكنه طلب الوثائق، والشركة المعتمدة يمكنها نشر الوظائف."
            has("إعلان", "اعلان") -> "تجد إعلانات المعهد في خدمة «إعلانات المعهد» من الرئيسية."
            has("مبادر", "فعالي", "تطوع") -> "افتح «المبادرات والفعاليات» وسجّل مشاركتك بزر «شارك»، ويمكنك اقتراح فكرة من «اقتراح»."
            has("مقترح", "اقتراح", "فكرة") -> "من «اقتراح» اكتب فكرتك وأرفق ملفًا إن أردت، وستصلك إشعارًا عند رد الإدارة."
            has("بلاغ", "مشكلة", "عطل", "دعم") -> "من «الدعم والبلاغات» اكتب تفاصيل المشكلة وأرفق ملفًا إن لزم، وسيرد عليك مدير النظام."
            has("ترشيح", "توصي", "مناسب") -> "أضف مهاراتك من «تعديل البيانات» لتظهر لك «ترشيحات ذكية» بنسبة التوافق."
            has("سيرة", "مهار", "cv") -> "أضف مهاراتك وسيرتك من «حسابي» لتظهر لك ترشيحات مناسبة."
            has("تقديم", "وظيف", "job") -> "افتح تبويب الوظائف واضغط «تقديم»، وتابع الحالة من «طلباتي»."
            has("إشعار", "اشعار", "تنبيه") -> "تظهر الإشعارات في تبويب «الإشعارات»، اضغط على أي إشعار لفتح صفحته أو احذفه بزر ✕."
            has("شريك", "شركات", "جمعي") -> "تجد قاعدة الشركاء والجمعيات في «الشركاء والجمعيات» مع حالة التعاون."
            has("تقرير", "احصائ", "إحصائ") -> "تقاريرك في «تقريري»، وتقارير الأداء الكاملة متاحة للمعهد ومدير النظام."
            has("تسجيل", "حساب", "register") -> "من شاشة الدخول اختر «إنشاء حساب جديد» ثم حدد خريج أو شركة."
            else -> null
        }
    }

    private fun assistant(c: Ctx): Response {
        val text = V.str(c.json(), "text", 1, 1000, "السؤال")
        val known = reply(text)
        if (known != null) return ok(obj("reply" to known))
        return st.write {
            val t = st.insert(st.tickets, obj("userId" to c.myId, "type" to "استفسار", "text" to text, "status" to S.OPEN, "reply" to "", "file" to "", "ts" to app.clock.now()))
            for (a in app.adminIds()) app.notify(a, "استفسار جديد من ${c.me.str("name")}", text.take(120))
            ok(obj("reply" to "تم تسجيل استفسارك وسيرد عليك مدير النظام.", "ticketId" to t["id"]))
        }
    }

    // =============================================================== messages (private)
    private fun mayChat(a: Obj, b: Obj): Boolean {
        val ra = a.str("role")!!; val rb = b.str("role")!!
        if (R.isStaff(ra) || R.isStaff(rb)) return true
        val (g, co) = if (ra == R.GRADUATE && rb == R.COMPANY) a to b else if (ra == R.COMPANY && rb == R.GRADUATE) b to a else return false
        return st.applications.values.any { ap -> ap.long("userId") == g.long("id") && st.jobs[ap.long("jobId")]?.long("companyId") == co.long("id") }
    }

    private fun sendMessage(c: Ctx): Response {
        val b = c.json(); val to = V.long(b, "to"); val text = V.str(b, "text", 1, 2000, "الرسالة")
        return st.write {
            val peer = st.users[to] ?: throw notFound("المستخدم غير موجود")
            if (to == c.myId || peer.bool("suspended") == true || !mayChat(c.me, peer)) throw forbidden("لا يمكنك مراسلة هذا المستخدم")
            val m = st.insert(st.messages, obj("from" to c.myId, "to" to to, "text" to text, "ts" to app.clock.now()))
            app.notify(to, "رسالة جديدة من ${c.me.str("name")}", text.take(120), "dm:${c.myId}")
            ok(m, 201)
        }
    }

    private fun listMessages(c: Ctx): Response {
        val with = c.req.query["with"]?.toLongOrNull() ?: throw badRequest("invalid_with", "المستخدم مطلوب")
        return st.read { ok(st.messages.values.filter { (it.long("from") == c.myId && it.long("to") == with) || (it.long("from") == with && it.long("to") == c.myId) }) }
    }

    // =============================================================== files
    private fun upload(c: Ctx): Response {
        val raw = c.req.headers["x-file-name"] ?: throw badRequest("missing_name", "اسم الملف مطلوب")
        val name = V.clean(try { URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8) } catch (e: Exception) { throw badRequest("invalid_name", "اسم الملف غير صحيح") })
            .replace('/', '_').replace('\\', '_')
        if (name.isEmpty() || name.length > 150 || name.contains("..")) throw badRequest("invalid_name", "اسم الملف غير صحيح")
        val body = c.req.body
        if (body.isEmpty()) throw badRequest("empty_body", "الملف فارغ")
        if (body.size > app.cfg.maxFileBytes) throw ApiError(413, "payload_too_large", "حجم الملف أكبر من ${app.cfg.maxFileBytes / 1024 / 1024} ميجابايت")
        val mime = Magic.attachmentMime(name, body) ?: throw ApiError(415, "unsupported_media", "الملف غير مدعوم (PDF / Word / صورة فقط)")
        return st.write {
            if (st.files.values.count { it.long("ownerId") == c.myId } >= app.cfg.maxFilesPerUser) throw ApiError(429, "quota", "تجاوزت الحد الأقصى لعدد الملفات")
            val rel = app.crypto.randomHex(16)                         // random on-disk name — user input never touches the path
            Files.write(app.filesDir.resolve(rel), body)
            val f = st.insert(st.files, obj("ownerId" to c.myId, "name" to name, "mime" to mime, "size" to body.size.toLong(), "sha256" to Crypto.sha256Hex(body), "path" to rel, "createdAt" to app.clock.now()))
            ok(obj("id" to f["id"], "name" to name, "size" to body.size.toLong(), "mime" to mime), 201)
        }
    }

    private fun download(c: Ctx): Response {
        val (meta, bytes) = st.read {
            val f = st.files[c.id()] ?: throw notFound()
            val owner = f.long("ownerId") == c.myId
            val companyOk = c.role == R.COMPANY && st.applications.values.any { a ->
                (a.list("files") ?: emptyList()).any { (it as Obj).long("fileId") == f.long("id") } && st.jobs[a.long("jobId")]?.long("companyId") == c.myId }
            val staffOk = (c.role == R.ADMIN) || (c.role == R.INSTITUTE && st.documents.values.any { d -> (d.list("files") ?: emptyList()).any { (it as Obj).long("fileId") == f.long("id") } })
            if (!owner && !companyOk && !staffOk) throw forbidden()
            f to Files.readAllBytes(app.filesDir.resolve(f.str("path")!!))
        }
        val safe = (meta.str("name") ?: "file").replace("\"", "").replace(Regex("[^\\p{L}\\p{N}._ \\-]"), "_")
        return Response(200, bytes, meta.str("mime"), mapOf("Content-Disposition" to "attachment; filename*=UTF-8''" + java.net.URLEncoder.encode(safe, Charsets.UTF_8).replace("+", "%20")))
    }

    // =============================================================== administration
    private fun adminUpdateUser(c: Ctx): Response {
        if (c.role != R.ADMIN) throw forbidden()
        val b = c.json(); val id = c.id()
        val role = if (b.containsKey("role")) V.oneOf(b, "role", R.ALL, "الصلاحية") else null
        val sus = if (b.containsKey("suspended")) (b.bool("suspended") ?: throw badRequest("invalid_suspended", "قيمة غير صحيحة")) else null
        return st.write {
            val u = st.users[id] ?: throw notFound()
            if (id == c.myId && (role != null || sus != null)) throw forbidden("لا يمكنك تعديل صلاحيتك أو إيقاف حسابك")
            if (role != null && role != u.str("role")) {
                if (u.str("role") == R.ADMIN && st.users.values.count { it.str("role") == R.ADMIN } <= 1) throw conflict("last_admin", "لا يمكن إزالة آخر مدير نظام")
                u["role"] = role; st.revokeSessions(id)
                app.notify(id, "تم تغيير صلاحيتك", "أصبحت: $role"); app.audit.log(c.myId, "role_change", "user:$id", c.req.ip, role)
            }
            if (sus != null && sus != (u.bool("suspended") ?: false)) {
                u["suspended"] = sus; if (sus) st.revokeSessions(id)
                app.notify(id, if (sus) "تم إيقاف حسابك" else "تم تفعيل حسابك", "بقرار من مدير النظام"); app.audit.log(c.myId, if (sus) "suspend" else "unsuspend", "user:$id", c.req.ip)
            }
            ok(app.userFull(u))
        }
    }

    private fun adminDeleteUser(c: Ctx): Response {
        if (c.role != R.ADMIN) throw forbidden()
        val id = c.id()
        st.write {
            val u = st.users[id] ?: throw notFound()
            if (id == c.myId) throw forbidden("لا يمكنك حذف حسابك")
            if (u.str("role") == R.ADMIN && st.users.values.count { it.str("role") == R.ADMIN } <= 1) throw conflict("last_admin", "لا يمكن حذف آخر مدير نظام")
            app.deleteUserCascade(id)
        }
        app.audit.log(c.myId, "user_delete", "user:$id", c.req.ip)
        return noContent()
    }
}
