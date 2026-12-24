package cl.bovinoapp.rumboaustral.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import cl.bovinoapp.rumboaustral.data.Point
import cl.bovinoapp.rumboaustral.data.Track
import cl.bovinoapp.rumboaustral.data.TrackPoint
import cl.bovinoapp.rumboaustral.data.TrackSource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cl.bovinoapp.rumboaustral.ui.navigation.HeadingSource
import kotlinx.coroutines.awaitCancellation
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.ui.draw.rotate
import cl.bovinoapp.rumboaustral.ui.navigation.NavigationViewModel
import cl.bovinoapp.rumboaustral.ui.navigationViewModelFactory
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import cl.bovinoapp.rumboaustral.location.LOCATION_STALE_AFTER_MILLIS
import kotlinx.coroutines.delay
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import cl.bovinoapp.rumboaustral.data.UNLABELED_COLOR
import com.mapbox.maps.QueriedRenderedFeature
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.ScreenBox
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.TextJustify
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlinx.coroutines.suspendCancellableCoroutine
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.plugin.annotation.AnnotationConfig
import com.mapbox.maps.plugin.annotation.AnnotationSourceOptions
import com.mapbox.maps.plugin.annotation.ClusterOptions
import com.mapbox.maps.plugin.annotation.OnClusterClickListener
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createCircleAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotation
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createPolylineAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolygonAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.createPolygonAnnotationManager
import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.geo.isValidPolygon
import cl.bovinoapp.rumboaustral.geo.polygonAreaHectares
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Hexagon
import androidx.compose.material.icons.filled.Undo
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import cl.bovinoapp.rumboaustral.geo.destinationPoint
import cl.bovinoapp.rumboaustral.geo.distanceMeters
import cl.bovinoapp.rumboaustral.geo.isTrackGap
import cl.bovinoapp.rumboaustral.geo.formatDistance
import cl.bovinoapp.rumboaustral.geo.formatBearingWithCardinal
import cl.bovinoapp.rumboaustral.geo.initialBearingDegrees
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timeline
import com.google.gson.JsonPrimitive
import com.mapbox.maps.plugin.annotation.generated.OnPointAnnotationClickListener
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocation
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import cl.bovinoapp.rumboaustral.AppContainer
import cl.bovinoapp.rumboaustral.map.AreaFitTarget
import cl.bovinoapp.rumboaustral.map.CameraSnapshot
import cl.bovinoapp.rumboaustral.map.LatLon
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import cl.bovinoapp.rumboaustral.ui.labels.PointFilterSheet
import cl.bovinoapp.rumboaustral.ui.mapViewModelFactory
import com.mapbox.geojson.Point as GeoPoint
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.flyTo
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.createPointAnnotationManager
import com.mapbox.maps.extension.style.layers.properties.generated.IconAnchor
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.maps.plugin.gestures.OnMapLongClickListener
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.locationcomponent.createDefault2DPuck
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.scalebar.scalebar
import androidx.compose.ui.platform.LocalContext
import cl.bovinoapp.rumboaustral.location.TrackRecordingService
import cl.bovinoapp.rumboaustral.location.TrackRecordingState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Colores de los grupos de marcadores según cuántos puntos reúnen (grises azulados: no compiten con los de las etiquetas).
private val CLUSTER_COLOR_SMALL = 0xFF455A64.toInt()
private val CLUSTER_COLOR_MEDIUM = 0xFF37474F.toInt()
private val CLUSTER_COLOR_LARGE = 0xFF263238.toInt()

/** ID de la capa de símbolos de los marcadores de puntos (los grupos usan capas aparte, con otros IDs). */
private const val POINTS_LAYER_ID = "rumbo-points-layer"

/** Colores de los recorridos guardados (sin rojo, que es el del recorrido en vivo, ni amarillo, el de la navegación). */
private val SAVED_TRACK_COLORS = listOf("#2979FF", "#D500F9", "#FF9100", "#00E5FF", "#76FF03", "#FF4081")

/** Máximo de puntos por segmento del trazo en vivo: acota lo que se copia y reenvía a Mapbox en cada fix. */
private const val TRACK_SEGMENT_MAX_POINTS = 200

/** Radio, en dp alrededor de la cruz central, dentro del cual un punto suelto se resalta. */
private const val CROSSHAIR_RADIUS_DP = 20f

/** Punto resaltado bajo la cruz. */
private data class CrosshairTarget(val pointId: Long)

/**
 * Punto suelto más cercano al centro de la vista (donde está la cruz) dentro de [radiusPx], o null. Consulta solo la
 * capa de marcadores individuales ([POINTS_LAYER_ID]): los grupos y los puntos ocultos por filtros no aparecen ahí.
 */
private suspend fun probeCrosshair(view: MapView, radiusPx: Float): CrosshairTarget? {
    if (view.width == 0 || view.height == 0) return null
    val map = view.mapboxMap
    val cx = view.width / 2.0
    val cy = view.height / 2.0
    val box = ScreenBox(ScreenCoordinate(cx - radiusPx, cy - radiusPx), ScreenCoordinate(cx + radiusPx, cy + radiusPx))
    val features = suspendCancellableCoroutine<List<QueriedRenderedFeature>> { continuation ->
        try {
            val handle = map.queryRenderedFeatures(
                RenderedQueryGeometry(box),
                RenderedQueryOptions(listOf(POINTS_LAYER_ID), null)
            ) { result -> if (continuation.isActive) continuation.resume(result.value.orEmpty()) }
            continuation.invokeOnCancellation { handle.cancel() }
        } catch (e: Exception) {
            // Capa aún no creada o estilo sin cargar: sin resaltado por ahora.
            if (continuation.isActive) continuation.resume(emptyList())
        }
    }
    val hits = features.mapNotNull { queried ->
        val feature = queried.queriedFeature.feature
        val geometry = feature.geometry() as? GeoPoint ?: return@mapNotNull null
        // "custom_data" es donde el plugin guarda el dato que se pasó con withData (aquí, el ID del punto).
        val id = feature.properties()?.get("custom_data")?.takeIf { it.isJsonPrimitive }?.asLong ?: return@mapNotNull null
        val pixel = map.pixelForCoordinate(geometry)
        id to hypot(pixel.x - cx, pixel.y - cy)
    }.filter { it.second <= radiusPx }.distinctBy { it.first }.sortedBy { it.second }
    return hits.firstOrNull()?.let { CrosshairTarget(it.first) }
}

/** Punto de un recorrido guardado bajo la cruz: su recorrido y la posición del punto dentro de él. */
private data class TrackCrosshairTarget(val trackId: Long, val index: Int)

/**
 * Estadísticas del recorrido hasta el punto bajo la cruz (y lo que falta hasta el final).
 * [elapsedMs]/[remainingMs]/[speedKmh] son null para una ruta `IMPORTED` (ver [TrackSource]): sus
 * `timestampMillis` son sintéticos (todos iguales), así que tiempo transcurrido/restante y
 * velocidad local saldrían en 0 en vez de vacíos, que se leería como un dato real que no lo es —
 * ver docs/areas-georreferenciadas-diseno.md §7, dependencia 4 de `Track.source`. Solo queda lo que
 * sigue siendo válido sin tiempos reales: distancia recorrida y restante, por geometría.
 */
private data class TrackPointStats(
    val trackName: String,
    val distanceSoFar: Double,
    val elapsedMs: Long?,
    /** null también cuando la ventana de puntos alrededor de la cruz no tiene ningún tramo real (todo cortes
     * de GPS): no hay datos suficientes para una velocidad local, y usar el promedio del recorrido sería
     * engañoso. */
    val speedKmh: Double?,
    val remainingDistance: Double,
    val remainingMs: Long?
)

/**
 * distance[i] = metros recorridos entre el primer punto y el punto i, y movingTimeMs[i] = tiempo transcurrido
 * hasta el punto i sin contar los huecos de GPS. Ambos excluyen el mismo tramo al cruzar un hueco: así la
 * velocidad de una ventana (distancia / tiempo, ver computeTrackPointStats) no sale artificialmente baja por
 * comparar una distancia ya descontada con un tiempo que todavía incluye el corte.
 */
private fun cumulativeTrackMetrics(points: List<TrackPoint>): Pair<DoubleArray, LongArray> {
    val distance = DoubleArray(points.size)
    val movingTimeMs = LongArray(points.size)
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        if (isTrackGap(a.timestampMillis, b.timestampMillis)) {
            distance[i] = distance[i - 1]
            movingTimeMs[i] = movingTimeMs[i - 1]
        } else {
            distance[i] = distance[i - 1] + distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
            movingTimeMs[i] = movingTimeMs[i - 1] + (b.timestampMillis - a.timestampMillis)
        }
    }
    return distance to movingTimeMs
}

/** Puntos y métricas acumuladas de un recorrido guardado, cacheados juntos por ID. */
private class TrackCache(val points: List<TrackPoint>, val cumulative: DoubleArray, val movingTimeMs: LongArray)

/** Parte [points] en tramos sin huecos de GPS internos (ver TRACK_GAP_THRESHOLD_MILLIS): cada tramo se dibuja
 * como una línea propia, sin unirse al anterior, para no cruzar el hueco con una línea recta engañosa. */
private fun splitOnGap(points: List<TrackPoint>): List<List<TrackPoint>> {
    if (points.isEmpty()) return emptyList()
    val runs = ArrayList<List<TrackPoint>>()
    var start = 0
    for (i in 1 until points.size) {
        if (isTrackGap(points[i - 1].timestampMillis, points[i].timestampMillis)) {
            runs += points.subList(start, i)
            start = i
        }
    }
    runs += points.subList(start, points.size)
    return runs
}

