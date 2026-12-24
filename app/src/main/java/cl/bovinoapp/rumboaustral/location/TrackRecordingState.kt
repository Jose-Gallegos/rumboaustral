package cl.bovinoapp.rumboaustral.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Progreso en vivo del recorrido que se está grabando (o null si no hay ninguno). Un singleton de proceso:
 * más simple que un bind al servicio para una app de un solo proceso, y es solo UI reactiva (no persiste nada).
 */
object TrackRecordingState {
    data class Snapshot(val trackId: Long, val name: String, val distanceMeters: Double, val startedAt: Long)

    /** Un fix del trazo en vivo. El timestamp permite al mapa detectar huecos de GPS (ver TRACK_GAP_THRESHOLD_MILLIS)
     * y no dibujarlos como una línea recta. */
    data class TrackFix(val latitude: Double, val longitude: Double, val timestampMillis: Long)

    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    val snapshot: StateFlow<Snapshot?> = _snapshot.asStateFlow()

    // Trazo del recorrido en curso. Se muta en sitio (sin copiar la lista entera en cada fix)
    // y se avisa con un contador de versión; el mapa pide solo los puntos nuevos con pathFrom().
    private val pathPoints = ArrayList<TrackFix>()
    private val _pathVersion = MutableStateFlow(0)
    val pathVersion: StateFlow<Int> = _pathVersion.asStateFlow()

    fun pathSize(): Int = synchronized(pathPoints) { pathPoints.size }

    /** Copia de los puntos del trazo desde [index] (inclusive) hasta el final. */
    fun pathFrom(index: Int): List<TrackFix> = synchronized(pathPoints) {
        if (index >= pathPoints.size) emptyList() else ArrayList(pathPoints.subList(index, pathPoints.size))
    }

    internal fun update(value: Snapshot?) {
        _snapshot.value = value
        if (value == null) {
            synchronized(pathPoints) { pathPoints.clear() }
            _pathVersion.value++
        }
    }

    internal fun appendToPath(latitude: Double, longitude: Double, timestampMillis: Long) {
        synchronized(pathPoints) { pathPoints.add(TrackFix(latitude, longitude, timestampMillis)) }
        _pathVersion.value++
    }
}
