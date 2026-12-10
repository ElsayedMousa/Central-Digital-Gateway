package com.graduates.app

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.security.MessageDigest
import kotlin.coroutines.CoroutineContext

fun h(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
fun today(): String = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.US).format(java.util.Date())

/** تخزين محلي بسيط (يُنفَّذ في MainActivity بـ SharedPreferences و filesDir). */
interface Persist { fun get(k: String): String?; fun put(k: String, v: String?); fun readBytes(k: String): ByteArray?; fun writeBytes(k: String, b: ByteArray?) }
class MemoryPersist : Persist {
    private val m = HashMap<String, String>(); private val b = HashMap<String, ByteArray>()
    override fun get(k: String) = m[k]
    override fun put(k: String, v: String?) { if (v == null) m.remove(k) else m[k] = v }
    override fun readBytes(k: String) = b[k]
    override fun writeBytes(k: String, bytes: ByteArray?) { if (bytes == null) b.remove(k) else b[k] = bytes }
}

/**
 * مخزن الحالة الوحيد للتطبيق (الشاشات تقرأ منه فقط وتنفّذ الإجراءات عبر دوال Repo).
 *  - وضع التجربة (API_BASE_URL فارغ): كل شيء محلي في الذاكرة ببيانات تجريبية.
 *  - الوضع الفعلي (API_BASE_URL = عنوان سيرفر المعهد): كل إجراء يُرسل للسيرفر، ثم تُجلب اللقطة الكاملة /bootstrap
 *    ويعيد التطبيق بناء القوائم منها. السيرفر هو المرجع الوحيد للصلاحيات والإشعارات.
 */
object Repo {
    // ---------------------------------------------------------------- إعدادات التشغيل
    var persist: Persist = MemoryPersist()
    var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    var ui: CoroutineContext = Dispatchers.Main
    var apiBase: String = ""
    val online: Boolean get() = apiBase.isNotBlank()
    private var api: ApiClient? = null
    private var token: String? = null          // الرمز في الذاكرة فقط — لا يُكتب على القرص
    private var resetToken: String? = null
    private var poll: kotlinx.coroutines.Job? = null

    fun configure(base: String, persist: Persist, scope: CoroutineScope, ui: CoroutineContext) {
        this.apiBase = base.trim(); this.persist = persist; this.scope = scope; this.ui = ui
        api = if (online) ApiClient(this.apiBase) { token } else null
        if (!online) seedDemo()
    }

    // ---------------------------------------------------------------- الحالة
    val users = mutableStateListOf<User>(); val jobs = mutableStateListOf<Job>()
    val reqs = mutableStateListOf<Req>(); val notes = mutableStateListOf<Note>(); val docs = mutableStateListOf<Doc>()
    val sugs = mutableStateListOf<Sug>(); val dms = mutableStateListOf<Dm>(); val tickets = mutableStateListOf<Ticket>()
    val fbs = mutableStateListOf<Fb>(); val enr = mutableStateListOf<String>(); val anns = mutableStateListOf<Ann>()
    val inits = mutableStateListOf<Init>(); val partners = mutableStateListOf<Partner>()
    val msgs = mutableStateListOf(false to "مرحبًا بك! اسألني عن التسجيل أو التقديم أو السيرة الذاتية.")
    val usage = mutableStateMapOf<String, Int>()
    val avatars = mutableStateMapOf<Int, ByteArray>(); private val avatarVer = HashMap<Int, Long>()
    var me by mutableStateOf<User?>(null); var dark by mutableStateOf(false); var lang by mutableStateOf("ar")
    var splash by mutableStateOf(true); var tab by mutableIntStateOf(0); var sub by mutableStateOf<String?>(null)
    var toastMsg by mutableStateOf<String?>(null); var confirm by mutableStateOf<Pair<String, () -> Unit>?>(null)
    var busy by mutableStateOf(false)
    var lastId = 0                              // رقم آخر عنصر أُنشئ (للانتقال لتفاصيله)
    private var nid = 100
    fun id() = nid++
    fun ask(m: String, f: () -> Unit) { confirm = m to f }
    fun toast(m: String) { toastMsg = m }

    // ---------------------------------------------------------------- مساعدات
    fun admins() = users.filter { it.role == Role.ADMIN }
    fun staff() = users.filter { it.role == Role.ADMIN || it.role == Role.INSTITUTE }
    fun isStaff(u: User?) = u != null && (u.role == Role.ADMIN || u.role == Role.INSTITUTE)
    fun go(i: Int) { sub = null; tab = i }
    fun goLink(l: String) { if (l.startsWith("tab:")) go(l.substring(4).toIntOrNull() ?: 0) else sub = l }
    fun tok(s: String) = s.split(",", "،", " ").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    fun score(u: User, j: Job): Int { val b = tok(j.skills); return if (b.isEmpty()) 0 else tok(u.skills).intersect(b).size * 100 / b.size }
    fun jobOf(id: Int) = jobs.firstOrNull { it.id == id } ?: Job(0, 0, "—", "", "", "")
    fun userOf(id: Int) = users.firstOrNull { it.id == id } ?: User(0, "—", "", "", Role.GRADUATE)
    fun completeness(u: User): Int = listOf(u.name, u.phone, u.major, u.year, u.skills, u.cv, u.cvFile).count { it.isNotBlank() } * 100 / 7
    fun updateUser(u: User) { val i = users.indexOfFirst { it.id == u.id }; if (i >= 0) users[i] = u; if (me?.id == u.id) me = u }

