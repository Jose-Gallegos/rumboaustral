package cl.bovinoapp.rumboaustral.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Point::class, Label::class, Track::class, TrackPoint::class, Area::class, AreaVertex::class],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun pointDao(): PointDao
    abstract fun labelDao(): LabelDao
    abstract fun trackDao(): TrackDao
    abstract fun areaDao(): AreaDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "rumbo-austral.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .addCallback(object : Callback() {
                        // Solo instalaciones nuevas; en las existentes siembra la migración.
                        override fun onCreate(db: SupportSQLiteDatabase) = seedDefaultLabels(db)
                    })
                    .build().also { instance = it }
            }

        /** Agrega la tabla de etiquetas y las tres columnas de etiqueta en points (con FK SET NULL). */
        // Públicas (no internal): Migration3To4Test, en app/src/androidTest (otro módulo Kotlin), las ejercita
        // directamente sin pasar por Room.databaseBuilder.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS labels (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "kind TEXT NOT NULL, name TEXT NOT NULL, color INTEGER NOT NULL, sortOrder INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_labels_kind ON labels (kind)")

                // SQLite no permite agregar FKs con ALTER TABLE de forma que Room las valide: se recrea la tabla.
                db.execSQL(
                    "CREATE TABLE points_new (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, " +
                        "notes TEXT NOT NULL, createdAt INTEGER NOT NULL, " +
                        "typeLabelId INTEGER, statusLabelId INTEGER, zoneLabelId INTEGER, " +
                        "FOREIGN KEY(typeLabelId) REFERENCES labels(id) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                        "FOREIGN KEY(statusLabelId) REFERENCES labels(id) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                        "FOREIGN KEY(zoneLabelId) REFERENCES labels(id) ON UPDATE NO ACTION ON DELETE SET NULL)"
                )
                db.execSQL(
                    "INSERT INTO points_new (id, name, latitude, longitude, notes, createdAt) " +
                        "SELECT id, name, latitude, longitude, notes, createdAt FROM points"
                )
                db.execSQL("DROP TABLE points")
                db.execSQL("ALTER TABLE points_new RENAME TO points")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_points_typeLabelId ON points (typeLabelId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_points_statusLabelId ON points (statusLabelId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_points_zoneLabelId ON points (zoneLabelId)")

                seedDefaultLabels(db)
            }
        }

        /** Foto por punto (columna nueva) y las tablas de recorridos grabados. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE points ADD COLUMN photoPath TEXT")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS tracks (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, startedAt INTEGER NOT NULL, endedAt INTEGER, " +
                        "distanceMeters REAL NOT NULL, avgSpeedKmh REAL NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS track_points (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "trackId INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, " +
                        "timestampMillis INTEGER NOT NULL, sequence INTEGER NOT NULL, " +
                        "FOREIGN KEY(trackId) REFERENCES tracks(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_track_points_trackId ON track_points (trackId)")
            }
        }

        /**
         * Agrega `tracks.source` (RECORDED/IMPORTED, ver [TrackSource]) y las tablas de áreas
         * georreferenciadas (potreros/exclusiones): `areas` y `area_vertices`, con la FK de
         * `areas.zoneLabelId` a `labels` (ON DELETE SET NULL, igual que las de `points`) y el
         * índice único (areaId, sequence) en `area_vertices` — ver
         * docs/areas-georreferenciadas-diseno.md §4.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN source TEXT NOT NULL DEFAULT 'RECORDED'")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS areas (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, description TEXT NOT NULL, kind TEXT NOT NULL, " +
                        "zoneLabelId INTEGER, strokeColor INTEGER NOT NULL, fillColor INTEGER NOT NULL, " +
                        "fillOpacity REAL NOT NULL, visible INTEGER NOT NULL, " +
                        "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                        "FOREIGN KEY(zoneLabelId) REFERENCES labels(id) ON UPDATE NO ACTION ON DELETE SET NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_areas_zoneLabelId ON areas (zoneLabelId)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS area_vertices (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "areaId INTEGER NOT NULL, sequence INTEGER NOT NULL, " +
                        "latitude REAL NOT NULL, longitude REAL NOT NULL, " +
                        "FOREIGN KEY(areaId) REFERENCES areas(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_area_vertices_areaId ON area_vertices (areaId)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_area_vertices_areaId_sequence " +
                        "ON area_vertices (areaId, sequence)"
                )
            }
        }

        /**
         * Separa `areas.geometryUpdatedAt` de `updatedAt`: antes, editar solo nombre/descripción
         * también movía `updatedAt`, que capas como la del mapa usaban para decidir si había que
         * volver a pedir la geometría y redibujar — ver `AreaPolygonsEffect`. Sin backfill: no
         * hay instalaciones reales todavía (único usuario, en pleno desarrollo del punto 9 del
         * diseño), así que el valor por defecto alcanza.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE areas ADD COLUMN geometryUpdatedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        private fun seedDefaultLabels(db: SupportSQLiteDatabase) {
            val defaults = listOf(
                Triple(LabelKind.TYPE, "Aguada", 0xFF1E88E5),
                Triple(LabelKind.TYPE, "Esquinero", 0xFF757575),
                Triple(LabelKind.TYPE, "Poste", 0xFFFB8C00),
                Triple(LabelKind.TYPE, "Animal muerto", 0xFF212121),
                Triple(LabelKind.TYPE, "Otro", 0xFFFDD835),
                Triple(LabelKind.STATUS, "Pendiente", 0xFFE53935),
                Triple(LabelKind.STATUS, "Resuelto", 0xFF43A047)
            )
            val orderByKind = mutableMapOf<LabelKind, Int>()
            for ((kind, name, color) in defaults) {
                val order = orderByKind.getOrDefault(kind, 0)
                orderByKind[kind] = order + 1
                db.execSQL(
                    "INSERT INTO labels (kind, name, color, sortOrder) VALUES (?, ?, ?, ?)",
                    arrayOf<Any>(kind.name, name, color.toInt(), order)
                )
            }
        }
    }
}
