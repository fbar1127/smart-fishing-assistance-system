package com.isdayou.app.sync

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/** Runs the real SQL of the Room version 2 → 3 migration (conservation status) on an in-memory SQLite database. */
class SpeciesMigrationTest {
    private lateinit var db: Connection

    // The species table exactly as Room created it in version 2.
    private val createV2 = "CREATE TABLE IF NOT EXISTS `species` (`id` INTEGER NOT NULL, `commonName` TEXT NOT NULL, " +
        "`scientificName` TEXT NOT NULL, `localNames` TEXT NOT NULL, `description` TEXT NOT NULL, `habitat` TEXT NOT NULL, " +
        "`averageSize` TEXT NOT NULL, `advisoryType` TEXT NOT NULL, `advisoryText` TEXT NOT NULL, `source` TEXT NOT NULL, " +
        "`updatedAt` TEXT NOT NULL, PRIMARY KEY(`id`))"

    @Before fun open() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec(createV2)
    }

    @After fun close() = db.close()

    private fun exec(sql: String) { db.createStatement().use { it.execute(sql) } }

    private fun migrate() = ReferenceDatabase.MIGRATION_2_3_SQL.forEach(::exec)

    @Test fun migrationKeepsSavedSpeciesAsNotSet() {
        exec("INSERT INTO species VALUES (13, 'Knifefish', '', '[\"kandule\"]', 'd', 'h', 'a', 'invasive', 'x', 's', '2026-09-27')")
        migrate()
        db.createStatement().use { st ->
            st.executeQuery("SELECT commonName, conservationStatus, conservationNote, conservationSource FROM species WHERE id = 13")
                .use { rs ->
                    assertTrue("the saved species must survive the update", rs.next())
                    assertEquals("Knifefish", rs.getString(1))
                    assertEquals("not_set", rs.getString(2))
                    assertEquals("", rs.getString(3))
                    assertEquals("", rs.getString(4))
                }
        }
    }

    @Test fun migrationAddsNotNullTextColumns() {
        migrate()
        val columns = mutableMapOf<String, Pair<String, Boolean>>()
        db.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(species)").use { rs ->
                while (rs.next()) columns[rs.getString("name")] = rs.getString("type") to (rs.getInt("notnull") == 1)
            }
        }
        // Room checks these against the SpeciesRow entity when the database opens: String = TEXT NOT NULL.
        assertEquals("TEXT" to true, columns["conservationStatus"])
        assertEquals("TEXT" to true, columns["conservationNote"])
        assertEquals("TEXT" to true, columns["conservationSource"])
        assertEquals(14, columns.size)
    }
}
