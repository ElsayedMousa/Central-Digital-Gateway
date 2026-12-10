package com.graduates.app

/** الأدوار الأربعة. `api` هي القيمة المتبادلة مع السيرفر. */
enum class Role(val ar: String, val api: String) {
    GRADUATE("خريج", "graduate"), COMPANY("شركة", "company"), INSTITUTE("المعهد / الإدارة", "institute"), ADMIN("مدير النظام", "admin");
    companion object { fun of(api: String?) = values().firstOrNull { it.api == api } ?: GRADUATE }
}

/** مرفق: first = عنوان المرفق، second = اسم الملف، id = رقم الملف على السيرفر (0 في وضع التجربة). */
data class FileRef(val first: String, val second: String, val id: Int = 0)
typealias Files = List<FileRef>

data class User(val id: Int, val name: String, val email: String, val pass: String, val role: Role, val skills: String = "", val cv: String = "", val cvFile: String = "",
    val field: String = "", val loc: String = "", val sus: Boolean = false, val phone: String = "", val major: String = "", val year: String = "", val desc: String = "",
    val verified: Boolean = false, val avatarV: Long = 0L)
data class Job(val id: Int, val companyId: Int, val title: String, val desc: String, val loc: String, val skills: String)
data class Req(val id: Int, val jobId: Int, val userId: Int, val status: String = "قيد المراجعة", val files: Files = emptyList(), val date: String = "")
data class Note(val uid: Int, val t: String, val b: String, val link: String? = null, val read: Boolean = false, val ts: Long = System.currentTimeMillis(), val id: Int = 0)
data class Doc(val id: Int, val uid: Int, val type: String, val status: String = "قيد المراجعة", val files: Files = emptyList())
data class Init(val id: Int, val kind: String, val cat: String, val title: String, val desc: String, val date: String, val parts: List<Int> = emptyList(), val count: Int = parts.size)
data class Sug(val id: Int, val uid: Int, val u: String, val t: String, val f: String = "", val reply: String = "")
data class Dm(val a: Int, val b: Int, val t: String, val ts: Long = System.currentTimeMillis())
data class Ticket(val id: Int, val uid: Int, val type: String, val t: String, val status: String = "مفتوح", val reply: String = "", val f: String = "")
data class Fb(val uid: Int, val by: String, val job: String, val s: Int, val t: String, val appId: Int = 0)
data class Partner(val id: Int, val name: String, val kind: String, val field: String, val contact: String, val st: String = "نشط")
data class Ann(val id: Int, val t: String, val b: String, val aud: String = "all", val ts: Long = System.currentTimeMillis())

val DT = listOf("بيان حالة", "شهادة تخرج", "سيرة ذاتية رسمية", "وثيقة أخرى")
val DOCREQ = mapOf("بيان حالة" to listOf("صورة بطاقة الرقم القومي (الوجه)"), "شهادة تخرج" to listOf("صورة بطاقة الرقم القومي (الوجه)", "صورة شخصية بخلفية بيضاء"),
    "سيرة ذاتية رسمية" to listOf("صورة بطاقة الرقم القومي (الوجه)"), "وثيقة أخرى" to emptyList<String>())

object Policy {
    val EMAIL = Regex("^[A-Za-z0-9._%+\\-]{1,64}@[A-Za-z0-9\\-]{1,63}(\\.[A-Za-z0-9\\-]{1,63})+$")
    val PHONE = Regex("^01\\d{9}$")
    const val PASSWORD_MSG = "كلمة المرور يجب ألا تقل عن 8 أحرف وتحتوي على حروف وأرقام"
    fun passwordProblem(p: String): String? = if (p.length < 8 || p.length > 128 || p.none { it.isLetter() } || p.none { it.isDigit() }) PASSWORD_MSG else null
    const val MAX_FILE = 5 * 1024 * 1024
    const val MAX_AVATAR = 2 * 1024 * 1024
    val FILE_EXT = setOf("pdf", "doc", "docx", "jpg", "jpeg", "png")
    /** الاسم المختصر للتحية: أول كلمتين للخريج (مثال: «السيد محمد») وإلا الاسم كاملًا. */
    fun greeting(u: User): String = if (u.role == Role.GRADUATE) u.name.trim().split(Regex("\\s+")).take(2).joinToString(" ") else u.name
}
