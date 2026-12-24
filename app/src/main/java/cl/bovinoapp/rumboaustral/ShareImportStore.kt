package cl.bovinoapp.rumboaustral

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Puente entre `MainActivity` (que recibe el `Intent` cuando se abre o comparte un KML/KMZ desde
 * otra app) y `AreasListScreen` (que ya sabe importarlo, igual que con el selector de archivos
 * propio). `MainActivity` no conoce la pantalla de Áreas ni su `ViewModel`; solo dejar el `Uri`
 * acá y que `AppNavHost` navegue a esa pestaña al verlo.
 *
 * Es una cola (FIFO), no un único pendiente: si llegan varios "Compartir" seguidos mientras se
 * procesa el primero (p. ej. tres archivos compartidos uno detrás de otro desde un explorador de
 * archivos), cada uno queda en su turno en vez de que el siguiente pise al anterior.
 */
class ShareImportStore {
    private val _queue = MutableStateFlow<List<Uri>>(emptyList())
    val queue: StateFlow<List<Uri>> = _queue

    fun request(uri: Uri) {
        _queue.update { it + uri }
    }

    /** Se llama apenas se toma el primero de la cola, antes de abrirlo: evita reimportarlo si se gira la pantalla. */
    fun consumeFirst() {
        _queue.update { if (it.isEmpty()) it else it.drop(1) }
    }
}
