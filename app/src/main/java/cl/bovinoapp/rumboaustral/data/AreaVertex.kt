package cl.bovinoapp.rumboaustral.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Un vértice del anillo exterior de un [Area], en el orden dado por [sequence]. Anillo abierto:
 * el primer vértice no se repite al final; el cierre se aplica implícitamente al calcular
 * área/perímetro (ver docs/areas-georreferenciadas-diseno.md §4). El índice único
 * (areaId, sequence) evita secuencias repetidas o perdidas por una escritura parcial.
 */
@Entity(
    tableName = "area_vertices",
    foreignKeys = [ForeignKey(Area::class, ["id"], ["areaId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("areaId"), Index(value = ["areaId", "sequence"], unique = true)]
)
data class AreaVertex(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val areaId: Long,
    val sequence: Int,
    val latitude: Double,
    val longitude: Double
)
