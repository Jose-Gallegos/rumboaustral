package cl.bovinoapp.rumboaustral.ui.areas

import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

private fun squareRing(lat0: Double, lon0: Double, sideDegrees: Double): List<Pair<Double, Double>> = listOf(
    lat0 to lon0,
    lat0 to lon0 + sideDegrees,
    lat0 + sideDegrees to lon0 + sideDegrees,
    lat0 + sideDegrees to lon0
)

private val RING = squareRing(-53.0, -70.5, 0.02)

class AreaMetricsCacheTest {
    @Test
    fun recalculaEnLaPrimeraLlamada() = runBlocking {
        val cache = AreaMetricsCache()
        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = 1L)

        cache.compute(listOf(paddock)) { RING }

        assertEquals(1, cache.recomputeCount)
    }

    @Test
    fun noRecalculaSiSoloCambioElNombreLaDescripcionOElEstilo() = runBlocking {
        val cache = AreaMetricsCache()
        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = 1L)
        cache.compute(listOf(paddock)) { RING }

        // Mismo id/kind/zoneLabelId/geometryUpdatedAt: nombre, descripcion, color y visibilidad
        // cambiaron, pero ninguno de esos afecta la superficie.
        val renamed = paddock.copy(
            name = "Campo renombrado",
            description = "nueva descripcion",
            strokeColor = 0xFF000000.toInt(),
            visible = false
        )
        val result = cache.compute(listOf(renamed)) { error("no deberia pedir vertices de nuevo") }

        assertEquals(1, cache.recomputeCount)
        // El Area devuelta sigue siendo la fresca (con el nombre nuevo), no la cacheada.
        assertEquals("Campo renombrado", result[0].area.name)
    }

    @Test
    fun recalculaSiCambioLaGeometria() = runBlocking {
        val cache = AreaMetricsCache()
        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = 1L)
        cache.compute(listOf(paddock)) { RING }

        val edited = paddock.copy(geometryUpdatedAt = paddock.geometryUpdatedAt + 1)
        cache.compute(listOf(edited)) { RING }

        assertEquals(2, cache.recomputeCount)
    }

    @Test
    fun recalculaSiCambioLaColeccionAunqueLaGeometriaNoCambie() = runBlocking {
        // zoneLabelId determina de que exclusiones se descuenta un potrero (§5): aunque el
        // anillo no haya cambiado, mover un area a otra coleccion si puede cambiar su
        // superficie util.
        val cache = AreaMetricsCache()
        val paddock = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = 1L)
        cache.compute(listOf(paddock)) { RING }

        val movedToOtherCollection = paddock.copy(zoneLabelId = 2L)
        cache.compute(listOf(movedToOtherCollection)) { RING }

        assertEquals(2, cache.recomputeCount)
    }

    @Test
    fun noRecalculaSoloPorElOrdenDeEntrada() = runBlocking {
        // AreaDao.observeAll() ordena alfabeticamente por nombre: renombrar una de dos areas
        // puede cambiar el orden en que llegan sin que ninguna geometria haya cambiado.
        val cache = AreaMetricsCache()
        val a = Area(id = 1, name = "A", kind = AreaKind.PADDOCK, zoneLabelId = 1L)
        val b = Area(id = 2, name = "B", kind = AreaKind.PADDOCK, zoneLabelId = 1L)
        cache.compute(listOf(a, b)) { RING }

        cache.compute(listOf(b, a)) { error("no deberia pedir vertices de nuevo") }

        assertEquals(1, cache.recomputeCount)
    }

    @Test
    fun recalculaSiSeAgregaOQuitaUnArea() = runBlocking {
        val cache = AreaMetricsCache()
        val a = Area(id = 1, name = "A", kind = AreaKind.PADDOCK, zoneLabelId = 1L)
        cache.compute(listOf(a)) { RING }

        val b = Area(id = 2, name = "B", kind = AreaKind.PADDOCK, zoneLabelId = 1L)
        cache.compute(listOf(a, b)) { RING }

        assertEquals(2, cache.recomputeCount)
    }
}
