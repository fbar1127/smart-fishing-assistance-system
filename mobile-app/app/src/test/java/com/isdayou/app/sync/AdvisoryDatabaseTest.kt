package com.isdayou.app.sync

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the real SQL of Step 9 on an in-memory SQLite database (same engine Android uses):
 * the version 1 → 2 migration and the "in effect today" filter used by [ReferenceDao.observeAdvisoriesInEffect].
 */
class AdvisoryDatabaseTest {
    private lateinit var db: Connection
    private val today = "2026-10-05"

    // The advisories table exactly as Room created it in version 1 (before Step 9).
    private val createV1 = "CREATE TABLE IF NOT EXISTS `advisories` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
        "`body` TEXT NOT NULL, `zoneId` TEXT, `speciesId` INTEGER, `validFrom` TEXT, `validTo` TEXT, " +
        "`sourceUrl` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `updatedAt` TEXT NOT NULL, PRIMARY KEY(`id`))"

    @Before fun open() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec(createV1)
    }

    @After fun close() = db.close()

    private fun exec(sql: String) { db.createStatement().use { it.execute(sql) } }

    private fun insertV1(id: String, from: String? = null, to: String? = null, active: Boolean = true) =
        exec("INSERT INTO advisories (id, title, body, zoneId, speciesId, validFrom, validTo, sourceUrl, isActive, updatedAt) " +
            "VALUES ('$id', 'T', 'B', NULL, 5, ${from?.let { "'$it'" } ?: "NULL"}, ${to?.let { "'$it'" } ?: "NULL"}, '', " +
            "${if (active) 1 else 0}, '2026-09-27')")

    private fun migrate() = ReferenceDatabase.MIGRATION_1_2_SQL.forEach(::exec)

    private fun inEffectIds(day: String): Set<String> =
        db.prepareStatement("SELECT id FROM advisories WHERE $ADVISORY_IN_EFFECT").use { st ->
            st.setString(1, day)   // both ":today" are the same named parameter
            st.executeQuery().use { rs -> buildSet { while (rs.next()) add(rs.getString(1)) } }
        }

    // ---- Migration 1 → 2 ----

    @Test fun migrationKeepsOldRowsAndFillsDefaults() {
        insertV1("old")
        migrate()
        db.createStatement().use { st ->
            st.executeQuery("SELECT title, advisoryType, authority FROM advisories WHERE id = 'old'").use { rs ->
                assertTrue("the saved advisory must survive the update", rs.next())
                assertEquals("T", rs.getString(1))
                assertEquals("general", rs.getString(2))
                assertEquals("", rs.getString(3))
            }
        }
    }

    @Test fun migrationAddsNotNullTextColumns() {
        migrate()
        val columns = mutableMapOf<String, Pair<String, Boolean>>()
        db.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(advisories)").use { rs ->
                while (rs.next()) columns[rs.getString("name")] = rs.getString("type") to (rs.getInt("notnull") == 1)
            }
        }
        // Room checks these against the Advisory entity when the database opens: String = TEXT NOT NULL.
        assertEquals("TEXT" to true, columns["advisoryType"])
        assertEquals("TEXT" to true, columns["authority"])
        assertEquals(12, columns.size)
    }

    // ---- "In effect today" filter ----

    @Test fun noDatesIsAlwaysInEffect() {
        insertV1("a"); migrate()
        assertEquals(setOf("a"), inEffectIds(today))
    }

    @Test fun onlyFromDate() {
        insertV1("started", from = "2026-10-01"); insertV1("startsToday", from = today); insertV1("future", from = "2026-11-01")
        migrate()
        assertEquals(setOf("started", "startsToday"), inEffectIds(today))
    }

    @Test fun onlyToDate() {
        insertV1("open", to = "2026-12-31"); insertV1("endsToday", to = today); insertV1("expired", to = "2026-10-04")
        migrate()
        assertEquals(setOf("open", "endsToday"), inEffectIds(today))
    }

    @Test fun expiredWindowIsHidden() {
        insertV1("expired", from = "2026-06-01", to = "2026-09-30"); migrate()
        assertTrue(inEffectIds(today).isEmpty())
    }

    @Test fun futureWindowIsHiddenUntilItStarts() {
        insertV1("future", from = "2026-11-01", to = "2027-01-31"); migrate()
        assertTrue(inEffectIds(today).isEmpty())
        assertEquals(setOf("future"), inEffectIds("2026-11-01"))
    }

    @Test fun inactiveIsHiddenEvenWhenTheDatesMatch() {
        insertV1("off", from = "2026-10-01", to = "2026-10-31", active = false); migrate()
        assertTrue(inEffectIds(today).isEmpty())
    }
}
