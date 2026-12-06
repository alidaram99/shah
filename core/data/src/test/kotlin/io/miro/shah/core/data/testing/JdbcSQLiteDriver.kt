package io.miro.shah.core.data.testing

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

/**
 * A minimal [SQLiteDriver] over xerial sqlite-jdbc so Room runs on the plain JVM in unit tests (Robolectric is not
 * in the offline cache). Room drives transactions with SQL (`BEGIN IMMEDIATE`, `COMMIT`, `ROLLBACK`), so the JDBC
 * connection stays in auto-commit mode and transaction depth is tracked from the executed SQL.
 */
class JdbcSQLiteDriver : SQLiteDriver {
    override fun open(fileName: String): SQLiteConnection {
        val url = if (fileName == ":memory:" || fileName.isEmpty()) "jdbc:sqlite::memory:" else "jdbc:sqlite:$fileName"
        return JdbcConnection(DriverManager.getConnection(url))
    }
}

private class JdbcConnection(val jdbc: Connection) : SQLiteConnection {
    var transactionDepth = 0

    override fun inTransaction(): Boolean = transactionDepth > 0
    override fun prepare(sql: String): SQLiteStatement = JdbcStatement(this, sql)
    override fun close() = jdbc.close()
}

private class JdbcStatement(private val conn: JdbcConnection, private val sql: String) : SQLiteStatement {
    private val ps: PreparedStatement = conn.jdbc.prepareStatement(sql)
    private var rs: ResultSet? = null
    private var executed = false
    private val verb = sql.trimStart().takeWhile { it.isLetter() }.uppercase()

    override fun bindBlob(index: Int, value: ByteArray) = ps.setBytes(index, value)
    override fun bindDouble(index: Int, value: Double) = ps.setDouble(index, value)
    override fun bindLong(index: Int, value: Long) = ps.setLong(index, value)
    override fun bindText(index: Int, value: String) = ps.setString(index, value)
    override fun bindNull(index: Int) = ps.setNull(index, Types.NULL)

    private fun row(): ResultSet = rs ?: error("no row: step() first")
    override fun getBlob(index: Int): ByteArray = row().getBytes(index + 1) ?: ByteArray(0)
    override fun getDouble(index: Int): Double = row().getDouble(index + 1)
    override fun getLong(index: Int): Long = row().getLong(index + 1)
    override fun getText(index: Int): String = row().getString(index + 1) ?: ""
    override fun isNull(index: Int): Boolean = row().getObject(index + 1) == null

    override fun getColumnCount(): Int = rs?.metaData?.columnCount ?: ps.metaData?.columnCount ?: 0
    override fun getColumnName(index: Int): String =
        (rs?.metaData ?: ps.metaData)?.getColumnLabel(index + 1) ?: error("no column $index")

    override fun getColumnType(index: Int): Int = when (val v = row().getObject(index + 1)) {
        null -> 5
        is Int, is Long, is Short, is Byte, is Boolean -> 1
        is Double, is Float -> 2
        is ByteArray -> 4
        else -> 3
    }

    override fun step(): Boolean {
        if (!executed) {
            executed = true
            val hasRows = ps.execute()
            track()
            if (!hasRows) return false
            rs = ps.resultSet
        }
        return rs?.next() ?: false
    }

    private fun track() {
        val upper = sql.trim().uppercase()
        when {
            verb == "BEGIN" || verb == "SAVEPOINT" -> conn.transactionDepth++
            verb == "COMMIT" || verb == "END" -> conn.transactionDepth = 0
            verb == "ROLLBACK" && !upper.contains(" TO ") -> conn.transactionDepth = 0
            verb == "RELEASE" -> conn.transactionDepth = (conn.transactionDepth - 1).coerceAtLeast(0)
        }
    }

    override fun reset() {
        rs?.close(); rs = null; executed = false
    }

    override fun clearBindings() = ps.clearParameters()
    override fun close() {
        rs?.close(); ps.close()
    }
}
