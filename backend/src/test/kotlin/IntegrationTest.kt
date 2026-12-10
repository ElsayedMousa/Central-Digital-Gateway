import gateway.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.file.Files

/**
 * End-to-end tests: starts the real server on a random port and talks to it over HTTP.
 * اختبارات شاملة: تشغّل السيرفر الحقيقي وتستدعي كل الـ API عبر HTTP.
 * Run:  gradle integrationTest     (or see backend/README.md)
 */
class Resp(val code: Int, val bytes: ByteArray, val headers: Map<String, List<String>>) {
    val text: String get() = String(bytes, Charsets.UTF_8)
    val json: Any? by lazy { runCatching { Json.parse(text) }.getOrNull() }
    val obj: Obj get() = json as Obj
    @Suppress("UNCHECKED_CAST") val arr: List<Obj> get() = json as List<Obj>
    fun h(n: String): String? = headers.entries.firstOrNull { it.key.equals(n, true) }?.value?.firstOrNull()
    val errCode: String? get() = (json as? Obj)?.map("error")?.str("code")
}

var passed = 0; var failed = 0
val failures = ArrayList<String>()
fun check(name: String, ok: Boolean, extra: String = "") {
    if (ok) passed++ else { failed++; failures.add("$name $extra"); println("  FAIL: $name $extra") }
}

lateinit var base: String
fun call(method: String, path: String, token: String? = null, body: Any? = null, raw: ByteArray? = null, headers: Map<String, String> = emptyMap(), ct: String? = null): Resp {
    val c = URL(base + path).openConnection() as HttpURLConnection
    c.requestMethod = method; c.connectTimeout = 10000; c.readTimeout = 20000; c.instanceFollowRedirects = false
    if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
    for ((k, v) in headers) c.setRequestProperty(k, v)
    val data: ByteArray? = raw ?: body?.let { (if (it is String) it else Json.stringify(it)).toByteArray(Charsets.UTF_8) }
    if (data != null) {
        c.doOutput = true
        c.setRequestProperty("Content-Type", ct ?: if (raw != null) "application/octet-stream" else "application/json")
        c.outputStream.use { it.write(data) }
    }
    val code = try { c.responseCode } catch (e: Exception) { -1 }
    val bytes = (if (code in 200..399) c.inputStream else c.errorStream)?.use { it.readAllBytes() } ?: ByteArray(0)
    return Resp(code, bytes, c.headerFields.filterKeys { it != null })
}
fun get(p: String, t: String? = null) = call("GET", p, t)
fun post(p: String, t: String?, b: Any? = obj()) = call("POST", p, t, b)
fun put(p: String, t: String?, b: Any? = obj()) = call("PUT", p, t, b)
fun del(p: String, t: String?) = call("DELETE", p, t)

fun login(email: String, pw: String, role: String? = null): Resp = post("/auth/login", null, obj("email" to email, "password" to pw).also { if (role != null) it["role"] = role })
fun tokenOf(email: String, pw: String) = login(email, pw).obj.str("token")!!
fun boot(t: String) = get("/bootstrap", t).obj
fun ids(l: List<Any?>?) = (l ?: emptyList()).map { (it as Obj).long("id") }
fun notifTitles(t: String) = (boot(t).list("notifications") ?: emptyList()).map { (it as Obj).str("title") }

fun pdf(n: Int = 200) = ("%PDF-1.4\n" + "x".repeat(n)).toByteArray()
fun jpeg(n: Int = 500) = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(n)
fun png(n: Int = 500) = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(n)
fun webp(n: Int = 500) = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray() + ByteArray(n)
fun upload(t: String, name: String, bytes: ByteArray) = call("POST", "/files", t, raw = bytes, headers = mapOf("X-File-Name" to URLEncoder.encode(name, "UTF-8")))

fun newApp(extra: Map<String, String> = emptyMap(), dir: File): Pair<App, HttpApp> {
    val env = mutableMapOf("PORT" to "0", "HOST" to "127.0.0.1", "DATA_DIR" to dir.absolutePath, "SEED_DEMO" to "true", "DEV_EXPOSE_RESET_CODE" to (extra["DEV_EXPOSE_RESET_CODE"] ?: "true"),
        "PBKDF2_ITERATIONS" to "1000", "RATE_LIMIT_PER_MIN" to "100000", "AUTH_RATE_LIMIT_PER_MIN" to "100000", "MAIL_MODE" to "off")
    env.putAll(extra)
    val app = App(Config.fromMap(env)); val http = HttpApp(app, buildRouter(app)); http.start()
    return app to http
}

