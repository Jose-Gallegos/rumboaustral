package cl.bovinoapp.rumboaustral.map

import android.content.Context
import cl.bovinoapp.rumboaustral.data.Point
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class CameraSnapshot(val latitude: Double, val longitude: Double, val zoom: Double)

data class LatLon(val latitude: Double, val longitude: Double)

data class MeasureOrigin(val name: String, val latitude: Double, val longitude: Double)

/**
 * Qué encuadrar en el mapa al pedir "ver en el mapa" desde la lista de áreas (ver
 * docs/areas-georreferenciadas-diseno.md §9: "encuadre de cámara"). [Collection.zoneLabelId]
 * puede ser `null` (la colección "Sin colección"), por eso no alcanza con un `Long?` suelto para
 * distinguir "un área" de "una colección entera".
 */
sealed class AreaFitTarget {
    data class Single(val areaId: Long) : AreaFitTarget()
    data class Collection(val zoneLabelId: Long?) : AreaFitTarget()
}

/**
 * Estado del mapa que debe sobrevivir a la pantalla:
 * - [camera]: posicion y zoom al salir de la pestana (solo en memoria, para restaurarlos al volver).
 * - [autoCenterPending]: si aun falta el centrado automatico sobre el GPS (solo en memoria).
 * - [lastLocation]: ultima ubicacion conocida, persistida para usarla al abrir sin senal GPS.
 */
class MapStateStore(context: Context) {
    private val prefs = context.getSharedPreferences("map_state", Context.MODE_PRIVATE)

    /** Waypoint hacia el que se esta navegando (null = sin navegacion). Persistido en [prefs]. */
    val navigationTargetId = MutableStateFlow<Long?>(
        if (prefs.contains(KEY_NAV_ID)) prefs.getLong(KEY_NAV_ID, 0L) else null
    )

    /** Destino sin guardar (coordenadas del formulario). Persistido; excluyente con [navigationTargetId]. */
    val temporaryDestination = MutableStateFlow<Point?>(
        if (prefs.contains(KEY_TMP_LAT) && prefs.contains(KEY_TMP_LON)) {
            Point(
                id = 0L,
                name = prefs.getString(KEY_TMP_NAME, null) ?: "Destino",
                latitude = Double.fromBits(prefs.getLong(KEY_TMP_LAT, 0L)),
                longitude = Double.fromBits(prefs.getLong(KEY_TMP_LON, 0L))
            )
        } else null
    )

    /**
     * Origen de una medición de distancia hacia la cruz central del mapa (null = sin medición). Es temporal: solo
     * en memoria, a diferencia de la navegación. Guarda las coordenadas (no el ID) para admitir puntos sin guardar.
     */
    val measureOrigin = MutableStateFlow<MeasureOrigin?>(null)

    fun startMeasure(name: String, latitude: Double, longitude: Double) {
        measureOrigin.value = MeasureOrigin(name, latitude, longitude)
    }

    fun stopMeasure() {
        measureOrigin.value = null
    }

    /** Recorridos guardados que se muestran en el mapa. Solo en memoria: al reiniciar la app se vuelve a un mapa limpio. */
    val visibleTrackIds = MutableStateFlow<Set<Long>>(emptySet())

    /** Recorrido que el mapa debe encuadrar al mostrarse (se consume con [consumeTrackFit]). */
    val trackToFit = MutableStateFlow<Long?>(null)

    /** Muestra un recorrido guardado y pide encuadrarlo. Idempotente: repetirlo no lo oculta. */
    fun showTrack(id: Long) {
        visibleTrackIds.update { it + id }
        trackToFit.value = id
    }

    /** Oculta un recorrido guardado. Idempotente. */
    fun hideTrack(id: Long) {
        visibleTrackIds.update { it - id }
    }

    fun consumeTrackFit(id: Long) {
        if (trackToFit.value == id) trackToFit.value = null
    }

    /** Área o colección de áreas que el mapa debe encuadrar al mostrarse (se consume con [consumeAreaFit]). */
    val areaToFit = MutableStateFlow<AreaFitTarget?>(null)

