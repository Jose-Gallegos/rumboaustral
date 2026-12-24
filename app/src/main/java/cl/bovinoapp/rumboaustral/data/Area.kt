package cl.bovinoapp.rumboaustral.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * PADDOCK: potrero. EXCLUSION: zona a descontar de la superficie útil de los potreros con los
 * que se superponga (ver docs/areas-georreferenciadas-diseno.md §5), nunca un potrero en sí.
 */
enum class AreaKind { PADDOCK, EXCLUSION }

/** Estilo visual por defecto según [AreaKind], para no depender del color (casi siempre vacío) de un KML importado. */
object AreaStyleDefaults {
    const val PADDOCK_STROKE: Int = 0xFF2E7D32.toInt()
    const val PADDOCK_FILL: Int = 0xFF66BB6A.toInt()
    const val EXCLUSION_STROKE: Int = 0xFFC62828.toInt()
    const val EXCLUSION_FILL: Int = 0xFFE53935.toInt()
    const val DEFAULT_FILL_OPACITY: Double = 0.25

    fun strokeColorFor(kind: AreaKind): Int = when (kind) {
        AreaKind.PADDOCK -> PADDOCK_STROKE
        AreaKind.EXCLUSION -> EXCLUSION_STROKE
    }

    fun fillColorFor(kind: AreaKind): Int = when (kind) {
        AreaKind.PADDOCK -> PADDOCK_FILL
        AreaKind.EXCLUSION -> EXCLUSION_FILL
    }
}

/**
 * Un área georreferenciada (potrero o zona de exclusión). La geometría (anillo abierto, sin
 * repetir el primer vértice al final) vive en [AreaVertex]; ver
 * docs/areas-georreferenciadas-diseno.md §4. [zoneLabelId] reutiliza `LabelKind.ZONE` como
 * colección (estancia), igual que ya hace `Point`.
 */
@Entity(
    tableName = "areas",
    foreignKeys = [ForeignKey(Label::class, ["id"], ["zoneLabelId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("zoneLabelId")]
)
data class Area(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val kind: AreaKind,
    val zoneLabelId: Long? = null,
    val strokeColor: Int = AreaStyleDefaults.strokeColorFor(kind),
    val fillColor: Int = AreaStyleDefaults.fillColorFor(kind),
    val fillOpacity: Double = AreaStyleDefaults.DEFAULT_FILL_OPACITY,
    val visible: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /**
     * Cuándo cambió por última vez la geometría (ver `AreaDao.insertWithVertices`/
     * `replaceVertices`), a diferencia de [updatedAt] que también cambia al editar solo
     * nombre/descripción/estilo. Permite invalidar cachés de geometría (p. ej. la del mapa en
     * [cl.bovinoapp.rumboaustral.ui.map.AreaPolygonsEffect]) sin redibujar por un cambio que no
     * afecta la forma del polígono.
     */
    val geometryUpdatedAt: Long = createdAt
)
