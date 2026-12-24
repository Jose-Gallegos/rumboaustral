package cl.bovinoapp.rumboaustral.gpx

import cl.bovinoapp.rumboaustral.data.Area
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exportación de áreas a KML/KMZ (§7/§8 del diseño): nuevo KML/KMZ, ya que GPX no tiene polígonos
 * estándar. El XML se arma a mano (en vez de con `XmlSerializer`, como [GpxIo]): la estructura es
 * simple y fija, y así el exportador queda puro JVM, probable en un test unitario normal sin
 * `android.util.Xml` ni Robolectric (igual que [AreaFileParser] usa su propia fábrica de
 * `XmlPullParser` por el mismo motivo).
 *
 * Sigue las mismas convenciones que [AreaFileParser] espera al reimportar:
 * - Un `Folder` por colección, para que la reimportación reconozca la misma colección por
 *   nombre; las áreas sin colección van directo en el `Document`. Se agrupa por
 *   `area.zoneLabelId`, no por [ExportEntry.collectionName]: puede haber dos Zonas distintas
 *   con el mismo nombre (§7 del diseño permite explícitamente esa ambigüedad al importar), y
 *   agrupar solo por nombre las fundiría en un único `Folder`, perdiendo esa distinción. Agrupar
 *   por id produce un `Folder` por cada colección real, aunque dos compartan el nombre en su
 *   `<name>`. Además cada `Folder` lleva su `zoneLabelId` de origen en un `ExtendedData` propio
 *   (`rumboaustral_zone_id`): `AreaFileParser` lo usa solo para distinguir, dentro del mismo
 *   archivo, dos `Folder` homónimos como colecciones distintas al reimportar — nunca para
 *   buscar una Zona existente por ese id (que es del dispositivo de origen, no tiene por qué
 *   significar nada en el destino).
 * - `ExtendedData` con [RUMBOAUSTRAL_KIND_DATA_NAME], para que `PADDOCK`/`EXCLUSION` sobreviva el
 *   ciclo sin depender de que el nombre vuelva a calzar con el patrón de sugerencia.
 * - El vértice de cierre (primer vértice repetido al final) se agrega recién acá: el anillo
 *   persistido en `AreaVertex` no lo repite (§4 del diseño).
 */
object AreaKmlExport {
    /** Un área lista para exportar, con su geometría (anillo abierto, igual que se persiste) y el nombre ya resuelto de su colección. */
    data class ExportEntry(val area: Area, val ring: List<Pair<Double, Double>>, val collectionName: String?)

    fun buildKml(entries: List<ExportEntry>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>")

        // Se agrupa por zoneLabelId (identidad real de la colección), no por collectionName: ver
        // el comentario de la clase sobre por qué agrupar solo por nombre fundiría dos Zonas
        // homónimas distintas en un único Folder.
        val byZone = entries.groupBy { it.area.zoneLabelId }
        byZone[null]?.forEach { writePlacemark(sb, it) }
        byZone.forEach { (zoneId, group) ->
            if (zoneId == null) return@forEach
            val name = group.first().collectionName.orEmpty()
            sb.append("<Folder><name>").append(escape(name)).append("</name>")
            sb.append("<ExtendedData><Data name=\"").append(RUMBOAUSTRAL_ZONE_ID_DATA_NAME).append("\">")
                .append("<value>").append(zoneId).append("</value></Data></ExtendedData>")
            group.forEach { writePlacemark(sb, it) }
            sb.append("</Folder>")
        }

        sb.append("</Document></kml>")
        return sb.toString()
    }

    private fun writePlacemark(sb: StringBuilder, entry: ExportEntry) {
        val area = entry.area
        sb.append("<Placemark><name>").append(escape(area.name)).append("</name>")
        if (area.description.isNotBlank()) {
            sb.append("<description>").append(escape(area.description)).append("</description>")
        }
        sb.append("<ExtendedData><Data name=\"").append(RUMBOAUSTRAL_KIND_DATA_NAME).append("\">")
            .append("<value>").append(area.kind.name).append("</value></Data></ExtendedData>")
        sb.append("<Polygon><outerBoundaryIs><LinearRing><coordinates>")
        val closed = entry.ring + entry.ring.first()
        sb.append(closed.joinToString(" ") { (lat, lon) -> "$lon,$lat,0" })
        sb.append("</coordinates></LinearRing></outerBoundaryIs></Polygon>")
        sb.append("</Placemark>")
    }

    /** Escapa los cinco caracteres especiales de XML; el texto de un `Area` es siempre contenido, nunca markup. */
    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    /** Exporta como KML sin comprimir. Devuelve el tamaño en bytes escrito (ver [exportKmz]). */
    fun exportKml(entries: List<ExportEntry>, out: OutputStream): Int {
        val kml = buildKml(entries).toByteArray(Charsets.UTF_8)
        out.write(kml)
        return kml.size
    }

    /**
     * Exporta como KMZ: el mismo KML, comprimido como `doc.kml` — el nombre que
     * [KmlArchive.extractKml] prioriza al reimportar. Devuelve el tamaño en bytes del KML SIN
     * comprimir (no el del KMZ ya zipeado): es ese el que [KmlArchive.readLimited] vuelve a
     * medir contra [KmlArchive.MAX_FILE_BYTES] al extraerlo para reimportar, y la compresión de
     * texto repetitivo (coordenadas, XML) puede reducir mucho el tamaño del archivo sin bajar el
     * límite real. Quien llama lo usa para avisar si el respaldo no se podría reimportar
     * completo (ver `AreasViewModel.exportAreas`), en vez de dejar que se descubra recién al
     * restaurarlo.
     */
    fun exportKmz(entries: List<ExportEntry>, out: OutputStream): Int {
        val kml = buildKml(entries).toByteArray(Charsets.UTF_8)
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("doc.kml"))
            zip.write(kml)
            zip.closeEntry()
        }
        return kml.size
    }
}
