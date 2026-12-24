package cl.bovinoapp.rumboaustral.data

import kotlinx.coroutines.flow.Flow

class AreasRepository(private val dao: AreaDao) {
    fun observeAll(): Flow<List<Area>> = dao.observeAll()

    suspend fun getById(id: Long): Area? = dao.getById(id)

    suspend fun getVertices(areaId: Long): List<AreaVertex> = dao.getVertices(areaId)

    /** Crea un área con su geometría (anillo abierto). @throws IllegalArgumentException si el polígono no es válido. */
    suspend fun create(area: Area, ring: List<Pair<Double, Double>>): Long = dao.insertWithVertices(area, ring)

    /** Actualiza nombre/descripción/estilo/colección, sin tocar la geometría. */
    suspend fun updateDetails(area: Area) = dao.updateDetails(
        id = area.id,
        name = area.name,
        description = area.description,
        kind = area.kind,
        zoneLabelId = area.zoneLabelId,
        strokeColor = area.strokeColor,
        fillColor = area.fillColor,
        fillOpacity = area.fillOpacity,
        visible = area.visible,
        updatedAt = System.currentTimeMillis()
    )

    /** Reemplaza la geometría de un área ya existente. @throws IllegalArgumentException si el polígono no es válido. */
    suspend fun updateGeometry(areaId: Long, ring: List<Pair<Double, Double>>) = dao.replaceVertices(areaId, ring)

    suspend fun delete(id: Long) = dao.deleteById(id)
}
