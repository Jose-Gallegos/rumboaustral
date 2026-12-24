package cl.bovinoapp.rumboaustral.ui.areas

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.bovinoapp.rumboaustral.data.AppDatabase
import cl.bovinoapp.rumboaustral.data.AreasRepository
import cl.bovinoapp.rumboaustral.data.LabelsRepository
import cl.bovinoapp.rumboaustral.data.TracksRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cobertura de `AreasViewModel.loadAreaImportFromUri`/`resolveDisplayName` (ver
 * MainActivity.handleIncomingShare, ShareImportStore): que el pedido compartido solo se consuma
 * cuando el ViewModel de verdad lo acepta (no hay otra importación en curso en ninguna de sus
 * cuatro fases), y que el nombre del archivo nunca tumbe la pantalla si el Uri no es accesible.
 */
@RunWith(AndroidJUnit4::class)
class AreasViewModelShareImportTest {
    private lateinit var db: AppDatabase
    private lateinit var viewModel: AreasViewModel
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        viewModel = AreasViewModel(
            db,
            AreasRepository(db.areaDao()),
            LabelsRepository(db.labelDao()),
            TracksRepository(db.trackDao())
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** Mismo truco que `AreaImportIntegrationTest.injectPreview`: no hay forma pública de dejar al ViewModel "ocupado" sin leer un archivo de verdad. */
    private fun setPrivateFlow(fieldName: String, value: Any?) {
        val field = AreasViewModel::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (field.get(viewModel) as MutableStateFlow<Any?>).value = value
    }

    @Test
    fun siNoHayNingunaImportacionEnCursoAceptaYConsumeElPedido() = runBlocking {
        var accepted = false
        val badUri = Uri.parse("content://cl.bovinoapp.rumboaustral.fileprovider/no-existe.kmz")

        viewModel.loadAreaImportFromUri(context.contentResolver, badUri) { accepted = true }

        assertTrue("Debe aceptar el pedido cuando no hay nada en curso", accepted)
        // El Uri no abre a nada real: termina en el mismo mensaje de error que un archivo
        // corrupto, lo que confirma que sí se intentó leer (no se quedó bloqueado antes).
        withTimeout(5_000) { viewModel.message.filterNotNull().first() }
        // Sin esto, el tipo de retorno de la función pasa a ser String (el de withTimeout, al
        // ser la última expresión): JUnit4 exige que un método @Test sea `void`
        // (BlockJUnit4ClassRunner.validatePublicVoidNoArgMethods) y rechaza toda la clase si no.
        Unit
    }

    @Test
    fun siYaEstaImportandoNoAceptaNiConsumeElPedido() = runBlocking {
        setPrivateFlow("_importing", true)
        var accepted = false

        viewModel.loadAreaImportFromUri(context.contentResolver, Uri.parse("content://x/a.kmz")) { accepted = true }

        assertFalse("No debe aceptar mientras importing ya está en true", accepted)
    }

    @Test
    fun siHayUnaColeccionAmbiguaPendienteDeConfirmarNoAceptaElPedido() = runBlocking {
        // Cualquier valor no nulo alcanza: isImportBusy() solo mira si pendingImport != null.
        setPrivateFlow("_pendingImport", Unit)
        var accepted = false

        viewModel.loadAreaImportFromUri(context.contentResolver, Uri.parse("content://x/a.kmz")) { accepted = true }

        assertFalse("No debe aceptar mientras hay una colección ambigua pendiente de confirmar", accepted)
    }

    @Test
    fun siEstaGuardandoNoAceptaElPedido() = runBlocking {
        setPrivateFlow("_saving", true)
        var accepted = false

        viewModel.loadAreaImportFromUri(context.contentResolver, Uri.parse("content://x/a.kmz")) { accepted = true }

        assertFalse("No debe aceptar mientras se está guardando una importación anterior", accepted)
    }

    @Test
    fun resolveDisplayNameCaeAlUltimoSegmentoDeLaRutaSiElUriNoEsAccesible() = runBlocking {
        val uri = Uri.parse("content://cl.bovinoapp.rumboaustral.este.proveedor.no.existe/campo.kmz")

        val name = viewModel.resolveDisplayName(context.contentResolver, uri)

        assertEquals("campo.kmz", name)
    }
}
