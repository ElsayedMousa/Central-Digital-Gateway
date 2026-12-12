package com.graduates.app

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** خطأ قادم من السيرفر (أو من الشبكة). `msg` رسالة عربية جاهزة للعرض. */
class ApiException(val code: String, val msg: String, val status: Int) : Exception(msg)

/**
 * عميل REST بسيط (HttpURLConnection + JSON) بدون مكتبات خارجية.
 * Simple REST client — no third-party libraries. Tokens are kept only in memory (see Repo).
 */
class ApiClient(base: String, private val token: () -> String?) {
    private val root = base.trim().trimEnd('/')

    class Res(val status: Int, val bytes: ByteArray, val contentType: String?) { val text: String get() = String(bytes, Charsets.UTF_8) }

    fun call(method: String, path: String, body: Any? = null, raw: ByteArray? = null, headers: Map<String, String> = emptyMap(), contentType: String? = null): Res {
        val c = try { URL(root + path).openConnection() as HttpURLConnection } catch (e: Exception) { throw ApiException("bad_url", "عنوان السيرفر غير صحيح", 0) }
        try {
            c.requestMethod = method; c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false; c.useCaches = false
            c.setRequestProperty("Accept", "application/json, */*")
            token()?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            for ((k, v) in headers) c.setRequestProperty(k, v)
            val data: ByteArray? = raw ?: body?.let { Json.stringify(it).toByteArray(Charsets.UTF_8) }
            if (data != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", contentType ?: if (raw != null) "application/octet-stream" else "application/json; charset=utf-8")
                c.outputStream.use { it.write(data) }
            }
            val status = c.responseCode
            val bytes = (if (status in 200..399) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (status >= 400) {
                val err = runCatching { (Json.parse(String(bytes, Charsets.UTF_8)) as Obj).map("error") }.getOrNull()
                throw ApiException(err?.str("code") ?: "http_$status", err?.str("message") ?: "حدث خطأ (رمز $status)", status)
            }
            return Res(status, bytes, c.contentType)
        } catch (e: ApiException) { throw e
        } catch (e: IOException) { throw ApiException("network", "تعذر الاتصال بالسيرفر، تحقق من الإنترنت", 0)
        } finally { c.disconnect() }
    }

    fun json(method: String, path: String, body: Any? = null): Obj {
        val r = call(method, path, body)
        if (r.bytes.isEmpty()) return Obj()
        return (runCatching { Json.parse(r.text) }.getOrNull() as? Obj) ?: Obj()
    }
}
