package cl.bovinoapp.rumboaustral.data

import cl.bovinoapp.rumboaustral.geo.polygonAreaSqMeters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SANTA_FLORENCIA = 1L
private const val OTRA_ESTANCIA = 2L

private fun squareRing(lat0: Double, lon0: Double, sideDegrees: Double): List<Pair<Double, Double>> = listOf(
    lat0 to lon0,
    lat0 to lon0 + sideDegrees,
    lat0 + sideDegrees to lon0 + sideDegrees,
    lat0 + sideDegrees to lon0
)

class UsefulAreaTest {
    @Test
    fun potreroSinExclusionesTieneSuperficieUtilIgualALaTotal() {
        val ring = squareRing(-53.0, -70.5, 0.02)
        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = SANTA_FLORENCIA)
        val result = computeUsefulAreas(listOf(paddock), mapOf(1L to ring))

        assertEquals(1, result.size)
        assertEquals(polygonAreaSqMeters(ring) / 10_000.0, result[0].totalHectares, 1e-9)
        assertEquals(0.0, result[0].excludedHectares, 1e-9)
        assertEquals(result[0].totalHectares, result[0].usefulHectares, 1e-9)
    }

    @Test
    fun potreroConTresZonasDeExclusionSuperpuestasEntreSiDescuentaSoloLaUnion() {
        // Modela el caso real inspeccionado en Santa Florencia: un potrero con "Campo Minado
        // 1/2/3", tres poligonos sueltos de la misma coleccion que se superponen entre si cerca
        // de una esquina del potrero.
        val paddockRing = squareRing(-53.0, -70.5, 0.02)
        val minado1 = squareRing(-52.995, -70.495, 0.006)
        val minado2 = squareRing(-52.995, -70.492, 0.006)
        val minado3 = squareRing(-52.993, -70.4935, 0.006)

        val paddock = Area(id = 1, name = "Campo 5", kind = AreaKind.PADDOCK, zoneLabelId = SANTA_FLORENCIA)
        val exclusion1 = Area(id = 2, name = "Campo Minado 1", kind = AreaKind.EXCLUSION, zoneLabelId = SANTA_FLORENCIA)
        val exclusion2 = Area(id = 3, name = "Campo Minado 2", kind = AreaKind.EXCLUSION, zoneLabelId = SANTA_FLORENCIA)
        val exclusion3 = Area(id = 4, name = "Campo Minado 3", kind = AreaKind.EXCLUSION, zoneLabelId = SANTA_FLORENCIA)

        val vertices = mapOf(1L to paddockRing, 2L to minado1, 3L to minado2, 4L to minado3)
        val result = computeUsefulAreas(listOf(paddock, exclusion1, exclusion2, exclusion3), vertices)

        assertEquals(1, result.size)
        val paddockResult = result[0]
        assertEquals(polygonAreaSqMeters(paddockRing) / 10_000.0, paddockResult.totalHectares, 1e-9)
        assertEquals(paddockResult.totalHectares - paddockResult.excludedHectares, paddockResult.usefulHectares, 1e-9)
        // La union de las tres exclusiones solapadas pesa menos que su suma por separado.
        val sumaIndividual = listOf(minado1, minado2, minado3).sumOf { polygonAreaSqMeters(it) / 10_000.0 }
        assertEquals(true, paddockResult.excludedHectares < sumaIndividual)
        assertEquals(true, paddockResult.excludedHectares > 0.0)
    }

    @Test
    fun exclusionDeOtraColeccionNoDescuentaElPotrero() {
        val paddockRing = squareRing(-53.0, -70.5, 0.02)
        // Misma geometria de exclusion que "entraria" al potrero, pero de otra estancia: no debe
        // descontarse nada, ya que el alcance de las exclusiones es la misma coleccion (§5).
        val exclusionRing = squareRing(-52.99, -70.49, 0.005)

        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = SANTA_FLORENCIA)
        val exclusion = Area(id = 2, name = "Exclusion ajena", kind = AreaKind.EXCLUSION, zoneLabelId = OTRA_ESTANCIA)

        val result = computeUsefulAreas(
            listOf(paddock, exclusion),
            mapOf(1L to paddockRing, 2L to exclusionRing)
        )

        assertEquals(1, result.size)
        assertEquals(0.0, result[0].excludedHectares, 1e-9)
        assertEquals(result[0].totalHectares, result[0].usefulHectares, 1e-9)
    }

    @Test
    fun potreroSinColeccionNoDescuentaNingunaExclusion() {
        val paddockRing = squareRing(-53.0, -70.5, 0.02)
        val exclusionRing = squareRing(-52.99, -70.49, 0.005)

        // El potrero quedo sin coleccion (por ejemplo, se borro la Zona como etiqueta via
        // SET_NULL); la exclusion si tiene coleccion, pero "misma coleccion" nunca se cumple
        // contra null.
        val paddock = Area(id = 1, name = "Campo huerfano", kind = AreaKind.PADDOCK, zoneLabelId = null)
        val exclusion = Area(id = 2, name = "Campo Minado", kind = AreaKind.EXCLUSION, zoneLabelId = SANTA_FLORENCIA)

        val result = computeUsefulAreas(
            listOf(paddock, exclusion),
            mapOf(1L to paddockRing, 2L to exclusionRing)
        )

        assertEquals(1, result.size)
        assertNull(result[0].area.zoneLabelId)
        assertEquals(0.0, result[0].excludedHectares, 1e-9)
    }

    @Test
    fun exclusionSinColeccionNoDescuentaNingunPotrero() {
        val paddockRing = squareRing(-53.0, -70.5, 0.02)
        val exclusionRing = squareRing(-52.99, -70.49, 0.005)

        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = SANTA_FLORENCIA)
        // La exclusion quedo sin coleccion: no debe entrar en el descuento de ningun potrero.
        val exclusion = Area(id = 2, name = "Exclusion huerfana", kind = AreaKind.EXCLUSION, zoneLabelId = null)

        val result = computeUsefulAreas(
            listOf(paddock, exclusion),
            mapOf(1L to paddockRing, 2L to exclusionRing)
        )

        assertEquals(1, result.size)
        assertEquals(0.0, result[0].excludedHectares, 1e-9)
    }

    @Test
    fun soloSeListanPotrerosNuncaLasZonasDeExclusionEnElResultado() {
        val paddockRing = squareRing(-53.0, -70.5, 0.02)
        val exclusionRing = squareRing(-52.99, -70.49, 0.005)

        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = SANTA_FLORENCIA)
        val exclusion = Area(id = 2, name = "Campo Minado", kind = AreaKind.EXCLUSION, zoneLabelId = SANTA_FLORENCIA)

        val result = computeUsefulAreas(
            listOf(paddock, exclusion),
            mapOf(1L to paddockRing, 2L to exclusionRing)
        )

        assertEquals(1, result.size)
        assertEquals(AreaKind.PADDOCK, result[0].area.kind)
    }

    @Test
    fun potreroCubiertoEnteroPorExclusionesTieneSuperficieUtilCeroNuncaNegativa() {
        // La exclusion cubre el potrero entero (y un poco mas): el area de solapamiento
        // calculada por JTS podria, por un pequenio error de precision en la
        // proyeccion/reproyeccion, superar levemente la superficie total del potrero. La
        // superficie util debe quedar en 0, nunca en un valor negativo.
        val paddockRing = squareRing(-53.0, -70.5, 0.02)
        val exclusionRing = squareRing(-53.001, -70.501, 0.022)

        val paddock = Area(id = 1, name = "Campo cubierto", kind = AreaKind.PADDOCK, zoneLabelId = SANTA_FLORENCIA)
        val exclusion = Area(id = 2, name = "Exclusion total", kind = AreaKind.EXCLUSION, zoneLabelId = SANTA_FLORENCIA)

        val result = computeUsefulAreas(
            listOf(paddock, exclusion),
            mapOf(1L to paddockRing, 2L to exclusionRing)
        )

        assertEquals(1, result.size)
        assertEquals(result[0].totalHectares, result[0].excludedHectares, 1e-9)
        assertEquals(0.0, result[0].usefulHectares, 1e-9)
    }

    @Test
    fun potreroSinGeometriaTieneSuperficieCero() {
        val paddock = Area(id = 1, name = "Campo sin geometria", kind = AreaKind.PADDOCK, zoneLabelId = SANTA_FLORENCIA)
        val result = computeUsefulAreas(listOf(paddock), emptyMap())

        assertEquals(1, result.size)
        assertEquals(0.0, result[0].totalHectares, 1e-9)
        assertEquals(0.0, result[0].usefulHectares, 1e-9)
    }
}
