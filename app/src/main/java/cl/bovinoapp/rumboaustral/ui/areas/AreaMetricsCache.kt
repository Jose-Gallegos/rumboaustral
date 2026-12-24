package cl.bovinoapp.rumboaustral.ui.areas

import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.computeUsefulAreas
import cl.bovinoapp.rumboaustral.geo.polygonAreaHectares

/**
 * Cachea el resultado de [computeUsefulAreas] (la parte cara: intersección de polígonos con JTS)
 * por una firma de geometría (ver [GeometrySignature]), para que un cambio que no afecta ninguna
 * superficie (alternar `visible`, renombrar, cambiar estilo) no recalcule las intersecciones de
 * todas las áreas en cada emisión — ver docs/areas-georreferenciadas-diseno.md §9bis, aplicado acá
 * a la pantalla de gestión de áreas igual que ya se aplica al mapa.
 *
 * No es seguro para llamadas concurrentes: pensado para un único colector secuencial de un Flow
 * (igual que `AreasViewModel.items`).
 */
class AreaMetricsCache {
    /**
     * Lo único de un área que puede cambiar su superficie/superficie útil: `kind` (potrero vs.
     * exclusión) y `zoneLabelId` (a qué colección pertenece, de la que depende el descuento de
     * exclusiones) sí entran; nombre, descripción, estilo o visibilidad no.
     */
    private data class GeometrySignature(val id: Long, val kind: AreaKind, val zoneLabelId: Long?, val geometryUpdatedAt: Long)

    private fun Area.toSignature() = GeometrySignature(id, kind, zoneLabelId, geometryUpdatedAt)

    private var lastSignature: List<GeometrySignature>? = null
    private var lastMetricsByAreaId: Map<Long, AreaListItem>? = null

    /** Cuántas veces se recalcularon de verdad las intersecciones (no se sirvieron desde el caché); solo para pruebas. */
    var recomputeCount: Int = 0
        private set

    /**
     * [verticesFor] trae la geometría (anillo abierto, lat/lon) de un área; solo se invoca cuando
     * la firma de geometría cambió desde la última llamada. El resultado siempre lleva el [Area]
     * tal cual viene en [areas] (fresco), aunque los números de superficie puedan venir del caché.
     */
    suspend fun compute(areas: List<Area>, verticesFor: suspend (Area) -> List<Pair<Double, Double>>): List<AreaListItem> {
        // Se ordena por `id` (no por el orden de entrada, alfabético por nombre en
        // `AreaDao.observeAll()`) para que renombrar un área, que puede reordenar esa lista, no
        // cuente por sí solo como un cambio de geometría.
        val signature = areas.map { it.toSignature() }.sortedBy { it.id }
        val metricsByAreaId = if (signature == lastSignature) {
            lastMetricsByAreaId!!
        } else {
            recomputeCount++
            val verticesByAreaId = areas.associate { area -> area.id to verticesFor(area) }
            val usefulByAreaId = computeUsefulAreas(areas, verticesByAreaId).associateBy { it.area.id }
            areas.associate { area ->
                val ring = verticesByAreaId[area.id].orEmpty()
                val total = if (ring.size >= 3) polygonAreaHectares(ring) else null
                val useful = usefulByAreaId[area.id]
                area.id to AreaListItem(
                    area = area,
                    totalHectares = total,
                    usefulHectares = useful?.usefulHectares,
                    excludedHectares = useful?.excludedHectares
                )
            }.also {
                lastSignature = signature
                lastMetricsByAreaId = it
            }
        }
        return areas.map { area ->
            val cached = metricsByAreaId[area.id]
            AreaListItem(
                area = area,
                totalHectares = cached?.totalHectares,
                usefulHectares = cached?.usefulHectares,
                excludedHectares = cached?.excludedHectares
            )
        }
    }
}
