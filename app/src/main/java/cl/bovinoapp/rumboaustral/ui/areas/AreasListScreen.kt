package cl.bovinoapp.rumboaustral.ui.areas

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomInMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cl.bovinoapp.rumboaustral.AppContainer
import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.LABEL_PALETTE
import cl.bovinoapp.rumboaustral.data.Label
import cl.bovinoapp.rumboaustral.ui.areasViewModelFactory
import cl.bovinoapp.rumboaustral.ui.labels.ColorDot
import kotlinx.coroutines.launch

/**
 * Pantalla "Áreas" (ver docs/areas-georreferenciadas-diseno.md §8/§9, punto 6): lista los potreros
 * y zonas de exclusión agrupados por colección (Zona/estancia), con su superficie útil, y permite
 * editar nombre, descripción, tipo, colección y estilo, o eliminar cada una. La creación y la
 * edición de la geometría siguen ocurriendo en el mapa (§9.5); acá solo se gestionan sus datos.
 *
 * Punto 9 del plan ("Pulido: visibilidad individual/por colección, encuadre de cámara"): el
 * encabezado de cada colección suma un interruptor que oculta o muestra todas sus áreas de una
 * vez, y tanto cada área como cada colección tienen un botón "ver en el mapa" que la deja visible
 * y le pide a [MapScreen][cl.bovinoapp.rumboaustral.ui.map.MapScreen] encuadrar la cámara sobre
 * ella (mismo patrón que "ver en el mapa" ya usa para un recorrido, ver `MapStateStore.showTrack`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AreasListScreen(container: AppContainer, onShowAreaOnMap: () -> Unit) {
    val viewModel: AreasViewModel = viewModel(factory = areasViewModelFactory(container))
    val items by viewModel.items.collectAsState()
    val zoneLabels by viewModel.zoneLabels.collectAsState()
    var areaToEdit by remember { mutableStateOf<Area?>(null) }
    var areaToDelete by remember { mutableStateOf<Area?>(null) }

    val groups = remember(items, zoneLabels) { groupAreaListItems(items, zoneLabels) }

    val context = LocalContext.current
    val pendingImport by viewModel.pendingImport.collectAsState()
    val importPreview by viewModel.importPreview.collectAsState()
    val importing by viewModel.importing.collectAsState()
    val saving by viewModel.saving.collectAsState()
    val message by viewModel.message.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) coroutineScope.launch { importAreasFromUri(context, viewModel, uri) }
    }
    // KML/KMZ recibido por "Abrir con"/"Compartir" desde otra app (ver
    // MainActivity.handleIncomingShare y ShareImportStore). loadAreaImportFromUri decide si lo
    // acepta y, si lo hace, consume el pedido de forma síncrona (antes de que esta corrutina
    // llegue a suspenderse): así, si cambia shareImportQueue (clave de este mismo
    // LaunchedEffect) al consumirlo, no hay nada en vuelo que Compose pueda cancelar a mitad de
    // camino y perder. Las cuatro fases de una importación (importing/saving/pendingImport/
    // importPreview) entran como clave para que, si está ocupado, se reintente solo apenas
    // termine la que esté en curso, en vez de descartar el archivo compartido. La cola (no un
    // único pendiente) admite que lleguen varios "Compartir" seguidos sin que el siguiente pise
    // al anterior; acá solo se procesa el primero de la cola a la vez.
    val shareImportQueue by container.shareImportStore.queue.collectAsState()
    LaunchedEffect(shareImportQueue, importing, saving, pendingImport, importPreview) {
        val uri = shareImportQueue.firstOrNull() ?: return@LaunchedEffect
        viewModel.loadAreaImportFromUri(context.contentResolver, uri) {
            container.shareImportStore.consumeFirst()
        }
    }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.google-earth.kmz")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportAreas { context.contentResolver.openOutputStream(uri, "wt") }
    }
    pendingImport?.let { pending ->
        AreaCollectionsDialog(
            pending = pending,
            busy = importing,
            onConfirm = viewModel::confirmCollections,
            onDismiss = viewModel::dismissPendingImport
        )
    }
    importPreview?.let { preview ->
        AreaImportPreviewDialog(
            preview = preview,
            saving = saving,
            onToggleArea = viewModel::toggleImportArea,
            onToggleLine = viewModel::toggleImportLine,
            onSetKind = viewModel::setImportKind,
            onSetKeepExisting = viewModel::setKeepExisting,
            onConfirm = viewModel::confirmAreaImport,
            onDismiss = viewModel::dismissAreaImportPreview
        )
    }

    areaToDelete?.let { area ->
        AlertDialog(
            onDismissRequest = { areaToDelete = null },
            title = { Text("Eliminar \"${area.name}\"") },
            text = { Text("Esta acción no se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(area)
                    areaToDelete = null
                }) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { areaToDelete = null }) { Text("Cancelar") } }
        )
    }

    areaToEdit?.let { area ->
        AreaEditDialog(
            area = area,
            zoneLabels = zoneLabels,
            onDismiss = { areaToEdit = null },
            onSave = { name, description, kind, zoneLabelId, strokeColor, fillColor ->
                viewModel.saveDetails(area, name, description, kind, zoneLabelId, strokeColor, fillColor)
                areaToEdit = null
            }
        )
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Áreas") }) },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Row(modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)) {
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    enabled = !importing && !saving
                ) {
                    Icon(Icons.Filled.FileOpen, contentDescription = null)
                    Text(if (importing) "Procesando…" else "Importar archivo", modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedButton(
                    onClick = {
                        val date = java.time.LocalDate.now()
                        exportPicker.launch("rumbo-austral-areas-$date.kmz")
                    },
                    enabled = !importing && !saving && items.isNotEmpty(),
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    Icon(Icons.Filled.SaveAlt, contentDescription = null)
                    Text("Exportar KMZ", modifier = Modifier.padding(start = 8.dp))
                }
            }
            if (items.isEmpty()) {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Text("Todavía no creaste ningún área. Usa el botón de dibujar en el mapa o importa un archivo para empezar.")
                }
                return@Scaffold
            }
            LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                groups.forEach { group ->
                item(key = "header-${group.zoneLabelId}") {
                    // El color de la Zona distingue dos colecciones homónimas (mismo nombre,
                    // distinto id) también acá, no solo al agrupar.
                    val allVisible = group.items.all { it.area.visible }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                    ) {
                        group.color?.let { ColorDot(it, 14) }
                        Text(
                            group.title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        // Si la colección queda con visibilidad mixta, alternar la deja toda
                        // visible (no toda oculta) — ver AreasViewModel.setGroupVisible.
                        IconButton(onClick = { viewModel.setGroupVisible(group.zoneLabelId, allVisible) }) {
                            Icon(
                                if (allVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = if (allVisible) "Ocultar colección del mapa" else "Mostrar colección en el mapa"
                            )
                        }
                        IconButton(onClick = {
                            viewModel.ensureGroupVisible(group.zoneLabelId, group.items)
                            container.mapStateStore.fitAreaCollection(group.zoneLabelId)
                            onShowAreaOnMap()
                        }) {
                            Icon(Icons.Filled.ZoomInMap, contentDescription = "Ver colección en el mapa")
                        }
                    }
                }
                items(group.items, key = { it.area.id }) { item ->
                    val area = item.area
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ColorDot(area.strokeColor, 16)
                                Text(
                                    area.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(start = 8.dp).weight(1f)
                                )
                            }
                            Text(
                                if (area.kind == AreaKind.PADDOCK) "Potrero" else "Zona de exclusión",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(hectaresText(item), style = MaterialTheme.typography.bodyMedium)
                            if (area.description.isNotBlank()) {
                                Text(area.description, style = MaterialTheme.typography.bodySmall)
                            }
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                IconButton(onClick = {
                                    viewModel.ensureVisible(area)
                                    container.mapStateStore.fitArea(area.id)
                                    onShowAreaOnMap()
                                }) {
                                    Icon(Icons.Filled.ZoomInMap, contentDescription = "Ver en el mapa")
                                }
                                IconButton(onClick = { viewModel.toggleVisible(area) }) {
                                    Icon(
                                        if (area.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                        contentDescription = if (area.visible) "Ocultar del mapa" else "Mostrar en el mapa"
                                    )
                                }
                                IconButton(onClick = { areaToEdit = area }) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Editar")
                                }
                                IconButton(onClick = { areaToDelete = area }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Eliminar")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** Resolución del nombre unificada en AreasViewModel.resolveDisplayName (antes estaba duplicada acá). */
