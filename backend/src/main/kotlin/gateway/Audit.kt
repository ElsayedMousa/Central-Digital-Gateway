package gateway

import java.nio.file.*

/**
 * Append-only, hash-chained audit log (DATA_DIR/audit.log, one JSON per line).
 * Each line contains the hash of the previous line, so any edit/removal of old lines is detectable.
 * سجل تدقيق متسلسل بالبصمات: أي تعديل في سطر قديم يكسر السلسلة.
 */
class Audit(dir: Path, private val clock: Clock) {
    private val file = dir.resolve("audit.log")
    private var prev = "0".repeat(64)
    private val ring = ArrayDeque<Obj>()

    init {
        Files.createDirectories(dir)
        if (Files.exists(file)) {
            Files.readAllLines(file).takeLast(1000).forEach { line ->
                runCatching { val o = Json.parseObject(line.toByteArray()); ring.addLast(o); prev = o.str("hash") ?: prev }
            }
        }
    }

    @Synchronized fun log(actor: Long?, action: String, target: String? = null, ip: String = "-", detail: String? = null) {
        val e = obj("ts" to clock.now(), "actor" to actor, "action" to action, "target" to target, "ip" to ip, "detail" to detail?.take(300), "prev" to prev)
        val h = Crypto.sha256Hex(Json.stringify(e).toByteArray())
        e["hash"] = h
        Files.write(file, (Json.stringify(e) + "\n").toByteArray(), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        prev = h
        ring.addLast(e); if (ring.size > 1000) ring.removeFirst()
    }

    @Synchronized fun recent(n: Int): List<Obj> = ring.toList().takeLast(n).reversed()

    /** Re-reads the file and verifies the whole chain. */
    @Synchronized fun verify(): Boolean {
        if (!Files.exists(file)) return true
        var p = "0".repeat(64)
        for (line in Files.readAllLines(file)) {
            val o = Json.parseObject(line.toByteArray())
            val h = o.remove("hash") as? String ?: return false
            if (o.str("prev") != p) return false
            if (Crypto.sha256Hex(Json.stringify(o).toByteArray()) != h) return false
            p = h
        }
        return true
    }
}
