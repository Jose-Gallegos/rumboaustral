package cl.bovinoapp.rumboaustral.ui.areas

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AppDatabase
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.AreaStyleDefaults
import cl.bovinoapp.rumboaustral.data.AreasRepository
import cl.bovinoapp.rumboaustral.data.LABEL_PALETTE
import cl.bovinoapp.rumboaustral.data.Label
import cl.bovinoapp.rumboaustral.data.LabelKind
import cl.bovinoapp.rumboaustral.data.LabelsRepository
import cl.bovinoapp.rumboaustral.data.TracksRepository
import cl.bovinoapp.rumboaustral.data.computeUsefulAreas
import cl.bovinoapp.rumboaustral.gpx.AreaFileParser
import cl.bovinoapp.rumboaustral.gpx.AreaImportPlanner
import cl.bovinoapp.rumboaustral.gpx.AreaReconcileStatus
import cl.bovinoapp.rumboaustral.gpx.ImportFormatException
import cl.bovinoapp.rumboaustral.gpx.ParsedAreaFile
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Un área con su superficie ya calculada para la lista — ver docs/areas-georreferenciadas-diseno.md
 * §9, punto 6. [usefulHectares]/[excludedHectares] solo existen para un potrero con colección (ver
 * [computeUsefulAreas]); para una exclusión, o un potrero sin colección, quedan en null.
 */
data class AreaListItem(
    val area: Area,
    val totalHectares: Double?,
    val usefulHectares: Double?,
    val excludedHectares: Double?
)

