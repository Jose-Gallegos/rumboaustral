package cl.bovinoapp.rumboaustral.ui.areas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AppDatabase
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.AreasRepository
import cl.bovinoapp.rumboaustral.data.Label
import cl.bovinoapp.rumboaustral.data.LabelKind
import cl.bovinoapp.rumboaustral.data.LabelsRepository
import cl.bovinoapp.rumboaustral.data.TracksRepository
import cl.bovinoapp.rumboaustral.gpx.AreaImportCandidate
import cl.bovinoapp.rumboaustral.gpx.AreaImportPlan
import cl.bovinoapp.rumboaustral.gpx.AreaKmlExport
import cl.bovinoapp.rumboaustral.gpx.AreaReconcileStatus
import cl.bovinoapp.rumboaustral.gpx.LineImportCandidate
import cl.bovinoapp.rumboaustral.gpx.RawAreaEntry
import cl.bovinoapp.rumboaustral.gpx.RawLineEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream

/**
 * Cobertura de integración pedida en la revisión de la importación KML/KMZ (§7 del diseño): que la
 * transacción de [AreasViewModel.confirmAreaImport] revierta TODO si algo falla a mitad de camino
 * (no solo las áreas, también la Zona recién creada), y que cancelar la vista previa antes de
 * confirmar no deje nada escrito en Room. Ambas pruebas manejan el [AreasViewModel] real (no
 * reimplementan su transacción aparte), para que de verdad fallen si alguien le saca el
 * `withTransaction` a `confirmAreaImport`.
 */
@RunWith(AndroidJUnit4::class)
class AreaImportIntegrationTest {
    private lateinit var db: AppDatabase
    private lateinit var areasRepository: AreasRepository
    private lateinit var labelsRepository: LabelsRepository
    private lateinit var tracksRepository: TracksRepository

