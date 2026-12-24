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

/**
 * Un `Area` se persiste como anillo abierto (vertice inicial sin repetir al final, ver
 * docs/areas-georreferenciadas-diseno.md §4): todas las funciones de este bloque reciben ese
 * mismo anillo abierto y aplican el cierre de forma implicita (el ultimo vertice se conecta con
 * el primero), nunca esperan el vertice de cierre duplicado.
 */

/**
 * Perimetro geodesico de un poligono dado como anillo abierto (lat, lon), en metros. Suma
 * [distanceMeters] entre vertices consecutivos, cerrando el anillo del ultimo vertice al primero.
 */
fun polygonPerimeterMeters(vertices: List<Pair<Double, Double>>): Double {
    require(vertices.size >= 3) { "Un poligono necesita al menos 3 vertices" }
    var total = 0.0
    for (i in vertices.indices) {
        val (lat1, lon1) = vertices[i]
        val (lat2, lon2) = vertices[(i + 1) % vertices.size]
        total += distanceMeters(lat1, lon1, lat2, lon2)
    }
    return total
}

/**
 * Diferencia de longitud (en grados, de [fromDeg] a [toDeg]) tomando el camino mas corto: evita
 * que un poligono que cruza el antimeridiano (±180°) calcule una superficie disparatada por restar
 * longitudes "crudas" (ej. 179° a -179° serian 358° de diferencia en vez de 2°). No es un caso
 * esperado en Magallanes, pero la formula debe ser correcta igual si algun dia se usa mas al norte.
 */
private fun shortestLongitudeDeltaDegrees(fromDeg: Double, toDeg: Double): Double {
    var diff = toDeg - fromDeg
    if (diff > 180.0) diff -= 360.0
    if (diff < -180.0) diff += 360.0
    return diff
}

/**
 * Superficie geodesica de un poligono dado como anillo abierto (lat, lon), en metros cuadrados.
 * Usa el algoritmo de exceso esferico de Chamberlain-Duquette (JPL), consistente con el modelo
 * esferico ya usado en [distanceMeters]/[destinationPoint] (ver §6 del diseno: se descarto mezclar
 * exceso esferico con el elipsoide WGS84). El resultado es siempre positivo, sin importar el
 * sentido de recorrido del anillo (horario/antihorario).
 */
fun polygonAreaSqMeters(vertices: List<Pair<Double, Double>>): Double {
    require(vertices.size >= 3) { "Un poligono necesita al menos 3 vertices" }
    val n = vertices.size
    var area = 0.0
    for (i in 0 until n) {
        val (_, lon1) = vertices[(i - 1 + n) % n]
        val (lat2, _) = vertices[i]
        val (_, lon3) = vertices[(i + 1) % n]
        area += Math.toRadians(shortestLongitudeDeltaDegrees(lon1, lon3)) * sin(Math.toRadians(lat2))
    }
    return kotlin.math.abs(area * EARTH_RADIUS_METERS * EARTH_RADIUS_METERS / 2.0)
}

/** Superficie geodesica de un poligono (anillo abierto) en hectareas. */
fun polygonAreaHectares(vertices: List<Pair<Double, Double>>): Double = polygonAreaSqMeters(vertices) / 10_000.0

/**
 * Proyecta los vertices (lat, lon) a un plano local en metros, centrado en el primer vertice y
 * corrigiendo la longitud por `cos(latitud)`: valido solo para la escala de un potrero (hasta
 * unos pocos km), nunca para distancias geodesicas largas. Normaliza la diferencia de longitud
 * con [shortestLongitudeDeltaDegrees] para no romperse si el poligono cruza el antimeridiano.
 * Pensado solo para comprobaciones topologicas (vertices duplicados, colinealidad,
 * autointerseccion), no para medir superficie ni distancia.
 */