    /** Pide encuadrar un área puntual (la lista también debe dejarla visible, ver `AreasViewModel.ensureVisible`). */
    fun fitArea(id: Long) {
        areaToFit.value = AreaFitTarget.Single(id)
    }

    /** Pide encuadrar todas las áreas de una colección (`null` = "Sin colección"). */
    fun fitAreaCollection(zoneLabelId: Long?) {
        areaToFit.value = AreaFitTarget.Collection(zoneLabelId)
    }

    fun consumeAreaFit(target: AreaFitTarget) {
        if (areaToFit.value == target) areaToFit.value = null
    }

    /** Si el mapa agrupa los marcadores cercanos en círculos con su cantidad. Elección del usuario, persistida; por defecto no. */
    val clusteringEnabled = MutableStateFlow(prefs.getBoolean(KEY_CLUSTERING, false))

    fun setClustering(enabled: Boolean) {
        clusteringEnabled.value = enabled
        prefs.edit().putBoolean(KEY_CLUSTERING, enabled).apply()
    }

    private fun persistNavigation() {
        val id = navigationTargetId.value
        val tmp = temporaryDestination.value
        prefs.edit().apply {
            if (id != null) putLong(KEY_NAV_ID, id) else remove(KEY_NAV_ID)
            if (tmp != null) {
                putLong(KEY_TMP_LAT, tmp.latitude.toBits())
                putLong(KEY_TMP_LON, tmp.longitude.toBits())
                putString(KEY_TMP_NAME, tmp.name)
            } else {
                remove(KEY_TMP_LAT)
                remove(KEY_TMP_LON)
                remove(KEY_TMP_NAME)
            }
        }.apply()
    }

    fun navigateToPoint(id: Long) {
        temporaryDestination.value = null
        fittedTargetId = null
        navigationTargetId.value = id
        persistNavigation()
    }

    fun navigateToCoordinates(latitude: Double, longitude: Double, name: String = "Destino") {
        navigationTargetId.value = null
        fittedTargetId = null
        temporaryDestination.value = Point(id = 0L, name = name, latitude = latitude, longitude = longitude)
        persistNavigation()
    }

    /** Termina la navegacion y descarta cualquier destino (guardado o temporal). */
    fun stopNavigation() {
        navigationTargetId.value = null
        temporaryDestination.value = null
        fittedTargetId = null
        persistNavigation()
    }

    /** Destino para el que ya se encuadro la camara, para no reencuadrar al volver a la pestana. */
    @Volatile var fittedTargetId: Long? = null

    @Volatile var camera: CameraSnapshot? = null
    @Volatile var autoCenterPending: Boolean = true

    /**
     * Si el primer centrado automatico ya aplico un zoom razonable (con [camera] o con el primer GPS).
     * En memoria, como [camera]: sobrevive a recrear la pantalla pero no al proceso, igual que la camara
     * que describe, asi que arranca en true cuando ya hay una camara guardada con su propio zoom.
     */
    @Volatile var hasZoomedToLocation: Boolean = camera != null

    var lastLocation: LatLon?
        get() = if (prefs.contains(KEY_LAT) && prefs.contains(KEY_LON)) {
            LatLon(
                Double.fromBits(prefs.getLong(KEY_LAT, 0L)),
                Double.fromBits(prefs.getLong(KEY_LON, 0L))
            )
        } else null
        set(value) {
            if (value == null) return
            prefs.edit()
                .putLong(KEY_LAT, value.latitude.toBits())
                .putLong(KEY_LON, value.longitude.toBits())
                .apply()
        }

    private companion object {
        const val KEY_LAT = "last_lat"
        const val KEY_LON = "last_lon"
        const val KEY_NAV_ID = "nav_target_id"
        const val KEY_TMP_LAT = "nav_tmp_lat"
        const val KEY_TMP_LON = "nav_tmp_lon"
        const val KEY_TMP_NAME = "nav_tmp_name"
        const val KEY_CLUSTERING = "clustering_enabled"
    }
}
