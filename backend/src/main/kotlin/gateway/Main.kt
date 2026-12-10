package gateway

/** Entry point. نقطة التشغيل: `java -jar gateway-backend.jar` ثم اضبط الإعدادات من متغيرات البيئة. */
fun buildRouter(app: App): Router {
    val r = Router()
    AuthRoutes(app).register(r); DataRoutes(app).register(r); OtherRoutes(app).register(r)
    return r
}

fun main() {
    val cfg = Config.fromEnv()
    val app = App(cfg)
    val http = HttpApp(app, buildRouter(app))
    http.start()
    println("Central Digital Gateway backend listening on ${if (http.isTls) "https" else "http"}://${cfg.host}:${http.port}  (data: ${app.dir})")
    if (!http.isTls && !cfg.trustProxy) System.err.println("[WARN] serving plain HTTP. In production use TLS_KEYSTORE or a TLS reverse proxy (see deploy/).")
    Runtime.getRuntime().addShutdownHook(Thread { http.stop(); app.store.write { } })
    Thread.currentThread().join()
}
