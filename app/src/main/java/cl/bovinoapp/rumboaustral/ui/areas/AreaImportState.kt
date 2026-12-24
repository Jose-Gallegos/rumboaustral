package cl.bovinoapp.rumboaustral.ui.areas

import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.Label
import cl.bovinoapp.rumboaustral.gpx.AreaImportPlan
import cl.bovinoapp.rumboaustral.gpx.AreaReconcileStatus
import cl.bovinoapp.rumboaustral.gpx.ParsedAreaFile

/**
 * Identidad de un `Folder` dentro de UN archivo: [name] es lo único que ve el usuario (y lo único
 * que importa para resolverlo contra una Zona existente), pero dos `Folder` homónimos con
 * distinto [exportedZoneId] (ver `RawAreaEntry.exportedZoneId`) son colecciones distintas del
 * origen — por ejemplo, el respaldo de dos Zonas que ya se llamaban igual antes de exportarlas — y
 * no deben fundirse en una sola al reimportar, ni siquiera al "fusionar con una Zona existente":
 * cada [FolderKey] se resuelve de forma independiente (ver [CollectionResolution]).
 */
data class FolderKey(val name: String, val exportedZoneId: Long?)

/**
 * Un `Folder` del KML (identificado por [folderKey], no solo por su nombre) cuyo nombre ya
 * coincide con una o más Zonas existentes: hay que preguntar con cuál fusionar, o si crear una
 * nueva (§7 del diseño; nunca se fusiona en silencio). [candidates] trae TODAS las Zonas
 * homónimas (puede haber varias con el mismo nombre); [chosenLabelId] es la elegida por el
 * usuario para fusionar, o null para crear una Zona nueva en vez de fusionar con ninguna.
 * Dos `Folder` homónimos del mismo archivo generan una [CollectionResolution] cada uno (ver
 * [FolderKey]): el usuario decide la fusión de cada uno por separado, en vez de una sola decisión
 * compartida por nombre que podría fundirlos en la misma Zona sin que lo pidiera.
 * Los nombres de `Folder` que NO coinciden con ninguna Zona no generan una de estas: se crean
 * directamente, no hay nada que decidir.
 */
data class CollectionResolution(
    val folderKey: FolderKey,
    val candidates: List<Label>,
    /**
     * Quien arma la lista completa de [PendingAreaImport.ambiguous] (ver `AreasViewModel.loadAreaImport`)
     * decide este valor explícitamente, sin depender de este default: si dos `Folder` homónimos
     * comparten los mismos [candidates], que ambos cayeran en `candidates.firstOrNull()?.id` por
     * defecto fusionaría a los dos con la misma Zona en cuanto el usuario aceptara sin revisar. El
     * default solo sirve para el caso simple (un único `Folder` con ese nombre) y para construir uno
     * suelto en un test.
     */
    val chosenLabelId: Long? = candidates.firstOrNull()?.id
) {
    val folderName: String get() = folderKey.name
}

/** Fase 1 de la importación: el archivo ya se leyó: falta resolver sus colecciones ambiguas antes de poder reconciliar. */
data class PendingAreaImport(val fileName: String, val parsed: ParsedAreaFile, val ambiguous: List<CollectionResolution>)

/**
 * Algunos nombres de área de este `Folder` (hasta [limit], con el total real), para que la UI
 * pueda mostrar a qué corresponde cada [FolderKey] cuando hay varios homónimos en el mismo
 * archivo — ver `AreaCollectionsDialog`. Sin esto, dos filas que se llaman igual ("Estancia Sur")
 * solo se distinguen por un número de posición, que no dice nada sobre a qué potreros corresponde
 * cada una.
 */
fun ParsedAreaFile.sampleAreaNames(key: FolderKey, limit: Int = 3): Pair<List<String>, Int> {
    val names = areas
        .filter { it.collectionName == key.name && it.exportedZoneId == key.exportedZoneId }
        .map { it.name }
        .filter { it.isNotBlank() }
    return names.take(limit) to names.size
}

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