class AreasViewModel(
    private val database: AppDatabase,
    private val areasRepository: AreasRepository,
    private val labelsRepository: LabelsRepository,
    private val tracksRepository: TracksRepository
) : ViewModel() {

    val zoneLabels: StateFlow<List<Label>> = labelsRepository.observeAll()
        .map { labels -> labels.filter { it.kind == LabelKind.ZONE } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Geometría por área, cacheada por (id, geometryUpdatedAt) — igual que el caché de
    // `AreaPolygonsEffect` en el mapa (ver PolygonLayer.kt): un cambio que no toca la geometría
    // (p. ej. alternar `visible`, o editar nombre/estilo) no debe volver a pedirle los vértices a
    // la base de datos a cada área. `observeAll()` tiene un único colector (este `stateIn`), así
    // que no hace falta sincronizar el acceso a este mapa mutable.
    private val verticesCache = HashMap<Long, Pair<Long, List<Pair<Double, Double>>>>()

    private suspend fun verticesFor(area: Area): List<Pair<Double, Double>> {
        val cached = verticesCache[area.id]
        if (cached != null && cached.first == area.geometryUpdatedAt) return cached.second
        val vertices = areasRepository.getVertices(area.id).map { it.latitude to it.longitude }
        verticesCache[area.id] = area.geometryUpdatedAt to vertices
        return vertices
    }

    // Ver AreaMetricsCache: evita recalcular las intersecciones JTS de computeUsefulAreas en
    // cada emisión cuando ninguna geometría cambió (alternar `visible`, renombrar, cambiar
    // estilo).
    private val metricsCache = AreaMetricsCache()

    /** Superficie de cada área, calculada fuera del hilo principal (misma idea que `MapViewModel.markers`). */
    val items: StateFlow<List<AreaListItem>> = areasRepository.observeAll()
        .map { areas ->
            verticesCache.keys.retainAll(areas.map { it.id }.toSet())
            metricsCache.compute(areas) { area -> verticesFor(area) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleVisible(area: Area) {
        viewModelScope.launch { areasRepository.toggleVisible(area.id) }
    }

    fun delete(area: Area) {
        viewModelScope.launch { areasRepository.delete(area.id) }
    }

    fun saveDetails(
        area: Area,
        name: String,
        description: String,
        kind: AreaKind,
        zoneLabelId: Long?,
        strokeColor: Int,
        fillColor: Int
    ) {
        viewModelScope.launch {
            areasRepository.updateDetails(
                area.copy(
                    name = name,
                    description = description,
                    kind = kind,
                    zoneLabelId = zoneLabelId,
                    strokeColor = strokeColor,
                    fillColor = fillColor
                )
            )
        }
    }

    // --- Importación KML/KMZ (ver docs/areas-georreferenciadas-diseno.md §7) ---

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun consumeMessage() {
        _message.value = null
    }

    /** Fase 1 (colecciones ambiguas), pendiente de confirmar; null si no hace falta o no hay nada cargado. */
    private val _pendingImport = MutableStateFlow<PendingAreaImport?>(null)
    val pendingImport: StateFlow<PendingAreaImport?> = _pendingImport

    /** Fase 2 (reconciliación ya calculada), pendiente de confirmar. */
    private val _importPreview = MutableStateFlow<AreaImportPreview?>(null)
    val importPreview: StateFlow<AreaImportPreview?> = _importPreview

    /** Lee el archivo y, si hace falta, prepara la resolución de colecciones; si no, va directo a la vista previa. */
    fun loadAreaImport(fileName: String, open: () -> InputStream?) {
        if (_importing.value) return
        _importing.value = true
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    (open() ?: throw ImportFormatException("No se pudo abrir el archivo")).use { AreaFileParser.parse(it) }
                }
                if (parsed.areas.isEmpty() && parsed.lines.isEmpty()) {
                    _message.value = if (parsed.skippedPlacemarks > 0) {
                        "El archivo no tiene polígonos ni líneas (solo puntos u otra geometría; usa Puntos para importarlos)"
                    } else "El archivo no contiene polígonos ni líneas"
                    return@launch
                }
                val existingZones = labelsRepository.observeAll().first().filter { it.kind == LabelKind.ZONE }
                val folderNames = (parsed.areas.mapNotNull { it.collectionName } + parsed.lines.mapNotNull { it.collectionName }).distinct()
                val ambiguous = folderNames.mapNotNull { name ->
                    val matches = existingZones.filter { it.name.trim().equals(name.trim(), ignoreCase = true) }
                    // Puede haber varias Zonas con el mismo nombre: se ofrecen todas, nunca solo la primera
                    // (si no, el usuario podría terminar fusionando con la que no quería — §7 del diseño).
                    if (matches.isEmpty()) null else CollectionResolution(name, matches)
                }
                if (ambiguous.isEmpty()) {
                    val (resolved, pending) = assignCollectionTargets(folderNames, emptyMap())
                    startPreview(fileName, parsed, resolved, pending)
                } else {
                    _pendingImport.value = PendingAreaImport(fileName, parsed, ambiguous)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ImportFormatException) {
                _message.value = e.message
            } catch (e: Exception) {
                _message.value = "No se pudo leer el archivo"
            } finally {
                _importing.value = false
            }
        }
    }

    fun dismissPendingImport() {
        _pendingImport.value = null
    }

    /** Confirma la fase 1 y pasa a la vista previa de reconciliación; las colecciones nuevas todavía no se crean. */
    fun confirmCollections(resolutions: List<CollectionResolution>) {
        val pending = _pendingImport.value ?: return
        if (_importing.value) return
        _importing.value = true
        viewModelScope.launch {
            try {
                val folderNames = (pending.parsed.areas.mapNotNull { it.collectionName } + pending.parsed.lines.mapNotNull { it.collectionName }).distinct()
                val byName = resolutions.associateBy { it.folderName }
                val (resolved, pendingCollections) = assignCollectionTargets(folderNames, byName)
                _pendingImport.value = null
                startPreview(pending.fileName, pending.parsed, resolved, pendingCollections)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo preparar la vista previa"
            } finally {
                _importing.value = false
            }
        }
    }

    /**
     * Decide, para cada nombre de `Folder`, si su colección ya existe (fusionar, id real y
     * positivo) o todavía no (marcador negativo único, a crear recién al confirmar la
     * importación — ver [AreaImportPreview.pendingCollections] y `confirmAreaImport`). No se
     * escribe nada en la base acá: así cancelar la vista previa no deja una Zona vacía creada de
     * más.
     */
    private fun assignCollectionTargets(
        folderNames: List<String>,
        resolutions: Map<String, CollectionResolution>
    ): Pair<Map<String, Long?>, Map<Long, String>> {
        var nextPlaceholder = -1L
        val resolved = HashMap<String, Long?>()
        val pending = HashMap<Long, String>()
        for (name in folderNames) {
            val choice = resolutions[name]
            if (choice != null && choice.chosenLabelId != null) {
                resolved[name] = choice.chosenLabelId
            } else {
                val placeholder = nextPlaceholder--
                resolved[name] = placeholder
                pending[placeholder] = name
            }
        }
        return resolved to pending
    }

    private suspend fun startPreview(
        fileName: String,
        parsed: ParsedAreaFile,
        resolvedByFolderName: Map<String, Long?>,
        pendingCollections: Map<Long, String>
    ) {
        val plan = withContext(Dispatchers.Default) {
            AreaImportPlanner.plan(parsed, areasRepository.allWithGeometry()) { folder -> folder?.let { resolvedByFolderName[it] } }
        }
        if (plan.candidates.isEmpty() && plan.lines.isEmpty()) {
            _message.value = if (plan.invalid.isEmpty()) "El archivo no contiene polígonos ni líneas válidos"
            else "No se encontraron polígonos válidos (${plan.invalid.size} omitidos)"
            return
        }
        // Igual que al importar puntos: nuevos y "posible actualización" van preseleccionados; los idénticos
        // no, para no duplicar nada por accidente al reimportar (§7 del diseño).
        val preselected = plan.candidates.indices.filter { plan.candidates[it].status != AreaReconcileStatus.IDENTICAL }.toSet()
        _importPreview.value = AreaImportPreview(fileName, plan, preselected, plan.lines.indices.toSet(), pendingCollections = pendingCollections)
    }

    fun toggleImportArea(index: Int) {
        _importPreview.update { p -> p?.copy(selectedAreas = if (index in p.selectedAreas) p.selectedAreas - index else p.selectedAreas + index) }
    }

    fun toggleImportLine(index: Int) {
        _importPreview.update { p -> p?.copy(selectedLines = if (index in p.selectedLines) p.selectedLines - index else p.selectedLines + index) }
    }

    fun setImportKind(index: Int, kind: AreaKind) {
        _importPreview.update { p ->
            if (p == null) return@update null
            val wasIdentical = p.statusFor(index) == AreaReconcileStatus.IDENTICAL
            val updated = p.copy(kindOverrides = p.kindOverrides + (index to kind))
            val isIdenticalNow = updated.statusFor(index) == AreaReconcileStatus.IDENTICAL
            when {
                // Deja de ser "idéntico" (misma geometría, otro tipo es una actualización, no un
                // duplicado — ver AreaImportPreview.statusFor): hay que seleccionarlo, si no el
                // cambio de tipo se perdería en silencio al confirmar porque un idéntico no viene
                // preseleccionado (§7 del diseño).
                wasIdentical && !isIdenticalNow -> updated.copy(selectedAreas = updated.selectedAreas + index)
                // Vuelve a ser "idéntico" (p. ej. el usuario restauró el tipo original): se retira
                // la selección automática, para no reemplazar sin necesidad al confirmar una
                // geometría que la tolerancia de comparación ya considera equivalente.
                !wasIdentical && isIdenticalNow -> updated.copy(selectedAreas = updated.selectedAreas - index)
                else -> updated
            }
        }
    }

    /** Para un candidato UPDATE: si reemplaza el área existente (por defecto) o la conserva e importa el polígono del archivo aparte (§7 del diseño). */
    fun setKeepExisting(index: Int, keepExisting: Boolean) {
        _importPreview.update { p ->
            p?.copy(keepExistingOverrides = if (keepExisting) p.keepExistingOverrides + index else p.keepExistingOverrides - index)
        }
    }

    fun dismissAreaImportPreview() {
        _importPreview.value = null
    }

    /**
     * Guarda la importación entera (colecciones nuevas, áreas y líneas) en una única transacción
     * de base de datos: si algo falla a mitad de camino (p. ej. una línea inválida), no queda
     * nada parcialmente importado, y reintentar no puede duplicar lo que sí se había guardado.
     */
    fun confirmAreaImport() {
        if (_saving.value) return
        val preview = _importPreview.value ?: return
        _saving.value = true
        viewModelScope.launch {
            try {
                var areaCount = 0
                var lineCount = 0
                database.withTransaction {
                    // Las colecciones pendientes (marcador negativo, ver assignCollectionTargets) recién se
                    // crean acá, dentro de la misma transacción: si algo después falla, la Zona nueva también
                    // se revierte, y nunca queda una Zona vacía por haberla creado antes de confirmar.
                    val existingLabelCount = labelsRepository.observeAll().first().size
                    val createdCollections = HashMap<Long, Long>()
                    suspend fun resolveZoneLabelId(id: Long?): Long? {
                        if (id == null || id > 0) return id
                        return createdCollections.getOrPut(id) {
                            val name = preview.pendingCollections.getValue(id)
                            val color = LABEL_PALETTE[(existingLabelCount + createdCollections.size) % LABEL_PALETTE.size]
                            labelsRepository.create(LabelKind.ZONE, name, color)
                        }
                    }

                    val creates = mutableListOf<Pair<Area, List<Pair<Double, Double>>>>()
                    val updates = mutableListOf<Triple<Long, AreaKind, List<Pair<Double, Double>>>>()
                    for (index in preview.selectedAreas) {
                        val candidate = preview.plan.candidates[index]
                        val ring = candidate.entry.ring ?: continue
                        val kind = preview.kindFor(index)
                        val status = preview.statusFor(index)
                        // Un UPDATE que el usuario marcó "conservar e importar aparte" no reemplaza el
                        // área existente: se crea como una nueva, igual que un NEW (§7 del diseño).
                        val createsNew = status == AreaReconcileStatus.NEW ||
                            (status == AreaReconcileStatus.UPDATE && !preview.replacesExisting(index))
                        if (createsNew) {
                            creates += Area(
                                name = candidate.entry.name,
                                kind = kind,
                                zoneLabelId = resolveZoneLabelId(candidate.zoneLabelId),
                                strokeColor = AreaStyleDefaults.strokeColorFor(kind),
                                fillColor = AreaStyleDefaults.fillColorFor(kind)
                            ) to ring
                        } else {
                            candidate.matchedAreaId?.let { updates += Triple(it, kind, ring) }
                        }
                    }
                    areasRepository.importReconciled(creates, updates)
                    areaCount = creates.size + updates.size

                    for (index in preview.selectedLines) {
                        val line = preview.plan.lines[index].entry
                        tracksRepository.importLine(line.name.ifBlank { "Línea importada" }, line.points)
                        lineCount++
                    }
                }
                _importPreview.value = null
                _message.value = buildString {
                    append(if (areaCount == 1) "1 área importada" else "$areaCount áreas importadas")
                    if (lineCount > 0) append(if (lineCount == 1) " y 1 línea" else " y $lineCount líneas")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo completar la importación"
            } finally {
                _saving.value = false
            }
        }
    }
}
