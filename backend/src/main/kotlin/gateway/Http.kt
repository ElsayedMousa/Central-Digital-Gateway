package gateway

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsServer
import com.sun.net.httpserver.HttpsConfigurator
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

// ------------------------------------------------------------------ errors & responses
class ApiError(val status: Int, val code: String, message: String, val headers: Map<String, String> = emptyMap()) : RuntimeException(message)

fun badRequest(code: String, msg: String) = ApiError(400, code, msg)
fun unauthorized(msg: String = "يلزم تسجيل الدخول") = ApiError(401, "unauthorized", msg)
fun forbidden(msg: String = "غير مسموح لك بهذا الإجراء") = ApiError(403, "forbidden", msg)
fun notFound(msg: String = "غير موجود") = ApiError(404, "not_found", msg)
fun conflict(code: String, msg: String) = ApiError(409, code, msg)

class Response(val status: Int, val body: ByteArray = ByteArray(0), val contentType: String? = null, val headers: Map<String, String> = emptyMap())

fun ok(v: Any?, status: Int = 200) = Response(status, Json.stringify(v).toByteArray(Charsets.UTF_8), "application/json; charset=utf-8")
fun noContent() = Response(204)

class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray, val ip: String)

class Ctx(val req: Request, val params: Map<String, String>, val user: Obj?, val session: Session?) {
    val me: Obj get() = user ?: throw unauthorized()
    val myId: Long get() = me.long("id")!!
    val role: String get() = me.str("role")!!

    /** Request body as JSON object, 400 on malformed JSON. */
    fun json(): Obj = try { Json.parseObject(req.body) } catch (e: Json.ParseException) { throw badRequest("invalid_json", "صيغة الطلب غير صحيحة (JSON)") }

    fun id(name: String = "id"): Long = params[name]?.toLongOrNull() ?: throw notFound()
}

// ------------------------------------------------------------------ router
class Route(val method: String, val segs: List<String>, val auth: Boolean, val maxBody: Int?, val handler: (Ctx) -> Response)

class Router {
    private val routes = ArrayList<Route>()

    fun add(method: String, pattern: String, auth: Boolean = true, maxBody: Int? = null, h: (Ctx) -> Response) {
        routes.add(Route(method, pattern.trim('/').split('/'), auth, maxBody, h))
    }
    fun get(p: String, auth: Boolean = true, h: (Ctx) -> Response) = add("GET", p, auth, null, h)
    fun post(p: String, auth: Boolean = true, maxBody: Int? = null, h: (Ctx) -> Response) = add("POST", p, auth, maxBody, h)
    fun put(p: String, auth: Boolean = true, maxBody: Int? = null, h: (Ctx) -> Response) = add("PUT", p, auth, maxBody, h)
    fun delete(p: String, auth: Boolean = true, h: (Ctx) -> Response) = add("DELETE", p, auth, null, h)

    /** Returns the route + path params, or throws 404 / 405. */
    fun find(method: String, segs: List<String>): Pair<Route, Map<String, String>> {
        val allowed = LinkedHashSet<String>()
        for (r in routes) {
            if (r.segs.size != segs.size) continue
            val params = HashMap<String, String>(); var okMatch = true
            for (i in segs.indices) {
                val p = r.segs[i]
                if (p.startsWith("{") && p.endsWith("}")) params[p.substring(1, p.length - 1)] = segs[i]
                else if (p != segs[i]) { okMatch = false; break }
            }
            if (!okMatch) continue
            if (r.method == method) return r to params
            allowed.add(r.method)
        }
        if (allowed.isNotEmpty()) throw ApiError(405, "method_not_allowed", "الطريقة غير مسموحة", mapOf("Allow" to allowed.joinToString(", ")))
        throw notFound("المسار غير موجود")
    }
}

// ------------------------------------------------------------------ HTTP(S) server
class HttpApp(private val app: App, private val router: Router) {
    private var server: HttpServer? = null
    val port: Int get() = server!!.address.port
    val isTls: Boolean get() = server is HttpsServer

