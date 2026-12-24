package cl.bovinoapp.rumboaustral

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal fun showReleaseNotes(first: Long, updated: Long, seen: Int, current: Int) =
    updated > first && seen < current

@Composable
internal fun ReleaseNotesDialog() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("release_notes", 0) }
    var visible by remember {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        mutableStateOf(showReleaseNotes(info.firstInstallTime, info.lastUpdateTime,
            prefs.getInt("seen", 0), BuildConfig.VERSION_CODE))
    }
    if (!visible) return
    val lines = remember {
        context.assets.open("release-notes.md").bufferedReader().use { it.readLines() }
    }
    fun dismiss() {
        prefs.edit().putInt("seen", BuildConfig.VERSION_CODE).apply()
        visible = false
    }
    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text("Novedades de la versión ${BuildConfig.VERSION_NAME}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (line in lines.filter { it.isNotBlank() }) {
                    val heading = line.startsWith("## ")
                    Text(
                        if (heading) line.drop(3) else line.replaceFirst(Regex("^- "), "• "),
                        modifier = Modifier.padding(top = if (heading) 12.dp else 6.dp),
                        style = if (heading) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = ::dismiss) { Text("Entendido") } }
    )
}
