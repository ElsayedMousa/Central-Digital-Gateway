import java.lang.reflect.Proxy
import java.sql.*
import java.util.Properties
import java.util.logging.Logger

/**
 * A tiny in-memory JDBC driver (jdbc:fakedb:<name>) that understands only the handful of statements JdbcPersistence issues.
 * It lets the test-suite exercise the SQL persistence code (diffing, transactions, restart) without a real database server.
 * محرّك JDBC وهمي صغير لاختبار طبقة قاعدة البيانات بدون سيرفر قاعدة بيانات حقيقي.
 */
class FakeTable(val cols: List<String>) { val rows = LinkedHashMap<Any?, Array<Any?>>(); fun copy() = FakeTable(cols).also { t -> rows.forEach { (k, v) -> t.rows[k] = v.clone() } } }
class FakeDb { var tables = LinkedHashMap<String, FakeTable>(); var statements = 0
    fun snapshot() = LinkedHashMap<String, FakeTable>().also { m -> tables.forEach { (k, v) -> m[k] = v.copy() } } }

object FakeJdbc : Driver {
    val dbs = HashMap<String, FakeDb>()
    var failNextCommit = false
    fun install() { if (DriverManager.drivers().noneMatch { it === FakeJdbc }) DriverManager.registerDriver(FakeJdbc) }
    override fun acceptsURL(url: String?) = url?.startsWith("jdbc:fakedb:") == true
    override fun connect(url: String?, info: Properties?): Connection? { if (!acceptsURL(url)) return null
        val db = synchronized(dbs) { dbs.getOrPut(url!!.removePrefix("jdbc:fakedb:")) { FakeDb() } }; return conn(db) }
    override fun getMajorVersion() = 1; override fun getMinorVersion() = 0; override fun jdbcCompliant() = false
    override fun getParentLogger(): Logger = Logger.getGlobal()
    override fun getPropertyInfo(url: String?, info: Properties?): Array<DriverPropertyInfo> = emptyArray()

    private fun conn(db: FakeDb): Connection {
        var committed = db.snapshot(); var closed = false
        fun exec(sql: String, params: List<Any?>): List<Array<Any?>>? {
            db.statements++
            val s = sql.trim().replace(Regex("\\s+"), " ")
            when {
                s.startsWith("CREATE TABLE IF NOT EXISTS ") -> { val name = s.removePrefix("CREATE TABLE IF NOT EXISTS ").substringBefore(' ')
                    if (name !in db.tables) { val inner = s.substringAfter('(').substringBeforeLast(')'); val cols = ArrayList<String>(); var d = 0; val cur = StringBuilder()
                        for (ch in inner) { if (ch == '(') d++; if (ch == ')') d--; if (ch == ',' && d == 0) { cols.add(cur.toString().trim().substringBefore(' ')); cur.clear() } else cur.append(ch) }
                        cols.add(cur.toString().trim().substringBefore(' ')); db.tables[name] = FakeTable(cols) }; return null }
                s.startsWith("SELECT ") -> { val m = Regex("SELECT (.+) FROM (\\w+)").find(s)!!; val t = db.tables[m.groupValues[2]] ?: throw SQLException("no table ${m.groupValues[2]}")
                    val idx = m.groupValues[1].split(",").map { t.cols.indexOf(it.trim()) }; return t.rows.values.map { r -> Array(idx.size) { r[idx[it]] } } }
                s.startsWith("DELETE FROM ") -> { val m = Regex("DELETE FROM (\\w+) WHERE (\\w+) = \\?").find(s)!!; val t = db.tables[m.groupValues[1]]!!; t.rows.remove(params[0]); return null }
                s.startsWith("INSERT INTO ") -> { val m = Regex("INSERT INTO (\\w+) \\((.+?)\\) VALUES").find(s)!!; val t = db.tables[m.groupValues[1]]!!
                    val cols = m.groupValues[2].split(",").map { it.trim() }; val row = arrayOfNulls<Any?>(t.cols.size); cols.forEachIndexed { i, c -> row[t.cols.indexOf(c)] = params[i] }
                    if (t.rows.containsKey(row[0])) throw SQLException("duplicate key ${row[0]}"); t.rows[row[0]] = row; return null }
            }
            throw SQLException("unsupported SQL: $s")
        }
        fun rs(rows: List<Array<Any?>>): ResultSet { var i = -1
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ResultSet::class.java)) { _, m, a ->
                when (m.name) { "next" -> { i++; i < rows.size }; "getLong" -> (rows[i][(a[0] as Int) - 1] as Number).toLong(); "getString" -> rows[i][(a[0] as Int) - 1]?.toString(); "close" -> null; else -> throw UnsupportedOperationException(m.name) } } as ResultSet }
        fun stmt(): Statement = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Statement::class.java)) { _, m, a ->
            when (m.name) { "execute" -> { exec(a[0] as String, emptyList()); false }; "executeQuery" -> rs(exec(a[0] as String, emptyList())!!); "close" -> null; else -> throw UnsupportedOperationException(m.name) } } as Statement
        fun prep(sql: String): PreparedStatement { val params = HashMap<Int, Any?>(); val batch = ArrayList<List<Any?>>()
            fun cur() = (1..(params.keys.maxOrNull() ?: 0)).map { params[it] }
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(PreparedStatement::class.java)) { _, m, a ->
                when (m.name) { "setLong", "setString" -> { params[a[0] as Int] = a[1]; null }; "addBatch" -> { batch.add(cur()); null }
                    "executeBatch" -> { batch.forEach { exec(sql, it) }; batch.clear(); IntArray(0) }; "execute" -> { exec(sql, cur()); false }
                    "executeQuery" -> rs(exec(sql, cur())!!); "close" -> null; else -> throw UnsupportedOperationException(m.name) } } as PreparedStatement }
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Connection::class.java)) { _, m, a ->
            when (m.name) { "createStatement" -> stmt(); "prepareStatement" -> prep(a[0] as String)
                "commit" -> { if (failNextCommit) { failNextCommit = false; throw SQLException("simulated commit failure") }; committed = db.snapshot(); null }
                "rollback" -> { db.tables = LinkedHashMap<String, FakeTable>().also { m2 -> committed.forEach { (k, v) -> m2[k] = v.copy() } }; null }
                "isValid" -> !closed; "isClosed" -> closed; "close" -> { closed = true; null }; "setAutoCommit" -> null; "getAutoCommit" -> false
                else -> throw UnsupportedOperationException(m.name) } } as Connection
    }
}
