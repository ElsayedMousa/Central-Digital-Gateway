package gateway

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Application core: configuration, storage, security services and shared helpers.
 * نواة التطبيق: الإعدادات والتخزين وخدمات الأمان والدوال المشتركة.
 */
class App(val cfg: Config, val clock: Clock = Clock()) {
    val debug = System.getenv("GATEWAY_DEBUG") == "1"
    val dir: Path = Paths.get(cfg.dataDir).toAbsolutePath().normalize()
    val filesDir: Path = dir.resolve("files")
    val avatarsDir: Path = dir.resolve("avatars")
    val store = Store(dir, if (cfg.dbUrl != null) JdbcPersistence(cfg.dbUrl, cfg.dbUser, cfg.dbPassword, Store.TABLES) else FilePersistence(dir))
    val audit: Audit
    val passwords = Passwords(cfg.pbkdf2Iterations)
    val crypto: Crypto
    val limiter = RateLimiter(cfg.rateLimitPerMin, 60_000, clock)
    val authLimiter = RateLimiter(cfg.authRateLimitPerMin, 60_000, clock)
    val lockout = Lockout(cfg.loginMaxFails, cfg.lockoutMinutes * 60_000L, clock)
    val mailer: Mailer = createMailer(cfg)

    /** Password-reset state (memory only: a restart simply invalidates pending codes). */
    class ResetCode(val hash: String, val expires: Long, var attempts: Int = 0)
    class ResetToken(val userId: Long, val expires: Long)
    val resetCodes = java.util.concurrent.ConcurrentHashMap<String, ResetCode>()
    val resetTokens = java.util.concurrent.ConcurrentHashMap<String, ResetToken>()

    init {
        Files.createDirectories(dir); Files.createDirectories(filesDir); Files.createDirectories(avatarsDir)
        try { Files.setPosixFilePermissions(dir, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) } catch (_: Exception) {}
        crypto = Crypto(loadSecret())
        audit = Audit(dir, clock)
        store.load()
        bootstrapData()
    }

    /** SERVER_SECRET from env, otherwise generated once and kept in DATA_DIR/server.key (mode 600). */
    private fun loadSecret(): ByteArray {
        cfg.serverSecret?.let { if (it.length >= 16) return it.toByteArray(Charsets.UTF_8) else System.err.println("[WARN] SERVER_SECRET is too short (<16), ignoring") }
        val f = dir.resolve("server.key")
        if (Files.exists(f)) return Files.readAllBytes(f)
        val b = ByteArray(48).also { java.security.SecureRandom().nextBytes(it) }
        Files.write(f, b)
        try { Files.setPosixFilePermissions(f, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) } catch (_: Exception) {}
        return b
    }

    // ------------------------------------------------------------ helpers
    fun today(): String = LocalDate.now(ZoneId.of("Africa/Cairo")).format(DateTimeFormatter.ofPattern("yyyy/MM/dd"))
    fun user(id: Long?): Obj? = if (id == null) null else store.users[id]
    fun userByEmail(email: String): Obj? = store.users.values.firstOrNull { it.str("email") == email }
    fun staffIds(): List<Long> = store.users.values.filter { R.isStaff(it.str("role")!!) && it.bool("suspended") != true }.map { it.long("id")!! }
    fun adminIds(): List<Long> = store.users.values.filter { it.str("role") == R.ADMIN && it.bool("suspended") != true }.map { it.long("id")!! }

    /** Creates a notification (the ONLY way notifications are created — clients cannot). Call inside store.write. */
    fun notify(userId: Long, title: String, body: String, link: String? = null) {
        store.insert(store.notifications, obj("userId" to userId, "title" to title, "body" to body, "link" to link, "read" to false, "ts" to clock.now()))
        // keep the table bounded per user
        val mine = store.notifications.values.filter { it.long("userId") == userId }
        if (mine.size > 300) mine.sortedBy { it.long("ts") }.take(mine.size - 300).forEach { store.notifications.remove(it.long("id")) }
    }

    fun tok(s: String): Set<String> = s.lowercase().split(',', '،', ' ', '\n', '\t').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    fun score(grad: Obj, job: Obj): Int {
        val need = tok(job.str("skills") ?: ""); if (need.isEmpty()) return 0
        val have = tok(grad.str("skills") ?: "")
        return need.count { it in have } * 100 / need.size
    }
    fun completeness(u: Obj): Int = listOf("name", "phone", "major", "year", "skills", "cv", "cvFile").count { !(u.str(it) ?: "").isBlank() } * 100 / 7

