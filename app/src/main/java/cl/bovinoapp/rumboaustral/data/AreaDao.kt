package cl.bovinoapp.rumboaustral.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import cl.bovinoapp.rumboaustral.geo.isValidPolygon
import kotlinx.coroutines.flow.Flow

@Dao
interface AreaDao {
    @Query("SELECT * FROM areas ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<Area>>

    @Query("SELECT * FROM areas WHERE id = :id")
    suspend fun getById(id: Long): Area?

    @Query("SELECT * FROM area_vertices WHERE areaId = :areaId ORDER BY sequence ASC")
    suspend fun getVertices(areaId: Long): List<AreaVertex>

    @Insert
    suspend fun insertArea(area: Area): Long

    /**
     * Actualiza solo nombre/descripción/estilo/colección, sin tocar `createdAt`,
     * `geometryUpdatedAt` ni `visible`: a diferencia de escribir la entidad [Area] entera, esta
     * consulta no puede pisar esos campos con un valor desactualizado si quien llama tenía una
     * copia vieja del área (p. ej. si la geometría se reemplazó, o se alternó la visibilidad con
     * [toggleVisible], mientras tanto). Cambiar `visible` es exclusivamente trabajo de
     * [toggleVisible]; esta consulta ni siquiera lo recibe, para que no se pueda pisar por error
     * desde una copia en memoria.
     */
    @Query(
        "UPDATE areas SET name = :name, description = :description, kind = :kind, " +
            "zoneLabelId = :zoneLabelId, strokeColor = :strokeColor, fillColor = :fillColor, " +
            "fillOpacity = :fillOpacity, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateDetails(
        id: Long,
        name: String,
        description: String,
        kind: AreaKind,
        zoneLabelId: Long?,
        strokeColor: Int,
        fillColor: Int,
        fillOpacity: Double,
        updatedAt: Long
    )

    /**
     * Invierte `visible` (y toca `updatedAt`) en la base, sin leer ni escribir el resto de los
     * campos: a diferencia de escribir la entidad [Area] entera con una copia en memoria, esta
     * consulta no puede pisar con un valor desactualizado una edición de
     * nombre/descripción/estilo/colección hecha mientras tanto, y tampoco depende de que quien
     * llama tenga el valor de `visible` al día — alternar la visibilidad desde la lista (ver
     * `AreasViewModel.toggleVisible`) es la operación más frecuente sobre un área y la que más
     * fácil es que se dispare sobre una copia vieja. `NOT` sobre el entero 0/1 que Room usa para
     * un `Boolean` da exactamente el valor contrario (`NOT 0` = 1, `NOT 1` = 0).
     */
    @Query("UPDATE areas SET visible = NOT visible, updatedAt = :updatedAt WHERE id = :id")
    suspend fun toggleVisible(id: Long, updatedAt: Long)

    /**
     * Fija (no invierte) `visible` de una sola área — a diferencia de [toggleVisible], útil cuando
     * el estado final ya se conoce de antemano (p. ej. "ver en el mapa" desde la lista, que debe
     * dejarla visible sin importar si ya lo estaba).
     */
    @Query("UPDATE areas SET visible = :visible, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setVisible(id: Long, visible: Boolean, updatedAt: Long)

    /**
     * Fija `visible` para todas las áreas de una colección a la vez (ver
     * docs/areas-georreferenciadas-diseno.md §9: "visibilidad individual/por colección"). El
     * `WHERE` compara `zoneLabelId` con una igualdad a prueba de `NULL`: en SQLite
     * `columna = NULL` nunca es verdadero, así que comparar con `=` directamente dejaría afuera a
     * "Sin colección" (`zoneLabelId IS NULL`); la primera condición cubre ese caso.
     */
    @Query(
        "UPDATE areas SET visible = :visible, updatedAt = :updatedAt " +
            "WHERE (:zoneLabelId IS NULL AND zoneLabelId IS NULL) OR zoneLabelId = :zoneLabelId"
    )
    suspend fun setVisibleForZone(zoneLabelId: Long?, visible: Boolean, updatedAt: Long)

    @Query("DELETE FROM area_vertices WHERE areaId = :areaId")
    suspend fun deleteVertices(areaId: Long)

    @Insert
    suspend fun insertVertices(vertices: List<AreaVertex>)

    @Query("DELETE FROM areas WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** Marca `updatedAt` y `geometryUpdatedAt` a la vez: se usa cuando cambia la geometría. */
    @Query("UPDATE areas SET updatedAt = :ts, geometryUpdatedAt = :ts WHERE id = :id")
    suspend fun touchGeometryUpdatedAt(id: Long, ts: Long)

    /**
     * Crea un área nueva junto con su geometría, en una sola transacción. El anillo (lat, lon)
     * debe ser una geometría aceptable (ver [isValidPolygon], §4 del diseño); si no lo es, se
     * rechaza sin escribir nada.
     */
    @Transaction
    suspend fun insertWithVertices(area: Area, ring: List<Pair<Double, Double>>): Long {
        require(isValidPolygon(ring)) { "Polígono inválido: no se puede guardar el área" }
        val areaId = insertArea(area)
        insertVertices(ring.mapIndexed { index, (lat, lon) -> AreaVertex(areaId = areaId, sequence = index, latitude = lat, longitude = lon) })
        return areaId
    }

    /**
     * Reemplaza la geometría completa de un área existente (borra los vértices viejos, inserta
     * los nuevos y actualiza `updatedAt`) en una sola transacción — ver
     * docs/areas-georreferenciadas-diseno.md §4. El anillo debe ser válido, igual que al crear.
     * `updatedAt` se escribe aquí mismo (no en un `getById`+actualización posterior) para que no
     * quede desactualizado si algo interrumpe la operación, y para no pisar cambios concurrentes
     * en el resto de los campos del área.
     */
    @Transaction
    suspend fun replaceVertices(areaId: Long, ring: List<Pair<Double, Double>>) {
        require(isValidPolygon(ring)) { "Polígono inválido: no se puede guardar el área" }
        deleteVertices(areaId)
        insertVertices(ring.mapIndexed { index, (lat, lon) -> AreaVertex(areaId = areaId, sequence = index, latitude = lat, longitude = lon) })
        touchGeometryUpdatedAt(areaId, System.currentTimeMillis())
    }

    /**
     * Aplica de una vez la reconciliación de una importación KML/KMZ (ver
     * docs/areas-georreferenciadas-diseno.md §7): crea las áreas nuevas y reemplaza tipo y
     * geometría de las que se marcaron como "posible actualización". Un área que ya no existe
     * (borrada mientras se revisaba la vista previa) se omite en vez de fallar toda la importación.
     */
    @Transaction
    suspend fun importReconciled(
        creates: List<Pair<Area, List<Pair<Double, Double>>>>,
        updates: List<Triple<Long, AreaKind, List<Pair<Double, Double>>>>
    ) {
        for ((area, ring) in creates) insertWithVertices(area, ring)
        for ((id, kind, ring) in updates) {
            val current = getById(id) ?: continue
            updateDetails(
                id = id,
                name = current.name,
                description = current.description,
                kind = kind,
                zoneLabelId = current.zoneLabelId,
                strokeColor = current.strokeColor,
                fillColor = current.fillColor,
                fillOpacity = current.fillOpacity,
                updatedAt = System.currentTimeMillis()
            )
            replaceVertices(id, ring)
        }
    }
}
