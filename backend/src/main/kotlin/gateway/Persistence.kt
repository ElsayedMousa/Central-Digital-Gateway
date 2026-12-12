package gateway

import java.nio.file.*
import java.sql.Connection
import java.sql.DriverManager

/** Row of the sessions table. صف جلسة. */
class SessionRow(val id: Long, val userId: Long, val hash: String, val created: Long, val lastSeen: Long)

/** Everything the store keeps, as one consistent snapshot. لقطة كاملة للبيانات. */
class Snapshot(val nextId: Long, val nextSessionId: Long, val tables: Map<String, List<Obj>>, val sessions: List<SessionRow>)

/**
 * Where the Store keeps its data. Two implementations ship with the server:
 *  - [FilePersistence]  : DATA_DIR/store.json, atomic writes (default, zero setup, good for demos / small institutes)
 *  - [JdbcPersistence]  : any SQL database that has a JDBC driver (PostgreSQL, MySQL/MariaDB, SQLite) — set DB_URL
 * مكان حفظ البيانات: ملف (افتراضي) أو قاعدة بيانات SQL عبر JDBC.
 */
interface Persistence {
    /** null = nothing stored yet (fresh install). */
    fun load(): Snapshot?
    fun save(s: Snapshot)
    val description: String
}

class FilePersistence(private val dir: Path) : Persistence {
    private val file: Path get() = dir.resolve("store.json")
    override val description get() = "file:" + file

    @Suppress("UNCHECKED_CAST")
    override fun load(): Snapshot? {
        Files.createDirectories(dir)
        if (!Files.exists(file)) return null
        val root = Json.parseObject(Files.readAllBytes(file))
        val t = LinkedHashMap<String, List<Obj>>()
        for ((name, rows) in (root.map("tables") ?: Obj())) t[name] = (rows as List<Any?>).map { it as Obj }
        val ss = (root.list("sessions") ?: emptyList()).map { val o = it as Obj
            SessionRow(o.long("id")!!, o.long("userId")!!, o.str("hash")!!, o.long("created")!!, o.long("lastSeen")!!) }
        return Snapshot(root.long("nextId") ?: 1L, root.long("nextSessionId") ?: 1L, t, ss)
    }

    override fun save(s: Snapshot) {
        Files.createDirectories(dir)
        val root = Obj()
        root["version"] = 1L; root["nextId"] = s.nextId; root["nextSessionId"] = s.nextSessionId
        val t = Obj(); for ((n, rows) in s.tables) t[n] = rows; root["tables"] = t
        root["sessions"] = s.sessions.map { obj("id" to it.id, "userId" to it.userId, "hash" to it.hash, "created" to it.created, "lastSeen" to it.lastSeen) }
        val bytes = Json.stringify(root).toByteArray(Charsets.UTF_8)
        val tmp = dir.resolve("store.json.tmp")
        java.io.FileOutputStream(tmp.toFile()).use { it.write(bytes); it.flush(); it.fd.sync() }
        if (Files.exists(file)) Files.copy(file, dir.resolve("store.json.bak"), StandardCopyOption.REPLACE_EXISTING)
        try { Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (e: AtomicMoveNotSupportedException) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING) }
        try { Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) } catch (_: Exception) {}
    }
}

/**
 * SQL persistence over plain JDBC (no ORM). One table per entity (gw_users, gw_jobs, ...), each row = id + JSON document,
 * plus gw_sessions (token HASHES only) and gw_meta (id counters). Only changed rows are written, inside one transaction,
 * so a crash can never leave half a save. Tables are created automatically (see deploy/schema.sql for the same DDL).
 * The JDBC driver is NOT bundled: add the one you need to the class path (the Gradle file already lists PostgreSQL / SQLite / MariaDB).
 */
class JdbcPersistence(private val url: String, private val user: String?, private val password: String?, private val tableNames: List<String>) : Persistence {
    private val mysql = url.startsWith("jdbc:mysql") || url.startsWith("jdbc:mariadb")
    private val textType = if (mysql) "LONGTEXT" else "TEXT"
    private var conn: Connection? = null
    private val knownRows = HashMap<String, HashMap<Long, String>>()
    private val knownSessions = HashMap<Long, String>()
    private var knownMeta = ""
    override val description get() = url.substringBefore('?').replace(Regex("//[^/@]*@"), "//")

    init {
        // Fat jars merge META-INF/services files and keep only one, so register the driver for our URL explicitly.
        val driver = when { url.startsWith("jdbc:postgresql:") -> "org.postgresql.Driver"; url.startsWith("jdbc:mariadb:") -> "org.mariadb.jdbc.Driver"
            url.startsWith("jdbc:mysql:") -> "com.mysql.cj.jdbc.Driver"; url.startsWith("jdbc:sqlite:") -> "org.sqlite.JDBC"; else -> null }
        if (driver != null) try { Class.forName(driver) } catch (_: ClassNotFoundException) { System.err.println("[WARN] JDBC driver $driver not on the class path") }
    }
    init { for (t in tableNames) require(Regex("[a-z_]{1,40}").matches(t)) { "bad table name $t" } }

    private fun c(): Connection {
        var x = conn
        if (x == null || x.isClosed || !(try { x.isValid(2) } catch (_: Exception) { false })) {
            try { x?.close() } catch (_: Exception) {}
            x = if (user != null) DriverManager.getConnection(url, user, password) else DriverManager.getConnection(url)
            x.autoCommit = false; conn = x
        }
        return x!!
    }

