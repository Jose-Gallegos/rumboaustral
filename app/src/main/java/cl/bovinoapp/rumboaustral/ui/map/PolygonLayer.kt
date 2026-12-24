package cl.bovinoapp.rumboaustral.ui.map

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.AreaStyleDefaults
import cl.bovinoapp.rumboaustral.data.AreaVertex
import cl.bovinoapp.rumboaustral.data.AreasRepository
import com.google.gson.JsonPrimitive
import com.mapbox.geojson.Point as GeoPoint
import com.mapbox.geojson.Polygon
import com.mapbox.maps.plugin.annotation.generated.OnPointAnnotationDragListener
import com.mapbox.maps.plugin.annotation.generated.OnPolygonAnnotationClickListener
import com.mapbox.maps.plugin.annotation.generated.PointAnnotation
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.PolygonAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolygonAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationOptions

/**
 * Visualización y edición de las áreas (potreros/exclusiones) en el mapa, junto a puntos y
 * recorridos — ver docs/areas-georreferenciadas-diseno.md §8/§9.4/§9.5.
 */

/** Convierte un color ARGB (`Int`) al string hex que aceptan los setters de color de Mapbox. */
private fun Int.toHexColorString(): String = "#%06X".format(this and 0xFFFFFF)

/** Anillo cerrado (primer vértice repetido al final), como lo exige GeoJSON — ver §4 del diseño. */
private fun List<AreaVertex>.toClosedRing(): List<GeoPoint> {
    val points = map { GeoPoint.fromLngLat(it.longitude, it.latitude) }
    return if (points.isEmpty()) points else points + points.first()
}

