package cl.bovinoapp.rumboaustral.gpx

import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.ExistingAreaGeometry
import cl.bovinoapp.rumboaustral.geo.isValidPolygon
import cl.bovinoapp.rumboaustral.geo.ringsEquivalent

/** Cómo quedó clasificado un polígono del archivo frente a lo que ya existe en su colección (§7 del diseño). */
enum class AreaReconcileStatus {
    /** No hay ningún área con ese nombre en la colección resuelta: se crearía. */
    NEW,
    /** Mismo nombre, misma geometría (normalizada) y mismo tipo: se omite por defecto, no se duplica. */
    IDENTICAL,
    /** Mismo nombre pero geometría distinta, o misma geometría con el tipo cambiado (PADDOCK/EXCLUSION). */
    UPDATE
}

/**
 * Un polígono del archivo ya reconciliado contra lo existente. [kind] es la clasificación
 * propuesta (explícita del archivo, o sugerida por nombre, o PADDOCK por defecto) — la UI deja
 * cambiarla antes de confirmar, nunca se asume en silencio (§7). [matchedAreaId] es el área que se
 * reemplazaría si [status] es [AreaReconcileStatus.UPDATE] o [AreaReconcileStatus.IDENTICAL].
 * [matchedKind]/[geometryMatchesExisting] describen esa área emparejada (si hay una): la UI los usa
 * para recalcular el estado cuando el usuario cambia la clasificación propuesta (ver
 * `AreaImportPreview.statusFor`), sin asumir que solo se puede pasar de IDENTICAL a UPDATE — restaurar
 * el tipo original también debe volver a IDENTICAL si la geometría ya coincidía.
 */
data class AreaImportCandidate(
    val entry: RawAreaEntry,
    val zoneLabelId: Long?,
    val kind: AreaKind,
    val status: AreaReconcileStatus,
    val matchedAreaId: Long?,
    val matchedKind: AreaKind? = null,
    val geometryMatchesExisting: Boolean = false
)

data class InvalidAreaEntry(val label: String, val reason: String)

data class LineImportCandidate(val entry: RawLineEntry)

data class AreaImportPlan(
    val candidates: List<AreaImportCandidate>,
    val lines: List<LineImportCandidate>,
    val invalid: List<InvalidAreaEntry>,
    val truncated: Boolean
)

/**
 * Reconcilia los polígonos leídos de un archivo contra las áreas que ya existen, para no duplicar
 * al reimportar un KML actualizado (§7 del diseño). Lógica pura (sin Android/Room): quien llama ya
 * resolvió qué colección (`zoneLabelId`) corresponde a cada `Folder` del archivo —
 * ver [resolveZoneLabelId] — porque esa decisión (fusionar o crear una Zona nueva) necesita
 * preguntarle al usuario antes de poder comparar. [resolveZoneLabelId] recibe también
 * `exportedZoneId` ([RawAreaEntry.exportedZoneId]) para que quien llama pueda distinguir, dentro
 * del mismo archivo, dos `Folder` con el mismo nombre pero que en el origen eran colecciones
 * distintas (ver [AreaKmlExport]) — nunca se funden en una sola por compartir nombre.
 */
object AreaImportPlanner {
    /** Mismo umbral que separa "potreros distintos" de "el mismo con jitter de redigitalización". */
    const val GEOMETRY_TOLERANCE_METERS = 2.0

    /** Una entrada ya validada, a la espera de reconciliar contra [ExistingAreaGeometry.id]s libres. */
    private class Prepared(val entry: RawAreaEntry, val zoneLabelId: Long?, val kind: AreaKind) {
        var status: AreaReconcileStatus? = null
        var matchedId: Long? = null
        var matchedKind: AreaKind? = null
        var geometryMatchesExisting: Boolean = false
    }

