package cl.bovinoapp.rumboaustral.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Ejercita MIGRATION_3_4 directamente sobre una base real en disco con el esquema de la versión
 * 3 (tracks/labels, como los deja MIGRATION_2_3), sin pasar por Room.databaseBuilder: así no hace
 * falta mantener schemas json de versiones anteriores (exportSchema = false en este proyecto) para
 * comprobar que el SQL de la migración corre y preserva los datos existentes.
 */
@RunWith(AndroidJUnit4::class)
class Migration3To4Test {
    private val dbName = "migration-3-4-test.db"
    private lateinit var context: Context
    private lateinit var helper: SupportSQLiteOpenHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE labels (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "kind TEXT NOT NULL, name TEXT NOT NULL, color INTEGER NOT NULL, sortOrder INTEGER NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE tracks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "name TEXT NOT NULL, startedAt INTEGER NOT NULL, endedAt INTEGER, " +
                            "distanceMeters REAL NOT NULL, avgSpeedKmh REAL NOT NULL)"
                    )
                    db.execSQL(
                        "INSERT INTO tracks (name, startedAt, endedAt, distanceMeters, avgSpeedKmh) " +
                            "VALUES ('Recorrido viejo', 1000, 2000, 500.0, 3.0)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
    }

    @After
    fun tearDown() {
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun migrate_preservesExistingTracksAndCreatesAreaTables() {
        val db = helper.writableDatabase // dispara onCreate, deja la base en version 3

        AppDatabase.MIGRATION_3_4.migrate(db)

        db.query("SELECT name, source FROM tracks").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Recorrido viejo", cursor.getString(0))
            assertEquals("RECORDED", cursor.getString(1))
            assertEquals(1, cursor.count)
        }

        db.query("SELECT COUNT(*) FROM areas").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }

        db.execSQL(
            "INSERT INTO areas (name, description, kind, zoneLabelId, strokeColor, fillColor, " +
                "fillOpacity, visible, createdAt, updatedAt) VALUES " +
                "('Potrero 1', '', 'PADDOCK', NULL, -16711936, -16711936, 0.25, 1, 1, 1)"
        )
        db.execSQL(
            "INSERT INTO area_vertices (areaId, sequence, latitude, longitude) VALUES (1, 0, -53.0, -70.0)"
        )

        db.query("SELECT COUNT(*) FROM area_vertices WHERE areaId = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
    }
}
