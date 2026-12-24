package cl.bovinoapp.rumboaustral.ui.areas

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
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
import cl.bovinoapp.rumboaustral.gpx.AreaKmlExport
import cl.bovinoapp.rumboaustral.gpx.AreaReconcileStatus
import cl.bovinoapp.rumboaustral.gpx.ImportFormatException
import cl.bovinoapp.rumboaustral.gpx.KmlArchive
import cl.bovinoapp.rumboaustral.gpx.ParsedAreaFile
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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

    /** Deja [area] visible sin importar si ya lo estaba (ver docs/areas-georreferenciadas-diseno.md §9: "ver en el mapa"). */
    fun ensureVisible(area: Area) {
        if (area.visible) return
        viewModelScope.launch { areasRepository.setVisible(area.id, true) }
    }

    /**
     * Deja visibles todas las áreas de una colección sin importar su estado actual; no hace nada
     * si ya lo están todas, para no tocar `updatedAt` sin necesidad (ver "ver en el mapa" de una
     * colección entera, §9 del diseño).
     */
    fun ensureGroupVisible(zoneLabelId: Long?, items: List<AreaListItem>) {
        if (items.all { it.area.visible }) return
        viewModelScope.launch { areasRepository.setVisibleForZone(zoneLabelId, true) }
    }

    /**
     * Alterna la visibilidad de toda una colección a la vez (§9 del diseño: "visibilidad... por
     * colección"). [allVisible] es el estado actual (todas visibles) calculado por quien llama
     * sobre la lista ya agrupada: el nuevo valor es siempre el opuesto, así una colección con
     * visibilidad mixta queda enteramente visible en vez de enteramente oculta.
     */
    fun setGroupVisible(zoneLabelId: Long?, allVisible: Boolean) {
        viewModelScope.launch { areasRepository.setVisibleForZone(zoneLabelId, !allVisible) }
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

    /** Respaldo KMZ de TODAS las áreas (potreros y exclusiones, de cualquier colección) — ver §8 del diseño. */
    fun exportAreas(open: () -> OutputStream?) {
        if (_importing.value || _saving.value) return
        _saving.value = true
        viewModelScope.launch {
            try {
                val (count, kmlBytes) = withContext(Dispatchers.IO) {
                    val areas = areasRepository.observeAll().first()
                    val zoneNames = labelsRepository.observeAll().first().associate { it.id to it.name }
                    val entries = areas.map { area ->
                        AreaKmlExport.ExportEntry(
                            area = area,
                            ring = areasRepository.getVertices(area.id).map { it.latitude to it.longitude },
                            collectionName = area.zoneLabelId?.let { zoneNames[it] }
                        )
                    }
                    val out = open() ?: throw IOException("No se pudo crear el archivo")
                    val bytes = out.use { AreaKmlExport.exportKmz(entries, it) }
                    areas.size to bytes
                }
                val countText = when (count) {
                    0 -> "Respaldo creado (sin áreas)"
                    1 -> "1 área exportada"
                    else -> "$count áreas exportadas"
                }
                // Mismos límites que aplica AreaFileParser/KmlArchive al reimportar (cantidad de áreas y
                // tamaño del KML sin comprimir): un respaldo que ya los supera no se podría reimportar
                // completo, así que se avisa acá en vez de dejar que la persona lo descubra recién al
                // intentar restaurarlo (§7/§8 del diseño: nunca en silencio).
                val warnings = buildList {
                    if (count > AreaFileParser.MAX_ENTRIES) {
                        add("supera el máximo de ${AreaFileParser.MAX_ENTRIES} áreas que se puede reimportar de una vez")
                    }
                    if (kmlBytes > KmlArchive.MAX_FILE_BYTES) {
                        add("el KML sin comprimir supera los ${KmlArchive.MAX_FILE_BYTES / (1024 * 1024)} MB que se puede reimportar")
                    }
                }
                _message.value = if (warnings.isEmpty()) countText else "$countText — ${warnings.joinToString("; ")}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "No se pudo crear el respaldo"
            } finally {
                _saving.value = false
            }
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
        viewModelScope.launch { runImport(fileName, open) }
    }

    /**
     * Si hay otra importación en curso en cualquiera de sus fases: leyendo el archivo
     * (`importing`), esperando que se resuelva una colección ambigua (`pendingImport`), mostrando
     * la vista previa de reconciliación (`importPreview`) o guardando (`saving`).
     */
    private fun isImportBusy() =
        _importing.value || _saving.value || _pendingImport.value != null || _importPreview.value != null

    /**
     * Variante de [loadAreaImport] para un `Uri` recibido por "Abrir con"/"Compartir" desde otra
     * app (ver `ShareImportStore`/`MainActivity.handleIncomingShare`): la resolución del nombre
     * también corre en `viewModelScope`, no en el `LaunchedEffect` del composable que la dispara.
     * Si ese `LaunchedEffect` resolviera el nombre él mismo y recién después llamara a
     * [onAccepted] para consumir el pedido, consumirlo cambiaría `pendingShareImport` — una de
     * las claves de ese mismo `LaunchedEffect` — y Compose podría cancelarlo a mitad de camino,
     * perdiendo el archivo compartido en silencio. Acá [onAccepted] se llama de forma síncrona,
     * antes de que esta función retorne, así que el `LaunchedEffect` que la invoca nunca llega a
     * suspenderse esperando nada de esto.
     *
     * Si [isImportBusy] (ver ahí los cuatro estados que cuentan), no acepta el archivo: no llama
     * a [onAccepted], así que el pedido queda pendiente en el store tal cual estaba y el llamador
     * puede reintentar más tarde (el `LaunchedEffect` de `AreasListScreen` lo hace solo, con esos
     * mismos cuatro estados como clave).
     */
    fun loadAreaImportFromUri(resolver: ContentResolver, uri: Uri, onAccepted: () -> Unit) {
        if (isImportBusy()) return
        _importing.value = true
        onAccepted()
        viewModelScope.launch {
            runImport(resolveDisplayName(resolver, uri)) { resolver.openInputStream(uri) }
        }
    }

    /**
     * Nombre visible de [uri] para mostrarlo en la lista o en mensajes; único lugar que lo
     * resuelve (antes estaba duplicado entre acá y `AreasListScreen`). En hilo de IO, no el
     * principal: `query()` puede bloquear esperando a un `ContentProvider` lento, y si el `Uri`
     * ya no es accesible puede lanzar en vez de devolver `null` — el nombre es solo cosmético,
     * así que se cae a `lastPathSegment`/"archivo" en vez de tumbar la pantalla.
     */
    suspend fun resolveDisplayName(resolver: ContentResolver, uri: Uri): String =
        withContext(Dispatchers.IO) {
            try {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            } catch (e: Exception) {
                null
            }
        } ?: uri.lastPathSegment ?: "archivo"

    private suspend fun runImport(fileName: String, open: () -> InputStream?) {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    (open() ?: throw ImportFormatException("No se pudo abrir el archivo")).use { AreaFileParser.parse(it) }
                }
                if (parsed.areas.isEmpty() && parsed.lines.isEmpty()) {
                    _message.value = if (parsed.skippedPlacemarks > 0) {
                        "El archivo no tiene polígonos ni líneas (solo puntos u otra geometría; usa Puntos para importarlos)"
                    } else "El archivo no contiene polígonos ni líneas"
                    return
                }
                val existingZones = labelsRepository.observeAll().first().filter { it.kind == LabelKind.ZONE }
                val folderKeys = folderKeysOf(parsed)
                // Una CollectionResolution POR FolderKey, no por nombre: dos Folder homónimos del
                // mismo archivo (p. ej. el respaldo de dos Zonas que ya se llamaban igual) generan
                // dos preguntas independientes, para que el usuario pueda fusionar cada uno con una
                // Zona distinta en vez de una sola decisión compartida por nombre (ver FolderKey).
                val namesAlreadyDefaulted = HashSet<String>()
                val ambiguous = folderKeys.mapNotNull { key ->
                    val matches = existingZones.filter { it.name.trim().equals(key.name.trim(), ignoreCase = true) }
                    // Puede haber varias Zonas con el mismo nombre: se ofrecen todas, nunca solo la primera
                    // (si no, el usuario podría terminar fusionando con la que no quería — §7 del diseño).
                    if (matches.isEmpty()) return@mapNotNull null
                    // Solo el primer Folder con este nombre viene preseleccionado para fusionar (con la
                    // primera coincidencia); cualquier otro Folder homónimo arranca en "crear una
                    // colección nueva". Si ambos defaultearan al mismo match, aceptar sin revisar
                    // fusionaría a los dos en la misma Zona — justo lo que esta pantalla existe para
                    // evitar (§7 del diseño: nunca en silencio). Se normaliza igual que la búsqueda
                    // de `matches` (trim + sin distinguir mayúsculas): si no, "Estancia Sur" y
                    // "ESTANCIA SUR" se tratarían como nombres distintos y ambas filas, que en
                    // realidad comparten los mismos candidatos, defaultearían a fusionar.
                    val normalizedName = key.name.trim().lowercase()
                    val chosenByDefault = if (namesAlreadyDefaulted.add(normalizedName)) matches.first().id else null
                    CollectionResolution(key, matches, chosenByDefault)
                }
                if (ambiguous.isEmpty()) {
                    val (resolved, pending) = assignCollectionTargets(folderKeys, emptyMap())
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
                val folderKeys = folderKeysOf(pending.parsed)
                val byKey = resolutions.associateBy { it.folderKey }
                val (resolved, pendingCollections) = assignCollectionTargets(folderKeys, byKey)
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

    /** Todos los `Folder` (con nombre) que agrupan áreas o líneas del archivo, cada uno con su propia identidad (ver [FolderKey]). */
    private fun folderKeysOf(parsed: ParsedAreaFile): List<FolderKey> {
        val fromAreas = parsed.areas.mapNotNull { entry -> entry.collectionName?.let { FolderKey(it, entry.exportedZoneId) } }
        val fromLines = parsed.lines.mapNotNull { entry -> entry.collectionName?.let { FolderKey(it, null) } }
        return (fromAreas + fromLines).distinct()
    }

    /**
     * Decide, para cada `Folder` del archivo, si su colección ya existe (fusionar, id real y
     * positivo) o todavía no (marcador negativo único, a crear recién al confirmar la
     * importación — ver [AreaImportPreview.pendingCollections] y `confirmAreaImport`). No se
     * escribe nada en la base acá: así cancelar la vista previa no deja una Zona vacía creada de
     * más.
     *
     * La resolución del usuario ([resolutions]) es por [FolderKey] completo, no solo por nombre:
     * dos `Folder` homónimos cada uno tiene su propia [CollectionResolution] (ver `loadAreaImport`),
     * así que cada uno puede fusionarse con una Zona distinta, o uno fusionarse y el otro crear una
     * Zona nueva — nunca comparten la misma decisión solo por llamarse igual.
     */
    private fun assignCollectionTargets(
        folderKeys: List<FolderKey>,
        resolutions: Map<FolderKey, CollectionResolution>
    ): Pair<Map<FolderKey, Long?>, Map<Long, String>> {
        var nextPlaceholder = -1L
        val resolved = HashMap<FolderKey, Long?>()
        val pending = HashMap<Long, String>()
        for (key in folderKeys) {
            val choice = resolutions[key]
            if (choice != null && choice.chosenLabelId != null) {
                resolved[key] = choice.chosenLabelId
            } else {
                val placeholder = nextPlaceholder--
                resolved[key] = placeholder
                pending[placeholder] = key.name
            }
        }
        return resolved to pending
    }

    private suspend fun startPreview(
        fileName: String,
        parsed: ParsedAreaFile,
        resolvedByFolderKey: Map<FolderKey, Long?>,
        pendingCollections: Map<Long, String>
    ) {
        val plan = withContext(Dispatchers.Default) {
            AreaImportPlanner.plan(parsed, areasRepository.allWithGeometry()) { name, exportedZoneId ->
                name?.let { resolvedByFolderKey[FolderKey(it, exportedZoneId)] }
            }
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
                                description = candidate.entry.description,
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
