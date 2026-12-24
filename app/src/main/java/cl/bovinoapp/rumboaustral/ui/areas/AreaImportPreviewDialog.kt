package cl.bovinoapp.rumboaustral.ui.areas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.gpx.AreaReconcileStatus

private const val MAX_INVALID_SHOWN = 50

/**
 * Vista previa de importar áreas, ya reconciliadas contra lo existente (ver
 * docs/areas-georreferenciadas-diseno.md §7): nuevos y "posible actualización" van preseleccionados,
 * los idénticos no (para no duplicar). Cada candidato deja cambiar su clasificación
 * (potrero/exclusión) antes de confirmar. Las líneas sueltas se listan aparte, con su propio check.
 */
@Composable
fun AreaImportPreviewDialog(
    preview: AreaImportPreview,
    saving: Boolean,
    onToggleArea: (Int) -> Unit,
    onToggleLine: (Int) -> Unit,
    onSetKind: (Int, AreaKind) -> Unit,
    onSetKeepExisting: (Int, Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val plan = preview.plan
    val newCount = plan.candidates.indices.count { preview.statusFor(it) == AreaReconcileStatus.NEW }
    val updateCount = plan.candidates.indices.count { preview.statusFor(it) == AreaReconcileStatus.UPDATE }
    val identicalCount = plan.candidates.indices.count { preview.statusFor(it) == AreaReconcileStatus.IDENTICAL }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.statusBarsPadding().navigationBarsPadding()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Vista previa de importación", style = MaterialTheme.typography.titleLarge)
                    Text(preview.fileName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "$newCount nuevos · $updateCount con cambios · $identicalCount idénticos · ${plan.invalid.size} omitidos",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    if (plan.truncated) {
                        Text(
                            "El archivo tiene más entradas; solo se leyeron las primeras.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                HorizontalDivider()

                LazyColumn(modifier = Modifier.weight(1f)) {
                    if (plan.candidates.isNotEmpty()) {
                        item {
                            Text(
                                "Polígonos",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
                            )
                        }
                        itemsIndexed(plan.candidates) { index, candidate ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { onToggleArea(index) }.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Checkbox(checked = index in preview.selectedAreas, onCheckedChange = { onToggleArea(index) })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(candidate.entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    candidate.entry.collectionName?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                                        FilterChip(
                                            selected = preview.kindFor(index) == AreaKind.PADDOCK,
                                            onClick = { onSetKind(index, AreaKind.PADDOCK) },
                                            label = { Text("Potrero") }
                                        )
                                        FilterChip(
                                            selected = preview.kindFor(index) == AreaKind.EXCLUSION,
                                            onClick = { onSetKind(index, AreaKind.EXCLUSION) },
                                            label = { Text("Exclusión") }
                                        )
                                    }
                                    ReconcileStatusLabel(preview.statusFor(index))
                                    if (preview.statusFor(index) == AreaReconcileStatus.UPDATE) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                                            FilterChip(
                                                selected = preview.replacesExisting(index),
                                                onClick = { onSetKeepExisting(index, false) },
                                                label = { Text("Reemplazar") }
                                            )
                                            FilterChip(
                                                selected = !preview.replacesExisting(index),
                                                onClick = { onSetKeepExisting(index, true) },
                                                label = { Text("Conservar e importar aparte") }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (plan.lines.isNotEmpty()) {
                        item {
                            Text(
                                "Líneas sueltas",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
                            )
                            Text(
                                "Se guardarán como recorridos (sin estadísticas de tiempo ni velocidad).",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 16.dp, bottom = 4.dp)
                            )
                        }
                        itemsIndexed(plan.lines) { index, line ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { onToggleLine(index) }.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Checkbox(checked = index in preview.selectedLines, onCheckedChange = { onToggleLine(index) })
                                Column {
                                    Text(line.entry.name.ifBlank { "Línea sin nombre" }, style = MaterialTheme.typography.titleSmall)
                                    line.entry.collectionName?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                    if (plan.invalid.isNotEmpty()) {
                        item {
                            Text(
                                "Omitidos (${plan.invalid.size})",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp)
                            )
                        }
                        itemsIndexed(plan.invalid.take(MAX_INVALID_SHOWN)) { _, entry ->
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
                                Text(entry.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (plan.invalid.size > MAX_INVALID_SHOWN) {
                            item {
                                Text(
                                    "… y ${plan.invalid.size - MAX_INVALID_SHOWN} más",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                ) {
                    TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancelar") }
                    Button(
                        onClick = onConfirm,
                        enabled = (preview.selectedAreas.isNotEmpty() || preview.selectedLines.isNotEmpty()) && !saving,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text("Importar (${preview.selectedAreas.size + preview.selectedLines.size})")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReconcileStatusLabel(status: AreaReconcileStatus) {
    val text = when (status) {
        AreaReconcileStatus.NEW -> null
        AreaReconcileStatus.IDENTICAL -> "Ya existe, idéntico"
        AreaReconcileStatus.UPDATE -> "Reemplazaría una versión existente"
    }
    text?.let {
        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
}