    private fun ddl(): List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS gw_meta (k VARCHAR(64) PRIMARY KEY, v VARCHAR(255) NOT NULL)",
        "CREATE TABLE IF NOT EXISTS gw_sessions (id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, hash VARCHAR(128) NOT NULL, created BIGINT NOT NULL, last_seen BIGINT NOT NULL)",
    ) + tableNames.map { "CREATE TABLE IF NOT EXISTS gw_$it (id BIGINT PRIMARY KEY, data $textType NOT NULL)" }

    override fun load(): Snapshot? {
        val cn = c()
        try {
            cn.createStatement().use { st -> for (q in ddl()) st.execute(q) }
            cn.commit()
            var next = 0L; var nextS = 0L; var found = false
            cn.createStatement().use { st -> st.executeQuery("SELECT k, v FROM gw_meta").use { r ->
                while (r.next()) { found = true; when (r.getString(1)) { "nextId" -> next = r.getString(2).toLong(); "nextSessionId" -> nextS = r.getString(2).toLong() } } } }
            if (!found) { cn.commit(); return null }
            val tables = LinkedHashMap<String, List<Obj>>()
            for (t in tableNames) {
                val rows = ArrayList<Obj>(); val known = HashMap<Long, String>()
                cn.createStatement().use { st -> st.executeQuery("SELECT id, data FROM gw_$t ORDER BY id").use { r ->
                    while (r.next()) { val json = r.getString(2); rows.add(Json.parseObject(json.toByteArray(Charsets.UTF_8))); known[r.getLong(1)] = json } } }
                tables[t] = rows; knownRows[t] = known
            }
            val ss = ArrayList<SessionRow>()
            cn.createStatement().use { st -> st.executeQuery("SELECT id, user_id, hash, created, last_seen FROM gw_sessions ORDER BY id").use { r ->
                while (r.next()) { val s = SessionRow(r.getLong(1), r.getLong(2), r.getString(3), r.getLong(4), r.getLong(5)); ss.add(s); knownSessions[s.id] = sig(s) } } }
            cn.commit()
            knownMeta = "$next|$nextS"
            return Snapshot(next, nextS, tables, ss)
        } catch (e: Exception) { try { cn.rollback() } catch (_: Exception) {}; throw e }
    }

    private fun sig(s: SessionRow) = "${s.userId}|${s.hash}|${s.created}|${s.lastSeen}"

    override fun save(s: Snapshot) {
        val cn = c()
        // 1) work out what changed (nothing is marked as saved until the commit succeeds)
        class Change(val table: String, val del: List<Long>, val put: List<Pair<Long, String>>)
        val changes = ArrayList<Change>()
        for ((t, rows) in s.tables) {
            val known = knownRows[t] ?: HashMap()
            val now = HashMap<Long, String>(rows.size * 2)
            val put = ArrayList<Pair<Long, String>>()
            for (r in rows) { val id = r.long("id")!!; val js = Json.stringify(r); now[id] = js; if (known[id] != js) put.add(id to js) }
            val del = known.keys.filter { it !in now }
            if (put.isNotEmpty() || del.isNotEmpty()) changes.add(Change(t, del, put))
            knownRows[t] = known   // replaced after commit below
            pending[t] = now
        }
        val sNow = s.sessions.associate { it.id to sig(it) }
        val sPut = s.sessions.filter { knownSessions[it.id] != sNow[it.id] }
        val sDel = knownSessions.keys.filter { it !in sNow }
        val meta = "${s.nextId}|${s.nextSessionId}"
        try {
            for (ch in changes) {
                if (ch.del.isNotEmpty() || ch.put.isNotEmpty()) {
                    cn.prepareStatement("DELETE FROM gw_${ch.table} WHERE id = ?").use { p -> for (id in ch.del + ch.put.map { it.first }) { p.setLong(1, id); p.addBatch() }; p.executeBatch() }
                    if (ch.put.isNotEmpty()) cn.prepareStatement("INSERT INTO gw_${ch.table} (id, data) VALUES (?, ?)").use { p -> for ((id, js) in ch.put) { p.setLong(1, id); p.setString(2, js); p.addBatch() }; p.executeBatch() }
                }
            }
            if (sDel.isNotEmpty() || sPut.isNotEmpty()) {
                cn.prepareStatement("DELETE FROM gw_sessions WHERE id = ?").use { p -> for (id in sDel + sPut.map { it.id }) { p.setLong(1, id); p.addBatch() }; p.executeBatch() }
                if (sPut.isNotEmpty()) cn.prepareStatement("INSERT INTO gw_sessions (id, user_id, hash, created, last_seen) VALUES (?, ?, ?, ?, ?)").use { p ->
                    for (x in sPut) { p.setLong(1, x.id); p.setLong(2, x.userId); p.setString(3, x.hash); p.setLong(4, x.created); p.setLong(5, x.lastSeen); p.addBatch() }; p.executeBatch() }
            }
            if (meta != knownMeta) {
                cn.prepareStatement("DELETE FROM gw_meta WHERE k = ?").use { p -> p.setString(1, "nextId"); p.addBatch(); p.setString(1, "nextSessionId"); p.addBatch(); p.executeBatch() }
                cn.prepareStatement("INSERT INTO gw_meta (k, v) VALUES (?, ?)").use { p -> p.setString(1, "nextId"); p.setString(2, s.nextId.toString()); p.addBatch(); p.setString(1, "nextSessionId"); p.setString(2, s.nextSessionId.toString()); p.addBatch(); p.executeBatch() }
            }
            cn.commit()
        } catch (e: Exception) {
            try { cn.rollback() } catch (_: Exception) {}
            pending.clear()
            try { cn.close() } catch (_: Exception) {}; conn = null
            throw e
        }
        for ((t, m) in pending) knownRows[t] = m
        pending.clear()
        knownSessions.clear(); knownSessions.putAll(sNow); knownMeta = meta
    }
    private val pending = HashMap<String, HashMap<Long, String>>()
}