private suspend fun importAreasFromUri(context: android.content.Context, viewModel: AreasViewModel, uri: Uri) {
    val resolver = context.contentResolver
    viewModel.loadAreaImport(viewModel.resolveDisplayName(resolver, uri)) { resolver.openInputStream(uri) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AreaEditDialog(
    area: Area,
    zoneLabels: List<Label>,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String, kind: AreaKind, zoneLabelId: Long?, strokeColor: Int, fillColor: Int) -> Unit
) {
    var name by remember(area.id) { mutableStateOf(area.name) }
    var description by remember(area.id) { mutableStateOf(area.description) }
    var kind by remember(area.id) { mutableStateOf(area.kind) }
    var zoneLabelId by remember(area.id) { mutableStateOf(area.zoneLabelId) }
    // El borde y el relleno se mantienen independientes: tocar solo uno no debe pisar el otro
    // (son colores distintos por defecto, ver AreaStyleDefaults).
    var strokeColor by remember(area.id) { mutableStateOf(area.strokeColor) }
    var fillColor by remember(area.id) { mutableStateOf(area.fillColor) }
    var zoneMenuOpen by remember { mutableStateOf(false) }
    val selectedZone = zoneLabels.firstOrNull { it.id == zoneLabelId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar área") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descripción") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    FilterChip(
                        selected = kind == AreaKind.PADDOCK,
                        onClick = { kind = AreaKind.PADDOCK },
                        label = { Text("Potrero") }
                    )
                    FilterChip(
                        selected = kind == AreaKind.EXCLUSION,
                        onClick = { kind = AreaKind.EXCLUSION },
                        label = { Text("Exclusión") }
                    )
                }
                Text("Colección", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                Box {
                    // El color de cada etiqueta de Zona distingue dos colecciones con el mismo
                    // nombre también acá, igual que en el encabezado de la lista.
                    OutlinedButton(onClick = { zoneMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        selectedZone?.let { ColorDot(it.color, 14) }
                        Text(
                            selectedZone?.name ?: "Sin colección",
                            modifier = Modifier.padding(start = if (selectedZone != null) 8.dp else 0.dp)
                        )
                    }
                    DropdownMenu(expanded = zoneMenuOpen, onDismissRequest = { zoneMenuOpen = false }) {
                        DropdownMenuItem(text = { Text("Sin colección") }, onClick = { zoneLabelId = null; zoneMenuOpen = false })
                        zoneLabels.forEach { label ->
                            DropdownMenuItem(
                                text = { Text(label.name) },
                                leadingIcon = { ColorDot(label.color, 14) },
                                onClick = { zoneLabelId = label.id; zoneMenuOpen = false }
                            )
                        }
                    }
                }
                Text("Color del borde", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                LABEL_PALETTE.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                        row.forEach { c -> ColorDot(c, 32, selected = c == strokeColor, onClick = { strokeColor = c }) }
                    }
                }
                Text("Color de relleno", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                LABEL_PALETTE.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                        row.forEach { c -> ColorDot(c, 32, selected = c == fillColor, onClick = { fillColor = c }) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(name.trim(), description.trim(), kind, zoneLabelId, strokeColor, fillColor) }
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
