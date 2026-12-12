package gateway

import java.nio.file.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock

/** A login session. Only the HMAC of the token is stored. جلسة دخول — نخزن بصمة الرمز فقط. */
class Session(val id: Long, val userId: Long, val hash: String, val created: Long, @Volatile var lastSeen: Long)

/**
 * In-memory tables (fast reads) with write-through persistence: a JSON file by default, or any SQL database via JDBC (DB_URL).
 * Every row is a JSON object (Obj) with a numeric "id". See Persistence.kt.
 * تخزين بسيط وآمن للكتابة (كتابة ذرية) — يمكن استبداله بقاعدة بيانات لاحقًا.
 */
class Store(private val dir: Path, private val persistence: Persistence = FilePersistence(dir)) {
    val lock = ReentrantReadWriteLock()
    val tables = LinkedHashMap<String, LinkedHashMap<Long, Obj>>()
    val sessions = ConcurrentHashMap<String, Session>()   // by token hash
    private var nextId = 1L
    private var nextSessionId = 1L

    companion object {
        val TABLES = listOf("users", "jobs", "applications", "notifications", "documents", "suggestions", "messages", "tickets",
            "feedback", "initiatives", "partners", "announcements", "enrollments", "files", "usage")
    }

    init { for (t in TABLES) tables[t] = LinkedHashMap() }

    val users get() = tables["users"]!!
    val jobs get() = tables["jobs"]!!
    val applications get() = tables["applications"]!!
    val notifications get() = tables["notifications"]!!
    val documents get() = tables["documents"]!!
    val suggestions get() = tables["suggestions"]!!
    val messages get() = tables["messages"]!!
    val tickets get() = tables["tickets"]!!
    val feedback get() = tables["feedback"]!!
    val initiatives get() = tables["initiatives"]!!
    val partners get() = tables["partners"]!!
    val announcements get() = tables["announcements"]!!
    val enrollments get() = tables["enrollments"]!!
    val files get() = tables["files"]!!
    val usage get() = tables["usage"]!!      // one row per user: {id, counts:{key:n}}

    var isNew = true; private set

    fun <T> read(f: () -> T): T { lock.readLock().lock(); try { return f() } finally { lock.readLock().unlock() } }

    /** Run a mutation under the write lock and persist afterwards. */
    fun <T> write(f: () -> T): T {
        lock.writeLock().lock()
        try { val r = f(); save(); return r } finally { lock.writeLock().unlock() }
    }

    fun newId(): Long = nextId++

    fun insert(table: LinkedHashMap<Long, Obj>, row: Obj): Obj {
        val id = newId(); val out = Obj(); out["id"] = id
        for ((k, v) in row) if (k != "id") out[k] = v
        table[id] = out
        return out
    }

    fun newSession(userId: Long, hash: String, now: Long): Session {
        val s = Session(nextSessionId++, userId, hash, now, now); sessions[hash] = s; return s
    }

    fun revokeSessions(userId: Long, exceptHash: String? = null) {
        sessions.entries.removeIf { it.value.userId == userId && it.key != exceptHash }
    }

    // ---------- persistence ----------
    val storageInfo: String get() = persistence.description

    fun load() {
        val snap = persistence.load() ?: return
        isNew = false
        nextId = snap.nextId; nextSessionId = snap.nextSessionId
        for ((name, rows) in snap.tables) { val tbl = tables.getOrPut(name) { LinkedHashMap() }; for (o in rows) tbl[o.long("id")!!] = o }
        for (x in snap.sessions) sessions[x.hash] = Session(x.id, x.userId, x.hash, x.created, x.lastSeen)
    }

    fun save() {
        persistence.save(Snapshot(nextId, nextSessionId, tables.mapValues { it.value.values.toList() },
            sessions.values.map { SessionRow(it.id, it.userId, it.hash, it.created, it.lastSeen) }))
    }
    fun tableNames(): List<String> = tables.keys.toList()
}
