package gateway

import java.net.URLDecoder
import java.nio.file.Files

/** Authentication, account and profile endpoints. المصادقة والحساب والملف الشخصي. */
class AuthRoutes(private val app: App) {
    private val st get() = app.store

    fun register(r: Router) {
        r.get("health", auth = false) { ok(obj("status" to "ok", "version" to "1.0.0")) }
        r.get("institute", auth = false) {
            ok(obj("nameAr" to "معهد مصر العالي للتجارة والحاسبات بالمنصورة", "nameEn" to "Egypt Higher Institute of Commerce & Computers, Mansoura",
                "city" to "المنصورة", "website" to app.cfg.instituteWebsite))
        }
        r.post("auth/register", auth = false) { register(it) }
        r.post("auth/login", auth = false) { login(it) }
        r.post("auth/forgot", auth = false) { forgot(it) }
        r.post("auth/verify-code", auth = false) { verifyCode(it) }
        r.post("auth/reset", auth = false) { reset(it) }
        r.post("auth/logout") { c -> st.write { st.sessions.remove(c.session!!.hash) }; app.audit.log(c.myId, "logout", ip = c.req.ip); noContent() }
        r.put("me/password") { changePassword(it) }
        r.get("me") { c -> st.read { ok(app.userFull(c.me)) } }
        r.put("me") { updateMe(it) }
        r.put("me/avatar", maxBody = app.cfg.maxAvatarBytes) { putAvatar(it) }
        r.delete("me/avatar") { deleteAvatar(it) }
        r.get("users/{id}/avatar") { getAvatar(it) }
    }

    private fun session(c: Ctx? = null, user: Obj): Response {
        val (token, exp) = app.createSession(user.long("id")!!)
        return ok(obj("token" to token, "expiresAt" to exp, "user" to app.userFull(user)))
    }

    private fun register(c: Ctx): Response {
        val b = c.json()
        val role = V.oneOf(b, "role", setOf(R.GRADUATE, R.COMPANY), "نوع الحساب")
        val name = V.str(b, "name", 3, 80, "الاسم")
        val email = V.email(b); val pw = V.password(b, "password")
        val hash = app.newUser(name, email, pw, role)           // hash computed outside the lock (slow on purpose)
        val resp = st.write {
            if (app.userByEmail(email) != null) throw conflict("email_taken", "هذا البريد مسجّل بالفعل")
            val u = st.insert(st.users, hash)
            val id = u.long("id")!!
            app.notify(id, "مرحبًا بك", "تم إنشاء حسابك بنجاح")
            for (s in app.staffIds()) {
                if (role == R.COMPANY) app.notify(s, "شركة جديدة بانتظار الاعتماد", name, "approvals")
                else app.notify(s, "خريج جديد بانتظار الاعتماد", name, "grads")
            }
            session(c, u)
        }
        app.audit.log(null, "register", email, c.req.ip, role)
        return Response(201, resp.body, resp.contentType)
    }

    private fun login(c: Ctx): Response {
        val b = c.json()
        val email = V.email(b); val pw = (b["password"] as? String) ?: throw badRequest("invalid_password", "كلمة المرور مطلوبة")
        if (pw.length > 256) throw badRequest("invalid_password", "كلمة المرور غير صحيحة")
        val wanted = (b["role"] as? String)?.takeIf { it.isNotEmpty() }
        val k1 = "ip:${c.req.ip}|$email"; val k2 = "em:$email"
        val left = maxOf(app.lockout.lockedFor(k1), app.lockout.lockedFor(k2))
        if (left > 0) throw ApiError(429, "locked", "تم قفل الدخول مؤقتًا بسبب محاولات كثيرة. حاول بعد ${(left / 60000) + 1} دقيقة", mapOf("Retry-After" to ((left / 1000) + 1).toString()))
        val u = st.read { app.userByEmail(email) }
        // Always run one PBKDF2 verification so response time does not reveal whether the e-mail exists.
        val good = app.passwords.verify(pw, u?.str("passHash") ?: app.passwords.dummy) && u != null
        if (!good) {
            app.lockout.fail(k1); app.lockout.fail(k2, app.cfg.loginMaxFails * 3)
            app.audit.log(u?.long("id"), "login_failed", email, c.req.ip)
            throw ApiError(401, "bad_credentials", "بيانات الدخول غير صحيحة")
        }
        if (u!!.bool("suspended") == true) throw ApiError(403, "suspended", "الحساب موقوف، تواصل مع الإدارة")
        if (wanted != null && wanted != u.str("role")) throw ApiError(403, "role_mismatch", "نوع الحساب غير مطابق، اختر نوع حسابك")
        app.lockout.success(k1); app.lockout.success(k2)
        val resp = st.write { session(c, u) }
        app.audit.log(u.long("id"), "login", email, c.req.ip)
        return resp
    }

