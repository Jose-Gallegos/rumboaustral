package cl.bovinoapp.rumboaustral

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.bovinoapp.rumboaustral.ui.nav.AppNavHost
import cl.bovinoapp.rumboaustral.ui.theme.RumboAustralTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Se usa en el campo, a menudo a plena luz del día, mirando el mapa o un recorrido en
        // vivo: la pantalla no debe apagarse ni pedir desbloqueo sola mientras la app está abierta.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        val container = (application as RumboAustralApp).container
        // Solo en un arranque en frío: savedInstanceState != null es una recreación (rotar la
        // pantalla, cambio de configuración) con el mismo intent de siempre, que ya se procesó.
        // Un intent nuevo en caliente llega por onNewIntent, no por acá.
        if (savedInstanceState == null) handleIncomingShare(container, intent)
        setContent {
            RumboAustralTheme {
                var hasLocationPermission by remember { mutableStateOf(hasLocationPermission()) }
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { results ->
                    hasLocationPermission = results.values.any { it }
                }
                LaunchedEffect(Unit) {
                    if (!hasLocationPermission) {
                        launcher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                }

                if (hasLocationPermission) {
                    AppNavHost(container = container)
                    ReleaseNotesDialog()
                } else {
                    PermissionRequiredScreen { launcher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    ) }
                }
            }
        }
    }

    private fun hasLocationPermission(): Boolean {
        val fine = androidx.core.content.ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        )
        val coarse = androidx.core.content.ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        )
        return fine == android.content.pm.PackageManager.PERMISSION_GRANTED ||
            coarse == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    // `singleTask` (ver AndroidManifest.xml): si la app ya está abierta y llega un nuevo "Abrir
    // con"/"Compartir" se reutiliza esta instancia en vez de crear otra, así que hay que mirar el
    // intent nuevo acá; `onCreate` solo ve el de un arranque en frío.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShare((application as RumboAustralApp).container, intent)
    }
}

/**
 * Si [intent] es un "Abrir con" (ACTION_VIEW) o "Compartir" (ACTION_SEND) de un KML/KMZ (ver
 * los intent-filter de MainActivity en AndroidManifest.xml), dejar su Uri en
 * [AppContainer.shareImportStore] para que `AppNavHost` navegue a la pestaña Áreas y
 * `AreasListScreen` lo importe, igual que ya hace con el selector de archivos propio.
 */
private fun handleIncomingShare(container: AppContainer, intent: Intent?) {
    val uri = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    } ?: return
    container.shareImportStore.request(uri)
}

@Composable
private fun PermissionRequiredScreen(onRequestPermission: () -> Unit) {
    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Rumbo Austral necesita acceso a tu ubicacion para mostrar tu posicion y navegar hacia tus puntos.",
                style = MaterialTheme.typography.bodyLarge
            )
            Button(onClick = onRequestPermission, modifier = Modifier.padding(top = 16.dp)) {
                Text("Conceder permiso de ubicacion")
            }
        }
    }
}