    /** إشعار محلي (وضع التجربة فقط). في الوضع الفعلي يُنشئ السيرفر الإشعارات. */
    fun notify(uid: Int, t: String, b: String, link: String? = null) { notes.add(0, Note(uid, t, b, link, id = id())); if (me?.id == uid) toastMsg = t }

    // ---------------------------------------------------------------- تشغيل الإجراءات
    private suspend fun <T> io(f: () -> T): T = withContext(Dispatchers.IO) { f() }
    private fun need(): ApiClient = api ?: throw ApiException("offline", "السيرفر غير مُعدّ", 0)

    /** يشغّل إجراءً شبكيًا ثم يستدعي done على خيط الواجهة (null = نجاح). */
    private fun run(done: (String?) -> Unit, block: suspend () -> Unit) {
        busy = true
        scope.launch(ui) {
            val err = try { block(); null }
            catch (e: ApiException) { if (e.status == 401 && token != null && e.code != "bad_credentials") { expire() }; e.msg }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { "تعذر إتمام العملية، حاول مرة أخرى" }
            busy = false; done(err)
        }
    }
    /** محلي في التجربة / عن بُعد + مزامنة في الوضع الفعلي. */
    private fun op(done: (String?) -> Unit, local: () -> String?, remote: suspend () -> Unit) {
        if (!online) done(local()) else run(done) { remote(); syncNow() }
    }
    private suspend fun call(method: String, path: String, body: Any? = null): Obj = io { need().json(method, path, body) }

    private fun expire() { clearSession(); toastMsg = "انتهت الجلسة، سجّل الدخول مرة أخرى" }
    private fun clearSession() {
        poll?.cancel(); token = null; me = null; sub = null; tab = 0
        usage.clear()
        if (online) { listOf(users, jobs, reqs, notes, docs, sugs, dms, tickets, fbs, anns, inits, partners).forEach { (it as MutableList<*>).clear() }
            enr.clear(); avatars.clear(); avatarVer.clear() }   // التجربة: البيانات المحلية تبقى بعد الخروج
    }

    // ---------------------------------------------------------------- المزامنة (الوضع الفعلي)
    suspend fun syncNow() {
        val o = call("GET", "/bootstrap")
        withContext(ui) { applySnapshot(o) }
    }

    private fun iv(o: Obj, k: String) = (o.long(k) ?: 0L).toInt()
    private fun s(o: Obj, k: String) = o.str(k) ?: ""
    private fun fileRefs(l: List<Any?>?): Files = (l ?: emptyList()).mapNotNull { (it as? Obj)?.let { f -> FileRef(s(f, "label"), s(f, "name"), iv(f, "fileId")) } }
    private fun userOf(o: Obj) = User(iv(o, "id"), s(o, "name"), s(o, "email"), "", Role.of(o.str("role")), s(o, "skills"), s(o, "cv"), s(o, "cvFile"), s(o, "field"), s(o, "loc"),
        o.bool("suspended") == true, s(o, "phone"), s(o, "major"), s(o, "year"), s(o, "desc"), o.bool("verified") == true, o.long("avatarVersion") ?: 0L)

    private fun applySnapshot(o: Obj) {
        val before = notes.map { it.id }.toSet()
        fun <T> fill(l: MutableList<T>, key: String, f: (Obj) -> T) { l.clear(); (o.list(key) ?: emptyList()).forEach { (it as? Obj)?.let { r -> l.add(f(r)) } } }
        o.map("me")?.let { me = userOf(it) }
        fill(users, "users") { userOf(it) }
        fill(jobs, "jobs") { Job(iv(it, "id"), iv(it, "companyId"), s(it, "title"), s(it, "desc"), s(it, "loc"), s(it, "skills")) }
        fill(reqs, "applications") { Req(iv(it, "id"), iv(it, "jobId"), iv(it, "userId"), s(it, "status"), fileRefs(it.list("files")), s(it, "date")) }
        fill(notes, "notifications") { Note(iv(it, "userId"), s(it, "title"), s(it, "body"), it.str("link"), it.bool("read") == true, it.long("ts") ?: 0L, iv(it, "id")) }
        fill(docs, "documents") { Doc(iv(it, "id"), iv(it, "userId"), s(it, "type"), s(it, "status"), fileRefs(it.list("files"))) }
        fill(sugs, "suggestions") { Sug(iv(it, "id"), iv(it, "userId"), s(it, "userName"), s(it, "text"), s(it, "file"), s(it, "reply")) }
        fill(dms, "messages") { Dm(iv(it, "from"), iv(it, "to"), s(it, "text"), it.long("ts") ?: 0L) }
        fill(tickets, "tickets") { Ticket(iv(it, "id"), iv(it, "userId"), s(it, "type"), s(it, "text"), s(it, "status"), s(it, "reply"), s(it, "file")) }
        fill(fbs, "feedback") { Fb(iv(it, "userId"), s(it, "by"), s(it, "job"), iv(it, "score"), s(it, "text"), iv(it, "applicationId")) }
        fill(inits, "initiatives") { r -> val parts = (r.list("parts") ?: emptyList()).mapNotNull { (it as? Long)?.toInt() }
            Init(iv(r, "id"), s(r, "kind"), s(r, "cat"), s(r, "title"), s(r, "desc"), s(r, "date"), parts, iv(r, "partCount")) }
        fill(partners, "partners") { Partner(iv(it, "id"), s(it, "name"), s(it, "kind"), s(it, "field"), s(it, "contact"), s(it, "status")) }
        fill(anns, "announcements") { Ann(iv(it, "id"), s(it, "title"), s(it, "body"), s(it, "audience"), it.long("ts") ?: 0L) }
        enr.clear(); (o.list("enrollments") ?: emptyList()).forEach { (it as? String)?.let { p -> enr.add("${me?.id}$p") } }
        usage.clear(); o.map("usage")?.forEach { (k, v) -> (v as? Long)?.let { usage[k] = it.toInt() } }
        val fresh = notes.firstOrNull { it.id !in before && !it.read && it.uid == me?.id }
        if (before.isNotEmpty() && fresh != null) toastMsg = fresh.t
        me?.let { ensureAvatar(it) }
    }