    fun start() {
        val cfg = app.cfg
        // Slow-client protection (Slowloris): seconds allowed to read a request / write a response.
        System.setProperty("sun.net.httpserver.maxReqTime", "30")
        System.setProperty("sun.net.httpserver.maxRspTime", "120")
        System.setProperty("sun.net.httpserver.idleInterval", "30")
        System.setProperty("sun.net.httpserver.maxIdleConnections", "200")
        val addr = InetSocketAddress(cfg.host, cfg.port)
        val s: HttpServer = if (cfg.tlsKeystore != null) {
            val ks = KeyStore.getInstance("PKCS12")
            java.io.FileInputStream(cfg.tlsKeystore).use { ks.load(it, (cfg.tlsKeystorePassword ?: "").toCharArray()) }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); kmf.init(ks, (cfg.tlsKeystorePassword ?: "").toCharArray())
            val ctx = SSLContext.getInstance("TLS"); ctx.init(kmf.keyManagers, null, null)
            HttpsServer.create(addr, 0).also { hs ->
                hs.httpsConfigurator = object : HttpsConfigurator(ctx) {
                    override fun configure(params: com.sun.net.httpserver.HttpsParameters) {
                        val p = ctx.defaultSSLParameters; p.protocols = arrayOf("TLSv1.3", "TLSv1.2"); params.setSSLParameters(p)
                    }
                }
            }
        } else HttpServer.create(addr, 0)
        s.executor = Executors.newFixedThreadPool(cfg.threads) { r -> Thread(r, "http").also { it.isDaemon = true } }
        s.createContext("/") { ex -> handle(ex) }
        s.start(); server = s
    }

    fun stop() { server?.stop(0); (server?.executor as? java.util.concurrent.ExecutorService)?.shutdownNow(); server = null }

    private fun clientIp(ex: HttpExchange): String {
        if (app.cfg.trustProxy) {
            // The reverse proxy must OVERWRITE X-Forwarded-For with $remote_addr (see deploy/nginx.conf); we take the last hop.
            val xff = ex.requestHeaders.getFirst("X-Forwarded-For")
            if (!xff.isNullOrBlank()) return xff.split(',').last().trim().take(64)
        }
        return ex.remoteAddress.address.hostAddress
    }

    private fun decode(s: String) = URLDecoder.decode(s.replace("+", "%2B"), Charsets.UTF_8)
    private fun decodeQ(s: String) = URLDecoder.decode(s, Charsets.UTF_8)

    private fun readBody(ex: HttpExchange, limit: Int): ByteArray {
        val declared = ex.requestHeaders.getFirst("Content-Length")?.trim()?.toLongOrNull()
        if (declared != null && declared > limit) { drain(ex, declared); throw ApiError(413, "payload_too_large", "حجم الطلب أكبر من المسموح") }
        val buf = ex.requestBody.readNBytes(limit + 1)
        if (buf.size > limit) { drain(ex, 16L * 1024 * 1024); throw ApiError(413, "payload_too_large", "حجم الطلب أكبر من المسموح") }
        return buf
    }

    /** Reads and discards up to [max] bytes so the client can receive our 413 instead of a connection reset. */
    private fun drain(ex: HttpExchange, max: Long) {
        try { var left = minOf(max, 16L * 1024 * 1024); val b = ByteArray(8192); while (left > 0) { val n = ex.requestBody.read(b, 0, minOf(b.size.toLong(), left).toInt()); if (n < 0) break; left -= n } } catch (_: Exception) {}
    }

    private fun handle(ex: HttpExchange) {
        var ip = "-"
        try {
            ip = clientIp(ex)
            val method = ex.requestMethod.uppercase()
            val origin = ex.requestHeaders.getFirst("Origin")
            val corsOk = origin != null && (origin in app.cfg.corsOrigins || "*" in app.cfg.corsOrigins)

            if (!app.limiter.allow(ip)) throw ApiError(429, "rate_limited", "عدد الطلبات كبير، حاول بعد قليل", mapOf("Retry-After" to "30"))

            if (method == "OPTIONS") {          // CORS pre-flight (only if CORS_ORIGINS configured)
                if (!corsOk) throw ApiError(405, "method_not_allowed", "الطريقة غير مسموحة")
                send(ex, Response(204, headers = mapOf("Access-Control-Allow-Methods" to "GET, POST, PUT, DELETE, OPTIONS",
                    "Access-Control-Allow-Headers" to "Authorization, Content-Type, X-File-Name", "Access-Control-Max-Age" to "600")), corsOrigin = origin)
                return
            }

            val rawPath = ex.requestURI.rawPath ?: "/"
            if (rawPath.length > 512) throw badRequest("bad_path", "مسار غير صالح")
            val allSegs = rawPath.trim('/').split('/').filter { it.isNotEmpty() }.map { decode(it) }
            // Every endpoint lives under /api/v1 (versioned API). كل المسارات تحت /api/v1
            if (allSegs.size < 2 || allSegs[0] != "api" || allSegs[1] != "v1") throw notFound("المسار غير موجود")
            val segs = allSegs.drop(2)
            val query = HashMap<String, String>()
            ex.requestURI.rawQuery?.split('&')?.forEach { kv ->
                if (kv.isNotEmpty()) { val i = kv.indexOf('='); if (i > 0) query[decodeQ(kv.substring(0, i))] = decodeQ(kv.substring(i + 1)) else query[decodeQ(kv)] = "" }
            }
            val (route, params) = router.find(method, segs)

            if (!route.auth && !app.authLimiter.allow(ip)) throw ApiError(429, "rate_limited", "محاولات كثيرة، حاول بعد قليل", mapOf("Retry-After" to "30"))

            // Authentication happens BEFORE the body is read, so anonymous clients cannot make us buffer big bodies.
            var user: Obj? = null; var session: Session? = null
            val authH = ex.requestHeaders.getFirst("Authorization")
            if (route.auth) {
                val token = authH?.takeIf { it.startsWith("Bearer ") }?.substring(7)?.trim()
                val pair = app.authenticate(token) ?: throw unauthorized()
                user = pair.first; session = pair.second
            } else if (authH != null && authH.startsWith("Bearer ")) {
                app.authenticate(authH.substring(7).trim())?.let { user = it.first; session = it.second }   // optional (e.g. logout is auth=true anyway)
            }

            val hdrs = HashMap<String, String>()
            for ((k, v) in ex.requestHeaders) if (v.isNotEmpty()) hdrs[k.lowercase()] = v[0]
            val hasBody = method == "POST" || method == "PUT"
            val body = if (hasBody) readBody(ex, route.maxBody ?: app.cfg.maxJsonBytes) else { drain(ex, 1024); ByteArray(0) }

            val resp = route.handler(Ctx(Request(method, "/" + segs.joinToString("/"), query, hdrs, body, ip), params, user, session))
            send(ex, resp, corsOrigin = if (corsOk) origin else null)
        } catch (e: ApiError) {
            val m = obj("error" to obj("code" to e.code, "message" to (e.message ?: "")))
            send(ex, Response(e.status, Json.stringify(m).toByteArray(Charsets.UTF_8), "application/json; charset=utf-8", e.headers), corsOrigin = null)
        } catch (e: Throwable) {
            System.err.println("[ERROR] ${e.javaClass.name}: ${e.message}")    // details only in the server log, never to the client
            if (app.debug) e.printStackTrace()
            val m = obj("error" to obj("code" to "internal_error", "message" to "حدث خطأ غير متوقع"))
            send(ex, Response(500, Json.stringify(m).toByteArray(Charsets.UTF_8), "application/json; charset=utf-8"), corsOrigin = null)
        }
    }

    private fun send(ex: HttpExchange, r: Response, corsOrigin: String?) {
        try {
            val h = ex.responseHeaders
            h.set("X-Content-Type-Options", "nosniff")
            h.set("X-Frame-Options", "DENY")
            h.set("Referrer-Policy", "no-referrer")
            h.set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
            h.set("Cache-Control", "no-store")
            h.set("Cross-Origin-Resource-Policy", "same-site")
            h.set("Permissions-Policy", "geolocation=(), camera=(), microphone=()")
            if (isTls || app.cfg.trustProxy) h.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
            if (corsOrigin != null) { h.set("Access-Control-Allow-Origin", corsOrigin); h.set("Vary", "Origin") }
            if (r.contentType != null) h.set("Content-Type", r.contentType)
            for ((k, v) in r.headers) h.set(k, v)
            if (r.status == 204 || r.status == 304) { ex.sendResponseHeaders(r.status, -1) }
            else { ex.sendResponseHeaders(r.status, if (r.body.isEmpty()) -1 else r.body.size.toLong()); if (r.body.isNotEmpty()) ex.responseBody.use { it.write(r.body) } }
        } finally { ex.close() }
    }
}