    private fun forgot(c: Ctx): Response {
        val email = V.email(c.json())
        var devCode: String? = null
        val u = st.read { app.userByEmail(email) }
        if (u != null && u.bool("suspended") != true) {
            val old = app.resetCodes[email]
            val now = app.clock.now()
            if (old == null || old.expires - now < 9 * 60_000L) {       // at most one code per minute
                val code = app.crypto.randomDigits(6)
                app.resetCodes[email] = App.ResetCode(app.crypto.hmacHex("$email:$code"), now + 10 * 60_000L)
                app.mailer.send(email, "رمز تأكيد البوابة الرقمية المركزية",
                    "رمز التأكيد الخاص بك: $code\nصالح لمدة 10 دقائق. إن لم تطلبه فتجاهل هذه الرسالة.\nمعهد مصر العالي للتجارة والحاسبات بالمنصورة")
                if (app.cfg.devExposeResetCode) devCode = code
                app.audit.log(u.long("id"), "reset_code_sent", email, c.req.ip)
            }
        }
        val out = obj("sent" to true); if (devCode != null) out["devCode"] = devCode
        return ok(out, 202)
    }

    private fun verifyCode(c: Ctx): Response {
        val b = c.json(); val email = V.email(b); val code = V.str(b, "code", 6, 6, "الرمز")
        val rc = app.resetCodes[email]
        val now = app.clock.now()
        if (rc == null || rc.expires < now || rc.attempts >= 5) throw badRequest("invalid_code", "الرمز غير صحيح أو منتهي")
        rc.attempts++
        if (!app.crypto.safeEquals(rc.hash, app.crypto.hmacHex("$email:$code"))) throw badRequest("invalid_code", "الرمز غير صحيح أو منتهي")
        val u = st.read { app.userByEmail(email) } ?: throw badRequest("invalid_code", "الرمز غير صحيح أو منتهي")
        app.resetCodes.remove(email)
        val token = app.crypto.randomToken(32)
        app.resetTokens[app.crypto.hmacHex(token)] = App.ResetToken(u.long("id")!!, now + 10 * 60_000L)
        return ok(obj("resetToken" to token))
    }

    private fun reset(c: Ctx): Response {
        val b = c.json(); val token = V.str(b, "resetToken", 10, 200, "الرمز"); val pw = V.password(b, "newPassword")
        val h = app.crypto.hmacHex(token)
        val rt = app.resetTokens.remove(h)
        if (rt == null || rt.expires < app.clock.now()) throw badRequest("invalid_token", "انتهت صلاحية العملية، ابدأ من جديد")
        val hash = app.passwords.hash(pw)
        st.write {
            val u = st.users[rt.userId] ?: throw notFound()
            u["passHash"] = hash
            st.revokeSessions(rt.userId)
            app.notify(rt.userId, "تم تغيير كلمة المرور", "تم تحديث كلمة المرور بنجاح")
        }
        app.audit.log(rt.userId, "password_reset", ip = c.req.ip)
        return noContent()
    }

    private fun changePassword(c: Ctx): Response {
        val b = c.json()
        val cur = b["current"] as? String ?: throw badRequest("invalid_current", "كلمة المرور الحالية مطلوبة")
        val nw = V.password(b, "new")
        if (!app.passwords.verify(cur, c.me.str("passHash")!!)) throw ApiError(400, "wrong_password", "كلمة المرور الحالية غير صحيحة")
        if (cur == nw) throw badRequest("same_password", "كلمة المرور الجديدة يجب أن تختلف عن الحالية")
        val hash = app.passwords.hash(nw)
        st.write {
            c.me["passHash"] = hash
            st.revokeSessions(c.myId, exceptHash = c.session!!.hash)
            app.notify(c.myId, "تم تغيير كلمة المرور", "تم تحديث كلمة المرور بنجاح")
        }
        app.audit.log(c.myId, "password_change", ip = c.req.ip)
        return noContent()
    }

