package gateway

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Password hashing: PBKDF2-HMAC-SHA256 with per-user salt. تجزئة كلمات المرور. */
class Passwords(private val iterations: Int) {
    private val rnd = SecureRandom()
    private val b64 = Base64.getEncoder().withoutPadding()
    private val d64 = Base64.getDecoder()

    private fun derive(pw: String, salt: ByteArray, iters: Int): ByteArray {
        val spec = PBEKeySpec(pw.toCharArray(), salt, iters, 256)
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    /** Format: pbkdf2$iterations$salt$hash */
    fun hash(pw: String): String {
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        return "pbkdf2\$$iterations\$${b64.encodeToString(salt)}\$${b64.encodeToString(derive(pw, salt, iterations))}"
    }

    fun verify(pw: String, stored: String): Boolean {
        val p = stored.split('$')
        if (p.size != 4 || p[0] != "pbkdf2") return false
        val iters = p[1].toIntOrNull() ?: return false
        return try {
            MessageDigest.isEqual(derive(pw, d64.decode(p[2]), iters), d64.decode(p[3]))   // constant-time compare
        } catch (e: Exception) { false }
    }

    /** A valid hash used to burn the same CPU time when the e-mail does not exist (anti user-enumeration timing). */
    val dummy: String by lazy { hash("dummy-password-1") }
}

/** Random tokens + keyed hashing (HMAC-SHA256). Tokens are never stored in clear text. */
class Crypto(secret: ByteArray) {
    private val rnd = SecureRandom()
    private val key = SecretKeySpec(secret, "HmacSHA256")

    fun randomToken(bytes: Int = 32): String {
        val b = ByteArray(bytes).also { rnd.nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }
    fun randomHex(bytes: Int = 16): String = ByteArray(bytes).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
    fun randomDigits(n: Int): String = buildString { repeat(n) { append(rnd.nextInt(10)) } }

    fun hmacHex(s: String): String {
        val m = Mac.getInstance("HmacSHA256"); m.init(key)
        return m.doFinal(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
    fun safeEquals(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    companion object {
        fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** Sliding-window rate limiter per key (usually the client IP). */
class RateLimiter(private val limit: Int, private val windowMs: Long, private val clock: Clock) {
    private val hits = HashMap<String, ArrayDeque<Long>>()

    @Synchronized fun allow(key: String): Boolean {
        val now = clock.now()
        val q = hits.getOrPut(key) { ArrayDeque() }
        while (q.isNotEmpty() && now - q.first() > windowMs) q.removeFirst()
        if (q.size >= limit) return false
        q.addLast(now)
        if (hits.size > 20_000) hits.entries.removeIf { it.value.isEmpty() || now - it.value.last() > windowMs }
        return true
    }
}

/** Failed-login tracking & temporary lock. قفل مؤقت بعد محاولات دخول فاشلة. */
class Lockout(private val maxFails: Int, private val lockMs: Long, private val clock: Clock) {
    private class Rec(var count: Int, var first: Long, var lockedUntil: Long)
    private val recs = ConcurrentHashMap<String, Rec>()

    /** Remaining lock time in ms (0 = not locked). */
    fun lockedFor(key: String): Long {
        val r = recs[key] ?: return 0
        val left = r.lockedUntil - clock.now()
        return if (left > 0) left else 0
    }

    fun fail(key: String, limit: Int = maxFails) {
        val now = clock.now()
        val r = recs.computeIfAbsent(key) { Rec(0, now, 0) }
        synchronized(r) {
            if (now - r.first > lockMs) { r.count = 0; r.first = now }
            r.count++
            if (r.count >= limit) { r.lockedUntil = now + lockMs; r.count = 0; r.first = now }
        }
        if (recs.size > 50_000) recs.entries.removeIf { it.value.lockedUntil < now && now - it.value.first > lockMs }
    }

    fun success(key: String) { recs.remove(key) }
}
