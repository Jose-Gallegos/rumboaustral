package cl.bovinoapp.rumboaustral.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.bovinoapp.rumboaustral.data.AreaKind

/**
 * Nombre y tipo (potrero/exclusión) de un área recién dibujada en el mapa, antes de guardarla —
 * ver docs/areas-georreferenciadas-diseno.md §9.5. La colección (Zona/estancia) se asigna después,
 * desde la pantalla de gestión de áreas (§9, punto 6; ver AreasListScreen), no acá.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AreaSaveDialog(
    initialKind: AreaKind,
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, kind: AreaKind) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(initialKind) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Nueva área") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    enabled = !saving
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = kind == AreaKind.PADDOCK,
                        onClick = { kind = AreaKind.PADDOCK },
                        enabled = !saving,
                        label = { Text("Potrero") }
                    )
                    FilterChip(
                        selected = kind == AreaKind.EXCLUSION,
                        onClick = { kind = AreaKind.EXCLUSION },
                        enabled = !saving,
                        label = { Text("Exclusión") }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !saving, onClick = { onConfirm(name.trim(), kind) }) {
                Text("Crear")
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