fun main() {
    val dir = Files.createTempDirectory("gw-test").toFile()
    val (app, http) = newApp(dir = dir)
    base = "http://127.0.0.1:${http.port}/api/v1"
    println("server on $base")

    // ---------------------------------------------------------------- 1. basics / headers / routing
    val h = get("/health")
    check("health 200", h.code == 200 && h.obj.str("status") == "ok")
    check("security header nosniff", h.h("X-Content-Type-Options") == "nosniff")
    check("security header frame deny", h.h("X-Frame-Options") == "DENY")
    check("security header CSP", h.h("Content-Security-Policy")?.contains("default-src 'none'") == true)
    check("no-store cache", h.h("Cache-Control") == "no-store")
    check("institute info public", get("/institute").obj.str("city") == "المنصورة")
    check("unknown route 404", get("/nope").code == 404)
    check("paths outside /api/v1 are 404", (URL(base.removeSuffix("/api/v1") + "/health").openConnection() as HttpURLConnection).responseCode == 404)
    check("wrong method 405", get("/auth/login").code == 405)
    check("405 has Allow", get("/auth/login").h("Allow") == "POST")
    check("OPTIONS without CORS rejected", call("OPTIONS", "/health").code == 405)
    check("error has no stack trace", !get("/nope").text.contains("at gateway"))
    check("auth needed 401", get("/me").code == 401 && get("/me").errCode == "unauthorized")
    check("bad token 401", get("/me", "garbage").code == 401)

    // ---------------------------------------------------------------- 2. login
    val gradT = tokenOf(Seed.GRAD_EMAIL, Seed.GRAD_PASS)
    val coT = tokenOf(Seed.COMPANY_EMAIL, Seed.COMPANY_PASS)
    val instT = tokenOf(Seed.INSTITUTE_EMAIL, Seed.INSTITUTE_PASS)
    val admT = tokenOf(Seed.ADMIN_EMAIL, Seed.ADMIN_PASS)
    check("4 demo logins work", listOf(gradT, coT, instT, admT).all { it.length > 20 })
    val me = get("/me", gradT).obj
    check("me has no password data", !me.containsKey("passHash") && !get("/me", gradT).text.contains("pbkdf2"))
    check("graduate seed name", me.str("name") == "السيد محمد محمد احمد محمد موسي")
    check("graduate major is Computer Science", me.str("major") == "علوم الحاسب")
    check("login role match ok", login(Seed.GRAD_EMAIL, Seed.GRAD_PASS, "graduate").code == 200)
    check("login role mismatch 403", login(Seed.GRAD_EMAIL, Seed.GRAD_PASS, "company").let { it.code == 403 && it.errCode == "role_mismatch" })
    check("wrong password 401", login(Seed.GRAD_EMAIL, "Wrong@1234").let { it.code == 401 && it.errCode == "bad_credentials" })
    val unk = login("nobody@gateway.test", "Whatever1")
    check("unknown email same 401 + same message", unk.code == 401 && unk.obj.map("error")!!.str("message") == login(Seed.GRAD_EMAIL, "Wrong@1234").obj.map("error")!!.str("message"))
    check("invalid email 400", post("/auth/login", null, obj("email" to "not-an-email", "password" to "x")).code == 400)
    check("malformed JSON 400", call("POST", "/auth/login", raw = "{bad".toByteArray(), ct = "application/json").let { it.code == 400 && it.errCode == "invalid_json" })
    check("empty body 400", call("POST", "/auth/login", raw = ByteArray(0)).code == 400)
    check("array body 400", post("/auth/login", null, "[1,2]").code == 400)
    check("oversized JSON 413", call("POST", "/auth/login", raw = ("{\"email\":\"" + "a".repeat(300_000) + "\"}").toByteArray(), ct = "application/json").code == 413)

    // ---------------------------------------------------------------- 3. register + policy + lockout
    fun reg(name: String, email: String, pw: String, role: String = "graduate") = post("/auth/register", null, obj("name" to name, "email" to email, "password" to pw, "role" to role))
    check("weak: too short", reg("Test User", "w1@gateway.test", "Ab1").errCode == "weak_password")
    check("weak: no digit", reg("Test User", "w2@gateway.test", "Abcdefghij").errCode == "weak_password")
    check("weak: no letter", reg("Test User", "w3@gateway.test", "12345678901").errCode == "weak_password")
    check("register as admin refused", reg("Evil Admin", "w4@gateway.test", "Abcd1234", "admin").code == 400)
    check("register as institute refused", reg("Evil Inst", "w5@gateway.test", "Abcd1234", "institute").code == 400)
    check("short name 400", reg("ab", "w6@gateway.test", "Abcd1234").code == 400)
    val g2 = reg("خريج جديد للاختبار", "g2@gateway.test", "Grad2pass1")
    check("register graduate 201", g2.code == 201 && g2.obj.map("user")!!.str("role") == "graduate")
    check("new graduate not verified", g2.obj.map("user")!!.bool("verified") == false)
    check("duplicate email 409", reg("Another", "G2@gateway.test", "Grad2pass1").code == 409)
    val g2T = g2.obj.str("token")!!
    val c2r = reg("شركة الاختبار", "c2@gateway.test", "Comp2pass1", "company")
    val c2T = c2r.obj.str("token")!!; val c2Id = c2r.obj.map("user")!!.long("id")!!
    check("company starts unverified", c2r.obj.map("user")!!.bool("verified") == false)
    check("institute notified of new company", notifTitles(instT).contains("شركة جديدة بانتظار الاعتماد"))
    check("institute notified of new graduate", notifTitles(instT).contains("خريج جديد بانتظار الاعتماد"))
    reg("Lock Me", "lock@gateway.test", "Lock1pass1")
    repeat(5) { login("lock@gateway.test", "bad-Pass1") }
    check("lockout after 5 fails (even right password) 429", login("lock@gateway.test", "Lock1pass1").let { it.code == 429 && it.errCode == "locked" })
    check("lockout has Retry-After", login("lock@gateway.test", "Lock1pass1").h("Retry-After") != null)
    app.clock.offsetMs += 16 * 60_000L
    check("lockout expires", login("lock@gateway.test", "Lock1pass1").code == 200)
    app.clock.offsetMs -= 16 * 60_000L

    // ---------------------------------------------------------------- 4. sessions
    val a1 = tokenOf("lock@gateway.test", "Lock1pass1"); val a2 = tokenOf("lock@gateway.test", "Lock1pass1")
    check("logout 204", post("/auth/logout", a1, obj()).code == 204)
    check("logout revokes token", get("/me", a1).code == 401)
    check("other session still valid", get("/me", a2).code == 200)
    check("change pw wrong current", put("/me/password", a2, obj("current" to "nope", "new" to "New2pass99")).errCode == "wrong_password")
    check("change pw weak new", put("/me/password", a2, obj("current" to "Lock1pass1", "new" to "short")).errCode == "weak_password")
    check("change pw same as old", put("/me/password", a2, obj("current" to "Lock1pass1", "new" to "Lock1pass1")).errCode == "same_password")
    val a3 = tokenOf("lock@gateway.test", "Lock1pass1")
    check("change pw ok 204", put("/me/password", a2, obj("current" to "Lock1pass1", "new" to "New2pass99")).code == 204)
    check("change pw revokes other sessions", get("/me", a3).code == 401)
    check("current session survives pw change", get("/me", a2).code == 200)
    check("old password rejected / new works", login("lock@gateway.test", "Lock1pass1").code == 401 && login("lock@gateway.test", "New2pass99").code == 200)

    // ---------------------------------------------------------------- 5. forgot / verify / reset
    val fgUnknown = post("/auth/forgot", null, obj("email" to "ghost@gateway.test"))
    check("forgot unknown email -> 202 no devCode (no enumeration)", fgUnknown.code == 202 && fgUnknown.obj.str("devCode") == null)
    val fg = post("/auth/forgot", null, obj("email" to "g2@gateway.test"))
    val code = fg.obj.str("devCode")
    check("forgot known -> 202 + devCode (dev flag)", fg.code == 202 && code != null && code.length == 6)
    check("verify wrong code 400", post("/auth/verify-code", null, obj("email" to "g2@gateway.test", "code" to "000000")).code == 400)
    val vc = post("/auth/verify-code", null, obj("email" to "g2@gateway.test", "code" to code))
    check("verify right code -> resetToken", vc.code == 200 && vc.obj.str("resetToken") != null)
    val rt = vc.obj.str("resetToken")!!
    check("reset weak password 400", post("/auth/reset", null, obj("resetToken" to rt, "newPassword" to "weak")).code == 400)
    check("reset 204", post("/auth/reset", null, obj("resetToken" to rt, "newPassword" to "Reset2pass9")).code == 204)
    check("reset revokes old sessions", get("/me", g2T).code == 401)
    check("reset token single use", post("/auth/reset", null, obj("resetToken" to rt, "newPassword" to "Reset3pass9")).code == 400)
    check("login with reset password", login("g2@gateway.test", "Reset2pass9").code == 200)
    app.clock.offsetMs += 61_000L
    val fg2 = post("/auth/forgot", null, obj("email" to "g2@gateway.test")).obj.str("devCode")!!
    repeat(5) { post("/auth/verify-code", null, obj("email" to "g2@gateway.test", "code" to "000000")) }
    check("verify attempts capped at 5 (right code now rejected)", post("/auth/verify-code", null, obj("email" to "g2@gateway.test", "code" to fg2)).code == 400)
    app.clock.offsetMs -= 61_000L
    val g2T2 = tokenOf("g2@gateway.test", "Reset2pass9")

    // ---------------------------------------------------------------- 6. profile
    check("profile bad phone 400", put("/me", g2T2, obj("name" to "خريج جديد للاختبار", "phone" to "12345")).errCode == "invalid_phone")
    check("profile bad year 400", put("/me", g2T2, obj("name" to "خريج جديد للاختبار", "year" to "99")).errCode == "invalid_year")
    check("profile short name 400", put("/me", g2T2, obj("name" to "x")).code == 400)
    val up = put("/me", g2T2, obj("name" to "خريج جديد للاختبار", "phone" to "01012345678", "major" to "نظم المعلومات", "year" to "2026", "skills" to "html, css", "cv" to "cv text", "cvFile" to "cv.pdf"))
    check("profile update ok", up.code == 200 && up.obj.str("major") == "نظم المعلومات" && up.obj.str("phone") == "01012345678")
    check("profile cannot change role/email/verified", put("/me", g2T2, obj("name" to "خريج جديد للاختبار", "role" to "admin", "email" to "x@x.com", "verified" to true)).obj.let { it.str("role") == "graduate" && it.str("email") == "g2@gateway.test" && it.bool("verified") == false })
    check("company profile fields", put("/me", c2T, obj("name" to "شركة الاختبار", "field" to "برمجيات", "loc" to "المنصورة", "desc" to "وصف")).obj.str("field") == "برمجيات")

    // ---------------------------------------------------------------- 7. institute approvals (big institute role)
    check("unverified company cannot post job", post("/jobs", c2T, obj("title" to "مطور موبايل", "desc" to "d", "loc" to "المنصورة", "skills" to "kotlin, android")).errCode == "company_not_verified")
    check("graduate cannot approve company", put("/institute/companies/$c2Id/approval", gradT, obj("approved" to true)).code == 403)
    check("company cannot approve itself", put("/institute/companies/$c2Id/approval", c2T, obj("approved" to true)).code == 403)
    check("approval needs boolean", put("/institute/companies/$c2Id/approval", instT, obj("approved" to "yes")).code == 400)
    check("institute approves company", put("/institute/companies/$c2Id/approval", instT, obj("approved" to true)).obj.bool("verified") == true)
    check("company notified of approval", notifTitles(c2T).contains("تم اعتماد شركتك من المعهد"))
    val g2Id = get("/me", g2T2).obj.long("id")!!
    check("approve a graduate id as company -> 404", put("/institute/companies/$g2Id/approval", instT, obj("approved" to true)).code == 404)
    check("unverified graduate cannot request document", post("/documents", g2T2, obj("type" to "بيان حالة", "files" to listOf(obj("label" to "صورة بطاقة الرقم القومي (الوجه)", "name" to "id.jpg")))).errCode == "not_verified")
    check("graduate cannot verify graduate", put("/institute/graduates/$g2Id/verify", g2T2, obj("verified" to true)).code == 403)
    check("institute verifies graduate", put("/institute/graduates/$g2Id/verify", instT, obj("verified" to true)).obj.bool("verified") == true)
    check("graduate notified of verification", notifTitles(g2T2).contains("تم اعتماد حسابك من المعهد"))
    check("institute edits graduate", put("/institute/graduates/$g2Id", instT, obj("name" to "خريج جديد للاختبار", "phone" to "01099999999", "major" to "علوم الحاسب", "year" to "2025", "skills" to "html, css, sql")).obj.str("major") == "علوم الحاسب")

    // ---------------------------------------------------------------- 8. jobs
    check("graduate cannot post job", post("/jobs", gradT, obj("title" to "x job", "desc" to "d", "loc" to "l", "skills" to "s")).code == 403)
    check("job validation (short title)", post("/jobs", c2T, obj("title" to "ab")).code == 400)
    val job = post("/jobs", c2T, obj("title" to "مطور تطبيقات أندرويد", "desc" to "تطوير تطبيقات", "loc" to "المنصورة", "skills" to "kotlin, android, sql"))
    check("verified company posts job 201", job.code == 201)
    val jobId = job.obj.long("id")!!
    check("matching graduate notified of new job", notifTitles(g2T2).contains("وظيفة جديدة تناسبك"))
    check("partially matching graduate (sql) also notified with match %", (boot(gradT).list("notifications") ?: emptyList()).any { (it as Obj).str("body")?.contains("مطور تطبيقات أندرويد") == true && it.str("body")!!.contains("توافق 33%") })
    val coJobs = boot(coT).list("jobs")!!
    check("jobs visible to everyone", ids(boot(gradT).list("jobs")).contains(jobId) && ids(coJobs).contains(jobId))
    check("other company cannot edit job", put("/jobs/$jobId", coT, obj("title" to "hijack job", "desc" to "", "loc" to "", "skills" to "")).code == 403)
    check("owner edits job", put("/jobs/$jobId", c2T, obj("title" to "مطور تطبيقات أندرويد", "desc" to "تطوير", "loc" to "القاهرة", "skills" to "kotlin, android, sql")).obj.str("loc") == "القاهرة")
    check("other company cannot delete job", del("/jobs/$jobId", coT).code == 403)
    check("admin job needs valid companyId", post("/jobs", admT, obj("title" to "job by admin", "companyId" to 999999)).code == 400)

    // ---------------------------------------------------------------- 9. files
    check("upload pdf ok", upload(gradT, "cv.pdf", pdf()).let { it.code == 201 && it.obj.str("mime") == "application/pdf" })
    val fPdf = upload(g2T2, "السيرة الذاتية.pdf", pdf()).obj.long("id")!!
    check("upload unicode name ok", get("/files/$fPdf", g2T2).h("Content-Disposition")?.contains("attachment") == true)
    check("upload wrong magic 415", upload(gradT, "fake.pdf", "not a pdf at all".toByteArray()).code == 415)
    check("upload exe 415", upload(gradT, "run.exe", "MZ....".toByteArray()).code == 415)
    check("upload html as png 415", upload(gradT, "x.png", "<html><script>alert(1)</script></html>".toByteArray()).code == 415)
    check("upload >5MB 413", upload(gradT, "big.pdf", pdf(6 * 1024 * 1024)).code == 413)
    check("upload without name 400", call("POST", "/files", gradT, raw = pdf()).code == 400)
    check("upload path-traversal filename rejected", upload(gradT, "../../etc/passwd.pdf", pdf()).code == 400)
    check("upload docx/zip magic ok", upload(gradT, "a.docx", byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(100)).code == 201)
    check("upload anonymous 401", call("POST", "/files", null, raw = pdf(), headers = mapOf("X-File-Name" to "a.pdf")).code == 401)
    check("download other graduate 403", get("/files/$fPdf", gradT).code == 403)
    check("download missing 404", get("/files/987654", gradT).code == 404)

    // ---------------------------------------------------------------- 10. applications
    check("company cannot apply", post("/applications", c2T, obj("jobId" to jobId, "files" to listOf(obj("label" to "cv", "name" to "a.pdf")))).code == 403)
    check("apply without files 400", post("/applications", g2T2, obj("jobId" to jobId)).errCode == "files_required")
    check("apply with foreign fileId 400", post("/applications", g2T2, obj("jobId" to jobId, "files" to listOf(obj("label" to "السيرة الذاتية", "name" to "x.pdf", "fileId" to 1)))).code == 400)
    check("apply to missing job 404", post("/applications", g2T2, obj("jobId" to 424242, "files" to listOf(obj("label" to "cv", "name" to "a.pdf")))).code == 404)
    val ap = post("/applications", g2T2, obj("jobId" to jobId, "files" to listOf(obj("label" to "السيرة الذاتية", "name" to "السيرة الذاتية.pdf", "fileId" to fPdf))))
    check("apply 201", ap.code == 201 && ap.obj.str("status") == "قيد المراجعة")
    val apId = ap.obj.long("id")!!
    check("double apply 409", post("/applications", g2T2, obj("jobId" to jobId, "files" to listOf(obj("label" to "cv", "name" to "a.pdf")))).code == 409)
    check("company notified of application", notifTitles(c2T).contains("طلب توظيف جديد"))
    check("company sees applicant + file ids", boot(c2T).let { b -> ids(b.list("applications")).contains(apId) && b.list("applications")!!.any { ((it as Obj).list("files")!![0] as Obj).long("fileId") == fPdf } })
    check("company sees applicant profile without phone", boot(c2T).list("users")!!.map { it as Obj }.first { it.long("id") == g2Id }.let { !it.containsKey("phone") && it.containsKey("skills") })
    check("other company cannot see application", ids(boot(coT).list("applications")).none { it == apId })
    check("other company cannot see applicant user", boot(coT).list("users")!!.map { (it as Obj).long("id") }.none { it == g2Id })
    check("owner company downloads applicant file", get("/files/$fPdf", c2T).code == 200)
    check("unrelated company cannot download file", get("/files/$fPdf", coT).code == 403)
    check("admin can download file", get("/files/$fPdf", admT).code == 200)
    check("other company cannot change status", put("/applications/$apId/status", coT, obj("status" to "مقبول")).code == 403)
    check("graduate cannot change status", put("/applications/$apId/status", g2T2, obj("status" to "مقبول")).code == 403)
    check("invalid status 400", put("/applications/$apId/status", c2T, obj("status" to "whatever")).code == 400)
    check("feedback before accept 409", post("/feedback", c2T, obj("applicationId" to apId, "score" to 5, "text" to "ممتاز")).errCode == "not_accepted")
    check("company accepts", put("/applications/$apId/status", c2T, obj("status" to "مقبول")).obj.str("status") == "مقبول")
    check("graduate notified of status", notifTitles(g2T2).contains("تم تحديث حالة طلبك"))
    check("cancel reviewed application 409", del("/applications/$apId", g2T2).code == 409)
    check("institute sees applications w/o file ids", boot(instT).list("applications")!!.map { it as Obj }.first { it.long("id") == apId }.list("files")!!.all { !(it as Obj).containsKey("fileId") })
    check("graduate (seed) cannot see others' applications", ids(boot(gradT).list("applications")).none { it == apId })

    // ---------------------------------------------------------------- 11. feedback
    check("graduate cannot rate", post("/feedback", g2T2, obj("applicationId" to apId, "score" to 5)).code == 403)
    check("score out of range 400", post("/feedback", c2T, obj("applicationId" to apId, "score" to 6)).errCode == "invalid_score")
    check("other company cannot rate", post("/feedback", coT, obj("applicationId" to apId, "score" to 5)).code == 403)
    check("rate accepted application 201", post("/feedback", c2T, obj("applicationId" to apId, "score" to 5, "text" to "أداء ممتاز")).code == 201)
    check("duplicate feedback 409", post("/feedback", c2T, obj("applicationId" to apId, "score" to 4)).errCode == "already_rated")
    check("graduate sees feedback about self", boot(g2T2).list("feedback")!!.size == 1 && boot(gradT).list("feedback")!!.isEmpty())

    // ---------------------------------------------------------------- 12. documents (issued by the institute)
    val idLabel = "صورة بطاقة الرقم القومي (الوجه)"
    check("document invalid type 400", post("/documents", gradT, obj("type" to "x", "files" to emptyList<Any>())).code == 400)
    check("document missing required files 400", post("/documents", gradT, obj("type" to "شهادة تخرج", "files" to listOf(obj("label" to idLabel, "name" to "id.jpg")))).errCode == "files_required")
    check("company cannot request document", post("/documents", c2T, obj("type" to "وثيقة أخرى", "files" to emptyList<Any>())).code == 403)
    val dc = post("/documents", gradT, obj("type" to "بيان حالة", "files" to listOf(obj("label" to idLabel, "name" to "id.jpg"))))
    check("verified graduate requests document 201", dc.code == 201)
    val dId = dc.obj.long("id")!!
    check("institute + admin notified of doc request", notifTitles(instT).contains("طلب وثيقة جديد") && notifTitles(admT).contains("طلب وثيقة جديد"))
    check("graduate cannot review document", put("/documents/$dId/status", gradT, obj("status" to "مقبول")).code == 403)
    check("company cannot review document", put("/documents/$dId/status", c2T, obj("status" to "مقبول")).code == 403)
    check("other graduate cannot see document", ids(boot(g2T2).list("documents")).none { it == dId })
    check("institute sees all documents", ids(boot(instT).list("documents")).contains(dId))
    check("institute reviews document", put("/documents/$dId/status", instT, obj("status" to "مقبول")).obj.str("status") == "مقبول")
    check("graduate notified of document decision", notifTitles(gradT).contains("تحديث طلب الوثيقة"))
    check("cancel reviewed document 409", del("/documents/$dId", gradT).code == 409)
    val dc2 = post("/documents", gradT, obj("type" to "وثيقة أخرى", "files" to emptyList<Any>()))
    check("cancel pending document 204", del("/documents/${dc2.obj.long("id")}", gradT).code == 204)

    // ---------------------------------------------------------------- 13. suggestions & tickets
    val sg = post("/suggestions", g2T2, obj("text" to "اقتراح لتحسين الخدمات", "file" to ""))
    check("suggestion 201", sg.code == 201)
    val sgId = sg.obj.long("id")!!
    check("graduate cannot reply suggestion", put("/suggestions/$sgId/reply", g2T2, obj("reply" to "x")).code == 403)
    check("institute replies suggestion", put("/suggestions/$sgId/reply", instT, obj("reply" to "شكرًا لك")).obj.str("reply") == "شكرًا لك")
    check("author notified of reply", notifTitles(g2T2).contains("تم الرد على مقترحك"))
    check("other graduate cannot see suggestion", boot(gradT).list("suggestions")!!.isEmpty())
    val tk = post("/tickets", gradT, obj("type" to "دعم فني", "text" to "لا أستطيع رفع الملف", "file" to ""))
    check("ticket 201 + admin notified", tk.code == 201 && notifTitles(admT).any { it?.startsWith("بلاغ جديد") == true })
    val tkId = tk.obj.long("id")!!
    check("ticket invalid type 400", post("/tickets", gradT, obj("type" to "hack", "text" to "abc")).code == 400)
    check("institute cannot reply ticket", put("/tickets/$tkId/reply", instT, obj("reply" to "x")).code == 403)
    check("graduate cannot reply ticket", put("/tickets/$tkId/reply", gradT, obj("reply" to "x")).code == 403)
    check("admin replies ticket", put("/tickets/$tkId/reply", admT, obj("reply" to "تم الحل")).obj.str("status") == "تم الرد")
    check("admin closes ticket", put("/tickets/$tkId/close", admT).obj.str("status") == "مغلق")
    check("reply to closed ticket 409", put("/tickets/$tkId/reply", admT, obj("reply" to "again")).code == 409)
    check("ticket visibility (owner/admin only)", boot(gradT).list("tickets")!!.size == 1 && boot(g2T2).list("tickets")!!.isEmpty() && boot(instT).list("tickets")!!.isEmpty() && boot(admT).list("tickets")!!.isNotEmpty())

    // ---------------------------------------------------------------- 14. initiatives / partners / announcements
    val ini = obj("kind" to "مبادرة", "cat" to "ثقافي", "title" to "مبادرة قراءة", "desc" to "d", "date" to "قريبًا")
    check("graduate cannot create initiative", post("/initiatives", gradT, ini).code == 403)
    check("bad initiative kind 400", post("/initiatives", instT, obj("kind" to "x", "cat" to "ثقافي", "title" to "abc")).code == 400)
    val ic = post("/initiatives", instT, ini); val iniId = ic.obj.long("id")!!
    check("institute creates initiative", ic.code == 201 && notifTitles(gradT).contains("مبادرة جديدة"))
    check("graduate joins", post("/initiatives/$iniId/join", gradT).code == 204)
    check("graduate sees own join only + count", boot(gradT).list("initiatives")!!.map { it as Obj }.first { it.long("id") == iniId }.let { it.list("parts")!!.size == 1 && it.long("partCount") == 1L })
    post("/initiatives/$iniId/join", g2T2)
    check("other graduate sees only own, count=2", boot(g2T2).list("initiatives")!!.map { it as Obj }.first { it.long("id") == iniId }.let { it.list("parts")!!.size == 1 && it.long("partCount") == 2L })
    check("institute sees all participants", boot(instT).list("initiatives")!!.map { it as Obj }.first { it.long("id") == iniId }.list("parts")!!.size == 2)
    check("institute cannot join", post("/initiatives/$iniId/join", instT).code == 403)
    check("graduate leaves", post("/initiatives/$iniId/leave", gradT).code == 204)
    check("graduate cannot delete initiative", del("/initiatives/$iniId", gradT).code == 403)
    check("institute deletes initiative", del("/initiatives/$iniId", instT).code == 204)
    check("graduate cannot create partner", post("/partners", gradT, obj("name" to "شريك", "kind" to "شركة")).code == 403)
    val pc = post("/partners", instT, obj("name" to "شريك جديد", "kind" to "شركة", "field" to "تقنية", "contact" to "a@b.com")); val pId = pc.obj.long("id")!!
    check("institute creates partner", pc.code == 201)
    check("partner invalid status 400", put("/partners/$pId/status", instT, obj("status" to "x")).code == 400)
    check("partner status update", put("/partners/$pId/status", instT, obj("status" to "قيد التفاوض")).obj.str("status") == "قيد التفاوض")
    check("graduate cannot delete partner", del("/partners/$pId", gradT).code == 403)
    check("institute deletes partner", del("/partners/$pId", instT).code == 204)
    check("graduate cannot publish announcement", post("/announcements", gradT, obj("title" to "هاك", "body" to "هاك هاك", "audience" to "all")).code == 403)
    check("announcement invalid audience 400", post("/announcements", instT, obj("title" to "عنوان", "body" to "نص الإعلان", "audience" to "staff")).code == 400)
    val an = post("/announcements", instT, obj("title" to "إعلان للشركات فقط", "body" to "نص الإعلان للشركات", "audience" to "company")); val anId = an.obj.long("id")!!
    check("institute publishes announcement", an.code == 201)
    check("company notified, graduate not", notifTitles(c2T).contains("إعلان جديد من المعهد") && notifTitles(gradT).count { it == "إعلان جديد من المعهد" } == 0)
    check("company sees company-only announcement; graduate does not", boot(c2T).list("announcements")!!.any { (it as Obj).long("id") == anId } && boot(gradT).list("announcements")!!.none { (it as Obj).long("id") == anId })
    check("seed announcements visible to graduate", boot(gradT).list("announcements")!!.size == 2)
    check("graduate cannot delete announcement", del("/announcements/$anId", gradT).code == 403)
    check("institute deletes announcement", del("/announcements/$anId", instT).code == 204)

    // ---------------------------------------------------------------- 15. notifications / enrollments / usage / assistant
    val myNotes = boot(gradT).list("notifications")!!.map { it as Obj }
    val firstN = myNotes.first().long("id")!!
    check("cannot delete someone else's notification", del("/notifications/$firstN", g2T2).code == 204 && ids(boot(gradT).list("notifications")).contains(firstN))
    check("mark one read", post("/notifications/$firstN/read", gradT).code == 204 && boot(gradT).list("notifications")!!.map { it as Obj }.first { it.long("id") == firstN }.bool("read") == true)
    check("read-all", post("/notifications/read-all", gradT).code == 204 && boot(gradT).list("notifications")!!.all { (it as Obj).bool("read") == true })
    check("delete one notification", del("/notifications/$firstN", gradT).code == 204 && !ids(boot(gradT).list("notifications")).contains(firstN))
    check("clear all notifications", del("/notifications", gradT).code == 204 && boot(gradT).list("notifications")!!.isEmpty())
    check("enroll invalid perk 400", post("/enrollments", gradT, obj("perkId" to "zzz")).code == 400)
    check("company cannot enroll", post("/enrollments", c2T, obj("perkId" to "p1")).code == 403)
    check("incomplete profile cannot enroll", post("/enrollments", g2T2, obj("perkId" to "p1")).errCode == "profile_incomplete")
    check("complete profile enrolls", post("/enrollments", gradT, obj("perkId" to "p1")).code == 204 && boot(gradT).list("enrollments")!!.contains("p1"))
    check("usage invalid key 400", post("/usage", gradT, obj("key" to "Bad Key!")).code == 400)
    post("/usage", gradT, obj("key" to "jobs")); post("/usage", gradT, obj("key" to "jobs")); val u3 = post("/usage", gradT, obj("key" to "doc"))
    check("usage counts", u3.obj.map("usage")!!.long("jobs") == 2L && u3.obj.map("usage")!!.long("doc") == 1L)
    check("usage in bootstrap and isolated per user", boot(gradT).map("usage")!!.long("jobs") == 2L && boot(g2T2).map("usage")!!.isEmpty())
    repeat(70) { post("/usage", g2T2, obj("key" to "k$it")) }
    check("usage keys capped", boot(g2T2).map("usage")!!.size <= 60)
    check("assistant known reply", post("/assistant", gradT, obj("text" to "كيف أقدم على وظيفة")).obj.str("reply")!!.contains("الوظائف"))
    val unknown = post("/assistant", gradT, obj("text" to "سؤال لا يعرفه المساعد إطلاقًا qqq"))
    check("assistant unknown -> ticket + admin notified", unknown.obj.long("ticketId") != null && notifTitles(admT).any { it?.startsWith("استفسار جديد") == true })

    // ---------------------------------------------------------------- 16. messages (private)
    check("message graduate->company with application", post("/messages", g2T2, obj("to" to c2Id, "text" to "مرحبًا")).code == 201)
    check("message company->graduate", post("/messages", c2T, obj("to" to g2Id, "text" to "أهلًا")).code == 201)
    val gId = me.long("id")!!
    check("graduate->graduate refused", post("/messages", g2T2, obj("to" to gId, "text" to "hi")).code == 403)
    check("graduate->unrelated company refused", post("/messages", gradT, obj("to" to c2Id, "text" to "hi")).code == 403)
    check("message to self refused", post("/messages", g2T2, obj("to" to g2Id, "text" to "hi")).code == 403)
    check("message to missing user 404", post("/messages", g2T2, obj("to" to 888888, "text" to "hi")).code == 404)
    val instId = boot(instT).map("me")!!.long("id")!!
    check("graduate -> institute allowed", post("/messages", g2T2, obj("to" to instId, "text" to "سؤال للمعهد")).code == 201)
    check("conversation list", get("/messages?with=$c2Id", g2T2).arr.size == 2)
    check("DMs private from admin", boot(admT).list("messages")!!.isEmpty() && get("/messages?with=$g2Id", admT).arr.isEmpty())
    check("DMs private from other users", boot(gradT).list("messages")!!.isEmpty() && boot(coT).list("messages")!!.isEmpty())
    check("institute only sees its own messages", boot(instT).list("messages")!!.size == 1)

    // ---------------------------------------------------------------- 17. visibility of users
    check("graduate sees no other graduates", boot(gradT).list("users")!!.map { it as Obj }.none { it.str("role") == "graduate" && it.long("id") != gId })
    check("graduate users have no email/phone", boot(gradT).list("users")!!.map { it as Obj }.filter { it.long("id") != gId }.none { it.containsKey("email") || it.containsKey("phone") })
    check("institute sees all users", boot(instT).list("users")!!.size >= 7)
    check("bootstrap never leaks hashes", !get("/bootstrap", admT).text.contains("passHash") && !get("/bootstrap", admT).text.contains("pbkdf2"))

    // ---------------------------------------------------------------- 18. avatar
    check("avatar jpeg ok", call("PUT", "/me/avatar", gradT, raw = jpeg(), ct = "image/jpeg").code == 200)
    check("avatarVersion set", get("/me", gradT).obj.long("avatarVersion")!! > 0)
    val av = get("/users/$gId/avatar", g2T2)
    check("other user can read avatar (jpeg)", av.code == 200 && av.h("Content-Type") == "image/jpeg" && av.bytes.size == jpeg().size)
    check("avatar png ok", call("PUT", "/me/avatar", gradT, raw = png(), ct = "image/png").code == 200 && get("/users/$gId/avatar", gradT).h("Content-Type") == "image/png")
    check("avatar webp ok", call("PUT", "/me/avatar", gradT, raw = webp(), ct = "image/webp").code == 200)
    check("avatar gif refused 415", call("PUT", "/me/avatar", gradT, raw = "GIF89a....".toByteArray(), ct = "image/gif").code == 415)
    check("avatar text refused 415", call("PUT", "/me/avatar", gradT, raw = "hello".toByteArray(), ct = "image/png").code == 415)
    check("avatar html-with-png-header refused", call("PUT", "/me/avatar", gradT, raw = "<script>1</script>".toByteArray(), ct = "image/png").code == 415)
    check("avatar mismatched content-type refused", call("PUT", "/me/avatar", gradT, raw = png(), ct = "image/jpeg").code == 415)
    check("avatar >2MB 413", call("PUT", "/me/avatar", gradT, raw = jpeg(2 * 1024 * 1024 + 10), ct = "image/jpeg").code == 413)
    check("avatar empty 400", call("PUT", "/me/avatar", gradT, raw = ByteArray(0), ct = "image/jpeg").code == 400)
    check("avatar needs auth", get("/users/$gId/avatar").code == 401)
    check("avatar delete then 404", del("/me/avatar", gradT).code == 204 && get("/users/$gId/avatar", gradT).code == 404 && get("/me", gradT).obj.long("avatarVersion") == 0L)
    check("avatar for user without photo 404", get("/users/$g2Id/avatar", gradT).code == 404)

    // ---------------------------------------------------------------- 19. admin
    check("institute cannot use admin API", put("/admin/users/$g2Id", instT, obj("suspended" to true)).code == 403 && get("/admin/audit", instT).code == 403)
    check("graduate cannot use admin API", del("/admin/users/$g2Id", gradT).code == 403)
    check("admin cannot change own role", put("/admin/users/${boot(admT).map("me")!!.long("id")}", admT, obj("role" to "graduate")).code == 403)
    check("admin invalid role 400", put("/admin/users/$g2Id", admT, obj("role" to "root")).code == 400)
    val sus = put("/admin/users/$g2Id", admT, obj("suspended" to true))
    check("admin suspends user", sus.obj.bool("suspended") == true)
    check("suspension kills session", get("/me", g2T2).code == 401)
    check("suspended login 403", login("g2@gateway.test", "Reset2pass9").let { it.code == 403 && it.errCode == "suspended" })
    check("admin unsuspends", put("/admin/users/$g2Id", admT, obj("suspended" to false)).obj.bool("suspended") == false && login("g2@gateway.test", "Reset2pass9").code == 200)
    val tmpT = tokenOf("g2@gateway.test", "Reset2pass9")
    put("/admin/users/$g2Id", admT, obj("role" to "institute"))
    check("role change revokes sessions", get("/me", tmpT).code == 401)
    check("role change effective", login("g2@gateway.test", "Reset2pass9").obj.map("user")!!.str("role") == "institute")
    put("/admin/users/$g2Id", admT, obj("role" to "graduate"))
    check("admin deletes user (cascade)", del("/admin/users/$g2Id", admT).code == 204 && boot(admT).list("users")!!.map { (it as Obj).long("id") }.none { it == g2Id })
    check("cascade removed applications", boot(admT).list("applications")!!.none { (it as Obj).long("userId") == g2Id })
    check("deleted user cannot login", login("g2@gateway.test", "Reset2pass9").code == 401)
    check("cannot delete self", del("/admin/users/${boot(admT).map("me")!!.long("id")}", admT).code == 403)
    check("delete missing user 404", del("/admin/users/777777", admT).code == 404)
    val audit = get("/admin/audit?limit=50", admT)
    check("audit log readable by admin", audit.code == 200 && audit.arr.isNotEmpty() && audit.arr.any { it.str("action") == "login" })
    check("audit log hash chain valid", app.audit.verify())
    check("audit has no passwords", !audit.text.contains("Grad@2026") && !audit.text.contains("Reset2pass9"))

    // ---------------------------------------------------------------- 20. injection / hostile strings
    val evil = "'; DROP TABLE users;-- <script>alert(1)</script> ‮\u0000\u0007x"
    val er = reg(evil.take(60) + "abc", "evil@gateway.test", "Evil2pass9")
    check("hostile name stored as inert text", er.code == 201 && er.obj.map("user")!!.str("name")!!.contains("DROP TABLE") && !er.obj.map("user")!!.str("name")!!.contains('‮') && !er.obj.map("user")!!.str("name")!!.contains('\u0000'))
    check("JSON output escapes < safely (Content-Type json + nosniff)", get("/me", er.obj.str("token")).h("Content-Type")!!.startsWith("application/json"))
    check("email injection chars refused", reg("Valid Name", "a@b.test\r\nBcc: x@y.z", "Evil2pass9").code == 400)
    check("path traversal in url 404/400", get("/files/..%2F..%2Fetc%2Fpasswd", gradT).code in setOf(400, 404))
    check("huge numeric id 404", get("/files/99999999999999999999", gradT).code == 404)

    // ---------------------------------------------------------------- 21. session expiry
    val exT = tokenOf(Seed.GRAD_EMAIL, Seed.GRAD_PASS)
    app.clock.offsetMs += 13 * 3_600_000L
    check("idle session expires after 12h", get("/me", exT).code == 401)
    app.clock.offsetMs += 8 * 86_400_000L
    check("fresh login still works after clock jump", login(Seed.GRAD_EMAIL, Seed.GRAD_PASS).code == 200)
    app.clock.offsetMs = 0

    // ---------------------------------------------------------------- 22. persistence across restart
    val keepT = tokenOf(Seed.INSTITUTE_EMAIL, Seed.INSTITUTE_PASS)
    val jobsBefore = boot(keepT).list("jobs")!!.size
    http.stop()
    val (app2, http2) = newApp(dir = dir)
    base = "http://127.0.0.1:${http2.port}/api/v1"
    check("token survives restart", get("/me", keepT).code == 200)
    check("data survives restart", boot(keepT).list("jobs")!!.size == jobsBefore && boot(keepT).list("users")!!.isNotEmpty())
    check("passwords survive restart", login(Seed.ADMIN_EMAIL, Seed.ADMIN_PASS).code == 200)
    check("store file private + backup written", File(dir, "store.json").exists() && File(dir, "store.json.bak").exists())
    check("seed not duplicated on restart", boot(keepT).list("users")!!.count { (it as Obj).str("email") == Seed.ADMIN_EMAIL } == 1)
    check("audit chain valid after restart", app2.audit.verify())
    http2.stop()

    // ---------------------------------------------------------------- 23. rate limiting
    val (app3, http3) = newApp(mapOf("RATE_LIMIT_PER_MIN" to "25", "AUTH_RATE_LIMIT_PER_MIN" to "6"), Files.createTempDirectory("gw-rl").toFile())
    base = "http://127.0.0.1:${http3.port}/api/v1"
    val codes = (1..40).map { get("/health").code }
    check("global rate limit returns 429", codes.contains(429) && codes.first() == 200)
    check("429 carries Retry-After", get("/health").h("Retry-After") != null)
    http3.stop()
    val (app4, http4) = newApp(mapOf("AUTH_RATE_LIMIT_PER_MIN" to "6"), Files.createTempDirectory("gw-rl2").toFile())
    base = "http://127.0.0.1:${http4.port}/api/v1"
    val lc = (1..12).map { login("nobody$it@gateway.test", "Whatever1").code }
    check("auth endpoints rate limited per IP", lc.contains(429))
    http4.stop()

    // ---------------------------------------------------------------- 24. production-mode bootstrap (no demo data)
    val (app5, http5) = newApp(mapOf("SEED_DEMO" to "false", "DEV_EXPOSE_RESET_CODE" to "false", "BOOTSTRAP_ADMIN_EMAIL" to "root@inst.example", "BOOTSTRAP_ADMIN_PASSWORD" to "Str0ngPassw0rd"), Files.createTempDirectory("gw-prod").toFile())
    base = "http://127.0.0.1:${http5.port}/api/v1"
    check("prod: no demo users", login(Seed.ADMIN_EMAIL, Seed.ADMIN_PASS).code == 401 && login(Seed.GRAD_EMAIL, Seed.GRAD_PASS).code == 401)
    check("prod: bootstrap admin can login", login("root@inst.example", "Str0ngPassw0rd").code == 200)
    check("prod: reset code NOT exposed by default", post("/auth/forgot", null, obj("email" to "root@inst.example")).obj.str("devCode") == null)
    http5.stop()
    val (app6, http6) = newApp(mapOf("DEV_EXPOSE_RESET_CODE" to "false", "SEED_DEMO" to "true"), Files.createTempDirectory("gw-nodev").toFile())
    base = "http://127.0.0.1:${http6.port}/api/v1"
    check("DEV_EXPOSE_RESET_CODE=false never returns code", post("/auth/forgot", null, obj("email" to Seed.GRAD_EMAIL)).obj.str("devCode") == null)
    http6.stop()

    // ---------------------------------------------------------------- SQL persistence (JdbcPersistence over a fake in-memory JDBC driver)
    FakeJdbc.install()
    val dbUrl = "jdbc:fakedb:t1"
    val sqlDir = Files.createTempDirectory("gw-sql").toFile()
    val (sa, sh) = newApp(mapOf("DB_URL" to dbUrl), sqlDir)
    base = "http://127.0.0.1:${sh.port}/api/v1"
    val sl = login(Seed.COMPANY_EMAIL, Seed.COMPANY_PASS); val stoken = sl.obj.str("token")!!
    val jr = post("/jobs", stoken, obj("title" to "SQL persisted job", "desc" to "Stored in the SQL database layer", "loc" to "Mansoura", "skills" to "Kotlin, SQL"))
    check("sql: create job", jr.code == 200 || jr.code == 201, jr.text)
    check("sql: file store NOT used when DB_URL is set", !File(sqlDir, "store.json").exists())
    val fdb = FakeJdbc.dbs["t1"]!!
    check("sql: tables created", fdb.tables.keys.containsAll(listOf("gw_users", "gw_jobs", "gw_sessions", "gw_meta")))
    check("sql: users stored", fdb.tables["gw_users"]!!.rows.size >= 4)
    check("sql: only token HASH stored", fdb.tables["gw_sessions"]!!.rows.values.none { r -> r.any { it?.toString() == stoken } })
    val before = fdb.statements; get("/bootstrap", stoken); check("sql: reads cause no SQL writes", fdb.statements == before)
    sh.stop()
    val (sb, sh2) = newApp(mapOf("DB_URL" to dbUrl), sqlDir)
    base = "http://127.0.0.1:${sh2.port}/api/v1"
    check("sql: data survives restart", (get("/bootstrap", stoken).text).contains("SQL persisted job"))
    check("sql: session survives restart", get("/me", stoken).code == 200)
    check("sql: restart does not re-seed duplicates", fdb.tables["gw_users"]!!.rows.size == sb.store.users.size)
    // a failed commit must not corrupt memory/DB consistency: the next successful save re-sends the change
    FakeJdbc.failNextCommit = true
    val failed1 = runCatching { post("/jobs", stoken, obj("title" to "Job during outage", "desc" to "x".repeat(20), "loc" to "Cairo", "skills" to "SQL")) }.getOrNull()
    check("sql: failed commit reported as error", failed1 != null && failed1.code >= 500, "code=${failed1?.code}")
    post("/jobs", stoken, obj("title" to "Job after outage", "desc" to "x".repeat(20), "loc" to "Cairo", "skills" to "SQL"))
    check("sql: recovers after failed commit", fdb.tables["gw_jobs"]!!.rows.values.any { it[1].toString().contains("Job after outage") })
    sh2.stop()

    // ---------------------------------------------------------------- REAL database (CI sets TEST_DB_URL to PostgreSQL / SQLite)
    System.getenv("TEST_DB_URL")?.takeIf { it.isNotBlank() }?.let { realUrl ->
        println("real database: " + realUrl.substringBefore('?'))
        val env = mutableMapOf("DB_URL" to realUrl)
        System.getenv("TEST_DB_USER")?.let { env["DB_USER"] = it }; System.getenv("TEST_DB_PASSWORD")?.let { env["DB_PASSWORD"] = it }
        val rd = Files.createTempDirectory("gw-real").toFile()
        val (ra, rh) = newApp(env, rd); base = "http://127.0.0.1:${rh.port}/api/v1"
        val rt = login(Seed.COMPANY_EMAIL, Seed.COMPANY_PASS).obj.str("token")!!
        val title = "Real DB job " + System.nanoTime()
        check("realdb: create job", post("/jobs", rt, obj("title" to title, "desc" to "stored in a real database", "loc" to "Mansoura", "skills" to "SQL")).code == 201)
        val jobId = get("/bootstrap", rt).obj.list("jobs")!!.map { it as Obj }.first { it.str("title") == title }.long("id")!!
        rh.stop()
        val (rb, rh2) = newApp(env, rd); base = "http://127.0.0.1:${rh2.port}/api/v1"
        check("realdb: job survives restart", get("/bootstrap", rt).text.contains(title))
        check("realdb: session survives restart", get("/me", rt).code == 200)
        check("realdb: update persisted", put("/jobs/$jobId", rt, obj("title" to "$title v2", "desc" to "edited", "loc" to "Cairo", "skills" to "SQL")).code == 200)
        check("realdb: delete persisted", call("DELETE", "/jobs/$jobId", rt).code == 204)
        rh2.stop()
        val (rc, rh3) = newApp(env, rd); base = "http://127.0.0.1:${rh3.port}/api/v1"
        check("realdb: deletion survives restart", !get("/bootstrap", rt).text.contains(title))
        rh3.stop()
    }

    println("\n==== RESULT: $passed passed, $failed failed ====")
    if (failed > 0) { failures.forEach { println(" - $it") }; System.exit(1) }
    System.exit(0)
}