private fun toLocalMetersPlane(vertices: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
    val refLat = vertices[0].first
    val refLon = vertices[0].second
    val cosRefLat = cos(Math.toRadians(refLat))
    return vertices.map { (lat, lon) ->
        val x = Math.toRadians(shortestLongitudeDeltaDegrees(refLon, lon)) * EARTH_RADIUS_METERS * cosRefLat
        val y = Math.toRadians(lat - refLat) * EARTH_RADIUS_METERS
        x to y
    }
}

/**
 * True si dos vertices del anillo (incluido el par formado por el ultimo y el primero, vecinos por
 * el cierre implicito) estan a menos de [toleranceMeters] entre si. Parte de la validacion de
 * degenerados que exige el §4 del diseno ("vertices repetidos ... se rechaza, no se guarda").
 */
fun polygonHasDuplicateVertices(vertices: List<Pair<Double, Double>>, toleranceMeters: Double = 0.01): Boolean {
    if (vertices.size < 2) return false
    return hasDuplicateVerticesLocal(toLocalMetersPlane(vertices), toleranceMeters)
}

/** Igual que [polygonHasDuplicateVertices], pero sobre coordenadas ya proyectadas a plano local (ver [isValidPolygon]: evita reproyectar lo mismo para cada comprobacion). */
private fun hasDuplicateVerticesLocal(local: List<Pair<Double, Double>>, toleranceMeters: Double): Boolean {
    val n = local.size
    for (i in 0 until n) {
        for (j in i + 1 until n) {
            val dx = local[i].first - local[j].first
            val dy = local[i].second - local[j].second
            if (sqrt(dx * dx + dy * dy) <= toleranceMeters) return true
        }
    }
    return false
}

/**
 * True si todos los vertices caen sobre (o casi sobre) una misma linea recta, en un plano local
 * corregido por latitud (ver [toLocalMetersPlane]) — nunca a partir de si la superficie geodesica
 * calculada da ~0: a latitudes altas, tres puntos "colineales" en grados lat/lon no son
 * exactamente colineales sobre la esfera, y [polygonAreaSqMeters] puede devolver una superficie
 * artificial pequena pero no nula para ese caso (por eso esta comprobacion es independiente de
 * esa funcion). Parte de la validacion de degenerados del §4 del diseno.
 */
fun polygonVerticesAreCollinear(vertices: List<Pair<Double, Double>>, toleranceMeters: Double = 0.01): Boolean {
    if (vertices.size < 3) return true
    return verticesAreCollinearLocal(toLocalMetersPlane(vertices), toleranceMeters)
}

/** Igual que [polygonVerticesAreCollinear], pero sobre coordenadas ya proyectadas a plano local (ver [isValidPolygon]). */
private fun verticesAreCollinearLocal(local: List<Pair<Double, Double>>, toleranceMeters: Double): Boolean {
    // Usa el par de vertices mas separado entre si como referencia de la recta: con puntos
    // cercanos entre si como base, un pequeno error numerico se amplifica y da falsos negativos.
    var maxDistSq = -1.0
    var a = local[0]
    var b = local[1]
    for (i in local.indices) {
        for (j in i + 1 until local.size) {
            val dx = local[j].first - local[i].first
            val dy = local[j].second - local[i].second
            val distSq = dx * dx + dy * dy
            if (distSq > maxDistSq) {
                maxDistSq = distSq
                a = local[i]
                b = local[j]
            }
        }
    }
    if (maxDistSq <= toleranceMeters * toleranceMeters) return true
    val dx = b.first - a.first
    val dy = b.second - a.second
    val lineLength = sqrt(maxDistSq)
    return local.all { p ->
        val cross = (p.first - a.first) * dy - (p.second - a.second) * dx
        kotlin.math.abs(cross) / lineLength <= toleranceMeters
    }
}

/**
 * True si el anillo es una geometria aceptable para persistir o reemplazar un `Area` (§4 del
 * diseno): al menos 3 vertices con coordenadas validas, distintos entre si, no colineales, sin
 * lados que se crucen entre si (ver [polygonHasSelfIntersection] — un poligono en forma de moño
 * tiene vertices distintos y no colineales, pero su geometria sigue siendo invalida) y con
 * superficie estrictamente positiva. Punto unico donde se decide esto, para no repetir ni olvidar
 * alguna de las comprobaciones en cada lugar que vaya a guardar un `Area`.
 */