    // ------------------------------------------------------------ user views (never expose passHash)
    fun userFull(u: Obj): Obj = obj(
        "id" to u["id"], "name" to u["name"], "email" to u["email"], "role" to u["role"], "phone" to u["phone"], "major" to u["major"], "year" to u["year"],
        "skills" to u["skills"], "cv" to u["cv"], "cvFile" to u["cvFile"], "field" to u["field"], "loc" to u["loc"], "desc" to u["desc"],
        "suspended" to (u.bool("suspended") ?: false), "verified" to (u.bool("verified") ?: false), "avatarVersion" to (u.long("avatarVersion") ?: 0L), "createdAt" to u["createdAt"])
    fun userPublic(u: Obj): Obj = obj("id" to u["id"], "name" to u["name"], "role" to u["role"], "verified" to (u.bool("verified") ?: false),
        "avatarVersion" to (u.long("avatarVersion") ?: 0L), "field" to u["field"], "loc" to u["loc"])
    fun userApplicant(u: Obj): Obj = obj("id" to u["id"], "name" to u["name"], "email" to u["email"], "role" to u["role"], "major" to u["major"], "year" to u["year"],
        "skills" to u["skills"], "cv" to u["cv"], "cvFile" to u["cvFile"], "verified" to (u.bool("verified") ?: false), "avatarVersion" to (u.long("avatarVersion") ?: 0L))

    // ------------------------------------------------------------ sessions
    fun createSession(userId: Long): Pair<String, Long> {
        val token = crypto.randomToken(32)
        val now = clock.now()
        store.newSession(userId, crypto.hmacHex(token), now)
        return token to now + cfg.sessionIdleHours * 3_600_000L
    }

    /** Validates a bearer token. Returns (user, session) or null. Expired/suspended sessions are removed. */
    fun authenticate(token: String?): Pair<Obj, Session>? {
        if (token.isNullOrEmpty() || token.length > 200) return null
        val h = crypto.hmacHex(token)
        val s = store.sessions[h] ?: return null
        val now = clock.now()
        val u = store.read { store.users[s.userId] }
        val expired = now - s.lastSeen > cfg.sessionIdleHours * 3_600_000L || now - s.created > cfg.sessionMaxDays * 86_400_000L
        if (u == null || expired || u.bool("suspended") == true) { store.sessions.remove(h); return null }
        s.lastSeen = now
        return u to s
    }

    // ------------------------------------------------------------ first-run data
    private fun bootstrapData() {
        if (store.users.isNotEmpty()) return
        if (cfg.seedDemo) { Seed.run(this); System.out.println("[SEED] demo data created (SEED_DEMO=true) — never use in production"); return }
        val e = cfg.bootstrapAdminEmail; val p = cfg.bootstrapAdminPassword
        if (e != null && p != null && V.EMAIL.matches(e.lowercase()) && V.passwordProblem(p) == null) {
            store.write { store.insert(store.users, newUser("مدير النظام", e.lowercase(), p, R.ADMIN, verified = true)) }
            audit.log(null, "bootstrap_admin", e)
        } else System.err.println("[WARN] no users exist. Set BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD (or SEED_DEMO=true for a demo).")
    }

    fun newUser(name: String, email: String, password: String, role: String, verified: Boolean = false, extra: Map<String, Any?> = emptyMap()): Obj {
        val u = obj("name" to name, "email" to email, "passHash" to passwords.hash(password), "role" to role, "phone" to "", "major" to "", "year" to "", "skills" to "",
            "cv" to "", "cvFile" to "", "field" to "", "loc" to "", "desc" to "", "suspended" to false, "verified" to verified, "avatarVersion" to 0L, "avatarMime" to "", "createdAt" to clock.now())
        u.putAll(extra); return u
    }

    // ------------------------------------------------------------ cascade delete of a user (inside write lock)
    fun deleteUserCascade(id: Long) {
        val myJobs = store.jobs.values.filter { it.long("companyId") == id }.map { it.long("id")!! }.toSet()
        store.applications.values.removeIf { it.long("userId") == id || it.long("jobId") in myJobs }
        store.jobs.values.removeIf { it.long("companyId") == id }
        store.documents.values.removeIf { it.long("userId") == id }
        store.suggestions.values.removeIf { it.long("userId") == id }
        store.tickets.values.removeIf { it.long("userId") == id }
        store.notifications.values.removeIf { it.long("userId") == id }
        store.messages.values.removeIf { it.long("from") == id || it.long("to") == id }
        store.feedback.values.removeIf { it.long("userId") == id || it.long("byId") == id }
        store.enrollments.values.removeIf { it.long("userId") == id }
        store.usage.values.removeIf { it.long("userId") == id }
        store.initiatives.values.forEach { i -> (i["parts"] as? MutableList<*>)?.removeIf { (it as? Long) == id } }
        store.files.values.filter { it.long("ownerId") == id }.forEach { f -> runCatching { Files.deleteIfExists(filesDir.resolve(f.str("path")!!)) } }
        store.files.values.removeIf { it.long("ownerId") == id }
        runCatching { Files.deleteIfExists(avatarsDir.resolve("$id.bin")) }
        store.revokeSessions(id)
        store.users.remove(id)
    }
}
