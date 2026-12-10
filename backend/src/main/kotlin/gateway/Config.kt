package gateway

/**
 * All configuration comes from environment variables (nothing is hard-coded or committed).
 * كل الإعدادات من متغيرات البيئة فقط — لا أسرار داخل الكود.
 */
class Clock {
    @Volatile var offsetMs: Long = 0L          // tests can move time forward
    fun now(): Long = System.currentTimeMillis() + offsetMs
}

data class Config(
    val host: String,
    val port: Int,
    val dataDir: String,
    val dbUrl: String?, val dbUser: String?, val dbPassword: String?,   // optional SQL database (JDBC); empty = JSON file in DATA_DIR
    val seedDemo: Boolean,
    val bootstrapAdminEmail: String?,
    val bootstrapAdminPassword: String?,
    val tlsKeystore: String?,
    val tlsKeystorePassword: String?,
    val trustProxy: Boolean,
    val corsOrigins: Set<String>,
    val devExposeResetCode: Boolean,
    val mailMode: String,              // log | smtp | off
    val smtpHost: String?, val smtpPort: Int, val smtpUser: String?, val smtpPassword: String?,
    val smtpFrom: String, val smtpSecurity: String,   // none | starttls | ssl
    val maxJsonBytes: Int,
    val maxFileBytes: Int,
    val maxAvatarBytes: Int,
    val maxFilesPerUser: Int,
    val rateLimitPerMin: Int,
    val authRateLimitPerMin: Int,
    val loginMaxFails: Int,
    val lockoutMinutes: Int,
    val sessionIdleHours: Int,
    val sessionMaxDays: Int,
    val pbkdf2Iterations: Int,
    val threads: Int,
    val serverSecret: String?,
    val instituteWebsite: String,
) {
    companion object {
        fun fromEnv(): Config = fromMap(System.getenv())

        fun fromMap(e: Map<String, String>): Config {
            fun s(k: String): String? = e[k]?.trim()?.takeIf { it.isNotEmpty() }
            fun i(k: String, d: Int): Int = s(k)?.toIntOrNull() ?: d
            fun b(k: String, d: Boolean): Boolean = s(k)?.lowercase()?.let { it == "true" || it == "1" || it == "yes" } ?: d
            val maxFileMb = i("MAX_FILE_MB", 5); val maxAvatarMb = i("MAX_AVATAR_MB", 2)
            return Config(
                host = s("HOST") ?: "0.0.0.0",
                port = i("PORT", 8080),
                dataDir = s("DATA_DIR") ?: "./data",
                dbUrl = s("DB_URL"), dbUser = s("DB_USER"), dbPassword = s("DB_PASSWORD"),
                seedDemo = b("SEED_DEMO", false),
                bootstrapAdminEmail = s("BOOTSTRAP_ADMIN_EMAIL"),
                bootstrapAdminPassword = s("BOOTSTRAP_ADMIN_PASSWORD"),
                tlsKeystore = s("TLS_KEYSTORE"),
                tlsKeystorePassword = s("TLS_KEYSTORE_PASSWORD"),
                trustProxy = b("TRUST_PROXY", false),
                corsOrigins = (s("CORS_ORIGINS") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                devExposeResetCode = b("DEV_EXPOSE_RESET_CODE", false),
                mailMode = (s("MAIL_MODE") ?: "log").lowercase(),
                smtpHost = s("SMTP_HOST"), smtpPort = i("SMTP_PORT", 587), smtpUser = s("SMTP_USER"), smtpPassword = s("SMTP_PASSWORD"),
                smtpFrom = s("SMTP_FROM") ?: "no-reply@gateway.invalid",
                smtpSecurity = (s("SMTP_SECURITY") ?: "starttls").lowercase(),
                maxJsonBytes = i("MAX_JSON_KB", 256) * 1024,
                maxFileBytes = maxFileMb * 1024 * 1024,
                maxAvatarBytes = maxAvatarMb * 1024 * 1024,
                maxFilesPerUser = i("MAX_FILES_PER_USER", 100),
                rateLimitPerMin = i("RATE_LIMIT_PER_MIN", 240),
                authRateLimitPerMin = i("AUTH_RATE_LIMIT_PER_MIN", 30),
                loginMaxFails = i("LOGIN_MAX_FAILS", 5),
                lockoutMinutes = i("LOCKOUT_MINUTES", 15),
                sessionIdleHours = i("SESSION_IDLE_HOURS", 12),
                sessionMaxDays = i("SESSION_MAX_DAYS", 7),
                pbkdf2Iterations = i("PBKDF2_ITERATIONS", 210_000),
                threads = i("THREADS", 16),
                serverSecret = s("SERVER_SECRET"),
                instituteWebsite = s("INSTITUTE_WEBSITE") ?: "",
            )
        }
    }
}