fun isValidPolygon(vertices: List<Pair<Double, Double>>): Boolean {
    if (vertices.size < 3) return false
    if (vertices.any { (lat, lon) -> !isValidLatitude(lat) || !isValidLongitude(lon) }) return false
    // Proyecta una sola vez y reutiliza el resultado en las tres comprobaciones topologicas, en vez
    // de dejar que cada una (si se llamara por separado, como antes) vuelva a proyectar lo mismo.
    val local = toLocalMetersPlane(vertices)
    if (hasDuplicateVerticesLocal(local, toleranceMeters = 0.01)) return false
    if (verticesAreCollinearLocal(local, toleranceMeters = 0.01)) return false
    if (hasSelfIntersectionLocal(local)) return false
    return polygonAreaSqMeters(vertices) > 0.0
}

/**
 * True si dos segmentos (p1-p2 y p3-p4) se cruzan, incluyendo el caso de solapamiento colineal.
 * Recibe coordenadas ya en un plano local (ver [toLocalMetersPlane]), no (lat, lon) crudos: asi
 * no se rompe cerca del antimeridiano ni se distorsiona por la escala de longitud en latitudes
 * altas.
 */
private fun segmentsIntersect(
    p1: Pair<Double, Double>,
    p2: Pair<Double, Double>,
    p3: Pair<Double, Double>,
    p4: Pair<Double, Double>
): Boolean {
    fun orientation(a: Pair<Double, Double>, b: Pair<Double, Double>, c: Pair<Double, Double>): Int {
        val value = (b.second - a.second) * (c.first - b.first) - (b.first - a.first) * (c.second - b.second)
        return when {
            value > 0 -> 1
            value < 0 -> -1
            else -> 0
        }
    }

    fun onSegment(a: Pair<Double, Double>, b: Pair<Double, Double>, c: Pair<Double, Double>): Boolean =
        b.first in minOf(a.first, c.first)..maxOf(a.first, c.first) &&
            b.second in minOf(a.second, c.second)..maxOf(a.second, c.second)

    val o1 = orientation(p1, p2, p3)
    val o2 = orientation(p1, p2, p4)
    val o3 = orientation(p3, p4, p1)
    val o4 = orientation(p3, p4, p2)

    if (o1 != o2 && o3 != o4) return true

    if (o1 == 0 && onSegment(p1, p3, p2)) return true
    if (o2 == 0 && onSegment(p1, p4, p2)) return true
    if (o3 == 0 && onSegment(p3, p1, p4)) return true
    if (o4 == 0 && onSegment(p3, p2, p4)) return true

    return false
}

/**
 * True si el anillo (cerrado implicitamente del ultimo vertice al primero) tiene algun par de
 * lados no adyacentes que se cruzan. Un poligono asi no tiene una superficie bien definida y debe
 * rechazarse al crear/editar un `Area` (ver §6 del diseno).
 */
fun polygonHasSelfIntersection(vertices: List<Pair<Double, Double>>): Boolean {
    if (vertices.size < 4) return false
    return hasSelfIntersectionLocal(toLocalMetersPlane(vertices))
}

/** Igual que [polygonHasSelfIntersection], pero sobre coordenadas ya proyectadas a plano local (ver [isValidPolygon]). */
private fun hasSelfIntersectionLocal(local: List<Pair<Double, Double>>): Boolean {
    val n = local.size
    for (i in 0 until n) {
        val a1 = local[i]
        val a2 = local[(i + 1) % n]
        for (j in i + 1 until n) {
            if (j == i || (j + 1) % n == i || (i + 1) % n == j) continue
            val b1 = local[j]
            val b2 = local[(j + 1) % n]
            if (segmentsIntersect(a1, a2, b1, b2)) return true
        }
    }
    return false
}
