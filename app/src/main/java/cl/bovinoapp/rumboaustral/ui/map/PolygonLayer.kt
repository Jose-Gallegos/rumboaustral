package cl.bovinoapp.rumboaustral.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaVertex
import cl.bovinoapp.rumboaustral.data.AreasRepository
import com.mapbox.geojson.Point as GeoPoint
import com.mapbox.geojson.Polygon
import com.mapbox.maps.plugin.annotation.generated.PolygonAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolygonAnnotationOptions

/**
 * Visualización de solo-lectura de las áreas (potreros/exclusiones) en el mapa, junto a puntos y
 * recorridos — ver docs/areas-georreferenciadas-diseno.md §8/§9.4. Sin selección ni edición
 * todavía (eso llega con el modo de edición de polígonos, §9.5).
 */

/** Convierte un color ARGB (`Int`) al string hex que aceptan los setters de color de Mapbox. */
private fun Int.toHexColorString(): String = "#%06X".format(this and 0xFFFFFF)

/** Anillo cerrado (primer vértice repetido al final), como lo exige GeoJSON — ver §4 del diseño. */
private fun List<AreaVertex>.toClosedRing(): List<GeoPoint> {
    val points = map { GeoPoint.fromLngLat(it.longitude, it.latitude) }
    return if (points.isEmpty()) points else points + points.first()
}

/** Opciones de la anotación de un área, o `null` si no tiene geometría utilizable. */
private fun buildAreaPolygonOptions(area: Area, vertices: List<AreaVertex>): PolygonAnnotationOptions? {
    if (vertices.size < 3) return null
    val polygon = Polygon.fromLngLats(listOf(vertices.toClosedRing()))
    return PolygonAnnotationOptions()
        .withGeometry(polygon)
        .withFillColor(area.fillColor.toHexColorString())
        .withFillOpacity(area.fillOpacity)
        .withFillOutlineColor(area.strokeColor.toHexColorString())
}

/**
 * Lo único de [Area] que cambia su dibujo en el mapa. Clave de redibujo: si dos listas de áreas
 * producen la misma lista de estas claves (p. ej. solo cambió el nombre), no hace falta volver a
 * borrar y crear todas las anotaciones.
 */
private data class AreaRenderKey(
    val id: Long,
    val visible: Boolean,
    val strokeColor: Int,
    val fillColor: Int,
    val fillOpacity: Double,
    val geometryUpdatedAt: Long
)

private fun Area.toRenderKey() = AreaRenderKey(id, visible, strokeColor, fillColor, fillOpacity, geometryUpdatedAt)

/**
 * Dibuja las áreas visibles sobre [managerRef], redibujando solo cuando cambia algo que afecta el
 * render (ver [AreaRenderKey]) — un cambio de solo nombre/descripción no lo dispara, porque no
 * usa `updatedAt`. Se ordena por `id` (y no por el orden de `observeAll()`, alfabético por
 * nombre) para que renombrar un área, que puede reordenar esa lista, no cuente como un cambio.
 * La geometría de cada área se cachea por `(id, geometryUpdatedAt)`: se vuelve a pedir solo si la
 * geometría cambió de verdad (ver `AreaDao.replaceVertices`); las entradas de áreas que ya no
 * están en la lista se purgan en cada pasada para no crecer sin límite mientras el mapa queda
 * abierto. Las anotaciones se crean en el mismo orden (`id`) que [AreaRenderKey], para que la
 * superposición entre polígonos no cambie de un redibujado a otro por el orden alfabético de
 * `observeAll()`.
 */
@Composable
fun AreaPolygonsEffect(managerRef: State<PolygonAnnotationManager?>, areasRepository: AreasRepository) {
    val areasFlow = remember(areasRepository) { areasRepository.observeAll() }
    val areas by areasFlow.collectAsState(initial = emptyList())
    val renderKeys = remember(areas) { areas.map { it.toRenderKey() }.sortedBy { it.id } }
    val verticesCache = remember { HashMap<Pair<Long, Long>, List<AreaVertex>>() }
    LaunchedEffect(renderKeys, managerRef.value) {
        val manager = managerRef.value ?: return@LaunchedEffect
        val options = areas.filter { it.visible }.sortedBy { it.id }.mapNotNull { area ->
            val key = area.id to area.geometryUpdatedAt
            val vertices = verticesCache[key] ?: areasRepository.getVertices(area.id).also { verticesCache[key] = it }
            buildAreaPolygonOptions(area, vertices)
        }
        verticesCache.keys.retainAll(areas.map { it.id to it.geometryUpdatedAt }.toSet())
        manager.deleteAll()
        if (options.isNotEmpty()) manager.create(options)
    }
}