    private fun startPolling() {
        poll?.cancel()
        poll = scope.launch(ui) { while (isActive && token != null) { delay(20_000); try { syncNow() } catch (e: ApiException) { if (e.status == 401) { expire(); break } } catch (e: Exception) { } } }
    }

    // ---------------------------------------------------------------- الدخول والحساب
    private fun afterLogin() { tab = 0; sub = null; loadUsageLocal(); me?.let { ensureAvatar(it) }; if (online) startPolling() }

    fun login(e: String, p: String, r: Role, done: (String?) -> Unit) {
        if (!online) {
            val u = users.firstOrNull { it.email.equals(e.trim(), true) && it.pass == h(p) } ?: return done("بيانات الدخول غير صحيحة")
            if (u.sus) return done("الحساب موقوف، تواصل مع الإدارة")
            if (u.role != r) return done("نوع الحساب غير مطابق، اختر نوع حسابك")
            me = u; afterLogin(); return done(null)
        }
        if (!Policy.EMAIL.matches(e.trim())) return done("أدخل بريدًا إلكترونيًا صحيحًا")
        run(done) { val o = call("POST", "/auth/login", obj("email" to e.trim(), "password" to p, "role" to r.api)); token = o.str("token"); syncNow(); afterLogin() }
    }

    fun register(n: String, e: String, p: String, r: Role, done: (String?) -> Unit) {
        if (n.trim().length < 3) return done("أدخل الاسم الكامل (3 أحرف على الأقل)")
        if (!Policy.EMAIL.matches(e.trim())) return done("أدخل بريدًا إلكترونيًا صحيحًا")
        Policy.passwordProblem(p)?.let { return done(it) }
        if (!online) {
            if (users.any { it.email.equals(e.trim(), true) }) return done("هذا البريد مسجّل بالفعل")
            val u = User(id(), n.trim(), e.trim(), h(p), r); users.add(u); notify(u.id, "مرحبًا بك", "تم إنشاء حسابك بنجاح")
            staff().forEach { notify(it.id, if (r == Role.COMPANY) "شركة جديدة بانتظار الاعتماد" else "خريج جديد بانتظار الاعتماد", u.name, if (r == Role.COMPANY) "approvals" else "grads") }
            me = u; afterLogin(); return done(null)
        }
        run(done) { val o = call("POST", "/auth/register", obj("name" to n.trim(), "email" to e.trim(), "password" to p, "role" to r.api)); token = o.str("token"); syncNow(); afterLogin() }
    }

    fun logout() {
        if (online && token != null) { val a = api; scope.launch(Dispatchers.IO) { try { a?.json("POST", "/auth/logout", obj()) } catch (_: Exception) { } } }
        clearSession()
    }

    /** استرداد كلمة المرور. في التجربة الرمز 482915؛ في الفعلي يصل للبريد (devCode يظهر فقط لو فعّله السيرفر للتجربة). */
    fun forgot(email: String, done: (String?, String?) -> Unit) {
        if (!Policy.EMAIL.matches(email.trim())) return done("أدخل بريدًا إلكترونيًا صحيحًا", null)
        if (!online) return done(null, "482915")
        run({ if (it != null) done(it, null) }) { val o = call("POST", "/auth/forgot", obj("email" to email.trim())); done(null, o.str("devCode")) }
    }
    fun verifyCode(email: String, code: String, done: (String?) -> Unit) {
        if (!online) return done(if (code.trim() == "482915" && users.any { it.email.equals(email.trim(), true) }) null else "الرمز غير صحيح")
        run(done) { val o = call("POST", "/auth/verify-code", obj("email" to email.trim(), "code" to code.trim())); resetToken = o.str("resetToken") }
    }
    fun resetPassword(email: String, np: String, done: (String?) -> Unit) {
        Policy.passwordProblem(np)?.let { return done(it) }
        if (!online) { val u = users.firstOrNull { it.email.equals(email.trim(), true) } ?: return done("الرمز غير صحيح"); updateUser(u.copy(pass = h(np))); return done(null) }
        run(done) { call("POST", "/auth/reset", obj("resetToken" to (resetToken ?: ""), "newPassword" to np)); resetToken = null }
    }
    fun changePassword(cur: String, np: String, done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل")
        Policy.passwordProblem(np)?.let { return done(it) }
        if (!online) {
            if (h(cur) != u.pass) return done("كلمة المرور الحالية غير صحيحة")
            if (cur == np) return done("كلمة المرور الجديدة يجب أن تختلف عن الحالية")
            updateUser(u.copy(pass = h(np))); notify(u.id, "تم تغيير كلمة المرور", "تم تحديث كلمة المرور بنجاح"); return done(null)
        }
        op(done, { null }) { call("PUT", "/me/password", obj("current" to cur, "new" to np)) }
    }

