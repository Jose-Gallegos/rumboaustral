package cl.bovinoapp.rumboaustral.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * RECORDED: grabado con el GPS del dispositivo (el único caso hasta ahora). IMPORTED: viene de
 * un `LineString` de un archivo KML/GPX (ver docs/areas-georreferenciadas-diseno.md §7): no tiene
 * marcas de tiempo reales, así que duración/velocidad promedio no se calculan para él.
 */
enum class TrackSource { RECORDED, IMPORTED }

/** Un recorrido grabado: metadatos y estadísticas ya calculadas al terminar de grabar. */
@Entity(tableName = "tracks")
data class Track(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startedAt: Long,
    /** null mientras se está grabando. */
    val endedAt: Long? = null,
    val distanceMeters: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    // defaultValue debe calzar con el "DEFAULT 'RECORDED'" de MIGRATION_3_4: si no, Room ve un
    // esquema distinto entre una instalación nueva y una migrada, y falla la validación al abrir.
    @ColumnInfo(defaultValue = "'RECORDED'") val source: TrackSource = TrackSource.RECORDED
)
