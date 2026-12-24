package cl.bovinoapp.rumboaustral.gpx

import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.geo.isValidLatitude
import cl.bovinoapp.rumboaustral.geo.isValidLongitude
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.text.Normalizer

/**
 * Un polígono leído de un `Placemark` (directo o desenvuelto de un `MultiGeometry`, ver §7 del
 * diseño). [ring] es el anillo abierto (sin repetir el primer vértice) en (lat, lon); es null si
 * [problem] explica por qué no se puede importar (p. ej. trae un hueco interior).
 * [explicitKind] viene de `<ExtendedData><Data name="rumboaustral_kind">` (ciclo exportar→
 * reimportar); si no está o trae un valor desconocido queda null y [suggestsExclusionByName] es
 * la única pista (nunca se asume un valor por defecto en silencio: la UI debe preguntar).
 */
data class RawAreaEntry(
    val label: String,
    val collectionName: String?,
    val name: String,
    val ring: List<Pair<Double, Double>>?,
    val explicitKind: AreaKind?,
    val suggestsExclusionByName: Boolean,
    /** De `<description>` (ciclo exportar→reimportar, ver [AreaKmlExport]); vacío si no trae ninguna. */
    val description: String = "",
    /**
     * De `<Folder><ExtendedData><Data name="rumboaustral_zone_id">` (ver [AreaKmlExport]): un
     * identificador que solo distingue, DENTRO de este mismo archivo, dos `Folder` con igual
     * [collectionName] pero que en el origen eran colecciones distintas — nunca se usa para
     * buscar una Zona existente por id (el id es del dispositivo/base de datos de origen, no
     * tiene por qué significar nada en destino). Null si el archivo no lo trae (KML de otro
     * origen, o un único `Folder` con ese nombre).
     */
    val exportedZoneId: Long? = null,
    val problem: String? = null
)

/**
 * Un `LineString` suelto de un `Placemark` (ver §7: se pregunta al usuario qué hacer con ellos).
 * [points] es vacío cuando [problem] explica por qué no se puede importar (coordenadas ilegibles
 * o fuera de rango): nunca se recorta la línea en silencio a solo los puntos que sí se pudieron
 * leer, porque eso cambiaría su geometría sin avisar.
 */
data class RawLineEntry(val collectionName: String?, val name: String, val points: List<Pair<Double, Double>>, val problem: String? = null)

data class ParsedAreaFile(
    val areas: List<RawAreaEntry>,
    val lines: List<RawLineEntry>,
    /** `Placemark` que solo tenían un `Point` (u otra geometría no soportada aquí): no se descartan en silencio. */
    val skippedPlacemarks: Int,
    val truncated: Boolean
)

/** Nombre del dato propio que guarda [AreaKind] al exportar (ver GpxIo/§7 del diseño). */
const val RUMBOAUSTRAL_KIND_DATA_NAME = "rumboaustral_kind"

/** Nombre del dato propio que distingue, dentro de un mismo archivo, dos `Folder` homónimos (ver [RawAreaEntry.exportedZoneId]). */
const val RUMBOAUSTRAL_ZONE_ID_DATA_NAME = "rumboaustral_zone_id"

/**
 * Lee polígonos y líneas (potreros, zonas de exclusión, líneas sueltas) desde KML o KMZ — hermano
 * de [PointFileParser], reutilizando su detección de ZIP/KML ([KmlArchive]). GPX no tiene
 * polígonos estándar, así que solo se admite KML/KMZ (ver §7 del diseño).
 */
object AreaFileParser {
    const val MAX_ENTRIES = 5_000

    fun parse(input: InputStream): ParsedAreaFile {
        val xml = KmlArchive.readAsKmlOrRaw(input)
        return KmlArchive.wrapXmlErrors { parseXml(xml) }
    }