    fun updateMe(u: User, done: (String?) -> Unit) {
        if (u.phone.isNotBlank() && !Policy.PHONE.matches(u.phone.trim())) return done("رقم الهاتف غير صحيح (11 رقمًا يبدأ بـ 01)")
        op(done, { updateUser(u); notify(u.id, "تم حفظ البيانات", "تم تحديث بياناتك بنجاح"); null }) {
            call("PUT", "/me", obj("name" to u.name, "phone" to u.phone.trim(), "major" to u.major, "year" to u.year, "skills" to u.skills, "cv" to u.cv, "cvFile" to u.cvFile,
                "field" to u.field, "loc" to u.loc, "desc" to u.desc)) }
    }

    // ---------------------------------------------------------------- الصورة الشخصية
    fun avatarKey(u: User) = "avatar_${u.email.lowercase()}"
    fun setAvatar(bytes: ByteArray, done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل")
        if (bytes.size > Policy.MAX_AVATAR) return done("حجم الصورة أكبر من 2 ميجابايت")
        if (!online) { persist.writeBytes(avatarKey(u), bytes); val v = System.currentTimeMillis(); avatars[u.id] = bytes; avatarVer[u.id] = v; updateUser(u.copy(avatarV = v))
            notify(u.id, "تم تحديث الصورة الشخصية", "ظهرت صورتك في حسابك"); return done(null) }
        run(done) { io { need().call("PUT", "/me/avatar", raw = bytes, contentType = "image/jpeg") }; avatars[u.id] = bytes; syncNow(); me?.let { avatarVer[u.id] = it.avatarV } }
    }
    fun removeAvatar(done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل")
        if (!online) { persist.writeBytes(avatarKey(u), null); avatars.remove(u.id); avatarVer.remove(u.id); updateUser(u.copy(avatarV = 0L)); return done(null) }
        run(done) { io { need().call("DELETE", "/me/avatar") }; avatars.remove(u.id); avatarVer.remove(u.id); syncNow() }
    }
    /** يجلب صورة المستخدم عند الحاجة (من السيرفر أو من التخزين المحلي في التجربة). */
    fun ensureAvatar(u: User) {
        if (u.avatarV <= 0L) { if (avatars.containsKey(u.id) && avatarVer[u.id] != null && u.avatarV == 0L) { avatars.remove(u.id); avatarVer.remove(u.id) }; return }
        if (avatarVer[u.id] == u.avatarV && avatars.containsKey(u.id)) return
        if (!online) { persist.readBytes(avatarKey(u))?.let { avatars[u.id] = it; avatarVer[u.id] = u.avatarV }; return }
        avatarVer[u.id] = u.avatarV
        scope.launch(ui) { try { val r = io { need().call("GET", "/users/${u.id}/avatar") }; avatars[u.id] = r.bytes } catch (e: Exception) { avatarVer.remove(u.id) } }
    }

