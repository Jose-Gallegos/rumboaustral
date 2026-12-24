package cl.bovinoapp.rumboaustral

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cobertura de [ShareImportStore] (ver MainActivity.handleIncomingShare): que varios "Compartir"
 * seguidos encolen en orden en vez de que el último pise al anterior, y que consumeFirst() solo
 * retire la cabeza de la cola. Instrumentado (no JVM) porque android.net.Uri no funciona en un
 * test unitario sin Robolectric.
 */
@RunWith(AndroidJUnit4::class)
class ShareImportStoreTest {
    private val uriA = Uri.parse("content://cl.bovinoapp.rumboaustral.fileprovider/a.kmz")
    private val uriB = Uri.parse("content://cl.bovinoapp.rumboaustral.fileprovider/b.kmz")
    private val uriC = Uri.parse("content://cl.bovinoapp.rumboaustral.fileprovider/c.kmz")

    @Test
    fun variosPedidosSeguidosQuedanEnOrdenDeLlegadaSinPisarse() = runBlocking {
        val store = ShareImportStore()
        store.request(uriA)
        store.request(uriB)
        store.request(uriC)

        assertEquals(listOf(uriA, uriB, uriC), store.queue.first())
    }

    @Test
    fun consumeFirstSoloRetiraLaCabezaYConservaElResto() = runBlocking {
        val store = ShareImportStore()
        store.request(uriA)
        store.request(uriB)

        store.consumeFirst()

        assertEquals(listOf(uriB), store.queue.first())
    }

    @Test
    fun consumeFirstEnColaVaciaNoHaceNada() = runBlocking {
        val store = ShareImportStore()

        store.consumeFirst()

        assertTrue(store.queue.first().isEmpty())
    }

    @Test
    fun unPedidoLlegadoMientrasSeConsumeElAnteriorQuedaEnColaParaDespues() = runBlocking {
        val store = ShareImportStore()
        store.request(uriA)

        // Simula que, mientras AreasListScreen todavía está procesando el primero (no lo
        // consumió aún), llega un segundo "Compartir".
        store.request(uriB)
        assertEquals(listOf(uriA, uriB), store.queue.first())

        store.consumeFirst()
        assertEquals(listOf(uriB), store.queue.first())
    }
}