    /**
     * A diferencia de [PointFileParser] (que usa `android.util.Xml`, solo disponible en el
     * dispositivo), esta fábrica es JVM pura: permite probar este parser en un test unitario
     * normal (ver `AreaFileParserTest`), sin Robolectric.
     */
    private fun newPullParser(): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        return factory.newPullParser()
    }

    private fun parseXml(bytes: ByteArray): ParsedAreaFile {
        val p = newPullParser()
        p.setInput(ByteArrayInputStream(bytes), null)
        while (p.eventType != XmlPullParser.START_TAG) {
            if (p.next() == XmlPullParser.END_DOCUMENT) throw ImportFormatException("El archivo está vacío")
        }
        if (p.local() != "kml") {
            throw ImportFormatException("Formato no soportado para áreas: se esperaba KML o KMZ")
        }
        return parseKml(p)
    }

    private fun XmlPullParser.local() = name.substringAfter(':')

    private fun readText(p: XmlPullParser): String {
        val depth = p.depth
        val sb = StringBuilder()
        while (true) {
            when (p.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(p.text)
                XmlPullParser.END_TAG -> if (p.depth == depth) return sb.toString().trim()
                XmlPullParser.END_DOCUMENT -> return sb.toString().trim()
            }
        }
    }

    /** Pila (depth -> nombre) de las carpetas `Folder` abiertas; la de más arriba es la colección del Placemark actual. */
    private class FolderFrame(val depth: Int, var name: String = "", var exportedZoneId: Long? = null)

    private fun parseKml(p: XmlPullParser): ParsedAreaFile {
        val areas = mutableListOf<RawAreaEntry>()
        val lines = mutableListOf<RawLineEntry>()
        var skipped = 0
        var truncated = false
        val folderStack = mutableListOf<FolderFrame>()
        var index = 0

        fun total() = areas.size + lines.size

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.local()) {
                    "Folder" -> folderStack += FolderFrame(p.depth)
                    "name" -> {
                        val top = folderStack.lastOrNull()
                        if (top != null && p.depth == top.depth + 1) top.name = readText(p)
                    }
                    // Un `Data` visto acá (no dentro de `parsePlacemark`, que consume todo su propio
                    // subárbol) solo puede pertenecer al `ExtendedData` del `Folder`/`Document`
                    // actual, nunca a un Placemark.
                    "Data" -> {
                        val top = folderStack.lastOrNull()
                        if (top != null && p.getAttributeValue(null, "name") == RUMBOAUSTRAL_ZONE_ID_DATA_NAME) {
                            val depth = p.depth
                            var value: String? = null
                            while (true) {
                                val innerEv = p.next()
                                if (innerEv == XmlPullParser.END_DOCUMENT || (innerEv == XmlPullParser.END_TAG && p.depth == depth)) break
                                if (innerEv == XmlPullParser.START_TAG && p.local() == "value") value = readText(p)
                            }
                            top.exportedZoneId = value?.trim()?.toLongOrNull()
                        }
                    }
                    "Placemark" -> {
                        index++
                        val top = folderStack.lastOrNull()
                        val collection = top?.name?.trim()?.takeIf { it.isNotEmpty() }
                        val exportedZoneId = top?.exportedZoneId
                        // Siempre se parsea (para que el cursor del XML avance más allá del Placemark),
                        // aunque ya no quede cupo: así un archivo con exactamente MAX_ENTRIES geometrías
                        // y nada más después no queda marcado como truncado por error (solo se marca si
                        // de verdad había algo más que no entró).
                        val result = parsePlacemark(p, index, collection, exportedZoneId)
                        var remaining = MAX_ENTRIES - total()
                        val takenAreas = result.areas.take(remaining)
                        remaining -= takenAreas.size
                        val takenLines = result.lines.take(remaining)
                        if (takenAreas.size < result.areas.size || takenLines.size < result.lines.size) truncated = true
                        areas += takenAreas
                        lines += takenLines
                        if (result.areas.isEmpty() && result.lines.isEmpty()) skipped++
                    }
                }
                XmlPullParser.END_TAG -> {
                    val top = folderStack.lastOrNull()
                    if (top != null && p.local() == "Folder" && p.depth == top.depth) folderStack.removeAt(folderStack.lastIndex)
                }
            }
        }
        return ParsedAreaFile(areas, lines, skipped, truncated)
    }

    private class PlacemarkResult(val areas: List<RawAreaEntry>, val lines: List<RawLineEntry>)

    /**
     * Consume el subárbol completo de un `Placemark` (deja al parser en su END_TAG) y devuelve los
     * polígonos (uno por parte, si viene envuelto en `MultiGeometry`) y líneas que contenga. Un
     * `Placemark` con solo un `Point` u otra geometría no soportada devuelve listas vacías: quien
     * llama lo cuenta como omitido, nunca lo descarta en silencio.
     */
    private fun parsePlacemark(p: XmlPullParser, placemarkIndex: Int, collection: String?, exportedZoneId: Long?): PlacemarkResult {
        val placemarkDepth = p.depth
        var name = ""
        var description = ""
        var explicitKind: AreaKind? = null
        var hadKindData = false

        data class PolygonBuild(var ring: MutableList<String>? = null, var hasInner: Boolean = false)
        val polygons = mutableListOf<PolygonBuild>()
        val lineCoordTexts = mutableListOf<String>()

        var currentPolygon: PolygonBuild? = null
        var polygonDepth = -1
        var insideOuterBoundary = false
        var insideInnerBoundary = false
        var lineDepth = -1

        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT || (ev == XmlPullParser.END_TAG && p.depth == placemarkDepth)) break
            when (ev) {
                XmlPullParser.START_TAG -> when (p.local()) {
                    "name" -> if (p.depth == placemarkDepth + 1) name = readText(p)
                    "description" -> if (p.depth == placemarkDepth + 1) description = readText(p)
                    "Polygon" -> {
                        currentPolygon = PolygonBuild()
                        polygonDepth = p.depth
                        polygons += currentPolygon
                    }
                    "outerBoundaryIs" -> insideOuterBoundary = true
                    "innerBoundaryIs" -> {
                        insideInnerBoundary = true
                        currentPolygon?.hasInner = true
                    }
                    "LineString" -> lineDepth = p.depth
                    "coordinates" -> {
                        val text = readText(p)
                        when {
                            lineDepth != -1 && p.depth == lineDepth + 1 -> lineCoordTexts += text
                            insideOuterBoundary && !insideInnerBoundary && currentPolygon != null -> {
                                val ring = currentPolygon.ring ?: mutableListOf<String>().also { currentPolygon.ring = it }
                                ring += text
                            }
                        }
                    }
                    "Data" -> if (p.getAttributeValue(null, "name") == RUMBOAUSTRAL_KIND_DATA_NAME) {
                        hadKindData = true
                        val depth = p.depth
                        var value: String? = null
                        while (true) {
                            val innerEv = p.next()
                            if (innerEv == XmlPullParser.END_DOCUMENT || (innerEv == XmlPullParser.END_TAG && p.depth == depth)) break
                            if (innerEv == XmlPullParser.START_TAG && p.local() == "value") value = readText(p)
                        }
                        explicitKind = AreaKind.entries.firstOrNull { it.name == value?.trim() }
                    }
                }
                XmlPullParser.END_TAG -> when (p.local()) {
                    "outerBoundaryIs" -> insideOuterBoundary = false
                    "innerBoundaryIs" -> insideInnerBoundary = false
                    "Polygon" -> if (p.depth == polygonDepth) {
                        currentPolygon = null
                        polygonDepth = -1
                    }
                    "LineString" -> if (p.depth == lineDepth) lineDepth = -1
                }
            }
        }
        // `hadKindData` con un valor que no es PADDOCK/EXCLUSION se trata como si no estuviera (§7):
        // explicitKind ya queda null en ese caso, sin distinguirlo de "no traía el dato".
        val suggestsExclusion = suggestsExclusionByName(name)

        val areaEntries = if (polygons.isEmpty()) emptyList() else polygons.mapIndexed { i, build ->
            val entryName = if (polygons.size > 1) "$name (${i + 1})".trim() else name
            val label = "Polígono #$placemarkIndex" + if (polygons.size > 1) ".${i + 1}" else ""
            when {
                build.hasInner -> RawAreaEntry(
                    label, collection, entryName, null, explicitKind, suggestsExclusion, description, exportedZoneId,
                    problem = "Tiene un hueco interior, no soportado todavía"
                )
                build.ring == null -> RawAreaEntry(label, collection, entryName, null, explicitKind, suggestsExclusion, description, exportedZoneId, problem = "Sin coordenadas")
                else -> {
                    val ring = parseRing(build.ring!!)
                    if (ring == null) RawAreaEntry(label, collection, entryName, null, explicitKind, suggestsExclusion, description, exportedZoneId, problem = "Coordenadas ilegibles")
                    else RawAreaEntry(label, collection, entryName, ring, explicitKind, suggestsExclusion, description, exportedZoneId)
                }
            }
        }

        val lineEntries = lineCoordTexts.mapIndexed { i, text ->
            val entryName = if (lineCoordTexts.size > 1) "$name (${i + 1})".trim() else name
            val points = parseCoordinateList(text)
            when {
                points == null -> RawLineEntry(collection, entryName, emptyList(), problem = "Coordenadas ilegibles o fuera de rango")
                points.size < 2 -> RawLineEntry(collection, entryName, emptyList(), problem = "Menos de 2 puntos válidos")
                else -> RawLineEntry(collection, entryName, points)
            }
        }

        return PlacemarkResult(areaEntries, lineEntries)
    }

    /**
     * `lon,lat[,alt] lon,lat[,alt] ...` -> lista de (lat, lon). Devuelve null si alguna coordenada
     * no se pudo leer o cae fuera de rango (lat/lon válidas): nunca descarta en silencio solo la
     * coordenada mala, porque eso alteraría la geometría original sin avisar (a diferencia de
     * `PointFileParser`, que sí puede permitirse ignorar un waypoint individual suelto).
     */
    private fun parseCoordinateList(text: String): List<Pair<Double, Double>>? {
        val out = ArrayList<Pair<Double, Double>>()
        for (tuple in text.trim().split(Regex("\\s+"))) {
            if (tuple.isBlank()) continue
            val parts = tuple.split(',')
            val lon = parts.getOrNull(0)?.trim()?.toDoubleOrNull()
            val lat = parts.getOrNull(1)?.trim()?.toDoubleOrNull()
            if (lat == null || lon == null || !isValidLatitude(lat) || !isValidLongitude(lon)) return null
            out += lat to lon
        }
        return out
    }

    /**
     * Une el (normalmente único) bloque de `coordinates` de un `outerBoundaryIs` y lo convierte al
     * anillo abierto que usa esta app: si KML trae el vértice de cierre repetido al final, se
     * descarta aquí (convención del §4 del diseño). Devuelve null si no hay suficientes vértices
     * válidos, o si alguna coordenada es ilegible o está fuera de rango (ver [parseCoordinateList]).
     */
    private fun parseRing(coordTexts: List<String>): List<Pair<Double, Double>>? {
        val raw = parseCoordinateList(coordTexts.joinToString(" ")) ?: return null
        if (raw.size < 3) return null
        val open = if (raw.size > 3 && raw.first() == raw.last()) raw.dropLast(1) else raw
        return if (open.size < 3) null else open
    }

    /** "Campo Minado 1", "Zona de exclusión" -> true; sin tildes ni mayúsculas, palabra completa o pegada a un número. */
    private fun suggestsExclusionByName(name: String): Boolean {
        val normalized = Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
        return listOf("minado", "exclu", "veda").any { normalized.contains(it) }
    }
}