    private fun updateMe(c: Ctx): Response {
        val b = c.json(); val role = c.role
        val name = if (b.containsKey("name")) V.str(b, "name", 3, 80, "الاسم") else c.me.str("name")!!
        val phone = V.str(b, "phone", 0, 11, "رقم الهاتف").also { if (it.isNotEmpty() && !V.PHONE.matches(it)) throw badRequest("invalid_phone", "رقم الهاتف غير صحيح (11 رقمًا يبدأ بـ 01)") }
        val upd = Obj(); upd["name"] = name; upd["phone"] = phone
        if (role == R.GRADUATE) {
            upd["major"] = V.str(b, "major", 0, 80, "القسم")
            upd["year"] = V.str(b, "year", 0, 4, "سنة التخرج").also { if (it.isNotEmpty() && !V.YEAR.matches(it)) throw badRequest("invalid_year", "سنة التخرج غير صحيحة") }
            upd["skills"] = V.str(b, "skills", 0, 300, "المهارات"); upd["cv"] = V.str(b, "cv", 0, 4000, "السيرة الذاتية"); upd["cvFile"] = V.str(b, "cvFile", 0, 150, "ملف السيرة")
        }
        if (role == R.COMPANY) { upd["field"] = V.str(b, "field", 0, 80, "مجال العمل"); upd["loc"] = V.str(b, "loc", 0, 80, "الموقع"); upd["desc"] = V.str(b, "desc", 0, 2000, "وصف الشركة") }
        return st.write {
            c.me.putAll(upd)
            app.notify(c.myId, "تم حفظ البيانات", "تم تحديث بياناتك بنجاح")
            ok(app.userFull(c.me))
        }
    }

    // ---------------- avatar
    private fun putAvatar(c: Ctx): Response {
        val body = c.req.body
        if (body.isEmpty()) throw badRequest("empty_body", "لم يتم إرسال صورة")
        if (body.size > app.cfg.maxAvatarBytes) throw ApiError(413, "payload_too_large", "حجم الصورة أكبر من 2 ميجابايت")
        val mime = Magic.avatarMime(body) ?: throw ApiError(415, "unsupported_media", "الصيغة غير مدعومة (JPG / PNG / WEBP فقط)")
        val ct = c.req.headers["content-type"]?.substringBefore(';')?.trim()?.lowercase()
        if (ct != null && ct != mime && ct != "application/octet-stream") throw ApiError(415, "unsupported_media", "نوع المحتوى لا يطابق الملف")
        // Atomic write: temp file then rename (never leaves a half-written avatar).
        val tmp = app.avatarsDir.resolve("${c.myId}.tmp"); val dst = app.avatarsDir.resolve("${c.myId}.bin")
        Files.write(tmp, body); Files.move(tmp, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        val v = app.clock.now()
        st.write { c.me["avatarVersion"] = v; c.me["avatarMime"] = mime }
        app.audit.log(c.myId, "avatar_set", ip = c.req.ip)
        return ok(obj("avatarVersion" to v))
    }

    private fun deleteAvatar(c: Ctx): Response {
        st.write { c.me["avatarVersion"] = 0L; c.me["avatarMime"] = "" }
        runCatching { Files.deleteIfExists(app.avatarsDir.resolve("${c.myId}.bin")) }
        return noContent()
    }

    private fun getAvatar(c: Ctx): Response {
        val id = c.id()
        val u = st.read { st.users[id] } ?: throw notFound()
        val mime = u.str("avatarMime") ?: ""
        val f = app.avatarsDir.resolve("$id.bin")
        if (mime.isEmpty() || !Files.exists(f)) throw notFound("لا توجد صورة")
        return Response(200, Files.readAllBytes(f), mime, mapOf("Cache-Control" to "private, max-age=300", "Content-Disposition" to "inline"))
    }
}
