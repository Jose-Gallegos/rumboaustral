package cl.bovinoapp.rumboaustral.ui.areas

import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.Label
import cl.bovinoapp.rumboaustral.gpx.AreaImportPlan
import cl.bovinoapp.rumboaustral.gpx.AreaReconcileStatus
import cl.bovinoapp.rumboaustral.gpx.ParsedAreaFile

/**
 * Una colección (nombre de `Folder` del KML) cuyo nombre ya coincide con una o más Zonas
 * existentes: hay que preguntar con cuál fusionar, o si crear una nueva (§7 del diseño; nunca se
 * fusiona en silencio). [candidates] trae TODAS las Zonas homónimas (puede haber varias con el
 * mismo nombre); [chosenLabelId] es la elegida por el usuario para fusionar, o null para crear una
 * Zona nueva en vez de fusionar con ninguna.
 * Los nombres de `Folder` que NO coinciden con ninguna Zona no generan una de estas: se crean
 * directamente, no hay nada que decidir.
 */
data class CollectionResolution(
    val folderName: String,
    val candidates: List<Label>,
    val chosenLabelId: Long? = candidates.firstOrNull()?.id
)

/** Fase 1 de la importación: el archivo ya se leyó: falta resolver sus colecciones ambiguas antes de poder reconciliar. */
data class PendingAreaImport(val fileName: String, val parsed: ParsedAreaFile, val ambiguous: List<CollectionResolution>)

/**
 * Fase 2: vista previa ya reconciliada contra lo existente. [selectedAreas]/[selectedLines] son
 * índices sobre `plan.candidates`/`plan.lines`. [kindOverrides] son los cambios de clasificación
 * que el usuario hizo sobre la sugerencia de [plan] (índice de `plan.candidates` -> tipo elegido);
 * un índice sin entrada usa `plan.candidates[i].kind` tal cual.
 */
data class AreaImportPreview(
    val fileName: String,
    val plan: AreaImportPlan,
    val selectedAreas: Set<Int>,
    val selectedLines: Set<Int>,
    val kindOverrides: Map<Int, AreaKind> = emptyMap(),
    /**
     * Colecciones que todavía no existen (nombre de `Folder` sin una Zona homónima, o una
     * ambigua que el usuario eligió crear de nuevo en vez de fusionar): clave = el `zoneLabelId`
     * negativo de marcador que usan los candidatos de [plan] mientras no se confirma la
     * importación, valor = el nombre con el que crearla. Solo se crean de verdad al confirmar
     * (ver `AreasViewModel.confirmAreaImport`), nunca antes: cancelar la vista previa no debe
     * dejar una Zona vacía en la base.
     */
    val pendingCollections: Map<Long, String> = emptyMap(),
    /**
     * Índices (sobre `plan.candidates`) cuyo estado efectivo es [AreaReconcileStatus.UPDATE] y el
     * usuario eligió conservar el área existente e importar el polígono del archivo como una
     * nueva aparte, en vez de reemplazarla (§7 del diseño). Un índice sin entrada aquí reemplaza
     * por defecto, igual que antes.
     */
    val keepExistingOverrides: Set<Int> = emptySet()
) {
    fun kindFor(index: Int): AreaKind = kindOverrides[index] ?: plan.candidates[index].kind

    /**
     * El estado real a mostrar/usar, considerando [kindOverrides]: se recalcula a partir de
     * [AreaImportCandidate.matchedKind]/[AreaImportCandidate.geometryMatchesExisting] en vez de
     * solo poder degradar IDENTICAL a UPDATE — así, si el usuario cambia el tipo y después lo
     * vuelve a dejar como el del área existente, vuelve a quedar IDENTICAL (y no se queda
     * marcado como actualización para siempre, ver §7 del diseño).
     */
    fun statusFor(index: Int): AreaReconcileStatus {
        val candidate = plan.candidates[index]
        if (candidate.matchedAreaId == null) return AreaReconcileStatus.NEW
        return if (candidate.geometryMatchesExisting && kindFor(index) == candidate.matchedKind) {
            AreaReconcileStatus.IDENTICAL
        } else {
            AreaReconcileStatus.UPDATE
        }
    }

    /** Si [index] replace al área existente ([AreaReconcileStatus.UPDATE]) en vez de conservarla aparte. */
    fun replacesExisting(index: Int): Boolean = index !in keepExistingOverrides
}
