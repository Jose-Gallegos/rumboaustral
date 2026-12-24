package cl.bovinoapp.rumboaustral.gpx

import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

private val SQUARE = listOf(-53.0 to -70.5, -53.0 to -70.49, -52.99 to -70.49, -52.99 to -70.5)

class AreaKmlExportTest {
    @Test
    fun areaSinColeccionQuedaDirectoEnElDocument() {
        val entry = AreaKmlExport.ExportEntry(
            area = Area(id = 1, name = "Suelto", kind = AreaKind.PADDOCK),
            ring = SQUARE,
            collectionName = null
        )
        val kml = AreaKmlExport.buildKml(listOf(entry))
        assertTrue(kml.contains("<Placemark>"))
        assertTrue(!kml.contains("<Folder>"))
    }

    @Test
    fun areaConColeccionQuedaDentroDeUnFolder() {
        val entry = AreaKmlExport.ExportEntry(
            area = Area(id = 1, name = "Campo 5", kind = AreaKind.PADDOCK, zoneLabelId = 10),
            ring = SQUARE,
            collectionName = "Santa Florencia"
        )
        val kml = AreaKmlExport.buildKml(listOf(entry))
        assertTrue(kml.contains("<Folder>"))
        assertTrue(kml.contains("Santa Florencia"))
    }

    @Test
    fun dosColeccionesHomonimasQuedanEnFoldersSeparados() {
        // Dos Zonas distintas (ids 10 y 20) que se llaman igual — el §7 del diseño admite
        // explícitamente esa ambigüedad al importar; agrupar por nombre al exportar las fundiría
        // en un único Folder, perdiendo la distinción.
        val fromZoneA = AreaKmlExport.ExportEntry(
            area = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = 10),
            ring = SQUARE,
            collectionName = "Estancia Sur"
        )
        val fromZoneB = AreaKmlExport.ExportEntry(
            area = Area(id = 2, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = 20),
            ring = listOf(-53.1 to -70.6, -53.1 to -70.59, -53.09 to -70.59),
            collectionName = "Estancia Sur"
        )
        val kml = AreaKmlExport.buildKml(listOf(fromZoneA, fromZoneB))
        assertEquals(2, Regex("<Folder>").findAll(kml).count())

        val parsed = AreaFileParser.parse(ByteArrayInputStream(kml.toByteArray()))
        val reimported = parsed.areas.filter { it.collectionName == "Estancia Sur" && it.name == "Campo 1" }
        assertEquals(2, reimported.size)
        // No alcanza con que haya dos Placemark: cada uno debe traer de vuelta el zoneLabelId de
        // origen (10 y 20) en `exportedZoneId`, que es justo lo que permite no fundirlos al
        // reconciliar, aunque compartan nombre de colección.
        val exportedZoneIds = reimported.map { it.exportedZoneId }.toSet()
        assertEquals(setOf(10L, 20L), exportedZoneIds)

