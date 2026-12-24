package cl.bovinoapp.rumboaustral.gpx

import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.ExistingAreaGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun ring(offset: Double = 0.0): List<Pair<Double, Double>> = listOf(
    -53.0 to -70.5 + offset,
    -53.0 to -70.49 + offset,
    -52.99 to -70.49 + offset,
    -52.99 to -70.5 + offset
)

private fun entry(
    name: String,
    collection: String? = "Santa Florencia",
    ring: List<Pair<Double, Double>>? = ring(),
    kind: AreaKind? = null,
    suggestsExclusion: Boolean = false,
    problem: String? = null
) = RawAreaEntry("Polígono", collection, name, ring, kind, suggestsExclusion, problem = problem)

private fun existing(id: Long, name: String, kind: AreaKind = AreaKind.PADDOCK, zoneLabelId: Long? = 1L, ring: List<Pair<Double, Double>> = ring()) =
    ExistingAreaGeometry(id, name, kind, zoneLabelId, ring)

private fun planOf(vararg entries: RawAreaEntry, existing: List<ExistingAreaGeometry> = emptyList(), lines: List<RawLineEntry> = emptyList()) =
    AreaImportPlanner.plan(ParsedAreaFile(entries.toList(), lines, 0, false), existing) { _, _ -> 1L }

class AreaImportPlannerTest {
    @Test
    fun unAreaSinNombreExistenteEsNueva() {
        val plan = planOf(entry("Campo 5"))
        assertEquals(1, plan.candidates.size)
        assertEquals(AreaReconcileStatus.NEW, plan.candidates.single().status)
        assertNull(plan.candidates.single().matchedAreaId)
    }

    @Test
    fun mismaGeometriaYMismoTipoEsIdentico() {
        val plan = planOf(entry("Campo 5"), existing = listOf(existing(10, "Campo 5")))
        val candidate = plan.candidates.single()
        assertEquals(AreaReconcileStatus.IDENTICAL, candidate.status)
        assertEquals(10L, candidate.matchedAreaId)
    }

    @Test
    fun geometriaDistintaConElMismoNombreEsUnaPosibleActualizacion() {
        val plan = planOf(entry("Campo 5", ring = ring(offset = 0.2)), existing = listOf(existing(10, "Campo 5")))
        val candidate = plan.candidates.single()
        assertEquals(AreaReconcileStatus.UPDATE, candidate.status)
        assertEquals(10L, candidate.matchedAreaId)
    }

    @Test
    fun mismaGeometriaPeroDistintoTipoEsUnaPosibleActualizacionNoIdentico() {
        val plan = planOf(entry("Campo 5", kind = AreaKind.EXCLUSION), existing = listOf(existing(10, "Campo 5", kind = AreaKind.PADDOCK)))
        val candidate = plan.candidates.single()
        assertEquals(AreaReconcileStatus.UPDATE, candidate.status)
        assertEquals(AreaKind.EXCLUSION, candidate.kind)
    }

    @Test
    fun variasPartesDeUnMultiGeometryConElMismoNombreCalzanContraCandidatosDistintos() {
        // Como al desenvolver un MultiGeometry de 2 partes (ver AreaFileParser): mismo nombre base,
        // cada parte debe reconciliar contra un área existente distinta, no las dos contra la misma.
        val plan = planOf(
            entry("Campo Minado", ring = ring(0.0)),
            entry("Campo Minado", ring = ring(0.2)),
            existing = listOf(existing(10, "Campo Minado", ring = ring(0.0)), existing(11, "Campo Minado", ring = ring(0.2)))
        )
        assertEquals(setOf(10L, 11L), plan.candidates.mapNotNull { it.matchedAreaId }.toSet())
        assertEquals(listOf(AreaReconcileStatus.IDENTICAL, AreaReconcileStatus.IDENTICAL), plan.candidates.map { it.status })
    }

