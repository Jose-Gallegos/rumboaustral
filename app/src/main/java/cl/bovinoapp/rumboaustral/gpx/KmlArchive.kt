package cl.bovinoapp.rumboaustral.gpx

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Lectura y detección de ZIP/KML compartida por [PointFileParser] y [AreaFileParser] (hermanos:
 * ambos leen GPX/KML/KMZ, ver docs/areas-georreferenciadas-diseno.md §7). Antes vivía solo dentro
 * de `PointFileParser`; se extrajo aquí para no duplicarla al sumar el parser de áreas.
 */
internal object KmlArchive {
    const val MAX_FILE_BYTES = 20 * 1024 * 1024

    fun isZip(b: ByteArray) = b.size >= 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()

    fun readLimited(input: InputStream, limit: Int = MAX_FILE_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw ImportFormatException("El archivo supera el máximo de 20 MB")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    fun extractKml(zip: ByteArray): ByteArray {
        var fallback: ByteArray? = null
        try {
            ZipInputStream(ByteArrayInputStream(zip)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory || !entry.name.endsWith(".kml", ignoreCase = true)) continue
                    val data = readLimited(zis)
                    if (entry.name.substringAfterLast('/').equals("doc.kml", ignoreCase = true)) return data
                    if (fallback == null) fallback = data
                }
            }
        } catch (e: ZipException) {
            throw ImportFormatException("El archivo KMZ está dañado")
        }
        return fallback ?: throw ImportFormatException("El KMZ no contiene ningún archivo KML")
    }

    /** Lee [input] completo y, si es un ZIP (KMZ), devuelve el KML que contiene; si no, los mismos bytes. */
    fun readAsKmlOrRaw(input: InputStream): ByteArray {
        val bytes = readLimited(input)
        return if (isZip(bytes)) extractKml(bytes) else bytes
    }

    /** Excepción propia de un `IOException`/`XmlPullParserException` al leer, con el mismo mensaje para ambos parsers. */
    fun <T> wrapXmlErrors(block: () -> T): T = try {
        block()
    } catch (e: org.xmlpull.v1.XmlPullParserException) {
        throw ImportFormatException("El archivo no es un XML válido")
    } catch (e: IOException) {
        throw ImportFormatException("No se pudo leer el archivo")
    }
}
