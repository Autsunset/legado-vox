package io.legado.app

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.data.AppDatabase
import io.legado.app.data.DatabaseMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val TEST_DB = "migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java.canonicalName,
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    @Throws(IOException::class)
    fun migrateAll() {
        // Create earliest version of the database.
        helper.createDatabase(TEST_DB, 50).apply {
            close()
        }

        // Open latest version of the database. Room will validate the schema
        // once all migrations execute.
        withCurrentDatabase { database ->
            assertTrue(database.isOpen)
        }
    }

    @Test
    fun upgradeFromVox117PreservesReadingTimeAcrossDevices() {
        helper.createDatabase(TEST_DB, 102).use { database ->
            database.execSQL(
                """INSERT INTO readRecord(deviceId, bookName, bookAuthor, readTime, lastRead)
                   VALUES ('phone', 'Sample', 'Author', 70, 200),
                          ('tablet', 'Sample', 'Author', 90, 150)"""
            )
        }

        withCurrentDatabase { database ->
            database.query(
                "SELECT readTime, lastRead FROM readRecord WHERE bookName = 'Sample' AND bookAuthor = 'Author'"
            ).use { records ->
                assertEquals(1, records.count)
                assertTrue(records.moveToFirst())
                assertEquals(160L, records.getLong(0))
                assertEquals(200L, records.getLong(1))
            }
        }
    }

    private fun withCurrentDatabase(check: (SupportSQLiteDatabase) -> Unit) {
        val database = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java,
            TEST_DB
        ).addMigrations(*DatabaseMigrations.migrations).build()
        try {
            check(database.openHelper.writableDatabase)
        } finally {
            database.close()
        }
    }
}