        // El mecanismo completo: AreaImportPlanner.plan debe recibir ese exportedZoneId y poder
        // devolver un zoneLabelId distinto para cada uno (acá simulando "ambas son colecciones
        // nuevas, sin ninguna Zona existente que calce") — así es como AreasViewModel evita
        // fundirlas en una sola Zona nueva al confirmar la importación.
        val plan = AreaImportPlanner.plan(parsed, emptyList()) { _, exportedZoneId -> exportedZoneId?.let { -it } }
        val resolvedZoneLabelIds = plan.candidates
            .filter { it.entry.collectionName == "Estancia Sur" && it.entry.name == "Campo 1" }
            .map { it.zoneLabelId }
            .toSet()
        assertEquals(setOf(-10L, -20L), resolvedZoneLabelIds)
    }

    @Test
    fun cierraElAnilloAlExportarSinRepetirloEnElModeloPersistido() {
        val entry = AreaKmlExport.ExportEntry(
            area = Area(id = 1, name = "Campo 5", kind = AreaKind.PADDOCK),
            ring = SQUARE,
            collectionName = null
        )
        val kml = AreaKmlExport.buildKml(listOf(entry))
        // El anillo persistido (SQUARE) sigue abierto: el cierre solo se agrega en el XML exportado.
        assertEquals(4, SQUARE.size)
        val coordinates = Regex("<coordinates>(.*?)</coordinates>", RegexOption.DOT_MATCHES_ALL)
            .find(kml)!!.groupValues[1].trim()
        val tuples = coordinates.split(Regex("\\s+"))
        assertEquals(5, tuples.size)
        assertEquals(tuples.first(), tuples.last())
    }

    @Test
    fun idaYVueltaConservaGeometriaNombreColeccionClasificacionYDescripcion() {
        val paddock = AreaKmlExport.ExportEntry(
            area = Area(id = 1, name = "Campo 5", description = "184 ha, deslinde norte con el río", kind = AreaKind.PADDOCK, zoneLabelId = 10),
            ring = SQUARE,
            collectionName = "Santa Florencia"
        )
        val exclusion = AreaKmlExport.ExportEntry(
            area = Area(id = 2, name = "Sector Norte", kind = AreaKind.EXCLUSION, zoneLabelId = 10),
            ring = listOf(-53.1 to -70.6, -53.1 to -70.59, -53.09 to -70.59),
            collectionName = "Santa Florencia"
        )
        val kml = AreaKmlExport.buildKml(listOf(paddock, exclusion))
        val parsed = AreaFileParser.parse(ByteArrayInputStream(kml.toByteArray()))

        assertEquals(2, parsed.areas.size)
        val reimportedPaddock = parsed.areas.first { it.name == "Campo 5" }
        assertEquals("Santa Florencia", reimportedPaddock.collectionName)
        assertEquals(AreaKind.PADDOCK, reimportedPaddock.explicitKind)
        assertEquals("184 ha, deslinde norte con el río", reimportedPaddock.description)
        assertNull(reimportedPaddock.problem)
        assertEquals(SQUARE.size, reimportedPaddock.ring!!.size)
        assertEquals(SQUARE, reimportedPaddock.ring)

        // "Sector Norte" no calza con ningún patrón de sugerencia por nombre; solo el ExtendedData
        // explícito es lo que preserva que es una exclusión, no el nombre (§7 del diseño).
        val reimportedExclusion = parsed.areas.first { it.name == "Sector Norte" }
        assertEquals(AreaKind.EXCLUSION, reimportedExclusion.explicitKind)
        assertTrue(!reimportedExclusion.suggestsExclusionByName)
    }

    @Test
    fun exportKmzEmpaquetaComoDocKmlQueKmlArchivePrioriza() {
        val entry = AreaKmlExport.ExportEntry(
            area = Area(id = 1, name = "Campo 5", kind = AreaKind.PADDOCK),
            ring = SQUARE,
            collectionName = null
        )
        val out = ByteArrayOutputStream()
        AreaKmlExport.exportKmz(listOf(entry), out)
        val extracted = KmlArchive.readAsKmlOrRaw(ByteArrayInputStream(out.toByteArray()))
        val parsed = AreaFileParser.parse(ByteArrayInputStream(extracted))
        assertEquals(1, parsed.areas.size)
        assertEquals("Campo 5", parsed.areas.single().name)
    }

    @Test
    fun exportKmzDevuelveElTamanoDelKmlSinComprimirNoElDelZip() {
        // AreasViewModel.exportAreas usa este tamaño para avisar si supera KmlArchive.MAX_FILE_BYTES
        // al reimportar: debe ser el del KML de verdad, no el del KMZ ya comprimido (que para
        // coordenadas repetitivas puede ser mucho más chico y esconder que el KML no entra).
        val entry = AreaKmlExport.ExportEntry(
            area = Area(id = 1, name = "Campo 5", kind = AreaKind.PADDOCK),
            ring = SQUARE,
            collectionName = null
        )
        val expectedSize = AreaKmlExport.buildKml(listOf(entry)).toByteArray(Charsets.UTF_8).size
        val out = ByteArrayOutputStream()
        val reportedSize = AreaKmlExport.exportKmz(listOf(entry), out)
        assertEquals(expectedSize, reportedSize)
    }
}
