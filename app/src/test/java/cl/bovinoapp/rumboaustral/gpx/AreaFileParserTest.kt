package cl.bovinoapp.rumboaustral.gpx

import cl.bovinoapp.rumboaustral.data.AreaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

private fun parse(kml: String): ParsedAreaFile = AreaFileParser.parse(ByteArrayInputStream(kml.toByteArray()))

private const val KML_HEADER = """<?xml version="1.0" encoding="UTF-8"?><kml xmlns="http://www.opengis.net/kml/2.2"><Document>"""
private const val KML_FOOTER = "</Document></kml>"

class AreaFileParserTest {
    @Test
    fun leePoligonoSimpleDentroDeUnaCarpeta() {
        val kml = KML_HEADER + """
            <Folder><name>Santa Florencia</name>
            <Placemark><name>Campo 5</name>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 -70.49,-53.0,0 -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
            </Folder>
        """ + KML_FOOTER
        val result = parse(kml)
        assertEquals(1, result.areas.size)
        val area = result.areas.single()
        assertEquals("Santa Florencia", area.collectionName)
        assertEquals("Campo 5", area.name)
        assertNull(area.problem)
        assertEquals(4, area.ring!!.size)
        // KML es lon,lat: el primer vertice debe quedar como (lat=-53.0, lon=-70.5), no al reves.
        assertEquals(-53.0, area.ring!!.first().first, 1e-9)
        assertEquals(-70.5, area.ring!!.first().second, 1e-9)
    }

    @Test
    fun desenvuelveMultiGeometryEnVariasAreasConLaMismaColeccion() {
        val kml = KML_HEADER + """
            <Placemark><name>Campo Minado</name>
              <MultiGeometry>
                <Polygon><outerBoundaryIs><LinearRing><coordinates>
                  -70.5,-53.0,0 -70.49,-53.0,0 -70.49,-52.99,0 -70.5,-52.99,0
                </coordinates></LinearRing></outerBoundaryIs></Polygon>
                <Polygon><outerBoundaryIs><LinearRing><coordinates>
                  -70.4,-53.0,0 -70.39,-53.0,0 -70.39,-52.99,0 -70.4,-52.99,0
                </coordinates></LinearRing></outerBoundaryIs></Polygon>
              </MultiGeometry>
            </Placemark>
        """ + KML_FOOTER
        val result = parse(kml)
        assertEquals(2, result.areas.size)
        assertEquals(listOf("Campo Minado (1)", "Campo Minado (2)"), result.areas.map { it.name })
        assertTrue(result.areas.all { it.suggestsExclusionByName })
    }

    @Test
    fun rechazaUnPoligonoConHuecoInterior() {
        val kml = KML_HEADER + """
            <Placemark><name>Campo con hueco</name>
              <Polygon>
                <outerBoundaryIs><LinearRing><coordinates>
                  -70.5,-53.0,0 -70.4,-53.0,0 -70.4,-52.9,0 -70.5,-52.9,0
                </coordinates></LinearRing></outerBoundaryIs>
                <innerBoundaryIs><LinearRing><coordinates>
                  -70.48,-52.98,0 -70.46,-52.98,0 -70.46,-52.96,0 -70.48,-52.96,0
                </coordinates></LinearRing></innerBoundaryIs>
              </Polygon>
            </Placemark>
        """ + KML_FOOTER
        val result = parse(kml)
        assertEquals(1, result.areas.size)
        val area = result.areas.single()
        assertNull(area.ring)
        assertTrue(area.problem!!.contains("hueco"))
    }

    @Test
    fun leeLineStringSuelto() {
        val kml = KML_HEADER + """
            <Folder><name>Ankel</name>
            <Placemark><name>Camino</name>
              <LineString><coordinates>-70.5,-53.0,0 -70.49,-53.0,0 -70.48,-52.99,0</coordinates></LineString>
            </Placemark>
            </Folder>
        """ + KML_FOOTER
        val result = parse(kml)
        assertEquals(1, result.lines.size)
        val line = result.lines.single()
        assertEquals("Ankel", line.collectionName)
        assertEquals("Camino", line.name)
        assertEquals(3, line.points.size)
    }

    @Test
    fun leeElTipoExplicitoDeExtendedData() {
        val kml = KML_HEADER + """
            <Placemark><name>Sector Norte</name>
              <ExtendedData><Data name="rumboaustral_kind"><value>EXCLUSION</value></Data></ExtendedData>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 -70.49,-53.0,0 -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
        """ + KML_FOOTER
        val result = parse(kml)
        assertEquals(AreaKind.EXCLUSION, result.areas.single().explicitKind)
    }

    @Test
    fun unValorDesconocidoEnExtendedDataSeTrataComoSiNoEstuviera() {
        val kml = KML_HEADER + """
            <Placemark><name>Campo X</name>
              <ExtendedData><Data name="rumboaustral_kind"><value>LO_QUE_SEA</value></Data></ExtendedData>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 -70.49,-53.0,0 -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
        """ + KML_FOOTER
        assertNull(parse(kml).areas.single().explicitKind)
    }

    @Test
    fun unPlacemarkDeSoloPuntoSeCuentaComoOmitidoSinDescartarEnSilencio() {
        val kml = KML_HEADER + """
            <Placemark><name>Aguada</name><Point><coordinates>-70.5,-53.0,0</coordinates></Point></Placemark>
        """ + KML_FOOTER
        val result = parse(kml)
        assertEquals(0, result.areas.size)
        assertEquals(0, result.lines.size)
        assertEquals(1, result.skippedPlacemarks)
    }

    @Test
    fun unaCoordenadaIlegibleEnElAnilloRechazaElPoligonoEnVezDeRecortarlo() {
        val kml = KML_HEADER + """
            <Placemark><name>Campo roto</name>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 noesunacoordenada -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
        """ + KML_FOOTER
        val area = parse(kml).areas.single()
        assertNull(area.ring)
        assertEquals("Coordenadas ilegibles", area.problem)
    }

    @Test
    fun unaCoordenadaFueraDeRangoRechazaElPoligono() {
        val kml = KML_HEADER + """
            <Placemark><name>Campo fuera de rango</name>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 -70.49,-200.0,0 -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
        """ + KML_FOOTER
        assertNull(parse(kml).areas.single().ring)
    }

    @Test
    fun unaCoordenadaIlegibleEnUnaLineaLaRechazaEnVezDeAcortarla() {
        val kml = KML_HEADER + """
            <Placemark><name>Camino roto</name>
              <LineString><coordinates>-70.5,-53.0,0 noesunacoordenada -70.48,-52.99,0</coordinates></LineString>
            </Placemark>
        """ + KML_FOOTER
        val line = parse(kml).lines.single()
        assertTrue(line.points.isEmpty())
        assertTrue(line.problem!!.isNotBlank())
    }

    @Test
    fun sugiereExclusionPorNombreSinTildesNiMayusculas() {
        val kml = KML_HEADER + """
            <Placemark><name>ZONA DE EXCLUSIÓN</name>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 -70.49,-53.0,0 -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
        """ + KML_FOOTER
        assertTrue(parse(kml).areas.single().suggestsExclusionByName)
    }
}
