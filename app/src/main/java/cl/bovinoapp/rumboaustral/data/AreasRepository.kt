package cl.bovinoapp.rumboaustral.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class AreasRepository(private val dao: AreaDao) {
    fun observeAll(): Flow<List<Area>> = dao.observeAll()

    suspend fun getById(id: Long): Area? = dao.getById(id)

    suspend fun getVertices(areaId: Long): List<AreaVertex> = dao.getVertices(areaId)

    /** Todas las áreas con su geometría, para reconciliar una importación (§7 del diseño) — ver [AreaImportPlanner]. */
    suspend fun allWithGeometry(): List<ExistingAreaGeometry> =
        observeAll().first().map { area ->
            ExistingAreaGeometry(
                id = area.id,
                name = area.name,
                kind = area.kind,
                zoneLabelId = area.zoneLabelId,
                ring = dao.getVertices(area.id).map { it.latitude to it.longitude }
            )
        }

    /** Aplica la reconciliación de una importación (creaciones + actualizaciones de tipo/geometría) en una sola transacción. */
    suspend fun importReconciled(
        creates: List<Pair<Area, List<Pair<Double, Double>>>>,
        updates: List<Triple<Long, AreaKind, List<Pair<Double, Double>>>>
    ) = dao.importReconciled(creates, updates)

    /** Crea un área con su geometría (anillo abierto). @throws IllegalArgumentException si el polígono no es válido. */
    suspend fun create(area: Area, ring: List<Pair<Double, Double>>): Long = dao.insertWithVertices(area, ring)

    /** Actualiza nombre/descripción/estilo/colección, sin tocar la geometría ni `visible` (ver [AreaDao.updateDetails]). */
    suspend fun updateDetails(area: Area) = dao.updateDetails(
        id = area.id,
        name = area.name,
        description = area.description,
        kind = area.kind,
        zoneLabelId = area.zoneLabelId,
        strokeColor = area.strokeColor,
        fillColor = area.fillColor,
        fillOpacity = area.fillOpacity,
        updatedAt = System.currentTimeMillis()
    )

    /** Reemplaza la geometría de un área ya existente. @throws IllegalArgumentException si el polígono no es válido. */
    suspend fun updateGeometry(areaId: Long, ring: List<Pair<Double, Double>>) = dao.replaceVertices(areaId, ring)

    /** Invierte `visible` directamente en la base (ver [AreaDao.toggleVisible]): no pisa ninguna otra edición concurrente. */
    suspend fun toggleVisible(areaId: Long) = dao.toggleVisible(areaId, System.currentTimeMillis())

    /** Fija `visible` de una sola área a un valor conocido (ver [AreaDao.setVisible]). */
    suspend fun setVisible(areaId: Long, visible: Boolean) = dao.setVisible(areaId, visible, System.currentTimeMillis())

    /** Fija `visible` para toda una colección de una vez (ver [AreaDao.setVisibleForZone]). */
    suspend fun setVisibleForZone(zoneLabelId: Long?, visible: Boolean) =
        dao.setVisibleForZone(zoneLabelId, visible, System.currentTimeMillis())

    suspend fun delete(id: Long) = dao.deleteById(id)
}