    // ---------------------------------------------------------------- الملفات
    private val cvIds = HashMap<String, Int>()
    fun myCv(): FileRef? { val u = me ?: return null; return if (u.cvFile.isBlank()) null else FileRef("السيرة الذاتية", u.cvFile, cvIds[u.email] ?: persist.get("cvid_${u.email}")?.toIntOrNull() ?: 0) }
    fun rememberCv(id: Int) { val u = me ?: return; cvIds[u.email] = id; persist.put("cvid_${u.email}", id.toString()) }
    /** رفع ملف (PDF/Word/صورة ≤ 5MB). ينجح بإرجاع رقم الملف (0 في التجربة). */
    fun upload(name: String, bytes: ByteArray, done: (Int, String?) -> Unit) {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in Policy.FILE_EXT) return done(0, "الملف غير مدعوم (PDF / Word / صورة فقط)")
        if (bytes.size > Policy.MAX_FILE) return done(0, "حجم الملف أكبر من 5 ميجابايت")
        if (bytes.isEmpty()) return done(0, "الملف فارغ")
        if (!online) return done(0, null)
        var fid = 0
        run({ done(fid, it) }) { val r = io { need().call("POST", "/files", raw = bytes, headers = mapOf("X-File-Name" to java.net.URLEncoder.encode(name, "UTF-8"))) }
            fid = ((Json.parse(r.text) as Obj).long("id") ?: 0L).toInt() }
    }
    fun download(fileId: Int, done: (ByteArray?, String?) -> Unit) {
        if (!online || fileId <= 0) return done(null, "الملف غير متاح للتنزيل في وضع التجربة")
        var out: ByteArray? = null
        run({ done(out, it) }) { out = io { need().call("GET", "/files/$fileId").bytes } }
    }

    // ---------------------------------------------------------------- الخدمات الأكثر استخدامًا
    private fun usageKey() = "usage_${me?.email?.lowercase()}"
    private fun loadUsageLocal() {
        if (online) return
        usage.clear(); persist.get(usageKey())?.split(";")?.forEach { p -> val kv = p.split("="); if (kv.size == 2) kv[1].toIntOrNull()?.let { usage[kv[0]] = it } }
    }
    /** يُسجّل استخدام خدمة (يُستدعى كلما فُتحت شاشتها). */
    fun track(key: String) {
        if (me == null || key.isBlank()) return
        usage[key] = (usage[key] ?: 0) + 1
        if (!online) persist.put(usageKey(), usage.entries.joinToString(";") { "${it.key}=${it.value}" })
        else { val a = api; scope.launch(Dispatchers.IO) { try { a?.json("POST", "/usage", obj("key" to key)) } catch (_: Exception) { } } }
    }

    // ---------------------------------------------------------------- الوظائف والطلبات
    fun addJob(c: User, t: String, d: String, l: String, k: String, done: (String?) -> Unit) {
        if (t.trim().length < 3) return done("اكتب مسمى الوظيفة (3 أحرف على الأقل)")
        op(done, {
            if (!c.verified) return@op "حسابك قيد اعتماد المعهد — لا يمكنك نشر وظائف قبل الاعتماد"
            val j = Job(id(), c.id, t.trim(), d, l, k); jobs.add(j)
            users.filter { it.role == Role.GRADUATE && score(it, j) > 0 }.forEach { notify(it.id, "وظيفة جديدة تناسبك", "«${j.title}» — توافق ${score(it, j)}%", "job:${j.id}") }; null
        }) { call("POST", "/jobs", obj("title" to t.trim(), "desc" to d, "loc" to l, "skills" to k)) }
    }
    fun updateJob(j: Job, t: String, d: String, l: String, k: String, done: (String?) -> Unit) = op(done, {
        val i = jobs.indexOfFirst { it.id == j.id }; if (i >= 0) jobs[i] = j.copy(title = t, desc = d, loc = l, skills = k); null
    }) { call("PUT", "/jobs/${j.id}", obj("title" to t.trim(), "desc" to d, "loc" to l, "skills" to k)) }
    fun deleteJob(j: Job, done: (String?) -> Unit = {}) = op(done, { jobs.removeAll { it.id == j.id }; reqs.removeAll { it.jobId == j.id }; null }) { call("DELETE", "/jobs/${j.id}") }
    fun invite(u: User, j: Job, by: User, done: (String?) -> Unit = {}) = op(done, {
        notify(u.id, "دعوة للتقديم من ${by.name}", "«${j.title}»", "job:${j.id}"); notify(by.id, "تم إرسال الدعوة", u.name); null
    }) { call("POST", "/jobs/${j.id}/invite", obj("userId" to u.id)) }

    private fun fileJson(f: Files) = f.map { obj("label" to it.first, "name" to it.second).also { m -> if (it.id > 0) m["fileId"] = it.id } }

    fun apply(j: Job, files: Files, done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل")
        if (files.isEmpty()) return done("ارفع السيرة الذاتية أولًا")
        if (!online) {
            if (reqs.any { it.jobId == j.id && it.userId == u.id }) return done("قدّمت على هذه الوظيفة من قبل")
            val r = Req(id(), j.id, u.id, files = files, date = today()); reqs.add(r); lastId = r.id
            notify(u.id, "تم تقديم طلبك", "التقديم على «${j.title}» قيد المراجعة", "rq:${r.id}"); notify(j.companyId, "طلب توظيف جديد", "${u.name} قدّم على «${j.title}»", "tab:2"); return done(null)
        }
        run(done) { val o = call("POST", "/applications", obj("jobId" to j.id, "files" to fileJson(files))); lastId = iv(o, "id"); syncNow() }
    }
    fun setStatus(r: Req, st: String, done: (String?) -> Unit = {}) = op(done, {
        val i = reqs.indexOfFirst { it.id == r.id }; if (i >= 0) { reqs[i] = reqs[i].copy(status = st)
            notify(r.userId, "تم تحديث حالة طلبك", "طلبك على «${jobOf(r.jobId).title}» أصبح: $st", "rq:${r.id}") }; null
    }) { call("PUT", "/applications/${r.id}/status", obj("status" to st)) }
    fun cancelReq(r: Req, done: (String?) -> Unit = {}) = op(done, { reqs.removeAll { it.id == r.id }; null }) { call("DELETE", "/applications/${r.id}") }

    // ---------------------------------------------------------------- الوثائق (يُصدرها المعهد)
    fun requestDoc(type: String, files: Files, done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل")
        if (!online) {
            if (!u.verified) return done("لا يمكن طلب وثيقة قبل اعتماد المعهد لحسابك")
            val d = Doc(id(), u.id, type, files = files); docs.add(d); lastId = d.id; notify(u.id, "تم تقديم طلب وثيقة", "طلبك قيد المراجعة", "dd:${d.id}")
            staff().forEach { notify(it.id, "طلب وثيقة جديد", u.name, "dd:${d.id}") }; return done(null)
        }
        run(done) { val o = call("POST", "/documents", obj("type" to type, "files" to fileJson(files))); lastId = iv(o, "id"); syncNow() }
    }
    fun setDoc(d: Doc, st: String, done: (String?) -> Unit = {}) = op(done, {
        val i = docs.indexOfFirst { it.id == d.id }; if (i >= 0) { docs[i] = docs[i].copy(status = st); notify(d.uid, "تحديث طلب الوثيقة", "طلب «${d.type}» أصبح: $st", "dd:${d.id}") }; null
    }) { call("PUT", "/documents/${d.id}/status", obj("status" to st)) }
    fun cancelDoc(d: Doc, done: (String?) -> Unit = {}) = op(done, { docs.removeAll { it.id == d.id }; null }) { call("DELETE", "/documents/${d.id}") }

    // ---------------------------------------------------------------- المقترحات والبلاغات والتقييم
    fun suggest(t: String, f: String, done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل"); if (t.trim().length < 3) return done("اكتب مقترحك")
        op(done, { sugs.add(0, Sug(id(), u.id, u.name, t, f)); notify(u.id, "شكرًا لمقترحك", "تم إرسال مقترحك لإدارة المعهد"); staff().forEach { notify(it.id, "مقترح جديد من ${u.name}", t) }; null }) {
            call("POST", "/suggestions", obj("text" to t.trim(), "file" to f)) }
    }
    fun replySug(x: Sug, reply: String, done: (String?) -> Unit = {}) = op(done, { val i = sugs.indexOfFirst { it.id == x.id }; if (i >= 0) { sugs[i] = x.copy(reply = reply); notify(x.uid, "تم الرد على مقترحك", reply) }; null }) {
        call("PUT", "/suggestions/${x.id}/reply", obj("reply" to reply)) }
    fun addTicket(type: String, t: String, f: String, done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل"); if (t.trim().length < 3) return done("اكتب تفاصيل البلاغ")
        op(done, { val k = Ticket(id(), u.id, type, t, f = f); tickets.add(0, k); lastId = k.id; admins().forEach { notify(it.id, "بلاغ جديد من ${u.name}", type, "tkd:${k.id}") }; notify(u.id, "تم استلام بلاغك", "رقم ${k.id}", "tkd:${k.id}"); null }) {
            val o = call("POST", "/tickets", obj("type" to type, "text" to t.trim(), "file" to f)); lastId = iv(o, "id") }
    }
    fun replyTicket(k: Ticket, r: String, done: (String?) -> Unit = {}) = op(done, { val i = tickets.indexOfFirst { it.id == k.id }; if (i >= 0) { tickets[i] = k.copy(reply = r, status = "تم الرد"); notify(k.uid, "تم الرد على بلاغك", r, "tkd:${k.id}") }; null }) {
        call("PUT", "/tickets/${k.id}/reply", obj("reply" to r)) }
    fun closeTicket(k: Ticket, done: (String?) -> Unit = {}) = op(done, { val i = tickets.indexOfFirst { it.id == k.id }; if (i >= 0) tickets[i] = k.copy(status = "مغلق"); null }) { call("PUT", "/tickets/${k.id}/close", obj()) }
    fun rate(r: Req, score: Int, t: String, done: (String?) -> Unit) {
        val u = me ?: return done("غير مسجّل")
        op(done, { fbs.add(Fb(r.userId, u.name, jobOf(r.jobId).title, score, t, r.id)); notify(r.userId, "تقييم جديد من ${u.name}", "قيّمك على «${jobOf(r.jobId).title}»"); staff().forEach { notify(it.id, "تغذية راجعة جديدة", u.name) }; null }) {
            call("POST", "/feedback", obj("applicationId" to r.id, "score" to score, "text" to t)) }
    }

    // ---------------------------------------------------------------- المبادرات والشركاء والإعلانات
    fun addInit(kind: String, cat: String, t: String, d: String, date: String, done: (String?) -> Unit) {
        if (t.trim().length < 3) return done("اكتب عنوانًا (3 أحرف على الأقل)")
        op(done, { inits.add(Init(id(), kind, cat, t, d, date)); users.filter { it.role == Role.GRADUATE || it.role == Role.COMPANY }.forEach { notify(it.id, "مبادرة جديدة", t, "init") }; null }) {
            call("POST", "/initiatives", obj("kind" to kind, "cat" to cat, "title" to t.trim(), "desc" to d, "date" to date)) }
    }
    fun deleteInit(x: Init, done: (String?) -> Unit = {}) = op(done, { inits.removeAll { it.id == x.id }; null }) { call("DELETE", "/initiatives/${x.id}") }
    fun joinInit(x: Init, join: Boolean, done: (String?) -> Unit = {}) {
        val u = me ?: return
        op(done, { val k = inits.indexOfFirst { it.id == x.id }
            if (k >= 0) { inits[k] = if (join) x.copy(parts = x.parts + u.id, count = x.count + 1) else x.copy(parts = x.parts - u.id, count = (x.count - 1).coerceAtLeast(0)) }
            notify(u.id, if (join) "تم تسجيل مشاركتك" else "تم إلغاء مشاركتك", "«${x.title}»"); null }) { call("POST", "/initiatives/${x.id}/${if (join) "join" else "leave"}", obj()) }
    }
    fun addPartner(kind: String, n: String, f: String, c: String, done: (String?) -> Unit = {}) {
        if (n.trim().length < 2) return done("اكتب اسم الشريك")
        op(done, { partners.add(Partner(id(), n, kind, f, c)); null }) { call("POST", "/partners", obj("name" to n.trim(), "kind" to kind, "field" to f, "contact" to c)) }
    }
    fun cyclePartner(p: Partner, done: (String?) -> Unit = {}) {
        val order = listOf("نشط", "قيد التفاوض", "منتهي"); val next = order[(order.indexOf(p.st) + 1) % 3]
        op(done, { val i = partners.indexOfFirst { it.id == p.id }; if (i >= 0) partners[i] = p.copy(st = next); null }) { call("PUT", "/partners/${p.id}/status", obj("status" to next)) }
    }
    fun deletePartner(p: Partner, done: (String?) -> Unit = {}) = op(done, { partners.removeAll { it.id == p.id }; null }) { call("DELETE", "/partners/${p.id}") }

    fun announce(t: String, b: String, aud: String, done: (String?) -> Unit) {
        if (t.trim().length < 3 || b.trim().length < 3) return done("اكتب عنوان الإعلان ونصه")
        op(done, { anns.add(0, Ann(id(), t, b, aud)); users.filter { (it.role == Role.GRADUATE || it.role == Role.COMPANY) && (aud == "all" || aud == it.role.api) }
            .forEach { notify(it.id, "إعلان جديد من المعهد", t, "announce") }; null }) { call("POST", "/announcements", obj("title" to t.trim(), "body" to b.trim(), "audience" to aud)) }
    }
    fun deleteAnn(a: Ann, done: (String?) -> Unit = {}) = op(done, { anns.removeAll { it.id == a.id }; null }) { call("DELETE", "/announcements/${a.id}") }

    // ---------------------------------------------------------------- دور المعهد والإدارة
    fun verify(u: User, v: Boolean, done: (String?) -> Unit = {}) {
        val path = if (u.role == Role.COMPANY) "/institute/companies/${u.id}/approval" else "/institute/graduates/${u.id}/verify"
        op(done, { updateUser(u.copy(verified = v))
            notify(u.id, if (u.role == Role.COMPANY) (if (v) "تم اعتماد شركتك من المعهد" else "تم إلغاء اعتماد شركتك") else (if (v) "تم اعتماد حسابك من المعهد" else "تم إلغاء اعتماد حسابك"), if (v) "تم الاعتماد" else "تواصل مع المعهد"); null }) {
            call("PUT", path, obj(if (u.role == Role.COMPANY) "approved" to v else "verified" to v)) }
    }
    fun editGrad(u: User, n: String, p: String, m: String, y: String, s: String, done: (String?) -> Unit) {
        if (p.isNotBlank() && !Policy.PHONE.matches(p.trim())) return done("رقم الهاتف غير صحيح (11 رقمًا يبدأ بـ 01)")
        op(done, { updateUser(u.copy(name = n.ifBlank { u.name }, phone = p, major = m, year = y, skills = s)); notify(u.id, "تم تحديث بياناتك من المعهد", "راجع بياناتك من «حسابي»"); null }) {
            call("PUT", "/institute/graduates/${u.id}", obj("name" to n.ifBlank { u.name }, "phone" to p.trim(), "major" to m, "year" to y, "skills" to s)) }
    }
    fun setRole(u: User, r: Role, done: (String?) -> Unit = {}) = op(done, { updateUser(u.copy(role = r)); notify(u.id, "تم تغيير صلاحيتك", "أصبحت: ${r.ar}"); null }) { call("PUT", "/admin/users/${u.id}", obj("role" to r.api)) }
    fun toggleSuspend(u: User, done: (String?) -> Unit = {}) = op(done, { updateUser(u.copy(sus = !u.sus)); notify(u.id, if (u.sus) "تم تفعيل حسابك" else "تم إيقاف حسابك", "بقرار من الإدارة"); null }) {
        call("PUT", "/admin/users/${u.id}", obj("suspended" to !u.sus)) }
    fun deleteUser(u: User, done: (String?) -> Unit = {}) = op(done, { users.removeAll { it.id == u.id }; reqs.removeAll { it.userId == u.id }; docs.removeAll { it.uid == u.id }; null }) { call("DELETE", "/admin/users/${u.id}") }

    // ---------------------------------------------------------------- الإشعارات والتسجيل والمراسلة
    fun readAll() { val u = me ?: return
        if (online) { val a = api; scope.launch(ui) { try { io { a?.call("POST", "/notifications/read-all", obj()) }; syncNow() } catch (_: Exception) { } } }
        else for (k in notes.indices) if (notes[k].uid == u.id && !notes[k].read) notes[k] = notes[k].copy(read = true) }
    fun readOne(n: Note) {
        val k = notes.indexOfFirst { it === n || (it.id != 0 && it.id == n.id) }; if (k >= 0) notes[k] = notes[k].copy(read = true)
        if (online && n.id > 0) { val a = api; scope.launch(Dispatchers.IO) { try { a?.call("POST", "/notifications/${n.id}/read", obj()) } catch (_: Exception) { } } }
    }
    fun delNote(n: Note) { notes.remove(n); if (online && n.id > 0) { val a = api; scope.launch(Dispatchers.IO) { try { a?.call("DELETE", "/notifications/${n.id}") } catch (_: Exception) { } } } }
    fun clearNotes() { val u = me ?: return; notes.removeAll { it.uid == u.id }; if (online) { val a = api; scope.launch(Dispatchers.IO) { try { a?.call("DELETE", "/notifications") } catch (_: Exception) { } } } }
    fun enroll(perk: String, done: (String?) -> Unit = {}) {
        val u = me ?: return
        op(done, { enr.add("${u.id}$perk"); notify(u.id, "تم التسجيل", "تم تسجيلك في الدورة"); null }) { call("POST", "/enrollments", obj("perkId" to perk)) }
    }
    fun sendDm(peer: Int, t: String, done: (String?) -> Unit = {}) {
        val u = me ?: return; if (t.isBlank()) return
        op(done, { dms.add(Dm(u.id, peer, t)); notify(peer, "رسالة جديدة من ${u.name}", t, "dm:${u.id}"); null }) { call("POST", "/messages", obj("to" to peer, "text" to t.trim())) }
    }
    fun askBot(text: String, done: (String) -> Unit) {
        val u = me ?: return
        if (online) { var reply = "تعذر الوصول للمساعد حاليًا"
            run({ done(reply) }) { val o = call("POST", "/assistant", obj("text" to text)); reply = o.str("reply") ?: reply }; return }
        var r = reply(text)
        if (r == null) { r = "تم تسجيل استفسارك وسيرد عليك مدير النظام."; tickets.add(0, Ticket(id(), u.id, "استفسار", text)); admins().forEach { notify(it.id, "استفسار جديد من ${u.name}", text) } }
        done(r)
    }
    fun reply(s: String): String? { val t = s.lowercase(); fun has(vararg w: String) = w.any { t.contains(it) }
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

    // ---------------------------------------------------------------- بيانات التجربة (وضع غير متصل فقط)
    /** الحسابات الأربعة التجريبية (مطابقة لفولدر credentials/ ولبيانات السيرفر التجريبية). */
    val demoAccounts = listOf(
        Triple(Role.GRADUATE, "grad@gateway.test", "Grad@2026"), Triple(Role.COMPANY, "company@gateway.test", "Comp@2026"),
        Triple(Role.INSTITUTE, "institute@gateway.test", "Inst@2026"), Triple(Role.ADMIN, "admin@gateway.test", "Admin@2026"))

    private fun seedDemo() {
        listOf(users, jobs, reqs, notes, docs, sugs, dms, tickets, fbs, anns, inits, partners).forEach { (it as MutableList<*>).clear() }
        users.addAll(listOf(
            User(1, "مدير النظام", "admin@gateway.test", h("Admin@2026"), Role.ADMIN, verified = true),
            User(2, "شركة النيل للبرمجة", "company@gateway.test", h("Comp@2026"), Role.COMPANY, field = "تكنولوجيا المعلومات", loc = "المنصورة", verified = true, desc = "شركة برمجيات متخصصة في تطوير الويب والتطبيقات"),
            User(3, "معهد مصر العالي للتجارة والحاسبات بالمنصورة", "institute@gateway.test", h("Inst@2026"), Role.INSTITUTE, loc = "المنصورة", verified = true),
            User(4, "السيد محمد محمد احمد محمد موسي", "grad@gateway.test", h("Grad@2026"), Role.GRADUATE, skills = "html, css, javascript, sql", cv = "خريج علوم حاسب أبحث عن فرصة في تطوير الواجهات",
                cvFile = "cv-mohamed.pdf", phone = "01021435570", major = "علوم الحاسب", year = "2026", verified = true)))
        jobs.addAll(listOf(Job(5, 2, "مطور واجهات أمامية", "تطوير واجهات ويب حديثة", "المنصورة", "html, css, javascript"), Job(6, 2, "محلل أنظمة", "تحليل المتطلبات ورسم المخططات", "القاهرة", "uml, sql, تحليل")))
        inits.addAll(listOf(Init(1, "مبادرة", "اجتماعي", "حملة تنظيف المعهد", "مبادرة تطوعية لتنظيف المعهد وزراعة الأشجار", "الأسبوع القادم"), Init(2, "فعالية", "اجتماعي", "ملتقى التوظيف السنوي", "فعالية تجمع الخريجين بالشركات", "الشهر القادم")))
        partners.addAll(listOf(Partner(1, "شركة الدلتا للتقنية", "شركة", "تكنولوجيا المعلومات", "info@delta.example"), Partner(2, "جمعية خريجي المنصورة", "جمعية خاصة", "تنمية مجتمعية", "01000000000")))
        anns.addAll(listOf(Ann(1, "بدء التسجيل لملتقى التوظيف السنوي", "يسر المعهد الإعلان عن فتح باب التسجيل لملتقى التوظيف السنوي. سجّل مشاركتك من المبادرات والفعاليات.", "all"),
            Ann(2, "مواعيد استخراج الوثائق", "يمكن للخريجين المعتمدين طلب بيان الحالة وشهادة التخرج إلكترونيًا من خدمة «طلب وثيقة»، ويتم الاستلام من شؤون الخريجين بالمعهد.", "graduate", System.currentTimeMillis() - 3_600_000)))
    }
}
