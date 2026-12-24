package cl.bovinoapp.rumboaustral.geo

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.Polygon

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
private fun toLocalMetersPlane(vertices: List<Pair<Double, Double>>): List<Pair<Double, Double>> =
    toLocalMetersPlaneWithRef(vertices, vertices[0].first, vertices[0].second)

/**
 * Igual que [toLocalMetersPlane], pero con un origen ([refLat], [refLon]) elegido por quien llama
 * en vez de tomar siempre el primer vertice de [vertices]. Hace falta para la interseccion de
 * poligonos (ver [overlapAreaSqMeters]): el potrero y cada zona de exclusion deben proyectarse al
 * mismo plano para que las coordenadas resultantes sean comparables entre si.
 */
private fun toLocalMetersPlaneWithRef(
    vertices: List<Pair<Double, Double>>,
    refLat: Double,
    refLon: Double
): List<Pair<Double, Double>> {
    val cosRefLat = cos(Math.toRadians(refLat))
    return vertices.map { (lat, lon) ->
        val x = Math.toRadians(shortestLongitudeDeltaDegrees(refLon, lon)) * EARTH_RADIUS_METERS * cosRefLat
        val y = Math.toRadians(lat - refLat) * EARTH_RADIUS_METERS
        x to y
    }
}

/** Inversa de [toLocalMetersPlaneWithRef]: vuelve de un punto del plano local (metros) a (lat, lon). */
private fun localMetersToLatLon(x: Double, y: Double, refLat: Double, refLon: Double): Pair<Double, Double> {
    val lat = refLat + Math.toDegrees(y / EARTH_RADIUS_METERS)
    val lon = refLon + Math.toDegrees(x / (EARTH_RADIUS_METERS * cos(Math.toRadians(refLat))))
    return lat to lon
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

/**
 * Umbral de superficie (m²) por debajo del cual una interseccion potrero/exclusion se considera
 * una simple tangencia (bordes que solo se tocan) o imprecision de punto flotante en los bordes,
 * no un solapamiento real a descontar — ver §5 del diseno.
 */
const val MIN_OVERLAP_AREA_SQ_METERS = 1.0

private val JTS_GEOMETRY_FACTORY = GeometryFactory()

/**
 * Rectangulo envolvente de un anillo, usado como prefiltro barato antes de JTS (ver §9bis del
 * diseno). La longitud se guarda como diferencia angular (grados) respecto a un [refLon] comun a
 * ambos poligonos que se van a comparar, calculada con [shortestLongitudeDeltaDegrees]: así, un
 * poligono cerca del antimeridiano (±180°) no termina con un rectangulo que cruza todo el globo
 * (como pasaria con longitudes crudas sin envolver), y dos poligonos a cada lado del
 * antimeridiano pero geograficamente cerca entre si no se descartan por error como "lejos".
 *
 * Limitacion conocida, sin impacto practico en Magallanes: si una exclusion cae justo en las
 * antipodas de [refLon] (diferencia de longitud muy cercana a 180°), [shortestLongitudeDeltaDegrees]
 * puede devolver +180° o -180° segun el lado exacto por el que redondee cada vertice del anillo,
 * lo que ensancha artificialmente este rectangulo y podria dar un falso solapamiento en el
 * prefiltro. Esa misma discontinuidad de longitud la usa tambien [toLocalMetersPlaneWithRef] para
 * proyectar antes de invocar JTS, asi que no es solo un falso positivo del prefiltro: la
 * interseccion de JTS podria heredar el mismo error para ese caso extremo, en vez de corregirlo.
 * De nuevo, dos poligonos a literalmente medio mundo de distancia no son un escenario real para
 * los potreros de una estancia, asi que no se justifica una proyeccion mas robusta solo para esto.
 */
private data class LatLonBounds(val minLat: Double, val maxLat: Double, val minDeltaLon: Double, val maxDeltaLon: Double)

private fun boundsOf(ring: List<Pair<Double, Double>>, refLon: Double): LatLonBounds {
    var minLat = Double.POSITIVE_INFINITY
    var maxLat = Double.NEGATIVE_INFINITY
    var minDeltaLon = Double.POSITIVE_INFINITY
    var maxDeltaLon = Double.NEGATIVE_INFINITY
    for ((lat, lon) in ring) {
        val deltaLon = shortestLongitudeDeltaDegrees(refLon, lon)
        if (lat < minLat) minLat = lat
        if (lat > maxLat) maxLat = lat
        if (deltaLon < minDeltaLon) minDeltaLon = deltaLon
        if (deltaLon > maxDeltaLon) maxDeltaLon = deltaLon
    }
    return LatLonBounds(minLat, maxLat, minDeltaLon, maxDeltaLon)
}

private fun LatLonBounds.overlaps(other: LatLonBounds): Boolean =
    minLat <= other.maxLat && maxLat >= other.minLat && minDeltaLon <= other.maxDeltaLon && maxDeltaLon >= other.minDeltaLon

/**
 * Convierte un anillo abierto (lat, lon) a un `Polygon` de JTS, proyectado al plano local
 * centrado en ([refLat], [refLon]) — ver [toLocalMetersPlaneWithRef]. JTS exige el anillo
 * cerrado (primer vertice repetido al final), a diferencia de la convencion de persistencia del
 * §4 del diseno.
 */
private fun ringToJtsPolygon(ring: List<Pair<Double, Double>>, refLat: Double, refLon: Double): Polygon {
    val local = toLocalMetersPlaneWithRef(ring, refLat, refLon)
    val closed = local + local[0]
    val coords = closed.map { (x, y) -> Coordinate(x, y) }.toTypedArray()
    val shell = JTS_GEOMETRY_FACTORY.createLinearRing(coords)
    return JTS_GEOMETRY_FACTORY.createPolygon(shell)
}

/**
 * Superficie geodesica (m²) de un `Polygon` de JTS ya proyectado al plano local centrado en
 * ([refLat], [refLon]), restando sus anillos interiores (huecos) si los tiene. Reproyecta cada
 * anillo a (lat, lon) y mide con [polygonAreaSqMeters] (formula geodesica propia), nunca con el
 * area plana de JTS — ver §5 y §6 del diseno. Estos huecos son resultado intermedio de la
 * interseccion/union (viven solo en memoria durante el calculo): no implican que el modelo
 * persistente de `Area` soporte anillos interiores.
 */
private fun jtsPolygonAreaSqMeters(polygon: Polygon, refLat: Double, refLon: Double): Double {
    fun ringAreaSqMeters(coords: Array<Coordinate>): Double {
        // JTS cierra el anillo repitiendo el primer vertice al final; polygonAreaSqMeters espera
        // el anillo abierto (convencion del §4), asi que se descarta el ultimo antes de medir.
        val openRing = coords.dropLast(1).map { localMetersToLatLon(it.x, it.y, refLat, refLon) }
        if (openRing.size < 3) return 0.0
        return polygonAreaSqMeters(openRing)
    }
    var area = ringAreaSqMeters(polygon.exteriorRing.coordinates)
    for (i in 0 until polygon.numInteriorRing) {
        area -= ringAreaSqMeters(polygon.getInteriorRingN(i).coordinates)
    }
    return area
}

/** Igual que [jtsPolygonAreaSqMeters], pero para cualquier `Geometry` de JTS (un `Polygon` o, tras una union/interseccion, un `MultiPolygon`). */
private fun jtsGeometryAreaSqMeters(geometry: Geometry, refLat: Double, refLon: Double): Double {
    var area = 0.0
    for (i in 0 until geometry.numGeometries) {
        val part = geometry.getGeometryN(i)
        if (part is Polygon) {
            area += jtsPolygonAreaSqMeters(part, refLat, refLon)
        }
    }
    return area
}

/**
 * Superficie geodesica (m²) de solapamiento entre un potrero ([paddockRing]) y una o mas zonas de
 * exclusion ([exclusionRings], anillos abiertos como el del potrero), siempre >= 0 — ver §5 del
 * diseno. "Superficie util" se calcula en quien llama como `superficie total - este valor`.
 *
 * Proyecta ambos al mismo plano local (ver [toLocalMetersPlaneWithRef]) y usa JTS para la
 * interseccion/union topologica: necesaria porque los poligonos reales no son siempre convexos, y
 * porque la union de las exclusiones evita restar dos veces la zona donde dos exclusiones se
 * superponen entre si. El resultado se mide reproyectado a (lat, lon) con la formula geodesica
 * propia de este archivo, nunca con el area plana de JTS. Antes de invocar JTS, descarta con un
 * prefiltro de rectangulo envolvente las exclusiones que ni siquiera se acercan al potrero (ver
 * §9bis). Aplica [MIN_OVERLAP_AREA_SQ_METERS] como umbral final, para no restar por una simple
 * tangencia entre bordes o por imprecision de punto flotante.
 */
/**
 * Superficie con signo de un anillo abierto (lat, lon) en un plano local (formula del "shoelace"):
 * positiva si el anillo va antihorario, negativa si horario. Sirve solo para decidir el sentido de
 * recorrido al normalizar un poligono para comparacion (ver [normalizeRingForComparison]), no para
 * medir superficie real (para eso, [polygonAreaSqMeters]).
 */
private fun signedAreaLocal(local: List<Pair<Double, Double>>): Double {
    var sum = 0.0
    val n = local.size
    for (i in 0 until n) {
        val (x1, y1) = local[i]
        val (x2, y2) = local[(i + 1) % n]
        sum += x1 * y2 - x2 * y1
    }
    return sum / 2.0
}

/**
 * Normaliza un anillo abierto (lat, lon) para comparar dos poligonos que podrian describir la
 * misma forma con distinta convencion — ver §7 del diseno ("comparar geometria requiere
 * normalizar antes de comparar"): quita el vertice de cierre si viene repetido al final, fija el
 * sentido de recorrido (siempre antihorario, usando [signedAreaLocal] sobre un plano local) y rota
 * la lista para que empiece en el vertice canonico (el de menor (latitud, longitud)). El resultado
 * no es el anillo "real" para persistir ni medir, solo una forma canonica para [ringsEquivalent].
 */
fun normalizeRingForComparison(ring: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
    if (ring.size < 3) return ring
    // Vertice de cierre repetido al final (como lo exige KML): se descarta para volver al anillo
    // abierto que usa esta app.
    val open = if (ring.size > 3 && ring.first() == ring.last()) ring.dropLast(1) else ring
    if (open.size < 3) return open
    val local = toLocalMetersPlane(open)
    val clockwise = signedAreaLocal(local) < 0.0
    val oriented = if (clockwise) open.reversed() else open
    var startIndex = 0
    for (i in 1 until oriented.size) {
        val (lat, lon) = oriented[i]
        val (bestLat, bestLon) = oriented[startIndex]
        if (lat < bestLat || (lat == bestLat && lon < bestLon)) startIndex = i
    }
    return oriented.subList(startIndex, oriented.size) + oriented.subList(0, startIndex)
}

/**
 * True si [a] y [b] son el mismo poligono dentro de [toleranceMeters] por vertice, sin importar el
 * sentido de recorrido ni el vertice por el que empiecen (ver [normalizeRingForComparison]). Dos
 * anillos con distinta cantidad de vertices nunca son el mismo poligono para esta comparacion
 * (no intenta "simplificar" uno para que calce con el otro).
 */
fun ringsEquivalent(a: List<Pair<Double, Double>>, b: List<Pair<Double, Double>>, toleranceMeters: Double = 1.0): Boolean {
    val na = normalizeRingForComparison(a)
    val nb = normalizeRingForComparison(b)
    if (na.size != nb.size) return false
    return na.indices.all { i ->
        distanceMeters(na[i].first, na[i].second, nb[i].first, nb[i].second) <= toleranceMeters
    }
}

fun overlapAreaSqMeters(
    paddockRing: List<Pair<Double, Double>>,
    exclusionRings: List<List<Pair<Double, Double>>>
): Double {
    if (exclusionRings.isEmpty() || paddockRing.size < 3) return 0.0
    val refLat = paddockRing[0].first
    val refLon = paddockRing[0].second
    val paddockBounds = boundsOf(paddockRing, refLon)
    val candidateRings = exclusionRings.filter { it.size >= 3 && boundsOf(it, refLon).overlaps(paddockBounds) }
    if (candidateRings.isEmpty()) return 0.0

    val paddockPolygon = ringToJtsPolygon(paddockRing, refLat, refLon)
    val exclusionPolygons = candidateRings.map { ringToJtsPolygon(it, refLat, refLon) }
    var exclusionsUnion: Geometry = exclusionPolygons[0]
    for (i in 1 until exclusionPolygons.size) {
        exclusionsUnion = exclusionsUnion.union(exclusionPolygons[i])
    }
    val intersection = paddockPolygon.intersection(exclusionsUnion)
    if (intersection.isEmpty) return 0.0

    val overlap = jtsGeometryAreaSqMeters(intersection, refLat, refLon)
    return if (overlap > MIN_OVERLAP_AREA_SQ_METERS) overlap else 0.0
}