/** ID de la capa con un marcador invisible por cada punto de los recorridos guardados visibles: existe solo
 * para poder consultarla por posición en pantalla, igual que [POINTS_LAYER_ID] con los waypoints sueltos. */
private const val TRACK_POINTS_LAYER_ID = "rumbo-track-points-layer"

/** Deja lugar para recorridos de hasta 10 millones de puntos (de sobra: un fix de GPS por segundo, 24/7,
 * tardaría más de tres meses en llegar ahí) al codificar (trackId, index) en el mismo Long de custom_data. */
private const val TRACK_POINT_INDEX_SPACE = 10_000_000L
private fun encodeTrackPointId(trackId: Long, index: Int): Long = trackId * TRACK_POINT_INDEX_SPACE + index
private fun decodeTrackPointId(encoded: Long): TrackCrosshairTarget =
    TrackCrosshairTarget(encoded / TRACK_POINT_INDEX_SPACE, (encoded % TRACK_POINT_INDEX_SPACE).toInt())

/**
 * Punto de algún recorrido guardado más cercano a la cruz central, dentro de [radiusPx], o null. Igual que
 * [probeCrosshair] con los waypoints sueltos: se consulta la capa de marcadores invisibles de [TRACK_POINTS_LAYER_ID]
 * (uno por punto de cada recorrido visible), así el hit-test en pantalla lo hace Mapbox, exacto y en su propio
 * motor, sin aproximar la proyección ni recorrer los puntos uno a uno del lado de Kotlin.
 */
private suspend fun probeTrackCrosshair(view: MapView, radiusPx: Float): TrackCrosshairTarget? {
    if (view.width == 0 || view.height == 0) return null
    val map = view.mapboxMap
    val cx = view.width / 2.0
    val cy = view.height / 2.0
    val box = ScreenBox(ScreenCoordinate(cx - radiusPx, cy - radiusPx), ScreenCoordinate(cx + radiusPx, cy + radiusPx))
    val features = suspendCancellableCoroutine<List<QueriedRenderedFeature>> { continuation ->
        try {
            val handle = map.queryRenderedFeatures(
                RenderedQueryGeometry(box),
                RenderedQueryOptions(listOf(TRACK_POINTS_LAYER_ID), null)
            ) { result -> if (continuation.isActive) continuation.resume(result.value.orEmpty()) }
            continuation.invokeOnCancellation { handle.cancel() }
        } catch (e: Exception) {
            if (continuation.isActive) continuation.resume(emptyList())
        }
    }
    val hits = features.mapNotNull { queried ->
        val feature = queried.queriedFeature.feature
        val geometry = feature.geometry() as? GeoPoint ?: return@mapNotNull null
        val encoded = feature.properties()?.get("custom_data")?.takeIf { it.isJsonPrimitive }?.asLong
            ?: return@mapNotNull null
        val pixel = map.pixelForCoordinate(geometry)
        decodeTrackPointId(encoded) to hypot(pixel.x - cx, pixel.y - cy)
    }.filter { it.second <= radiusPx }.sortedBy { it.second }
    return hits.firstOrNull()?.first
}

/**
 * Velocidad en una ventana de pocos puntos alrededor de [index] (más representativa de ese tramo que el
 * promedio de todo el recorrido), y lo recorrido/transcurrido hasta ahí y lo que falta hasta el final.
 */
private fun computeTrackPointStats(
    track: Track,
    points: List<TrackPoint>,
    cumulative: DoubleArray,
    movingTimeMs: LongArray,
    index: Int
): TrackPointStats {
    val distanceSoFar = cumulative[index]
    // Contra el total recalculado (cumulative.last()), no contra track.distanceMeters: un recorrido grabado
    // antes de este descuento de huecos puede tener guardado en la base un total mayor (con el salto fantasma
    // incluido), y comparar contra ese valor dejaría "falta X" en el último punto del recorrido.
    val remainingDistance = (cumulative.last() - distanceSoFar).coerceAtLeast(0.0)
    // Una ruta IMPORTED no tiene marcas de tiempo reales (son sintéticas, todas iguales): tiempo
    // transcurrido/restante y velocidad local no tienen sentido para ella y se dejan en null (§7 del diseño).
    if (track.source == TrackSource.IMPORTED) {
        return TrackPointStats(track.name, distanceSoFar, null, null, remainingDistance, null)
    }
    // Misma referencia que totalDurationMs (track.startedAt), no el primer fix de GPS: si este tardó en
    // llegar, descontarlo de ambos lados deja igual el tiempo que falta en el último punto.
    val elapsedMs = (points[index].timestampMillis - track.startedAt).coerceAtLeast(0)
    val windowStart = maxOf(0, index - 2)
    val windowEnd = minOf(points.lastIndex, index + 2)
    val windowDistance = cumulative[windowEnd] - cumulative[windowStart]
    // Tiempo en movimiento de la ventana (sin contar huecos de GPS), no el reloj: si la ventana cruza un
    // corte, su distancia ya lo descuenta (cumulative), y el tiempo debe descontarlo igual o la velocidad
    // sale artificialmente baja (mismo metros, bastante más tiempo del real).
    val windowTimeMs = movingTimeMs[windowEnd] - movingTimeMs[windowStart]
    // windowTimeMs <= 0 cuando la ventana no tiene ningún tramo real (un solo punto, o todo cortes de GPS):
    // no hay datos para una velocidad local, y el promedio del recorrido sería un valor engañoso ahí.
    val speedKmh = if (windowTimeMs > 0) (windowDistance / 1000.0) / (windowTimeMs / 3_600_000.0) else null
    val totalDurationMs = (track.endedAt ?: points.last().timestampMillis) - track.startedAt
    val remainingMs = (totalDurationMs - elapsedMs).coerceAtLeast(0)
    return TrackPointStats(track.name, distanceSoFar, elapsedMs, speedKmh, remainingDistance, remainingMs)
}

/** "1 h 05 min" o "8 min", según la duración. */
private fun formatDuration(ms: Long): String {
    val totalMin = ms / 60_000
    val hours = totalMin / 60
    val minutes = totalMin % 60
    return if (hours > 0) "%d h %02d min".format(hours, minutes) else "%d min".format(minutes)
}

private fun cameraAt(latitude: Double, longitude: Double) = CameraOptions.Builder()
    .center(GeoPoint.fromLngLat(longitude, latitude))
    .zoom(15.0)
    .build()