    private val validRing = listOf(-53.0 to -70.0, -53.001 to -70.0, -53.001 to -70.001)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        areasRepository = AreasRepository(db.areaDao())
        labelsRepository = LabelsRepository(db.labelDao())
        tracksRepository = TracksRepository(db.trackDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    /**
     * No hay forma pública de inyectar una vista previa ya armada (a propósito: solo se llega a ella
     * leyendo un archivo de verdad), así que esta prueba lee el campo privado `_importPreview` para
     * dejar al [AreasViewModel] en el estado que tendría justo antes de confirmar, con una línea
     * fabricada para que falle a mitad de la importación real — sin reimplementar la transacción.
     */
    private fun injectPreview(viewModel: AreasViewModel, preview: AreaImportPreview) {
        val field = AreasViewModel::class.java.getDeclaredField("_importPreview")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(viewModel) as MutableStateFlow<AreaImportPreview?>
        flow.value = preview
    }

    @Test
    fun confirmarLaImportacionRevierteTodoSiUnaLineaFallaAMitadDeCamino() = runBlocking {
        val viewModel = AreasViewModel(db, areasRepository, labelsRepository, tracksRepository)
        val entry = RawAreaEntry(
            label = "Campo 1",
            collectionName = "Estancia Nueva",
            name = "Campo 1",
            ring = validRing,
            explicitKind = null,
            suggestsExclusionByName = false
        )
        val candidate = AreaImportCandidate(
            entry = entry,
            zoneLabelId = -1L, // marcador: la colección "Estancia Nueva" todavía no existe
            kind = AreaKind.PADDOCK,
            status = AreaReconcileStatus.NEW,
            matchedAreaId = null
        )
        // importLine exige al menos 2 puntos (ver TracksRepository): esta línea con uno solo
        // dispara, a mitad de la transacción real de confirmAreaImport, el mismo tipo de error que
        // podría aparecer con datos de un archivo real.
        val brokenLine = LineImportCandidate(RawLineEntry(collectionName = null, name = "Línea rota", points = listOf(-53.0 to -70.0)))
        val plan = AreaImportPlan(listOf(candidate), listOf(brokenLine), emptyList(), false)
        val preview = AreaImportPreview(
            fileName = "test.kml",
            plan = plan,
            selectedAreas = setOf(0),
            selectedLines = setOf(0),
            pendingCollections = mapOf(-1L to "Estancia Nueva")
        )
        injectPreview(viewModel, preview)

        viewModel.confirmAreaImport()
        withTimeout(5_000) { viewModel.message.filterNotNull().first() }

        assertTrue("La Zona nueva no debe quedar creada", labelsRepository.observeAll().first().isEmpty())
        assertTrue("El área nueva no debe quedar creada", areasRepository.observeAll().first().isEmpty())
        assertTrue("La línea rota no debe quedar creada", tracksRepository.observeAll().first().isEmpty())
    }

    @Test
    fun restaurarElTipoOriginalDeUnIdenticoQuitaLaSeleccionAutomatica() = runBlocking {
        // El mismo polígono (nombre, geometría y tipo) ya existe en la Zona "Estancia Nueva": el
        // candidato nace IDENTICAL y sin seleccionar.
        val zoneId = db.labelDao().insert(Label(kind = LabelKind.ZONE, name = "Estancia Nueva", color = 0xFF112233.toInt()))
        val existingRing = listOf(-53.0 to -70.5, -53.0 to -70.49, -52.99 to -70.49, -52.99 to -70.5)
        areasRepository.create(Area(name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = zoneId), existingRing)

        val viewModel = AreasViewModel(db, areasRepository, labelsRepository, tracksRepository)
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Folder><name>Estancia Nueva</name>
            <Placemark><name>Campo 1</name>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 -70.49,-53.0,0 -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
            </Folder>
            </Document></kml>
        """.trimIndent()

        viewModel.loadAreaImport("test.kml") { ByteArrayInputStream(kml.toByteArray()) }
        val pending = withTimeout(5_000) { viewModel.pendingImport.filterNotNull().first() }
        viewModel.confirmCollections(pending.ambiguous.map { it.copy(chosenLabelId = zoneId) })
        val preview = withTimeout(5_000) { viewModel.importPreview.filterNotNull().first() }

        assertEquals(AreaReconcileStatus.IDENTICAL, preview.statusFor(0))
        assertTrue("Un idéntico no debe venir preseleccionado", 0 !in preview.selectedAreas)

        viewModel.setImportKind(0, AreaKind.EXCLUSION)
        val afterChange = viewModel.importPreview.value!!
        assertEquals(AreaReconcileStatus.UPDATE, afterChange.statusFor(0))
        assertTrue("Al dejar de ser idéntico se selecciona, si no el cambio se pierde", 0 in afterChange.selectedAreas)

        viewModel.setImportKind(0, AreaKind.PADDOCK)
        val afterRestore = viewModel.importPreview.value!!
        assertEquals(AreaReconcileStatus.IDENTICAL, afterRestore.statusFor(0))
        assertTrue("Al restaurar el tipo original vuelve a ser idéntico: no debe seguir seleccionado", 0 !in afterRestore.selectedAreas)
    }

    /**
     * Cobertura pedida en una revisión posterior: reimportar el respaldo de dos Zonas que ya se
     * llamaban igual ("Estancia Sur") no debe forzar al usuario a una única decisión de fusión
     * compartida (lo que las fundiría en la misma Zona), y la primera coincidencia preseleccionada
     * por [CollectionResolution] no debe terminar aplicándose a ambas por accidente.
     */
    @Test
    fun reimportarDosZonasHomonimasPermiteFusionarCadaUnaConLaSuya() = runBlocking {
        val zoneA = db.labelDao().insert(Label(kind = LabelKind.ZONE, name = "Estancia Sur", color = 0xFF112233.toInt()))
        val zoneB = db.labelDao().insert(Label(kind = LabelKind.ZONE, name = "Estancia Sur", color = 0xFF445566.toInt()))

        // El respaldo de ambas Zonas (ver AreaKmlExport): dos Folder "Estancia Sur", cada uno con
        // su propio rumboaustral_zone_id — exactamente lo que AreasViewModel.exportAreas generaría.
        val kml = AreaKmlExport.buildKml(
            listOf(
                AreaKmlExport.ExportEntry(
                    area = Area(name = "Campo A", kind = AreaKind.PADDOCK, zoneLabelId = zoneA),
                    ring = listOf(-53.0 to -70.5, -53.0 to -70.49, -52.99 to -70.49, -52.99 to -70.5),
                    collectionName = "Estancia Sur"
                ),
                AreaKmlExport.ExportEntry(
                    area = Area(name = "Campo B", kind = AreaKind.PADDOCK, zoneLabelId = zoneB),
                    ring = listOf(-53.1 to -70.6, -53.1 to -70.59, -53.09 to -70.59, -53.09 to -70.6),
                    collectionName = "Estancia Sur"
                )
            )
        )

        val viewModel = AreasViewModel(db, areasRepository, labelsRepository, tracksRepository)
        viewModel.loadAreaImport("respaldo.kmz") { ByteArrayInputStream(kml.toByteArray()) }
        val pending = withTimeout(5_000) { viewModel.pendingImport.filterNotNull().first() }

        // El punto central de esta prueba: dos preguntas independientes, una por cada Folder de
        // origen, no una sola compartida por nombre.
        assertEquals(2, pending.ambiguous.size)
        val resolutionForA = pending.ambiguous.single { it.folderKey.exportedZoneId == zoneA }
        val resolutionForB = pending.ambiguous.single { it.folderKey.exportedZoneId == zoneB }

        // Default seguro: como ambas comparten los mismos candidatos ("Estancia Sur" x2), si las
        // dos defaultearan a la misma Zona, aceptar sin revisar las fusionaría por accidente. Solo
        // una de las dos debe venir preseleccionada para fusionar; la otra arranca en "crear nueva".
        val defaultedToMerge = listOf(resolutionForA, resolutionForB).count { it.chosenLabelId != null }
        assertEquals("Solo una de las dos filas debe defaultear a fusionar, nunca ambas", 1, defaultedToMerge)

        // Cada una se fusiona con SU zona de origen, no con "la primera coincidencia" por defecto.
        viewModel.confirmCollections(
            listOf(resolutionForA.copy(chosenLabelId = zoneA), resolutionForB.copy(chosenLabelId = zoneB))
        )
        val preview = withTimeout(5_000) { viewModel.importPreview.filterNotNull().first() }
        // Ambos candidatos son NEW: vienen preseleccionados por defecto (ver startPreview), no hace
        // falta tocar la selección.
        assertEquals(setOf(0, 1), preview.selectedAreas)

        viewModel.confirmAreaImport()
        withTimeout(5_000) { viewModel.message.filterNotNull().first() }

        val areas = areasRepository.observeAll().first()
        val campoA = areas.single { it.name == "Campo A" }
        val campoB = areas.single { it.name == "Campo B" }
        assertEquals("Campo A debe quedar en la Zona A, no en la primera coincidencia", zoneA, campoA.zoneLabelId)
        assertEquals("Campo B debe quedar en la Zona B, no fundido con Campo A", zoneB, campoB.zoneLabelId)
        // Ninguna Zona nueva: ambas se fusionaron con las que ya existían.
        assertEquals(2, labelsRepository.observeAll().first().size)
    }

    @Test
    fun cancelarLaVistaPreviaNoDejaNadaEscritoEnRoom() = runBlocking {
        val viewModel = AreasViewModel(db, areasRepository, labelsRepository, tracksRepository)
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Folder><name>Estancia Nueva</name>
            <Placemark><name>Campo 1</name>
              <Polygon><outerBoundaryIs><LinearRing><coordinates>
                -70.5,-53.0,0 -70.49,-53.0,0 -70.49,-52.99,0 -70.5,-52.99,0
              </coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
            </Folder>
            </Document></kml>
        """.trimIndent()

        viewModel.loadAreaImport("test.kml") { ByteArrayInputStream(kml.toByteArray()) }
        val preview = withTimeout(5_000) { viewModel.importPreview.filterNotNull().first() }
        assertEquals(1, preview.plan.candidates.size)

        // Nada escrito todavía: ni el área ni la colección (que sigue solo como marcador negativo).
        assertTrue(labelsRepository.observeAll().first().isEmpty())
        assertTrue(areasRepository.observeAll().first().isEmpty())

        viewModel.dismissAreaImportPreview()

        assertTrue(labelsRepository.observeAll().first().isEmpty())
        assertTrue(areasRepository.observeAll().first().isEmpty())
    }
}
