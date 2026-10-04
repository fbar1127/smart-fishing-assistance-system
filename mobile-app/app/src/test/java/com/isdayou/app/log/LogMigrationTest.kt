package com.isdayou.app.log

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/** Runs the real logs.db migration 1 → 2 (Step 5b) on an in-memory SQLite database: saved logs must survive. */
class LogMigrationTest {
    private lateinit var db: Connection

    // The two tables exactly as Room created them in version 1 (Step 4).
    private val createV1 = listOf(
        "CREATE TABLE IF NOT EXISTS `identifications` (`id` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
            "`species_id` INTEGER, `label` TEXT NOT NULL, `confidence` REAL NOT NULL, `top3` TEXT NOT NULL, " +
            "`confident` INTEGER NOT NULL, `latitude` REAL, `longitude` REAL, `model_version` TEXT NOT NULL, " +
            "`uploaded` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `catch_logs` (`id` TEXT NOT NULL, `caught_at` INTEGER NOT NULL, " +
            "`species_id` INTEGER, `quantity` INTEGER NOT NULL, `weight_kg` REAL, `gear` TEXT, `notes` TEXT NOT NULL, " +
            "`latitude` REAL, `longitude` REAL, `zone_id` TEXT, `identification_id` TEXT, `uploaded` INTEGER NOT NULL, " +
            "PRIMARY KEY(`id`))",
    )

    @Before fun open() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        createV1.forEach(::exec)
        exec("INSERT INTO identifications VALUES ('i1', 1000, 30, 'Tilapia', 0.9, '[]', 1, 14.3, 121.2, 'm', 0)")
        exec("INSERT INTO catch_logs VALUES ('c1', 2000, 30, 3, 1.5, 'gill_net', 'note', NULL, NULL, NULL, 'i1', 0)")
        LogDatabase.MIGRATION_1_2_SQL.forEach(::exec)
    }

    @After fun close() = db.close()

    private fun exec(sql: String) { db.createStatement().use { it.execute(sql) } }

    private fun columns(table: String): Map<String, Pair<String, Boolean>> = buildMap {
        db.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info($table)").use { rs ->
                while (rs.next()) put(rs.getString("name"), rs.getString("type") to (rs.getInt("notnull") == 1))
            }
        }
    }

    @Test fun savedLogsSurviveAndAreNotUploadedYet() {
        db.createStatement().use { st ->
            st.executeQuery("SELECT label, uploaded, uploaded_at FROM identifications WHERE id = 'i1'").use { rs ->
                assertTrue(rs.next())
                assertEquals("Tilapia", rs.getString(1))
                assertEquals(0, rs.getInt(2))
                rs.getLong(3); assertTrue("never uploaded", rs.wasNull())
            }
            st.executeQuery("SELECT notes, uploaded_at FROM catch_logs WHERE id = 'c1'").use { rs ->
                assertTrue(rs.next())
                assertEquals("note", rs.getString(1))
                rs.getLong(2); assertTrue(rs.wasNull())
            }
        }
    }

    @Test fun newColumnsMatchTheEntities() {
        // Room checks these against the entities when the database opens: Long? = INTEGER, nullable.
        assertEquals("INTEGER" to false, columns("identifications")["uploaded_at"])
        assertEquals("INTEGER" to false, columns("catch_logs")["uploaded_at"])
        assertEquals(mapOf("id" to ("TEXT" to true), "table_name" to ("TEXT" to true)), columns("pending_deletes"))
    }
}