@Composable
fun MapScreen(
    container: AppContainer,
    onAddPointAt: (lat: Double, lon: Double) -> Unit,
    onEditPoint: (Long) -> Unit
) {
    val viewModel: MapViewModel = viewModel(factory = mapViewModelFactory(container))
    val currentLocation by viewModel.location.collectAsState()
    val satellites by viewModel.satellites.collectAsState()
    val points by viewModel.points.collectAsState()
    val markers by viewModel.markers.collectAsState()
    val filter by viewModel.filter.collectAsState()
    val allLabels by viewModel.labels.collectAsState()
    val showFilters = remember { mutableStateOf(false) }

    // Navegacion hacia un waypoint: el destino vive en el store para poder fijarlo desde la lista de Puntos.
    val navViewModel: NavigationViewModel = viewModel(factory = navigationViewModelFactory(container))
    val navState by navViewModel.state.collectAsState()
    val targetId by container.mapStateStore.navigationTargetId.collectAsState()
    val temporaryDestination by container.mapStateStore.temporaryDestination.collectAsState()
    val targetPoint = remember(points, targetId) { points.firstOrNull { it.id == targetId } } ?: temporaryDestination
    val polylineManagerRef = remember { mutableStateOf<PolylineAnnotationManager?>(null) }
    val courseManagerRef = remember { mutableStateOf<PolylineAnnotationManager?>(null) }
    val courseZoom = remember { mutableDoubleStateOf(-1.0) }

    // Medición desde un waypoint hasta la cruz central. El centro se actualiza con la cámara, pero solo se lee
    // (y por tanto solo recompone) mientras hay una medición activa.
    val measureOrigin by container.mapStateStore.measureOrigin.collectAsState()
    val measureManagerRef = remember { mutableStateOf<PolylineAnnotationManager?>(null) }
    val cameraCenter = remember { mutableStateOf<LatLon?>(null) }

    // Waypoint tocado en el mapa; se resuelve contra la lista para reflejar ediciones y borrados.
    val selectedPointId = remember { mutableStateOf<Long?>(null) }
    val pointToDelete = remember { mutableStateOf<Point?>(null) }
    val selectedPoint = remember(points, selectedPointId.value) { points.firstOrNull { it.id == selectedPointId.value } }
    // Waypoint que la cruz central seleccionó por sí sola (no un toque directo); null si la selección
    // vigente vino de tocar un marcador o de ninguna de las dos.
    val lastCrosshairPointId = remember { mutableStateOf<Long?>(null) }

    // Waypoint por crear (tocado con el FAB o con una pulsación larga): se muestra primero la tarjeta de
    // confirmación, igual que la de un punto ya guardado, para no forzar la entrada al formulario completo.
    val pendingNewPoint = remember { mutableStateOf<LatLon?>(null) }
    val pendingNewPointName = remember { mutableStateOf<String?>(null) }
    val savingNewPoint = remember { mutableStateOf(false) }
    val newPointError = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingNewPoint.value) {
        newPointError.value = null
        pendingNewPointName.value = pendingNewPoint.value?.let { viewModel.nextDefaultName() }
    }

    val annotationManagerRef = remember { mutableStateOf<PointAnnotationManager?>(null) }
    val mapViewRef = remember { mutableStateOf<MapView?>(null) }
    // Un bitmap por color distinto (pocos: uno por etiqueta de la categoría elegida más el gris de "sin etiqueta").
    val markerBitmaps = remember { HashMap<Int, android.graphics.Bitmap>() }

    // Resaltado del punto suelto que pasa bajo la cruz central: se sondea al mover el mapa (cameraTick) y se dibuja
    // en un administrador propio, encima de los marcadores, para que los toques sigan llegando al punto de abajo.
    val cameraTick = remember { mutableIntStateOf(0) }
    val crosshairTarget = remember { mutableStateOf<CrosshairTarget?>(null) }
    // Punto de un recorrido guardado bajo la cruz: habilita el informativo con distancia/tiempo recorrido y faltante.
    val trackCrosshair = remember { mutableStateOf<TrackCrosshairTarget?>(null) }
    val highlightManagerRef = remember { mutableStateOf<PointAnnotationManager?>(null) }
    val destinationManagerRef = remember { mutableStateOf<PointAnnotationManager?>(null) }
    val destinationFlagBitmap = remember { createDestinationFlagBitmap() }
    val highlightBitmaps = remember { HashMap<Int, android.graphics.Bitmap>() }
    val density = LocalDensity.current.density

    val store = container.mapStateStore
    val map = mapViewRef.value?.mapboxMap

    // Grabacion de recorridos: el estado vive en el servicio (sigue corriendo en 2do plano); aca solo
    // se observa para mostrar el chip de progreso y decidir si el FAB inicia o detiene.
    val mapContext = LocalContext.current
    val recordingSnapshot by TrackRecordingState.snapshot.collectAsState()

    // Trazo del recorrido en curso, redibujado con cada fix nuevo.
    val trackManagerRef = remember { mutableStateOf<PolylineAnnotationManager?>(null) }
    val pathVersion by TrackRecordingState.pathVersion.collectAsState()
    // Dibujo incremental por segmentos: el trazo se parte en líneas de hasta TRACK_SEGMENT_MAX_POINTS puntos. Solo
    // se modifica el segmento abierto (copia acotada); los completos no se vuelven a tocar. Cada segmento nuevo
    // arranca en el último punto del anterior para que no queden huecos. Se redibuja desde cero solo si el trazo
    // se reinició o el administrador es otro.
    val trackDrawn = remember {
        object {
            var manager: PolylineAnnotationManager? = null
            var line: PolylineAnnotation? = null
            var segmentLength = 0
            var last: GeoPoint? = null
            var count = 0
            var lastTimestamp: Long? = null
        }
    }
    LaunchedEffect(pathVersion, trackManagerRef.value) {
        val manager = trackManagerRef.value ?: return@LaunchedEffect
        val size = TrackRecordingState.pathSize()
        if (trackDrawn.manager !== manager || size < trackDrawn.count) {
            manager.deleteAll()
            trackDrawn.manager = manager
            trackDrawn.line = null
            trackDrawn.segmentLength = 0
            trackDrawn.last = null
            trackDrawn.count = 0
            trackDrawn.lastTimestamp = null
        }
        if (size < 2 || size == trackDrawn.count) return@LaunchedEffect
        val pendingFixes = TrackRecordingState.pathFrom(trackDrawn.count)
        trackDrawn.count = size
        // Un hueco de GPS grande entre dos fixes (ver TRACK_GAP_THRESHOLD_MILLIS) no se dibuja como una línea
        // recta: se parte el trazo en "tramos" sin huecos internos, y cada tramo nuevo arranca sin unirse al
        // ultimo punto dibujado antes del hueco.
        var runStart = 0
        while (runStart < pendingFixes.size) {
            var runEnd = runStart
            while (
                runEnd + 1 < pendingFixes.size &&
                !isTrackGap(pendingFixes[runEnd].timestampMillis, pendingFixes[runEnd + 1].timestampMillis)
            ) runEnd++
            val gapBeforeRun = trackDrawn.lastTimestamp
                ?.let { isTrackGap(it, pendingFixes[runStart].timestampMillis) } == true
            if (runStart > 0 || gapBeforeRun) {
                trackDrawn.line = null
                trackDrawn.segmentLength = 0
                trackDrawn.last = null
            }
            val pending = pendingFixes.subList(runStart, runEnd + 1)
                .map { GeoPoint.fromLngLat(it.longitude, it.latitude) }
            var index = 0
            while (index < pending.size) {
                val line = trackDrawn.line
                val taken: List<GeoPoint>
                if (line == null || trackDrawn.segmentLength >= TRACK_SEGMENT_MAX_POINTS) {
                    // El punto de enlace con el segmento anterior cuenta dentro del cupo.
                    val link = trackDrawn.last
                    val room = TRACK_SEGMENT_MAX_POINTS - if (link != null) 1 else 0
                    taken = pending.subList(index, minOf(index + room, pending.size))
                    val points = listOfNotNull(link) + taken
                    if (points.size >= 2) {
                        trackDrawn.line = manager.create(
                            PolylineAnnotationOptions()
                                .withPoints(points)
                                .withLineColor("#FF1744")
                                .withLineWidth(4.0)
                        )
                        trackDrawn.segmentLength = points.size
                    } else {
                        // Un solo punto (recien tras un hueco, sin enlace previo) no alcanza para una línea
                        // válida (Mapbox exige 2+ puntos en un LineString): se guarda como enlace para el
                        // próximo fix, sin crear nada todavía.
                        trackDrawn.line = null
                        trackDrawn.segmentLength = 0
                    }
                } else {
                    taken = pending.subList(
                        index, minOf(index + TRACK_SEGMENT_MAX_POINTS - trackDrawn.segmentLength, pending.size)
                    )
                    line.points = line.points + taken
                    manager.update(line)
                    trackDrawn.segmentLength += taken.size
                }
                trackDrawn.last = taken.last()
                index += taken.size
            }
            trackDrawn.lastTimestamp = pendingFixes[runEnd].timestampMillis
            runStart = runEnd + 1
        }
    }

    // Áreas (potreros/exclusiones): visualización, selección y creación/edición de polígonos — ver
    // docs/areas-georreferenciadas-diseno.md §9.4/§9.5. Dibujo y lógica de arrastre en PolygonLayer.kt.
    val areaPolygonManagerRef = remember { mutableStateOf<PolygonAnnotationManager?>(null) }
    val areaScope = rememberCoroutineScope()
    // `initial = null` (no `emptyList()`) distingue "Room todavía no emitió nada" de "ya emitió
    // y no hay áreas": el encuadre pedido desde la lista (más abajo) necesita esa distinción para
    // no descartar la solicitud por una carrera contra la primera carga (ver `areasOrNull`).
    val areasOrNull by remember(container.areasRepository) { container.areasRepository.observeAll() }.collectAsState(initial = null)
    val areas = areasOrNull ?: emptyList()
    val selectedAreaId = remember { mutableStateOf<Long?>(null) }
    val selectedArea = remember(areas, selectedAreaId.value) { areas.firstOrNull { it.id == selectedAreaId.value } }
    val selectedAreaHectares = remember { mutableStateOf<Double?>(null) }
    val areaToDelete = remember { mutableStateOf<Area?>(null) }
    // Borrador de un área en creación o edición de geometría (ver AreaDraft en PolygonLayer.kt).
    val areaDraft = remember { mutableStateOf<AreaDraft?>(null) }
    val showNewAreaDialog = remember { mutableStateOf(false) }
    val areaDraftError = remember { mutableStateOf<String?>(null) }
    val savingAreaDraft = remember { mutableStateOf(false) }
    AreaPolygonsEffect(areaPolygonManagerRef, container.areasRepository, hiddenAreaId = areaDraft.value?.editingAreaId) { id ->
        if (areaDraft.value == null && !savingNewPoint.value) {
            selectedPointId.value = null
            pendingNewPoint.value = null
            selectedAreaId.value = id
            areaDraftError.value = null
        }
    }

    // Vista previa del borrador (polígono o línea abierta) y marcadores arrastrables por vértice.
    val draftPolygonManagerRef = remember { mutableStateOf<PolygonAnnotationManager?>(null) }
    val draftLineManagerRef = remember { mutableStateOf<PolylineAnnotationManager?>(null) }
    val areaVertexManagerRef = remember { mutableStateOf<PointAnnotationManager?>(null) }
    val areaVertexBitmap = remember { createAreaVertexBitmap() }
    AreaDraftEffect(areaDraft.value, draftPolygonManagerRef, draftLineManagerRef, areaVertexManagerRef, areaVertexBitmap) { vertices ->
        if (!savingAreaDraft.value) {
            areaDraft.value = areaDraft.value?.copy(vertices = vertices)
            areaDraftError.value = null
        }
    }

    // Hectáreas del área seleccionada (no la que se está editando): referencia simple, el cálculo
    // completo de superficie útil (con exclusiones descontadas) vive en la pantalla de gestión de
    // áreas (§9 del diseño, pendiente).
    LaunchedEffect(selectedArea?.id, selectedArea?.geometryUpdatedAt) {
        val area = selectedArea
        selectedAreaHectares.value = if (area != null) {
            val vertices = container.areasRepository.getVertices(area.id).map { it.latitude to it.longitude }
            if (vertices.size >= 3) polygonAreaHectares(vertices) else null
        } else null
    }

    // Recorridos guardados que el usuario eligio ver: una linea por recorrido, con un color propio. Los puntos de un
    // recorrido terminado no cambian, asi que se cachean por ID (con su hora, para el informativo de la cruz).
    val savedTracksManagerRef = remember { mutableStateOf<PolylineAnnotationManager?>(null) }
    val visibleTrackIds by store.visibleTrackIds.collectAsState()
    val tracks by container.tracksRepository.observeAll().collectAsState(initial = emptyList())
    val savedTrackCaches = remember { HashMap<Long, TrackCache>() }
    suspend fun cacheOfTrack(id: Long): TrackCache? = savedTrackCaches[id] ?: run {
        val points = container.tracksRepository.getTrackPoints(id)
        if (points.isEmpty()) return@run null
        val (cumulative, movingTimeMs) = cumulativeTrackMetrics(points)
        TrackCache(points, cumulative, movingTimeMs).also { savedTrackCaches[id] = it }
    }
    suspend fun pointsOfTrack(id: Long): List<GeoPoint> =
        (cacheOfTrack(id)?.points ?: emptyList()).map { GeoPoint.fromLngLat(it.longitude, it.latitude) }
    // Un recorrido de un solo punto (se detuvo antes del segundo fix de GPS) no forma una linea: se dibuja como un
    // punto, con el mismo color que tendria su linea.
    val savedDotsManagerRef = remember { mutableStateOf<CircleAnnotationManager?>(null) }
    // Marcador invisible por cada punto de los recorridos visibles, solo para que la cruz pueda consultarlos por
    // posicion en pantalla (ver probeTrackCrosshair): el mismo mecanismo que usan los waypoints sueltos.
    val trackPointsManagerRef = remember { mutableStateOf<PointAnnotationManager?>(null) }
    val invisibleTrackPointBitmap = remember { createInvisibleBitmap() }
    LaunchedEffect(visibleTrackIds, savedTracksManagerRef.value, savedDotsManagerRef.value, trackPointsManagerRef.value) {
        val manager = savedTracksManagerRef.value ?: return@LaunchedEffect
        val dotsManager = savedDotsManagerRef.value ?: return@LaunchedEffect
        val pointsManager = trackPointsManagerRef.value ?: return@LaunchedEffect
        val lines = ArrayList<PolylineAnnotationOptions>()
        val dots = ArrayList<CircleAnnotationOptions>()
        val hitTargets = ArrayList<PointAnnotationOptions>()
        for (id in visibleTrackIds.sorted()) {
            val cache = cacheOfTrack(id)
            val color = SAVED_TRACK_COLORS[(id % SAVED_TRACK_COLORS.size).toInt()]
            for (run in splitOnGap(cache?.points ?: emptyList())) {
                val runPoints = run.map { GeoPoint.fromLngLat(it.longitude, it.latitude) }
                when {
                    runPoints.size >= 2 -> lines += PolylineAnnotationOptions()
                        .withPoints(runPoints)
                        .withLineColor(color)
                        .withLineWidth(4.0)
                    runPoints.size == 1 -> dots += CircleAnnotationOptions()
                        .withPoint(runPoints[0])
                        .withCircleRadius(7.0)
                        .withCircleColor(color)
                        .withCircleStrokeColor("#FFFFFF")
                        .withCircleStrokeWidth(2.0)
                }
            }
            (cache?.points ?: emptyList()).forEachIndexed { index, point ->
                hitTargets += PointAnnotationOptions()
                    .withPoint(GeoPoint.fromLngLat(point.longitude, point.latitude))
                    .withIconImage(invisibleTrackPointBitmap)
                    .withData(JsonPrimitive(encodeTrackPointId(id, index)))
            }
        }
        manager.deleteAll()
        dotsManager.deleteAll()
        pointsManager.deleteAll()
        if (lines.isNotEmpty()) manager.create(lines)
        if (dots.isNotEmpty()) dotsManager.create(dots)
        if (hitTargets.isNotEmpty()) pointsManager.create(hitTargets)
    }
    // Al pedir "ver en el mapa" desde la lista, la camara encuadra ese recorrido completo.
    val trackToFit by store.trackToFit.collectAsState()
    LaunchedEffect(trackToFit, map) {
        val id = trackToFit ?: return@LaunchedEffect
        val mapboxMap = map ?: return@LaunchedEffect
        val points = pointsOfTrack(id)
        if (points.isNotEmpty()) {
            val camera = mapboxMap.cameraForCoordinates(
                points, CameraOptions.Builder().build(), EdgeInsets(150.0, 100.0, 250.0, 100.0), 17.0, null
            )
            // Sin seguimiento automatico, o el siguiente fix de GPS devolveria la camara a mi posicion.
            store.autoCenterPending = false
            mapboxMap.flyTo(camera, mapAnimationOptions { duration(800) })
        }
        store.consumeTrackFit(id)
    }

    // Al pedir "ver en el mapa" desde la lista de áreas, la cámara encuadra esa área o, si se
    // pidió para toda una colección, el conjunto de las áreas de esa colección (ver §9 del diseño:
    // "encuadre de cámara"). La lista ya deja el/los área(s) visible(s) antes de pedir esto (ver
    // AreasViewModel.ensureVisible/ensureGroupVisible), así que acá solo hace falta encuadrar.
    val areaToFit by store.areaToFit.collectAsState()
    LaunchedEffect(areaToFit, map, areasOrNull) {
        val target = areaToFit ?: return@LaunchedEffect
        val mapboxMap = map ?: return@LaunchedEffect
        // Todavía no llegó la primera emisión de Room: esperar a la próxima recomposición en vez
        // de consumir la solicitud ahora mismo, o un mapa recién abierto perdería un encuadre
        // pedido antes de que `observeAll()` emitiera algo (ver corrección de revisión de código).
        val loadedAreas = areasOrNull ?: return@LaunchedEffect
        val targetAreas = when (target) {
            is AreaFitTarget.Single -> loadedAreas.filter { it.id == target.areaId }
            is AreaFitTarget.Collection -> loadedAreas.filter { it.zoneLabelId == target.zoneLabelId }
        }
        val points = targetAreas.flatMap { area ->
            container.areasRepository.getVertices(area.id).map { GeoPoint.fromLngLat(it.longitude, it.latitude) }
        }
        if (points.isNotEmpty()) {
            val camera = mapboxMap.cameraForCoordinates(
                points, CameraOptions.Builder().build(), EdgeInsets(150.0, 100.0, 250.0, 100.0), 17.0, null
            )
            store.autoCenterPending = false
            mapboxMap.flyTo(camera, mapAnimationOptions { duration(800) })
        }
        store.consumeAreaFit(target)
    }

    // Sin camara guardada y sin GPS aun: usar la ultima ubicacion conocida del sistema
    // si nunca habiamos guardado una propia.
    LaunchedEffect(map) {
        if (map != null && store.camera == null && store.lastLocation == null) {
            val known = container.locationTracker.lastKnown()
            // Tras la espera pudo llegar un GPS en vivo (que ya guardo su posicion y centro el mapa):
            // en ese caso la ubicacion del sistema es mas antigua y se descarta. Ambos efectos corren
            // en el hilo principal, asi que esta comprobacion y la asignacion no se intercalan.
            if (known != null && store.lastLocation == null) {
                store.lastLocation = LatLon(known.latitude, known.longitude)
                if (store.autoCenterPending) {
                    map.setCamera(cameraAt(known.latitude, known.longitude))
                    store.hasZoomedToLocation = true
                }
            }
        }
    }

    // Centrado automatico: sigue cada fix de GPS mientras el modo seguimiento este activo (se desactiva
    // al mover el mapa a mano y se reactiva al tocar el boton de "centrar en mi ubicacion"). El primer
    // fix aplica tambien el zoom de cameraAt (por si el mapa arranco sin ubicacion previa, con el zoom
    // por defecto); los siguientes solo mueven el centro, para no deshacer el zoom ya elegido.
    LaunchedEffect(currentLocation, map) {
        val loc = currentLocation ?: return@LaunchedEffect
        store.lastLocation = LatLon(loc.latitude, loc.longitude)
        if (store.autoCenterPending && map != null) {
            if (store.hasZoomedToLocation) {
                map.setCamera(CameraOptions.Builder().center(GeoPoint.fromLngLat(loc.longitude, loc.latitude)).build())
            } else {
                map.setCamera(cameraAt(loc.latitude, loc.longitude))
                store.hasZoomedToLocation = true
            }
        }
    }

    LaunchedEffect(targetPoint) { navViewModel.setDestinationPoint(targetPoint) }

    // El GPS ya lo observa este mapa: se reutiliza en vez de abrir otra suscripcion.
    LaunchedEffect(currentLocation) { currentLocation?.let { navViewModel.updateLocation(it) } }

    // La brujula solo corre mientras hay un destino y la pantalla esta visible (STARTED).
    val lifecycleOwner = LocalLifecycleOwner.current
    val isNavigating = targetPoint != null
    LaunchedEffect(isNavigating, lifecycleOwner) {
        if (!isNavigating) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            navViewModel.startCompass()
            try {
                awaitCancellation()
            } finally {
                navViewModel.stopCompass()
            }
        }
    }

    // Linea recta entre mi ubicacion y el destino, redibujada con cada posicion GPS.
    LaunchedEffect(navState.location, targetPoint, polylineManagerRef.value) {
        val manager = polylineManagerRef.value ?: return@LaunchedEffect
        manager.deleteAll()
        val loc = navState.location
        if (loc != null && targetPoint != null) {
            manager.create(
                PolylineAnnotationOptions()
                    .withPoints(
                        listOf(
                            GeoPoint.fromLngLat(loc.longitude, loc.latitude),
                            GeoPoint.fromLngLat(targetPoint.longitude, targetPoint.latitude)
                        )
                    )
                    .withLineColor("#FFD600")
                    .withLineWidth(3.0)
            )
        }
    }

    // Línea entre el origen de la medición y la cruz central, redibujada al mover el mapa.
    LaunchedEffect(measureOrigin, cameraCenter.value, measureManagerRef.value) {
        val manager = measureManagerRef.value ?: return@LaunchedEffect
        manager.deleteAll()
        val origin = measureOrigin ?: return@LaunchedEffect
        val center = cameraCenter.value ?: return@LaunchedEffect
        manager.create(
            PolylineAnnotationOptions()
                .withPoints(
                    listOf(
                        GeoPoint.fromLngLat(origin.longitude, origin.latitude),
                        GeoPoint.fromLngLat(center.longitude, center.latitude)
                    )
                )
                .withLineColor("#FFFFFF")
                .withLineWidth(3.0)
        )
    }

    // Indicador de dirección de movimiento: segmento corto desde mi posición hacia el curso GPS (solo si me muevo).
    // Largo fijo en pantalla (~70 px), por eso se recalcula con el zoom (cameraTick).
    // Depende del zoom (redondeado) y no de cameraTick: así redibujar la línea no se realimenta con MapIdle.
    // Se retira al caducar la ubicación (mismo umbral que el chip GPS), para no mostrar un rumbo viejo.
    LaunchedEffect(currentLocation, courseZoom.doubleValue, courseManagerRef.value) {
        val manager = courseManagerRef.value ?: return@LaunchedEffect
        manager.deleteAll()
        val loc = currentLocation ?: return@LaunchedEffect
        val course = loc.gpsCourseDegrees ?: return@LaunchedEffect
        val remaining = loc.timestampMillis + LOCATION_STALE_AFTER_MILLIS - System.currentTimeMillis()
        if (remaining <= 0) return@LaunchedEffect
        val zoom = courseZoom.doubleValue
        if (zoom < 0) return@LaunchedEffect
        val metersPerPixel = 78271.5 * kotlin.math.cos(Math.toRadians(loc.latitude)) / Math.pow(2.0, zoom)
        val (lat2, lon2) = destinationPoint(loc.latitude, loc.longitude, course.toDouble(), metersPerPixel * 70)
        manager.create(
            PolylineAnnotationOptions()
                .withPoints(
                    listOf(
                        GeoPoint.fromLngLat(loc.longitude, loc.latitude),
                        GeoPoint.fromLngLat(lon2, lat2)
                    )
                )
                .withLineColor("#00E676")
                .withLineWidth(4.0)
        )
        delay(remaining)
        manager.deleteAll()
    }

    // Al iniciar la navegacion, centra en mi ubicacion con el zoom justo para que el destino tambien se vea
    // (una vez por destino). El reflejo del destino sobre mi ubicacion se calcula en coordenadas de pantalla
    // (no en lat/lon directamente, que se distorsiona cerca de los polos y puede salirse del rango valido),
    // asi el area que se encuadra queda centrada en mi posicion en vez de a medio camino entre ambos puntos.
    LaunchedEffect(targetPoint, navState.location != null, map) {
        val loc = navState.location
        if (map != null && loc != null && targetPoint != null && store.fittedTargetId != targetPoint.id) {
            val userCoord = GeoPoint.fromLngLat(loc.longitude, loc.latitude)
            val userPixel = map.pixelForCoordinate(userCoord)
            val targetPixel = map.pixelForCoordinate(GeoPoint.fromLngLat(targetPoint.longitude, targetPoint.latitude))
            val mirrorPixel = ScreenCoordinate(
                2 * userPixel.x - targetPixel.x,
                2 * userPixel.y - targetPixel.y
            )
            val mirrorCoord = map.coordinateForPixel(mirrorPixel)
            val fitted = map.cameraForCoordinates(
                listOf(
                    GeoPoint.fromLngLat(targetPoint.longitude, targetPoint.latitude),
                    mirrorCoord
                ),
                CameraOptions.Builder().build(),
                EdgeInsets(300.0, 150.0, 350.0, 150.0),
                17.0,
                null
            )
            val camera = CameraOptions.Builder()
                .center(userCoord)
                .zoom(fitted.zoom)
                .build()
            map.flyTo(camera, mapAnimationOptions { duration(800) })
            store.fittedTargetId = targetPoint.id
            store.autoCenterPending = false
        }
    }

    // Mapbox fija las opciones de agrupamiento al crear el administrador de marcadores, así que al cambiar la
    // elección del usuario se quita el anterior y se crea uno nuevo; los marcadores se vuelven a dibujar solos
    // porque el efecto de más abajo depende del administrador.
    val clustering by store.clusteringEnabled.collectAsState()
    val mapView = mapViewRef.value
    LaunchedEffect(mapView, clustering) {
        val view = mapView ?: return@LaunchedEffect
        val plugin = view.annotations
        destinationManagerRef.value?.let { plugin.removeAnnotationManager(it) }
        destinationManagerRef.value = null
        highlightManagerRef.value?.let { plugin.removeAnnotationManager(it) }
        highlightManagerRef.value = null
        annotationManagerRef.value?.let { plugin.removeAnnotationManager(it) }
        annotationManagerRef.value = null
        val manager = plugin.createPointAnnotationManager(
            AnnotationConfig(
                layerId = POINTS_LAYER_ID, // ID propio: el sondeo de la cruz consulta exactamente esta capa
                annotationSourceOptions = AnnotationSourceOptions(
                    clusterOptions = if (clustering) {
                        ClusterOptions(
                            cluster = true,
                            clusterRadius = 50L,
                            clusterMaxZoom = 16L, // a partir de ese zoom todos los puntos se ven sueltos
                            clusterMinPoints = 2L,
                            textColor = android.graphics.Color.WHITE,
                            textSize = 14.0,
                            colorLevels = listOf(0 to CLUSTER_COLOR_SMALL, 25 to CLUSTER_COLOR_MEDIUM, 100 to CLUSTER_COLOR_LARGE)
                        )
                    } else {
                        // Explícito: el valor por defecto de `cluster` en Mapbox es true, así que ClusterOptions()
                        // a secas agruparía igual.
                        ClusterOptions(cluster = false)
                    }
                )
            )
        )
        manager.addClickListener(OnPointAnnotationClickListener { annotation ->
            // Mientras se guarda el punto pendiente no se admite otra selección: su onSaved cerraría esta.
            // Tampoco mientras se dibuja/edita un área: seleccionar un waypoint ahí superpondría su
            // tarjeta con la del borrador al terminar.
            if (savingNewPoint.value || areaDraft.value != null) return@OnPointAnnotationClickListener true
            selectedPointId.value = annotation.getData()?.asLong
            // Toque directo: aunque la cruz esté sobre el mismo punto, que no se cierre solo al alejarla.
            lastCrosshairPointId.value = null
            pendingNewPoint.value = null
            selectedAreaId.value = null
            true
        })
        // Tocar un grupo acerca el mapa a él para que se separe en grupos más chicos o puntos sueltos.
        manager.addClusterClickListener(OnClusterClickListener { cluster ->
            val center = cluster.originalFeature.geometry() as? GeoPoint
            val map = view.mapboxMap
            if (center != null) {
                map.flyTo(
                    CameraOptions.Builder().center(center).zoom(minOf(map.cameraState.zoom + 2.0, 19.0)).build(),
                    mapAnimationOptions { duration(500) }
                )
            }
            true
        })
        annotationManagerRef.value = manager

        // Capa de resaltado: se crea DESPUÉS de los marcadores para quedar encima, sin agrupar y sin colisiones
        // (el nombre debe verse aunque haya otros símbolos cerca). No tiene listeners: no intercepta toques.
        highlightManagerRef.value = plugin.createPointAnnotationManager().also { overlay ->
            overlay.iconAllowOverlap = true
            overlay.iconIgnorePlacement = true
            overlay.textAllowOverlap = true
            overlay.textIgnorePlacement = true
        }
        destinationManagerRef.value = plugin.createPointAnnotationManager().also { overlay ->
            overlay.iconAllowOverlap = true
            overlay.iconIgnorePlacement = true
        }
    }

    val destinationManager = destinationManagerRef.value
    LaunchedEffect(destinationManager, targetPoint?.latitude, targetPoint?.longitude) {
        val overlay = destinationManager ?: return@LaunchedEffect
        overlay.deleteAll()
        val target = targetPoint ?: return@LaunchedEffect
        overlay.create(
            PointAnnotationOptions()
                .withPoint(GeoPoint.fromLngLat(target.longitude, target.latitude))
                .withIconImage(destinationFlagBitmap)
                .withIconAnchor(IconAnchor.BOTTOM)
        )
    }

    // Sondeo de la cruz: pregunta a Mapbox qué marcadores SUELTOS hay dibujados bajo ella. Así coincide con lo que se
    // ve (filtros incluidos) y un punto dentro de un grupo no cuenta. snapshotFlow junta los cambios de cámara
    // intermedios: se procesa el último sin acumular consultas.
    LaunchedEffect(mapView, annotationManagerRef.value, markers) {
        val view = mapView ?: return@LaunchedEffect
        if (annotationManagerRef.value == null) return@LaunchedEffect
        snapshotFlow { cameraTick.intValue }.collect {
            crosshairTarget.value = probeCrosshair(view, CROSSHAIR_RADIUS_DP * density)
        }
    }

    // Sondeo de la cruz sobre los recorridos guardados visibles: misma mecánica que con los waypoints sueltos,
    // contra la capa de marcadores invisibles de TRACK_POINTS_LAYER_ID.
    LaunchedEffect(mapView, trackPointsManagerRef.value, visibleTrackIds) {
        val view = mapView ?: return@LaunchedEffect
        if (trackPointsManagerRef.value == null) return@LaunchedEffect
        snapshotFlow { cameraTick.intValue }.collect {
            trackCrosshair.value = probeTrackCrosshair(view, CROSSHAIR_RADIUS_DP * density)
        }
    }
    val trackPointStats = remember(trackCrosshair.value, tracks) {
        trackCrosshair.value?.let { hit ->
            val track = tracks.firstOrNull { it.id == hit.trackId }
            val cache = savedTrackCaches[hit.trackId]
            if (track != null && cache != null && hit.index in cache.points.indices) {
                computeTrackPointStats(track, cache.points, cache.cumulative, cache.movingTimeMs, hit.index)
            } else null
        }
    }

    // Texto del resaltado: "Nombre - 420 m" (solo el nombre si no hay GPS).
    val crosshairPoint = remember(crosshairTarget.value, points) {
        crosshairTarget.value?.let { target -> points.firstOrNull { it.id == target.pointId } }
    }
    val crosshairText: String? = selectedPoint?.let { point ->
        val distance = currentLocation?.let {
            formatDistance(distanceMeters(it.latitude, it.longitude, point.latitude, point.longitude))
        }
        if (distance != null) "${point.name} - $distance" else point.name
    }
    // Al llegar la cruz a un punto distinto, ese punto pasa a ser el seleccionado (como si se tocara). Un toque
    // posterior sobre otro waypoint lo reemplaza, y cerrar el panel funciona aunque la cruz siga encima.
    // Mientras se mide, la cruz no selecciona: su panel taparía la medición que se está haciendo con ella.
    // Al salir la cruz de un punto que ella misma seleccionó, se libera la selección (no así si el punto
    // seleccionado vino de un toque directo sobre otro waypoint).
    val isMeasuring = measureOrigin != null
    LaunchedEffect(crosshairPoint?.id, isMeasuring, pendingNewPoint.value, areaDraft.value) {
        if (isMeasuring || pendingNewPoint.value != null || areaDraft.value != null) return@LaunchedEffect
        if (crosshairPoint != null) {
            selectedPointId.value = crosshairPoint.id
            selectedAreaId.value = null
            lastCrosshairPointId.value = crosshairPoint.id
        } else if (selectedPointId.value != null && selectedPointId.value == lastCrosshairPointId.value) {
            selectedPointId.value = null
            lastCrosshairPointId.value = null
        }
    }
    val highlightManager = highlightManagerRef.value
    // El resaltado sigue al punto seleccionado (bajo la cruz o tocado), igual que el panel.
    LaunchedEffect(selectedPoint?.id, crosshairText, highlightManager, markers) {
        val overlay = highlightManager ?: return@LaunchedEffect
        overlay.deleteAll()
        val point = selectedPoint ?: return@LaunchedEffect
        val color = markers.firstOrNull { it.id == point.id }?.color ?: UNLABELED_COLOR
        overlay.create(
            PointAnnotationOptions()
                .withPoint(GeoPoint.fromLngLat(point.longitude, point.latitude))
                .withIconImage(highlightBitmaps.getOrPut(color) { createHighlightBitmap(color) })
                .withTextField(crosshairText ?: point.name)
                .withTextAnchor(TextAnchor.LEFT)
                .withTextJustify(TextJustify.LEFT)
                .withTextOffset(listOf(2.3, 0.0))
                .withTextSize(14.0)
                .withTextColor("#FFFFFF")
                .withTextHaloColor("#000000")
                .withTextHaloWidth(2.0)
        )
    }

    // Los marcadores se recrean solo cuando cambian los puntos visibles o sus colores (no en cada fix de GPS ni
    // recomposicion), y en un unico lote: con cientos de waypoints hacerlo por punto es muy lento.
    val annotationManager = annotationManagerRef.value
    LaunchedEffect(markers, annotationManager) {
        val manager = annotationManager ?: return@LaunchedEffect
        manager.deleteAll()
        manager.create(
            markers.map { marker ->
                PointAnnotationOptions()
                    .withPoint(GeoPoint.fromLngLat(marker.longitude, marker.latitude))
                    .withIconImage(markerBitmaps.getOrPut(marker.color) { createPointMarkerBitmap(fillColor = marker.color) })
                    .withData(JsonPrimitive(marker.id))
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                MapView(context).apply {
                    mapViewRef.value = this
                    mapboxMap.loadStyle(Style.SATELLITE_STREETS)
                    val saved = store.camera
                    val last = store.lastLocation
                    mapboxMap.setCamera(
                        when {
                            saved != null -> CameraOptions.Builder()
                                .center(GeoPoint.fromLngLat(saved.longitude, saved.latitude))
                                .zoom(saved.zoom)
                                .build()
                            last != null -> cameraAt(last.latitude, last.longitude)
                            else -> CameraOptions.Builder()
                                .center(GeoPoint.fromLngLat(-72.65, -53.62))
                                .zoom(11.0)
                                .build()
                        }
                    )
                    mapboxMap.subscribeCameraChanged {
                        val c = mapboxMap.cameraState
                        store.camera = CameraSnapshot(c.center.latitude(), c.center.longitude(), c.zoom)
                        cameraTick.intValue++
                        cameraCenter.value = LatLon(c.center.latitude(), c.center.longitude())
                        val z = Math.round(c.zoom * 10) / 10.0
                        if (z != courseZoom.doubleValue) courseZoom.doubleValue = z
                    }
                    // Al quedar quieto el mapa los marcadores ya están dibujados: sondeo final para asentar el resaltado.
                    mapboxMap.subscribeMapIdle { cameraTick.intValue++ }
                    // Punto de mi posición con una flecha que indica hacia dónde mira el teléfono (brújula).
                    location.updateSettings {
                        enabled = true
                        locationPuck = createDefault2DPuck(withBearing = true)
                        puckBearingEnabled = true
                        puckBearing = PuckBearing.HEADING
                    }
                    // Mapbox elige las unidades según la región del teléfono (aquí salía en ft y millas): siempre métrica.
                    scalebar.updateSettings { isMetricUnits = true }
                    // La linea se crea antes que los marcadores para que quede debajo de ellos.
                    // Las áreas se crean primero de todas para quedar debajo de recorridos y marcadores.
                    areaPolygonManagerRef.value = annotations.createPolygonAnnotationManager()
                    // Primero los recorridos guardados, luego el que se graba en vivo: queda encima.
                    savedTracksManagerRef.value = annotations.createPolylineAnnotationManager()
                    savedDotsManagerRef.value = annotations.createCircleAnnotationManager()
                    // Capa propia (igual que POINTS_LAYER_ID con los waypoints) para que el sondeo de la cruz
                    // pueda consultarla sin tocar la de los marcadores sueltos. Sin estas dos opciones, el
                    // motor de colocación de símbolos puede omitir puntos que caen muy juntos en pantalla
                    // (recorridos con muchos fixes de GPS cercanos) y queryRenderedFeatures no los vería.
                    trackPointsManagerRef.value = annotations.createPointAnnotationManager(
                        AnnotationConfig(layerId = TRACK_POINTS_LAYER_ID)
                    ).also { manager ->
                        manager.iconAllowOverlap = true
                        manager.iconIgnorePlacement = true
                    }
                    trackManagerRef.value = annotations.createPolylineAnnotationManager()
                    polylineManagerRef.value = annotations.createPolylineAnnotationManager()
                    courseManagerRef.value = annotations.createPolylineAnnotationManager()
                    measureManagerRef.value = annotations.createPolylineAnnotationManager()
                    // Borrador de área en creación/edición: por encima de las áreas guardadas y los
                    // recorridos, para que la vista previa y los vértices arrastrables siempre se vean.
                    draftPolygonManagerRef.value = annotations.createPolygonAnnotationManager()
                    draftLineManagerRef.value = annotations.createPolylineAnnotationManager()
                    areaVertexManagerRef.value = annotations.createPointAnnotationManager().also { manager ->
                        manager.iconAllowOverlap = true
                        manager.iconIgnorePlacement = true
                    }
                    // El centro inicial no depende de que la cámara cambie: la medición puede empezar con el mapa quieto.
                    mapboxMap.cameraState.center.let { cameraCenter.value = LatLon(it.latitude(), it.longitude()) }
                    // El administrador de marcadores se crea aparte (según el agrupamiento elegido); al crearse
                    // después queda sobre la línea de navegación, igual que antes.
                    gestures.addOnMapClickListener(OnMapClickListener {
                        if (savingNewPoint.value) return@OnMapClickListener false
                        selectedPointId.value = null
                        pendingNewPoint.value = null
                        // Tocar el mapa vacío no cancela un borrador en curso (solo se cancela con su
                        // propio botón), pero sí cierra la tarjeta de un área ya guardada que no se está editando.
                        if (areaDraft.value == null) selectedAreaId.value = null
                        false
                    })
                    gestures.addOnMoveListener(object : OnMoveListener {
                        override fun onMoveBegin(detector: MoveGestureDetector) {
                            store.autoCenterPending = false
                        }
                        override fun onMove(detector: MoveGestureDetector): Boolean = false
                        override fun onMoveEnd(detector: MoveGestureDetector) {}
                    })
                    gestures.addOnMapLongClickListener(OnMapLongClickListener { clicked ->
                        // Mientras se dibuja un área, la pulsación larga no debe abrir la tarjeta de
                        // waypoint nuevo (los vértices se agregan con su propio botón, sobre la cruz).
                        if (savingNewPoint.value || areaDraft.value != null) return@OnMapLongClickListener true
                        selectedPointId.value = null
                        selectedAreaId.value = null
                        pendingNewPoint.value = LatLon(clicked.latitude(), clicked.longitude())
                        true
                    })
                }
            }
        )

        // Mira central muy delgada (blanca con borde oscuro para verse sobre cualquier imagen).
        // Marca el punto exacto donde se creara el waypoint; no intercepta toques.
        Canvas(modifier = Modifier.align(Alignment.Center).size(32.dp)) {
            val c = center
            val arm = size.width / 2f
            val thin = 1.dp.toPx()
            val outline = thin * 2.5f
            for ((stroke, color) in listOf(outline to Color.Black.copy(alpha = 0.6f), thin to Color.White)) {
                drawLine(color, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = stroke)
                drawLine(color, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = stroke)
            }
        }

        // Esquina superior izquierda, bajo la escala de Mapbox: estado del GPS y, debajo, el cuadro de navegación
        // (destino, distancia y flecha relativa a la orientación del teléfono). En una sola columna para que no se
        // pisen entre sí; con margen a la derecha para no tapar la brújula (arriba a la derecha), que permite volver
        // al norte al tocarla.
        Column(
            modifier = Modifier.align(Alignment.TopStart).padding(top = 34.dp, start = 12.dp, end = 72.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GpsStatusChip(location = currentLocation, satellites = satellites)
            targetPoint?.let { target ->
                Card {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 2.dp)
                    ) {
                        // Sin brujula ni curso GPS no hay orientacion: la flecha apuntaria a un rumbo falso.
                        if (navState.headingSource != HeadingSource.NONE) {
                            Icon(
                                Icons.Filled.ArrowUpward,
                                contentDescription = "Direccion hacia el destino",
                                modifier = Modifier.size(36.dp).rotate(navState.arrowRotationDegrees)
                            )
                        }
                        Column(modifier = Modifier.padding(start = 8.dp).widthIn(max = 170.dp)) {
                            Text(
                                target.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                navState.distanceMeters?.let { formatDistance(it) } ?: "-- m",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            val warning = when {
                                navState.isLocationStale -> "GPS desactualizado"
                                navState.isLocationInaccurate -> "Precision GPS baja"
                                navState.headingSource == HeadingSource.NONE -> "Orientacion no disponible"
                                else -> null
                            }
                            warning?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        IconButton(onClick = { store.stopNavigation() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Terminar navegacion")
                        }
                    }
                }
            }
            // Medición: distancia y rumbo desde el waypoint de origen hasta la cruz central.
            measureOrigin?.let { origin ->
                val center = cameraCenter.value
                Card {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 2.dp)
                    ) {
                        Icon(Icons.Filled.Straighten, contentDescription = null, modifier = Modifier.size(28.dp))
                        Column(modifier = Modifier.padding(start = 8.dp).widthIn(max = 170.dp)) {
                            Text(
                                "Desde ${origin.name}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (center != null) {
                                    val meters = distanceMeters(origin.latitude, origin.longitude, center.latitude, center.longitude)
                                    // Con distancia nula el rumbo no tiene sentido (la cruz está sobre el origen).
                                    if (meters < 1.0) formatDistance(meters) else {
                                        val bearing = initialBearingDegrees(origin.latitude, origin.longitude, center.latitude, center.longitude)
                                        "${formatDistance(meters)} · ${formatBearingWithCardinal(bearing)}"
                                    }
                                } else "-- m",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        IconButton(onClick = { store.stopMeasure() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Terminar medición")
                        }
                    }
                }
            }
            // Borrador de área: cantidad de vértices puestos hasta ahora y, si "Finalizar"/"Guardar"
            // rechazó el polígono, el motivo (ver docs/areas-georreferenciadas-diseno.md §9.5).
            areaDraft.value?.let { draft ->
                Card {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 12.dp)
                    ) {
                        Icon(Icons.Filled.Hexagon, contentDescription = null, modifier = Modifier.size(28.dp))
                        Column(modifier = Modifier.padding(start = 8.dp).widthIn(max = 200.dp)) {
                            Text(
                                if (draft.editingAreaId == null) "Nueva área" else "Editando geometría",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text("${draft.vertices.size} vértice(s)", style = MaterialTheme.typography.bodyMedium)
                            areaDraftError.value?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (showFilters.value) {
            PointFilterSheet(
                filter = filter,
                labels = allLabels,
                shown = markers.size,
                total = points.size,
                onToggle = viewModel::toggleFilter,
                onColorBy = viewModel::setColorBy,
                onClear = viewModel::clearFilter,
                onDismiss = { showFilters.value = false },
                clustering = clustering,
                onClusteringChange = store::setClustering
            )
        }

        pointToDelete.value?.let { point ->
            AlertDialog(
                onDismissRequest = { pointToDelete.value = null },
                title = { Text("Eliminar waypoint") },
                text = { Text("¿Eliminar \"${point.name}\"? Esta acción no se puede deshacer.") },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.deletePoint(point)
                        selectedPointId.value = null
                        if (store.navigationTargetId.value == point.id) store.stopNavigation()
                        pointToDelete.value = null
                    }) { Text("Eliminar") }
                },
                dismissButton = {
                    TextButton(onClick = { pointToDelete.value = null }) { Text("Cancelar") }
                }
            )
        }

        areaToDelete.value?.let { area ->
            AlertDialog(
                onDismissRequest = { areaToDelete.value = null },
                title = { Text("Eliminar área") },
                text = { Text("¿Eliminar \"${area.name}\"? Esta acción no se puede deshacer.") },
                confirmButton = {
                    TextButton(onClick = {
                        areaScope.launch { container.areasRepository.delete(area.id) }
                        if (selectedAreaId.value == area.id) selectedAreaId.value = null
                        areaToDelete.value = null
                    }) { Text("Eliminar") }
                },
                dismissButton = {
                    TextButton(onClick = { areaToDelete.value = null }) { Text("Cancelar") }
                }
            )
        }

        if (showNewAreaDialog.value) {
            AreaSaveDialog(
                initialKind = areaDraft.value?.kind ?: AreaKind.PADDOCK,
                saving = savingAreaDraft.value,
                onDismiss = { showNewAreaDialog.value = false },
                onConfirm = { name, kind ->
                    val draft = areaDraft.value
                    if (draft != null) {
                        savingAreaDraft.value = true
                        areaScope.launch {
                            try {
                                val id = container.areasRepository.create(Area(name = name, kind = kind), draft.vertices)
                                selectedAreaId.value = id
                                areaDraft.value = null
                                showNewAreaDialog.value = false
                            } catch (e: IllegalArgumentException) {
                                areaDraftError.value = "No se pudo guardar: polígono inválido"
                                showNewAreaDialog.value = false
                            } finally {
                                savingAreaDraft.value = false
                            }
                        }
                    }
                }
            )
        }

        selectedArea?.let { area ->
            Card(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 24.dp, end = 104.dp)
                    .fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 4.dp)) {
                    Text(
                        area.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (area.kind == AreaKind.PADDOCK) "Potrero" else "Zona de exclusión",
                        style = MaterialTheme.typography.bodySmall
                    )
                    selectedAreaHectares.value?.let { hectares ->
                        Text("%.2f ha".format(hectares), style = MaterialTheme.typography.bodyMedium)
                    }
                    val buttonSize = Modifier.size(40.dp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(modifier = buttonSize, onClick = {
                            val areaId = area.id
                            areaScope.launch {
                                val vertices = container.areasRepository.getVertices(areaId).map { it.latitude to it.longitude }
                                areaDraft.value = AreaDraft(editingAreaId = areaId, vertices = vertices, kind = area.kind)
                                selectedAreaId.value = null
                                areaDraftError.value = null
                            }
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Editar geometría")
                        }
                        IconButton(modifier = buttonSize, onClick = { areaToDelete.value = area }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Eliminar")
                        }
                        IconButton(modifier = buttonSize, onClick = { selectedAreaId.value = null }) {
                            Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                        }
                    }
                }
            }
        }

        selectedPoint?.let { point ->
            Card(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 24.dp, end = 104.dp)
                    .fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 4.dp)) {
                    Text(
                        point.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    currentLocation?.let {
                        Text(
                            formatDistance(distanceMeters(it.latitude, it.longitude, point.latitude, point.longitude)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (point.notes.isNotBlank()) {
                        // Vista previa acotada: las notas completas se ven en la edicion, y los
                        // botones siempre quedan visibles aunque el texto sea largo.
                        Text(
                            point.notes,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // Cinco botones de 40 dp (200 dp): caben en los ~208 dp que quedan en pantallas de 360 dp,
                    // con los 48 dp por defecto (240 dp) el último se comprimía.
                    val buttonSize = Modifier.size(40.dp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(modifier = buttonSize, onClick = {
                            store.navigateToPoint(point.id)
                            selectedPointId.value = null
                        }) {
                            Icon(Icons.Filled.Navigation, contentDescription = "Navegar")
                        }
                        IconButton(modifier = buttonSize, onClick = {
                            store.startMeasure(point.name, point.latitude, point.longitude)
                            selectedPointId.value = null
                        }) {
                            Icon(Icons.Filled.Straighten, contentDescription = "Medir desde aquí")
                        }
                        IconButton(modifier = buttonSize, onClick = { onEditPoint(point.id) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Editar")
                        }
                        IconButton(modifier = buttonSize, onClick = { pointToDelete.value = point }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Eliminar")
                        }
                        IconButton(modifier = buttonSize, onClick = { selectedPointId.value = null }) {
                            Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                        }
                    }
                }
            }
        }

        pendingNewPoint.value?.let { target ->
            val name = pendingNewPointName.value
            Card(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 24.dp, end = 104.dp)
                    .fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 4.dp)) {
                    Text(
                        name ?: "Nuevo waypoint",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    currentLocation?.let {
                        Text(
                            formatDistance(distanceMeters(it.latitude, it.longitude, target.latitude, target.longitude)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    newPointError.value?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    val buttonSize = Modifier.size(40.dp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(
                            modifier = buttonSize,
                            enabled = name != null && !savingNewPoint.value,
                            onClick = {
                                val pointName = name ?: return@IconButton
                                savingNewPoint.value = true
                                newPointError.value = null
                                viewModel.saveNewPoint(
                                    pointName, target.latitude, target.longitude,
                                    onError = {
                                        savingNewPoint.value = false
                                        newPointError.value = "No se pudo guardar el punto"
                                    },
                                    onSaved = { id ->
                                        savingNewPoint.value = false
                                        selectedPointId.value = id
                                        pendingNewPoint.value = null
                                    }
                                )
                            }
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = "Grabar")
                        }
                        IconButton(
                            modifier = buttonSize,
                            enabled = !savingNewPoint.value,
                            onClick = {
                                store.navigateToCoordinates(target.latitude, target.longitude, name ?: "Nuevo waypoint")
                                pendingNewPoint.value = null
                            }
                        ) {
                            Icon(Icons.Filled.Navigation, contentDescription = "Navegar")
                        }
                        IconButton(
                            modifier = buttonSize,
                            enabled = !savingNewPoint.value,
                            onClick = {
                                store.startMeasure(name ?: "Nuevo waypoint", target.latitude, target.longitude)
                                pendingNewPoint.value = null
                            }
                        ) {
                            Icon(Icons.Filled.Straighten, contentDescription = "Medir desde aquí")
                        }
                        IconButton(
                            modifier = buttonSize,
                            enabled = !savingNewPoint.value,
                            onClick = {
                                onAddPointAt(target.latitude, target.longitude)
                                pendingNewPoint.value = null
                            }
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = "Editar")
                        }
                        IconButton(
                            modifier = buttonSize,
                            enabled = !savingNewPoint.value,
                            onClick = { pendingNewPoint.value = null }
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancelar")
                        }
                    }
                }
            }
        }

        // Informativo del recorrido guardado bajo la cruz: solo si no hay otra tarjeta ni el chip de
        // grabación ocupando el mismo lugar (ambos van en la esquina inferior izquierda).
        if (selectedPoint == null && pendingNewPoint.value == null && !isMeasuring && recordingSnapshot == null &&
            selectedArea == null && areaDraft.value == null
        ) {
            trackPointStats?.let { stats ->
                Card(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 24.dp, end = 104.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
                    ) {
                        Icon(Icons.Filled.Timeline, contentDescription = null, modifier = Modifier.size(28.dp))
                        Column(modifier = Modifier.padding(start = 8.dp).weight(1f)) {
                            Text(
                                stats.trackName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                stats.elapsedMs?.let { elapsed ->
                                    "${formatDistance(stats.distanceSoFar)} · ${formatDuration(elapsed)} · " +
                                        (stats.speedKmh?.let { "%.1f km/h".format(it) } ?: "-- km/h")
                                } ?: formatDistance(stats.distanceSoFar),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                stats.remainingMs?.let { remaining ->
                                    "Faltan ${formatDistance(stats.remainingDistance)} · ${formatDuration(remaining)}"
                                } ?: "Faltan ${formatDistance(stats.remainingDistance)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        if (areaDraft.value == null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            FloatingActionButton(onClick = { showFilters.value = true }) {
                BadgedBox(badge = { if (filter.isActive) Badge { Text("${filter.activeKinds}") } }) {
                    Icon(Icons.Filled.FilterList, contentDescription = "Filtros y colores")
                }
            }

            FloatingActionButton(
                onClick = {
                    if (savingNewPoint.value) return@FloatingActionButton
                    // Un área nueva empieza sin vértices: se agregan con el FAB propio del modo de
                    // dibujo, centrado en la cruz (ver docs/areas-georreferenciadas-diseno.md §9.5).
                    selectedPointId.value = null
                    pendingNewPoint.value = null
                    selectedAreaId.value = null
                    areaDraftError.value = null
                    areaDraft.value = AreaDraft(editingAreaId = null, vertices = emptyList(), kind = AreaKind.PADDOCK)
                }
            ) {
                Icon(Icons.Filled.Hexagon, contentDescription = "Nueva área")
            }

            FloatingActionButton(
                onClick = {
                    if (savingNewPoint.value) return@FloatingActionButton
                    mapViewRef.value?.mapboxMap?.cameraState?.center?.let {
                        selectedPointId.value = null
                        selectedAreaId.value = null
                        pendingNewPoint.value = LatLon(it.latitude(), it.longitude())
                    }
                }
            ) {
                Icon(Icons.Filled.AddLocation, contentDescription = "Crear waypoint en el centro del mapa")
            }

            FloatingActionButton(
                onClick = {
                    val loc = currentLocation
                    val map = mapViewRef.value?.mapboxMap
                    if (loc != null && map != null) {
                        map.flyTo(
                            CameraOptions.Builder()
                                .center(GeoPoint.fromLngLat(loc.longitude, loc.latitude))
                                .zoom(maxOf(map.cameraState.zoom, 15.0))
                                .build(),
                            mapAnimationOptions { duration(800) }
                        )
                        // Reactiva el seguimiento: el mapa volvera a centrarse solo con cada fix de GPS.
                        store.autoCenterPending = true
                    }
                }
            ) {
                Icon(Icons.Filled.MyLocation, contentDescription = "Centrar en mi ubicacion")
            }

            FloatingActionButton(
                onClick = {
                    if (recordingSnapshot != null) {
                        TrackRecordingService.stop(mapContext)
                    } else {
                        val name = "Recorrido " + SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
                        TrackRecordingService.start(mapContext, name)
                    }
                }
            ) {
                if (recordingSnapshot != null) {
                    Icon(Icons.Filled.Stop, contentDescription = "Detener grabacion")
                } else {
                    Icon(Icons.Filled.FiberManualRecord, contentDescription = "Grabar recorrido")
                }
            }
            }
        } else {
            // Modo de dibujo/edición de un área: reemplaza el resto de los FAB mientras dura (ver
            // AreaDraft). Agregar vértice usa el centro del mapa (la cruz), como la medición de
            // distancia; cada vértice ya puesto se puede arrastrar directamente sobre el mapa.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                FloatingActionButton(
                    onClick = {
                        if (savingAreaDraft.value) return@FloatingActionButton
                        val draft = areaDraft.value ?: return@FloatingActionButton
                        val center = mapViewRef.value?.mapboxMap?.cameraState?.center ?: return@FloatingActionButton
                        areaDraft.value = draft.copy(vertices = draft.vertices + (center.latitude() to center.longitude()))
                        areaDraftError.value = null
                    }
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Agregar vértice en el centro del mapa")
                }
                FloatingActionButton(
                    onClick = {
                        if (savingAreaDraft.value) return@FloatingActionButton
                        val draft = areaDraft.value ?: return@FloatingActionButton
                        if (draft.vertices.isNotEmpty()) {
                            areaDraft.value = draft.copy(vertices = draft.vertices.dropLast(1))
                            areaDraftError.value = null
                        }
                    }
                ) {
                    Icon(Icons.Filled.Undo, contentDescription = "Quitar último vértice")
                }
                FloatingActionButton(
                    onClick = {
                        if (savingAreaDraft.value) return@FloatingActionButton
                        val draft = areaDraft.value ?: return@FloatingActionButton
                        if (!isValidPolygon(draft.vertices)) {
                            areaDraftError.value =
                                "Polígono inválido: necesita al menos 3 vértices distintos, no colineales y sin cruzarse"
                            return@FloatingActionButton
                        }
                        val editingId = draft.editingAreaId
                        if (editingId == null) {
                            showNewAreaDialog.value = true
                        } else {
                            savingAreaDraft.value = true
                            areaScope.launch {
                                try {
                                    container.areasRepository.updateGeometry(editingId, draft.vertices)
                                    selectedAreaId.value = editingId
                                    areaDraft.value = null
                                } catch (e: IllegalArgumentException) {
                                    areaDraftError.value = "No se pudo guardar: polígono inválido"
                                } finally {
                                    savingAreaDraft.value = false
                                }
                            }
                        }
                    }
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = if (areaDraft.value?.editingAreaId == null) "Finalizar área" else "Guardar geometría"
                    )
                }
                FloatingActionButton(
                    onClick = {
                        if (savingAreaDraft.value) return@FloatingActionButton
                        areaDraft.value = null
                        areaDraftError.value = null
                    }
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancelar")
                }
            }
        }

        recordingSnapshot?.let { snapshot ->
            Text(
                "Grabando • %.2f km".format(snapshot.distanceMeters / 1000.0),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
            )
        }
    }
}