    @Test
    fun unaEntradaSinCoincidenciaExactaNoLeRobaElMatchAUnaPosteriorQueSiCoincideExacto() {
        // Orden adverso: la primera entrada ("Campo A" con otra geometría) no tiene coincidencia
        // exacta, pero SI hay una unica area existente -- si se decidiera entrada por entrada, de
        // izquierda a derecha, esta se quedaria con ese unico candidato como "posible actualizacion".
        // La segunda entrada, con la MISMA geometria que la area existente, debe igual poder
        // reconocerla como identica: los identicos se priorizan en una pasada global, no por orden
        // de aparicion en el archivo.
        val plan = planOf(
            entry("Campo A", ring = ring(offset = 0.5)),
            entry("Campo A", ring = ring(offset = 0.0)),
            existing = listOf(existing(10, "Campo A", ring = ring(offset = 0.0)))
        )
        val (first, second) = plan.candidates
        assertEquals(AreaReconcileStatus.NEW, first.status)
        assertEquals(AreaReconcileStatus.IDENTICAL, second.status)
        assertEquals(10L, second.matchedAreaId)
    }

    @Test
    fun unaParteSinCandidatoLibreQuedaComoNuevaEnVezDeDuplicarElMatch() {
        // Dos partes con el mismo nombre pero solo un área existente: la primera la reclama (coincide
        // exacto), a la segunda no le queda ningun candidato libre -> NEW, nunca re-reclama la misma.
        val plan = planOf(
            entry("Campo Minado", ring = ring(0.0)),
            entry("Campo Minado", ring = ring(0.3)),
            existing = listOf(existing(10, "Campo Minado", ring = ring(0.0)))
        )
        assertEquals(listOf(AreaReconcileStatus.IDENTICAL, AreaReconcileStatus.NEW), plan.candidates.map { it.status })
    }

    @Test
    fun sugiereExclusionPorNombreCuandoNoHayTipoExplicito() {
        val plan = planOf(entry("Campo Minado 1", suggestsExclusion = true))
        assertEquals(AreaKind.EXCLUSION, plan.candidates.single().kind)
    }

    @Test
    fun elTipoExplicitoManaSobreLaSugerenciaPorNombre() {
        val plan = planOf(entry("Campo Minado 1", kind = AreaKind.PADDOCK, suggestsExclusion = true))
        assertEquals(AreaKind.PADDOCK, plan.candidates.single().kind)
    }

    @Test
    fun unPoligonoConProblemaVaAInvalidosNoACandidatos() {
        val plan = planOf(entry("Roto", ring = null, problem = "Sin coordenadas"))
        assertEquals(0, plan.candidates.size)
        assertEquals(1, plan.invalid.size)
    }

    @Test
    fun unPoligonoDegeneradoSeRechazaComoInvalido() {
        val colineal = listOf(-53.0 to -70.5, -53.0 to -70.49, -53.0 to -70.48)
        val plan = planOf(entry("Degenerado", ring = colineal))
        assertEquals(0, plan.candidates.size)
        assertEquals(1, plan.invalid.size)
    }

    @Test
    fun unaLineaConProblemaVaAInvalidosNoALaListaDeLineas() {
        val plan = planOf(lines = listOf(RawLineEntry("Ankel", "Camino roto", emptyList(), problem = "Coordenadas ilegibles")))
        assertEquals(0, plan.lines.size)
        assertEquals(1, plan.invalid.size)
    }

    @Test
    fun unaExclusionDeOtraColeccionNoCalzaConUnPotreroDeOtra() {
        // resolveZoneLabelId siempre entrega 1L en este fixture: para probar colecciones distintas
        // se simula con zoneLabelId existente 2L (distinta) en el área ya guardada.
        val plan = planOf(entry("Campo 5"), existing = listOf(existing(10, "Campo 5", zoneLabelId = 2L)))
        assertEquals(AreaReconcileStatus.NEW, plan.candidates.single().status)
    }
}
