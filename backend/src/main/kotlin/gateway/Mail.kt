package gateway

import java.io.*
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocketFactory

/** Sends e-mails (password reset codes). إرسال البريد (رموز استرداد كلمة المرور). */
interface Mailer { fun send(to: String, subject: String, body: String) }

/** MAIL_MODE=log : prints the message to the server log (development only!). */
class LogMailer : Mailer {
    override fun send(to: String, subject: String, body: String) { System.out.println("[MAIL] to=$to subject=$subject\n$body") }
}

/** MAIL_MODE=off : drops messages. */
class NoMailer : Mailer { override fun send(to: String, subject: String, body: String) {} }

/**
 * Minimal SMTP client (AUTH LOGIN/PLAIN, STARTTLS or implicit TLS). Runs on a background thread so requests never wait for mail.
 * عميل SMTP بسيط يعمل في خيط خلفي.
 */
class SmtpMailer(private val cfg: Config) : Mailer {
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "mail").also { it.isDaemon = true } }

    override fun send(to: String, subject: String, body: String) {
        pool.submit { try { deliver(to, subject, body) } catch (e: Exception) { System.err.println("[MAIL] failed: ${e.javaClass.simpleName}") } }
    }

    private class Conn(var s: Socket) {
        var r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
        var w = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
        fun line(l: String) { w.write(l); w.write("\r\n"); w.flush() }
        /** Reads a (possibly multi-line) reply and returns the 3-digit code. */
        fun reply(): Int { var code: Int; while (true) { val l = r.readLine() ?: throw IOException("closed"); code = l.take(3).toInt(); if (l.length < 4 || l[3] != '-') return code } }
        fun expect(vararg ok: Int) { val c = reply(); if (c !in ok) throw IOException("SMTP $c") }
    }

    private fun deliver(to: String, subject: String, body: String) {
        val host = cfg.smtpHost ?: return
        val raw = if (cfg.smtpSecurity == "ssl") SSLSocketFactory.getDefault().createSocket(host, cfg.smtpPort) else Socket(host, cfg.smtpPort)
        raw.soTimeout = 15000
        val c = Conn(raw)
        try {
            c.expect(220); c.line("EHLO gateway.local"); c.expect(250)
            if (cfg.smtpSecurity == "starttls") {
                c.line("STARTTLS"); c.expect(220)
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(c.s, host, cfg.smtpPort, true)
                c.s = ssl; c.r = BufferedReader(InputStreamReader(ssl.getInputStream(), Charsets.UTF_8)); c.w = BufferedWriter(OutputStreamWriter(ssl.getOutputStream(), Charsets.UTF_8))
                c.line("EHLO gateway.local"); c.expect(250)
            }
            val u = cfg.smtpUser; val p = cfg.smtpPassword
            if (u != null && p != null) {
                val e = Base64.getEncoder()
                c.line("AUTH LOGIN"); c.expect(334); c.line(e.encodeToString(u.toByteArray())); c.expect(334); c.line(e.encodeToString(p.toByteArray())); c.expect(235)
            }
            c.line("MAIL FROM:<${clean(cfg.smtpFrom)}>"); c.expect(250)
            c.line("RCPT TO:<${clean(to)}>"); c.expect(250, 251)
            c.line("DATA"); c.expect(354)
            val b64 = Base64.getMimeEncoder(76, "\r\n".toByteArray())
            c.line("From: ${clean(cfg.smtpFrom)}"); c.line("To: ${clean(to)}")
            c.line("Subject: =?UTF-8?B?${Base64.getEncoder().encodeToString(subject.toByteArray())}?=")
            c.line("MIME-Version: 1.0"); c.line("Content-Type: text/plain; charset=UTF-8"); c.line("Content-Transfer-Encoding: base64"); c.line("")
            c.line(b64.encodeToString(body.toByteArray())); c.line("."); c.expect(250)
            c.line("QUIT")
        } finally { runCatching { c.s.close() } }
    }

    /** Prevents header/command injection through CR/LF. */
    private fun clean(s: String) = s.filter { it != '\r' && it != '\n' && it != '<' && it != '>' }
}

fun createMailer(cfg: Config): Mailer = when (cfg.mailMode) { "smtp" -> SmtpMailer(cfg); "off" -> NoMailer(); else -> LogMailer() }
