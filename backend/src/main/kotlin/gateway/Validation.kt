package gateway

/** Role / status constants (values are exactly what the apps send and display). */
object R {
    const val GRADUATE = "graduate"; const val COMPANY = "company"; const val INSTITUTE = "institute"; const val ADMIN = "admin"
    val ALL = setOf(GRADUATE, COMPANY, INSTITUTE, ADMIN)
    fun isStaff(r: String) = r == INSTITUTE || r == ADMIN
}

object S {
    const val PENDING = "قيد المراجعة"; const val ACCEPTED = "مقبول"; const val REJECTED = "مرفوض"
    const val OPEN = "مفتوح"; const val REPLIED = "تم الرد"; const val CLOSED = "مغلق"
    val PARTNER = setOf("نشط", "قيد التفاوض", "منتهي")
}

val DOC_TYPES = mapOf(
    "بيان حالة" to listOf("صورة بطاقة الرقم القومي (الوجه)"),
    "شهادة تخرج" to listOf("صورة بطاقة الرقم القومي (الوجه)", "صورة شخصية بخلفية بيضاء"),
    "سيرة ذاتية رسمية" to listOf("صورة بطاقة الرقم القومي (الوجه)"),
    "وثيقة أخرى" to emptyList(),
)
val TICKET_TYPES = setOf("دعم فني", "بلاغ فني", "بلاغ إداري", "استفسار")
val INIT_KINDS = setOf("مبادرة", "فعالية", "مشروع تطوعي")
val INIT_CATS = setOf("أكاديمي", "ثقافي", "رياضي", "اجتماعي")
val PARTNER_KINDS = setOf("شركة", "جمعية حكومية", "جمعية خاصة", "نادي طلابي")
val PERKS = setOf("p1", "p2", "p3")

/** Input validation helpers. التحقق من المدخلات — كل شيء يُفحص على السيرفر مهما فعل التطبيق. */
object V {
    val EMAIL = Regex("^[A-Za-z0-9._%+\\-]{1,64}@[A-Za-z0-9\\-]{1,63}(\\.[A-Za-z0-9\\-]{1,63})+$")
    val PHONE = Regex("^01\\d{9}$")
    val YEAR = Regex("^(19|20)\\d{2}$")
    val KEY = Regex("^[a-z0-9_]{1,24}$")

    /** Removes control characters (keeps \n and \t), normalises line breaks, trims. */
    fun clean(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            if (c == '\r') continue
            if (c.code < 32 && c != '\n' && c != '\t') continue
            if (c == '\u007f' || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069') continue   // control + bidi-override characters (spoofing)
            sb.append(c)
        }
        return sb.toString().trim()
    }

    fun str(o: Obj, k: String, min: Int, max: Int, label: String = k): String {
        val v = o[k]
        if (v != null && v !is String) throw badRequest("invalid_$k", "قيمة الحقل «$label» غير صحيحة")
        val s = clean((v as String?) ?: "")
        if (s.length < min) throw badRequest("invalid_$k", if (min <= 1) "الحقل «$label» مطلوب" else "الحقل «$label» يجب ألا يقل عن $min أحرف")
        if (s.length > max) throw badRequest("invalid_$k", "الحقل «$label» أطول من المسموح ($max)")
        return s
    }

    fun email(o: Obj, k: String = "email"): String {
        val s = str(o, k, 3, 120, "البريد الإلكتروني").lowercase()
        if (!EMAIL.matches(s)) throw badRequest("invalid_email", "أدخل بريدًا إلكترونيًا صحيحًا")
        return s
    }

    fun passwordProblem(pw: String): String? =
        if (pw.length < 8 || pw.length > 128 || pw.none { it.isLetter() } || pw.none { it.isDigit() }) "كلمة المرور يجب ألا تقل عن 8 أحرف وتحتوي على حروف وأرقام" else null

    fun password(o: Obj, k: String): String {
        val v = o[k] as? String ?: throw badRequest("invalid_$k", "كلمة المرور مطلوبة")
        passwordProblem(v)?.let { throw badRequest("weak_password", it) }
        return v
    }

    fun oneOf(o: Obj, k: String, allowed: Set<String>, label: String = k): String {
        val s = str(o, k, 1, 60, label)
        if (s !in allowed) throw badRequest("invalid_$k", "قيمة الحقل «$label» غير مسموحة")
        return s
    }

    fun long(o: Obj, k: String): Long = o.long(k) ?: throw badRequest("invalid_$k", "الحقل «$k» مطلوب")

    /** Normalises an attachment list [{label,name,fileId?}] — max 6 entries. */
    fun files(o: Obj, k: String = "files"): List<Obj> {
        val l = o[k] ?: return emptyList()
        if (l !is List<*>) throw badRequest("invalid_$k", "قائمة المرفقات غير صحيحة")
        if (l.size > 6) throw badRequest("too_many_files", "عدد المرفقات أكبر من المسموح")
        return l.map { e ->
            val m = e as? Obj ?: throw badRequest("invalid_$k", "مرفق غير صحيح")
            val out = obj("label" to str(m, "label", 1, 80, "عنوان المرفق"), "name" to str(m, "name", 1, 150, "اسم الملف"))
            if (m["fileId"] != null) out["fileId"] = m.long("fileId") ?: throw badRequest("invalid_fileId", "معرّف الملف غير صحيح")
            out
        }
    }
}

/** File type sniffing by magic bytes — we never trust the client's Content-Type or extension alone. */
object Magic {
    fun isJpeg(b: ByteArray) = b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()
    fun isPng(b: ByteArray) = b.size > 8 && b[0] == 0x89.toByte() && b[1] == 0x50.toByte() && b[2] == 0x4E.toByte() && b[3] == 0x47.toByte() &&
        b[4] == 0x0D.toByte() && b[5] == 0x0A.toByte() && b[6] == 0x1A.toByte() && b[7] == 0x0A.toByte()
    fun isWebp(b: ByteArray) = b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP"
    fun isPdf(b: ByteArray) = b.size > 5 && String(b, 0, 5, Charsets.ISO_8859_1) == "%PDF-"
    fun isDoc(b: ByteArray) = b.size > 8 && b[0] == 0xD0.toByte() && b[1] == 0xCF.toByte() && b[2] == 0x11.toByte() && b[3] == 0xE0.toByte()
    fun isZip(b: ByteArray) = b.size > 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() && b[2] == 0x03.toByte() && b[3] == 0x04.toByte()

    /** Returns the verified MIME for an allowed attachment, or null. */
    fun attachmentMime(name: String, b: ByteArray): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "pdf" -> if (isPdf(b)) "application/pdf" else null
            "doc" -> if (isDoc(b)) "application/msword" else null
            "docx" -> if (isZip(b)) "application/vnd.openxmlformats-officedocument.wordprocessingml.document" else null
            "jpg", "jpeg" -> if (isJpeg(b)) "image/jpeg" else null
            "png" -> if (isPng(b)) "image/png" else null
            else -> null
        }
    }
    fun avatarMime(b: ByteArray): String? = when { isJpeg(b) -> "image/jpeg"; isPng(b) -> "image/png"; isWebp(b) -> "image/webp"; else -> null }
}
