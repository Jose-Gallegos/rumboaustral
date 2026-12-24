package cl.bovinoapp.rumboaustral.ui.areas

import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.gpx.AreaImportCandidate
import cl.bovinoapp.rumboaustral.gpx.AreaImportPlan
import cl.bovinoapp.rumboaustral.gpx.AreaReconcileStatus
import cl.bovinoapp.rumboaustral.gpx.ParsedAreaFile
import cl.bovinoapp.rumboaustral.gpx.RawAreaEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AreaImportPreview.statusFor]/[AreaImportPreview.replacesExisting]: lo que la revisión de §7
 * marcó como "se pierde al confirmar" si no se recalcula (ver AreasViewModel.setImportKind), y
 * que el recálculo no solo puede degradar IDENTICAL a UPDATE: restaurar el tipo original también
 * debe volver a IDENTICAL si la geometría ya coincidía.
 */
class AreaImportStateTest {
    private fun entry(name: String = "Campo 1") =
        RawAreaEntry(label = name, collectionName = null, name = name, ring = listOf(0.0 to 0.0, 0.0 to 1.0, 1.0 to 1.0), explicitKind = null, suggestsExclusionByName = false)

    /**
     * Por defecto, IDENTICAL trae la misma geometría y tipo que lo existente, y UPDATE trae
     * geometría distinta (el caso más común) — quien necesite el otro motivo de UPDATE (mismo
     * tipo con geometría distinta no aplica, pero sí geometría igual con tipo distinto) pasa
     * [geometryMatchesExisting]/[matchedKind] explícitos.
     */
    private fun candidate(
        status: AreaReconcileStatus,
        kind: AreaKind = AreaKind.PADDOCK,
        matchedAreaId: Long? = if (status == AreaReconcileStatus.NEW) null else 10L,
        matchedKind: AreaKind? = if (status == AreaReconcileStatus.NEW) null else kind,
        geometryMatchesExisting: Boolean = status == AreaReconcileStatus.IDENTICAL
    ) = AreaImportCandidate(
        entry(), zoneLabelId = null, kind = kind, status = status, matchedAreaId = matchedAreaId,
        matchedKind = matchedKind, geometryMatchesExisting = geometryMatchesExisting
    )

    @Test
    fun unIdenticoSinCambiarTipoSigueIdentico() {
        val plan = AreaImportPlan(listOf(candidate(AreaReconcileStatus.IDENTICAL, AreaKind.PADDOCK)), emptyList(), emptyList(), false)
        val preview = AreaImportPreview("f.kml", plan, selectedAreas = emptySet(), selectedLines = emptySet())

        assertEquals(AreaReconcileStatus.IDENTICAL, preview.statusFor(0))
    }

    @Test
    fun cambiarElTipoDeUnIdenticoLoVuelveUpdate() {
        val plan = AreaImportPlan(listOf(candidate(AreaReconcileStatus.IDENTICAL, AreaKind.PADDOCK)), emptyList(), emptyList(), false)
        val preview = AreaImportPreview("f.kml", plan, selectedAreas = emptySet(), selectedLines = emptySet())
            .copy(kindOverrides = mapOf(0 to AreaKind.EXCLUSION))

        assertEquals(AreaReconcileStatus.UPDATE, preview.statusFor(0))
    }

    @Test
    fun restaurarElTipoOriginalVuelveAIdentico() {
        // Misma geometría que lo existente, pero el tipo del archivo difiere (PADDOCK) del de lo
        // existente (EXCLUSION): nace como UPDATE, no como IDENTICAL.
        val plan = AreaImportPlan(
            listOf(candidate(AreaReconcileStatus.UPDATE, kind = AreaKind.PADDOCK, matchedKind = AreaKind.EXCLUSION, geometryMatchesExisting = true)),
            emptyList(), emptyList(), false
        )
        val preview = AreaImportPreview("f.kml", plan, selectedAreas = emptySet(), selectedLines = emptySet())
            .copy(kindOverrides = mapOf(0 to AreaKind.EXCLUSION))

        assertEquals(AreaReconcileStatus.IDENTICAL, preview.statusFor(0))
    }

    @Test
    fun porDefectoUnUpdateReemplazaElAreaExistente() {
        val plan = AreaImportPlan(listOf(candidate(AreaReconcileStatus.UPDATE)), emptyList(), emptyList(), false)
        val preview = AreaImportPreview("f.kml", plan, selectedAreas = emptySet(), selectedLines = emptySet())

        assertTrue(preview.replacesExisting(0))
    }

    @Test
    fun marcarConservarHaceQueNoReemplaceElAreaExistente() {
        val plan = AreaImportPlan(listOf(candidate(AreaReconcileStatus.UPDATE)), emptyList(), emptyList(), false)
        val preview = AreaImportPreview("f.kml", plan, selectedAreas = emptySet(), selectedLines = emptySet())
            .copy(keepExistingOverrides = setOf(0))

        assertTrue(!preview.replacesExisting(0))
    }

    private fun areaEntry(name: String, collectionName: String?, exportedZoneId: Long?) = RawAreaEntry(
        label = name, collectionName = collectionName, name = name,
        ring = listOf(0.0 to 0.0, 0.0 to 1.0, 1.0 to 1.0), explicitKind = null,
        suggestsExclusionByName = false, exportedZoneId = exportedZoneId
    )

    @Test
    fun sampleAreaNamesSoloTraeLasDelFolderKeyPedido() {
        // Dos Folder "Estancia Sur" homónimos (zoneId 10 y 20, ver AreaKmlExport/AreaFileParser):
        // sampleAreaNames no debe mezclar los potreros de uno con los del otro.
        val parsed = ParsedAreaFile(
            areas = listOf(
                areaEntry("Campo A", "Estancia Sur", 10L),
                areaEntry("Campo B", "Estancia Sur", 20L),
                areaEntry("Suelto", null, null)
            ),
            lines = emptyList(), skippedPlacemarks = 0, truncated = false
        )
        val (namesForA, totalA) = parsed.sampleAreaNames(FolderKey("Estancia Sur", 10L))
        assertEquals(listOf("Campo A"), namesForA)
        assertEquals(1, totalA)

        val (namesForB, totalB) = parsed.sampleAreaNames(FolderKey("Estancia Sur", 20L))
        assertEquals(listOf("Campo B"), namesForB)
        assertEquals(1, totalB)
    }

    @Test
    fun sampleAreaNamesRecortaAlLimiteYReportaElTotalReal() {
        val parsed = ParsedAreaFile(
            areas = (1..5).map { areaEntry("Campo $it", "Estancia Sur", 10L) },
            lines = emptyList(), skippedPlacemarks = 0, truncated = false
        )
        val (names, total) = parsed.sampleAreaNames(FolderKey("Estancia Sur", 10L), limit = 3)
        assertEquals(listOf("Campo 1", "Campo 2", "Campo 3"), names)
        assertEquals(5, total)
    }
}
