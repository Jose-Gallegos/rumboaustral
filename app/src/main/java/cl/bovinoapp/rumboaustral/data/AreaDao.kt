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
     * Actualiza solo nombre/descripción/estilo/colección/visibilidad, sin tocar `createdAt` ni
     * `geometryUpdatedAt`: a diferencia de escribir la entidad [Area] entera, esta consulta no
     * puede pisarlos con un valor desactualizado si quien llama tenía una copia vieja del área
     * (p. ej. si la geometría se reemplazó mientras tanto).
     */
    @Query(
        "UPDATE areas SET name = :name, description = :description, kind = :kind, " +
            "zoneLabelId = :zoneLabelId, strokeColor = :strokeColor, fillColor = :fillColor, " +
            "fillOpacity = :fillOpacity, visible = :visible, updatedAt = :updatedAt WHERE id = :id"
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
        visible: Boolean,
        updatedAt: Long
    )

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
}
