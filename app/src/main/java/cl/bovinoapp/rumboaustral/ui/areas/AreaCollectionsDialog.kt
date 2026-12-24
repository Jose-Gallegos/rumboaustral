package cl.bovinoapp.rumboaustral.ui.areas

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.bovinoapp.rumboaustral.ui.labels.ColorDot

/** Marca "crear una colección nueva" en vez de fusionar con alguna de [CollectionResolution.candidates]. */
private const val CREATE_NEW_CHOICE = -1L

/**
 * Fase 1 de importar áreas (ver docs/areas-georreferenciadas-diseno.md §7): el nombre de un
 * `Folder` del archivo ya coincide con una o más Zonas existentes, así que se pregunta siempre con
 * cuál fusionar (si hay varias homónimas, se ofrecen TODAS, nunca solo la primera) o si crear una
 * colección nueva — nunca se fusiona en silencio. Si dos `Folder` del archivo comparten nombre pero
 * eran colecciones distintas en el origen (ver `FolderKey`), cada uno trae su propia fila (numerada
 * "colección 1 de 2", etc., con algunos de sus nombres de potrero para distinguirlas) con una
 * decisión independiente: no comparten la misma fusión solo por llamarse igual. Para que aceptar
 * sin revisar tampoco las funda por accidente, solo la primera fila de cada nombre viene
 * preseleccionada para fusionar — ver `AreasViewModel.loadAreaImport`.
 */
@Composable
fun AreaCollectionsDialog(
    pending: PendingAreaImport,
    busy: Boolean,
    onConfirm: (List<CollectionResolution>) -> Unit,
    onDismiss: () -> Unit
) {
    val choices = remember(pending) {
        pending.ambiguous.map { mutableStateOf(it.chosenLabelId ?: CREATE_NEW_CHOICE) }
    }
    // Dos Folder homónimos (ver FolderKey) generan dos CollectionResolution con el mismo nombre
    // visible: se numeran para que quede claro que son decisiones independientes, no una repetida
    // por error.
    val countsByName = remember(pending) { pending.ambiguous.groupingBy { it.folderKey.name }.eachCount() }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Colecciones repetidas") },
        text = {
            Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Ya existe una Zona con el mismo nombre que estas carpetas del archivo. Elige con cuál fusionar o crea una colección nueva (independiente, aunque se llame igual).",
                    style = MaterialTheme.typography.bodyMedium
                )
                pending.ambiguous.forEachIndexed { index, resolution ->
                    var chosen by choices[index]
                    val total = countsByName.getValue(resolution.folderKey.name)
                    val position = pending.ambiguous.take(index + 1).count { it.folderKey.name == resolution.folderKey.name }
                    val title = if (total > 1) "${resolution.folderKey.name} (colección $position de $total)" else resolution.folderKey.name
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                    )
                    // Dos filas homónimas solo se distinguen por el número de posición: no dice nada
                    // de a qué potreros corresponde cada una. Mostrar algunos nombres (si el archivo
                    // los trae) ayuda a reconocer cuál es cuál antes de elegir con qué fusionar.
                    val (sampleNames, totalAreas) = pending.parsed.sampleAreaNames(resolution.folderKey)
                    if (sampleNames.isNotEmpty()) {
                        val suffix = if (totalAreas > sampleNames.size) "…" else ""
                        Text(
                            "Incluye: ${sampleNames.joinToString(", ")}$suffix",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    resolution.candidates.forEach { candidate ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.selectable(selected = chosen == candidate.id, onClick = { chosen = candidate.id })
                        ) {
                            RadioButton(selected = chosen == candidate.id, onClick = { chosen = candidate.id })
                            ColorDot(candidate.color, 14)
                            Text("Fusionar con la Zona \"${candidate.name}\" existente", modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.selectable(selected = chosen == CREATE_NEW_CHOICE, onClick = { chosen = CREATE_NEW_CHOICE })
                    ) {
                        RadioButton(selected = chosen == CREATE_NEW_CHOICE, onClick = { chosen = CREATE_NEW_CHOICE })
                        Text("Crear una colección nueva")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    onConfirm(
                        pending.ambiguous.mapIndexed { index, r ->
                            val chosen = choices[index].value
                            r.copy(chosenLabelId = chosen.takeIf { it != CREATE_NEW_CHOICE })
                        }
                    )
                }
            ) { Text(if (busy) "Procesando…" else "Continuar") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancelar") } }
    )
}