    fun plan(
        file: ParsedAreaFile,
        existing: List<ExistingAreaGeometry>,
        resolveZoneLabelId: (name: String?, exportedZoneId: Long?) -> Long?
    ): AreaImportPlan {
        val invalid = mutableListOf<InvalidAreaEntry>()
        val prepared = mutableListOf<Prepared>()

        for (entry in file.areas) {
            if (entry.problem != null || entry.ring == null) {
                invalid += InvalidAreaEntry(entry.name.ifBlank { entry.label }, entry.problem ?: "Inválido")
                continue
            }
            // Mismas reglas que al crear/editar un área a mano (§4 del diseño): un polígono degenerado del
            // archivo (vértices repetidos, colineales, que se cruza a sí mismo, superficie ~0) se rechaza acá,
            // no se guarda en silencio con una geometría inválida.
            if (!isValidPolygon(entry.ring)) {
                invalid += InvalidAreaEntry(entry.name.ifBlank { entry.label }, "Geometría inválida (polígono degenerado)")
                continue
            }
            val zoneLabelId = resolveZoneLabelId(entry.collectionName, entry.exportedZoneId)
            val kind = entry.explicitKind ?: if (entry.suggestsExclusionByName) AreaKind.EXCLUSION else AreaKind.PADDOCK
            prepared += Prepared(entry, zoneLabelId, kind)
        }

        // Tres pasadas GLOBALES (no una por entrada, de izquierda a derecha): si se decidiera
        // candidato por candidato en una sola pasada, una entrada sin una coincidencia exacta
        // podía reclamar primero (como "posible actualización", el único candidato libre que
        // encontraba) el área que en realidad era la coincidencia exacta de una entrada
        // posterior con el mismo nombre, y esa entrada posterior terminaba sobrescribiendo el
        // área equivocada. Priorizar los idénticos en una pasada aparte, para TODAS las entradas
        // antes de asignar cualquier "posible actualización", evita ese robo de coincidencias.
        val claimed = HashSet<Long>()
        fun sameNamePool(p: Prepared) = existing.filter {
            it.zoneLabelId == p.zoneLabelId && it.id !in claimed && it.name.trim() == p.entry.name.trim()
        }

        for (p in prepared) {
            val identical = sameNamePool(p).firstOrNull { it.kind == p.kind && ringsEquivalent(it.ring, p.entry.ring!!, GEOMETRY_TOLERANCE_METERS) }
            if (identical != null) {
                claimed += identical.id
                p.status = AreaReconcileStatus.IDENTICAL
                p.matchedId = identical.id
                p.matchedKind = identical.kind
                p.geometryMatchesExisting = true
            }
        }
        for (p in prepared) {
            if (p.status != null) continue
            val sameShape = sameNamePool(p).firstOrNull { ringsEquivalent(it.ring, p.entry.ring!!, GEOMETRY_TOLERANCE_METERS) }
            if (sameShape != null) {
                claimed += sameShape.id
                p.status = AreaReconcileStatus.UPDATE
                p.matchedId = sameShape.id
                p.matchedKind = sameShape.kind
                p.geometryMatchesExisting = true
            }
        }
        for (p in prepared) {
            if (p.status != null) continue
            val pool = sameNamePool(p)
            if (pool.isEmpty()) {
                p.status = AreaReconcileStatus.NEW
            } else {
                val matched = pool.first()
                claimed += matched.id
                p.status = AreaReconcileStatus.UPDATE
                p.matchedId = matched.id
                p.matchedKind = matched.kind
                // Acá no se buscó por geometría (es el último recurso, el único candidato libre con ese
                // nombre): igual se calcula, para que la UI pueda reconocer si en realidad sí coincide
                // (solo el tipo estaba distinto) al recalcular el estado tras un cambio de clasificación.
                p.geometryMatchesExisting = ringsEquivalent(matched.ring, p.entry.ring!!, GEOMETRY_TOLERANCE_METERS)
            }
        }

        val candidates = prepared.map { p ->
            AreaImportCandidate(p.entry, p.zoneLabelId, p.kind, p.status!!, p.matchedId, p.matchedKind, p.geometryMatchesExisting)
        }
        val lines = mutableListOf<LineImportCandidate>()
        for (line in file.lines) {
            if (line.problem != null) invalid += InvalidAreaEntry(line.name.ifBlank { "Línea" }, line.problem)
            else lines += LineImportCandidate(line)
        }
        return AreaImportPlan(candidates, lines, invalid, file.truncated)
    }
}
