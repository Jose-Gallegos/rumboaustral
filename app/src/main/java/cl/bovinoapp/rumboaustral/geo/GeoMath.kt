package cl.bovinoapp.rumboaustral.geo

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_METERS = 6_371_000.0

/**
 * Umbral de tiempo entre dos fixes de GPS consecutivos de un recorrido a partir del cual se asume un corte real
 * (pantalla apagada y el sistema dejó de entregar ubicación, GPS perdido, etc.), bastante por encima del intervalo
 * normal de grabación (2s): la distancia entre ambos fixes no refleja lo recorrido y no debe sumarse al total ni
 * dibujarse como una línea recta.
 */
const val TRACK_GAP_THRESHOLD_MILLIS = 30_000L

/**
 * True si el tiempo entre dos fixes consecutivos de un recorrido (de [fromMillis] a [toMillis]) supera
 * [TRACK_GAP_THRESHOLD_MILLIS]: ese paso es un corte, no un tramo recorrido, y quien dibuje o sume el
 * recorrido debe tratarlo aparte. Punto único donde se decide esto, para que las distintas partes de la app
 * (grabación en vivo, cierre de un recorrido, dibujo en el mapa) no diverjan.
 */
fun isTrackGap(fromMillis: Long, toMillis: Long): Boolean = toMillis - fromMillis > TRACK_GAP_THRESHOLD_MILLIS

/** Distancia en linea recta (formula de Haversine), en metros. */
fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val deltaPhi = Math.toRadians(lat2 - lat1)
    val deltaLambda = Math.toRadians(lon2 - lon1)
    val a = sin(deltaPhi / 2) * sin(deltaPhi / 2) +
        cos(phi1) * cos(phi2) * sin(deltaLambda / 2) * sin(deltaLambda / 2)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return EARTH_RADIUS_METERS * c
}

/** Rumbo inicial (0-360 grados, 0 = norte verdadero) desde el punto 1 hacia el punto 2. */
fun initialBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val deltaLambda = Math.toRadians(lon2 - lon1)
    val y = sin(deltaLambda) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(deltaLambda)
    val theta = atan2(y, x)
    return (Math.toDegrees(theta) + 360.0) % 360.0
}

/** Punto al que se llega avanzando [distanceMeters] desde (lat, lon) con rumbo [bearingDegrees]. Devuelve (lat, lon). */
fun destinationPoint(lat: Double, lon: Double, bearingDegrees: Double, distanceMeters: Double): Pair<Double, Double> {
    val delta = distanceMeters / EARTH_RADIUS_METERS
    val theta = Math.toRadians(bearingDegrees)
    val phi1 = Math.toRadians(lat)
    val lambda1 = Math.toRadians(lon)
    val phi2 = kotlin.math.asin(sin(phi1) * cos(delta) + cos(phi1) * sin(delta) * cos(theta))
    val lambda2 = lambda1 + atan2(sin(theta) * sin(delta) * cos(phi1), cos(delta) - sin(phi1) * sin(phi2))
    return Math.toDegrees(phi2) to Math.toDegrees(lambda2)
}

/** Normaliza un angulo a el rango [0, 360). */
fun normalizeDegrees(degrees: Double): Double = ((degrees % 360.0) + 360.0) % 360.0

/** Diferencia angular con signo mas corta entre dos rumbos, en el rango (-180, 180]. */
fun angularDifferenceDegrees(from: Double, to: Double): Double {
    var diff = normalizeDegrees(to) - normalizeDegrees(from)
    if (diff > 180.0) diff -= 360.0
    if (diff <= -180.0) diff += 360.0
    return diff
}

fun formatDistance(meters: Double): String = if (meters >= 1000.0) {
    "%.2f km".format(meters / 1000.0)
} else {
    "%.0f m".format(meters)
}

fun formatBearing(degrees: Double): String = "%.0f°".format(normalizeDegrees(degrees))

private val CARDINALS = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")

/** Rumbo con su punto cardinal de 8 vientos, p. ej. "135° SE". */
fun formatBearingWithCardinal(degrees: Double): String {
    val normalized = normalizeDegrees(degrees)
    val cardinal = CARDINALS[((normalized + 22.5) / 45.0).toInt() % 8]
    return "${formatBearing(normalized)} $cardinal"
}

fun isValidLatitude(latitude: Double): Boolean = latitude.isFinite() && latitude in -90.0..90.0

fun isValidLongitude(longitude: Double): Boolean = longitude.isFinite() && longitude in -180.0..180.0