/** Igual que [List<AreaVertex>.toClosedRing], pero para un anillo abierto en (lat, lon) crudo (el borrador en edición). */
private fun List<Pair<Double, Double>>.pairsToClosedRing(): List<GeoPoint> {
    val points = map { (lat, lon) -> GeoPoint.fromLngLat(lon, lat) }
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
        .withData(JsonPrimitive(area.id))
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
 *
 * [onAreaClick] se llama con el `id` del área tocada (cada anotación lleva su id en `withData`,
 * igual que ya hacen los waypoints con `custom_data`): quien use este composable decide qué hacer
 * con la selección (ver `selectedAreaId` en `MapScreen`).
 *
 * [hiddenAreaId], si no es `null`, omite esa área del dibujo: así la que se está editando con
 * [AreaDraftEffect] no queda duplicada (la original de fondo, estática, más el borrador
 * arrastrable encima) mientras dura la edición de su geometría.
 */
@Composable
fun AreaPolygonsEffect(
    managerRef: State<PolygonAnnotationManager?>,
    areasRepository: AreasRepository,
    hiddenAreaId: Long? = null,
    onAreaClick: (Long) -> Unit
) {
    val areasFlow = remember(areasRepository) { areasRepository.observeAll() }
    val areas by areasFlow.collectAsState(initial = emptyList())
    val renderKeys = remember(areas, hiddenAreaId) { areas.map { it.toRenderKey() }.sortedBy { it.id } to hiddenAreaId }
    val verticesCache = remember { HashMap<Pair<Long, Long>, List<AreaVertex>>() }
    // El listener se registra una sola vez por administrador (no en cada redibujado de renderKeys).
    LaunchedEffect(managerRef.value) {
        val manager = managerRef.value ?: return@LaunchedEffect
        manager.addClickListener(OnPolygonAnnotationClickListener { annotation ->
            val id = annotation.getData()?.asLong
            if (id != null) onAreaClick(id)
            true
        })
    }
    LaunchedEffect(renderKeys, managerRef.value) {
        val manager = managerRef.value ?: return@LaunchedEffect
        val options = areas.filter { it.visible && it.id != hiddenAreaId }.sortedBy { it.id }.mapNotNull { area ->
            val key = area.id to area.geometryUpdatedAt
            val vertices = verticesCache[key] ?: areasRepository.getVertices(area.id).also { verticesCache[key] = it }
            buildAreaPolygonOptions(area, vertices)
        }
        verticesCache.keys.retainAll(areas.map { it.id to it.geometryUpdatedAt }.toSet())
        manager.deleteAll()
        if (options.isNotEmpty()) manager.create(options)
    }
}

/**
 * Borrador de un área en creación o edición de geometría sobre el mapa (§9.5 del diseño):
 * [editingAreaId] es `null` mientras se crea un área nueva, o el id de una ya existente cuya
 * geometría se está reemplazando. [vertices] es el anillo abierto (lat, lon) acumulado hasta
 * ahora, en el mismo orden en que se agregaron/arrastraron. [kind] solo importa para el color de
 * la vista previa (en edición de un área existente, es el `kind` ya guardado; en una nueva, el
 * elegido por el usuario al agregar el primer vértice, antes de nombrarla al finalizar).
 */
data class AreaDraft(
    val editingAreaId: Long?,
    val vertices: List<Pair<Double, Double>>,
    val kind: AreaKind
)

/**
 * Marcador pequeño (círculo blanco) para cada vértice arrastrable del borrador: distinto del
 * marcador de waypoint, para no confundir un vértice de polígono con un punto guardado.
 */
fun createAreaVertexBitmap(): Bitmap = createPointMarkerBitmap(diameterPx = 28, fillColor = android.graphics.Color.WHITE)

/**
 * Dibuja el borrador [draft] (vista previa de polígono/línea + un marcador arrastrable por
 * vértice) sobre los tres administradores dedicados a la edición, y mantiene [draft] sincronizado
 * con los arrastres del usuario a través de [onVerticesChanged]. Nunca toca los administradores de
 * las áreas ya guardadas ([AreaPolygonsEffect]): mientras se edita, el área original (si la hay)
 * sigue oculta por quien llama (ver `MapScreen`, que no la deja seleccionada a la vez).
 *
 * Con menos de 3 vértices no hay un polígono válido todavía: se dibuja una línea abierta para que
 * el usuario vea por dónde va. Con 3 o más se dibuja el polígono cerrado tal cual (aunque sea
 * inválido por autointersección o colinealidad): la vista previa es solo para orientarse mientras
 * se dibuja, la validación real ocurre al finalizar (ver `isValidPolygon` en `MapScreen`).
 *
 * Cada vértice lleva su índice en `withData` (mismo patrón que `custom_data` en los waypoints):
 * el listener de arrastre lo usa para saber qué posición de [AreaDraft.vertices] reemplazar, sin
 * depender del id de anotación de Mapbox (que cambia si el vértice se vuelve a crear).
 */
@Composable
fun AreaDraftEffect(
    draft: AreaDraft?,
    draftPolygonManagerRef: State<PolygonAnnotationManager?>,
    draftLineManagerRef: State<PolylineAnnotationManager?>,
    vertexManagerRef: State<PointAnnotationManager?>,
    vertexBitmap: Bitmap,
    onVerticesChanged: (List<Pair<Double, Double>>) -> Unit
) {
    // El listener de arrastre se registra una sola vez por administrador: debe leer siempre el
    // borrador más reciente (rememberUpdatedState), no el que tenía vigencia cuando se registró
    // (que normalmente es null, ya que el administrador se crea antes de empezar a dibujar).
    val latestDraft = rememberUpdatedState(draft)
    LaunchedEffect(vertexManagerRef.value) {
        val manager = vertexManagerRef.value ?: return@LaunchedEffect
        manager.addDragListener(object : OnPointAnnotationDragListener {
            override fun onAnnotationDragStarted(annotation: com.mapbox.maps.plugin.annotation.Annotation<*>) {}
            override fun onAnnotationDrag(annotation: com.mapbox.maps.plugin.annotation.Annotation<*>) {
                applyDrag(annotation, latestDraft.value, onVerticesChanged)
            }
            override fun onAnnotationDragFinished(annotation: com.mapbox.maps.plugin.annotation.Annotation<*>) {
                applyDrag(annotation, latestDraft.value, onVerticesChanged)
            }
        })
    }
    // Los marcadores de vértice solo se recrean cuando cambia su cantidad (agregar/quitar vértice)
    // o el borrador activo (editingAreaId): nunca durante un arrastre, que solo mueve una posición
    // sin cambiar la cantidad — recrearlos a mitad de gesto interrumpiría el drag nativo de Mapbox.
    LaunchedEffect(draft?.editingAreaId, draft?.vertices?.size, vertexManagerRef.value) {
        val vertexManager = vertexManagerRef.value
        vertexManager?.deleteAll()
        val vertices = draft?.vertices ?: return@LaunchedEffect
        if (vertices.isNotEmpty()) {
            vertexManager?.create(
                vertices.mapIndexed { index, (lat, lon) ->
                    PointAnnotationOptions()
                        .withPoint(GeoPoint.fromLngLat(lon, lat))
                        .withIconImage(vertexBitmap)
                        .withDraggable(true)
                        .withData(JsonPrimitive(index))
                }
            )
        }
    }
    // La vista previa de polígono/línea sí se redibuja con cada cambio de posición (incluido el
    // arrastre), pero sobre sus propios administradores, que nunca manejan gestos de arrastre.
    LaunchedEffect(draft, draftPolygonManagerRef.value, draftLineManagerRef.value) {
        val polygonManager = draftPolygonManagerRef.value
        val lineManager = draftLineManagerRef.value
        polygonManager?.deleteAll()
        lineManager?.deleteAll()
        val vertices = draft?.vertices ?: return@LaunchedEffect
        when {
            vertices.size >= 3 -> polygonManager?.create(
                PolygonAnnotationOptions()
                    .withGeometry(Polygon.fromLngLats(listOf(vertices.pairsToClosedRing())))
                    .withFillColor(AreaStyleDefaults.fillColorFor(draft.kind).toHexColorString())
                    .withFillOpacity(0.35)
                    .withFillOutlineColor(AreaStyleDefaults.strokeColorFor(draft.kind).toHexColorString())
            )
            vertices.size == 2 -> lineManager?.create(
                PolylineAnnotationOptions()
                    .withPoints(vertices.map { (lat, lon) -> GeoPoint.fromLngLat(lon, lat) })
                    .withLineColor(AreaStyleDefaults.strokeColorFor(draft.kind).toHexColorString())
                    .withLineWidth(3.0)
            )
        }
    }
}

/** Reemplaza en [draft] el vértice cuyo índice (guardado en `withData` al crear la anotación) coincide con [annotation]. */
private fun applyDrag(
    annotation: com.mapbox.maps.plugin.annotation.Annotation<*>,
    draft: AreaDraft?,
    onVerticesChanged: (List<Pair<Double, Double>>) -> Unit
) {
    val current = draft ?: return
    val point = (annotation as? PointAnnotation)?.point ?: return
    val index = annotation.getData()?.asInt ?: return
    if (index !in current.vertices.indices) return
    onVerticesChanged(current.vertices.toMutableList().also { it[index] = point.latitude() to point.longitude() })
}
