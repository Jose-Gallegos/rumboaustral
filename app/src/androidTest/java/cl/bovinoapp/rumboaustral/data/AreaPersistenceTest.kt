package cl.bovinoapp.rumboaustral.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Persistencia de Area/AreaVertex (escritura de geometría como @Transaction, cascada de borrado) y
 * el reemplazo/borrado de una etiqueta ZONE usada a la vez por puntos y áreas — ver
 * docs/areas-georreferenciadas-diseno.md §4 y §11.
 */
@RunWith(AndroidJUnit4::class)
class AreaPersistenceTest {
    private lateinit var db: AppDatabase

    private val validRing = listOf(-53.0 to -70.0, -53.001 to -70.0, -53.001 to -70.001)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun testArea(kind: AreaKind = AreaKind.PADDOCK, zoneLabelId: Long? = null) =
        Area(name = "Potrero test", kind = kind, zoneLabelId = zoneLabelId)

    @Test
    fun insertWithVertices_persistsAreaAndOrderedVertices() = runBlocking {
        val areaDao = db.areaDao()
        val areaId = areaDao.insertWithVertices(testArea(), validRing)

        val stored = areaDao.getVertices(areaId)
        assertEquals(listOf(0, 1, 2), stored.map { it.sequence })
        assertEquals(validRing, stored.map { it.latitude to it.longitude })
        assertEquals("Potrero test", areaDao.getById(areaId)?.name)
    }

    @Test
    fun insertWithVertices_rejectsDegeneratePolygon() = runBlocking {
        val areaDao = db.areaDao()
        val collinear = listOf(0.0 to 0.0, 0.0 to 0.001, 0.0 to 0.002)

        try {
            areaDao.insertWithVertices(testArea(), collinear)
            fail("Un polígono colineal debería rechazarse")
        } catch (e: IllegalArgumentException) {
            // esperado
        }

        assertTrue(areaDao.observeAll().first().isEmpty())
    }

    @Test
    fun replaceVertices_replacesGeometryAtomically() = runBlocking {
        val areaDao = db.areaDao()
        val areaId = areaDao.insertWithVertices(testArea(), validRing)
        val newRing = listOf(-53.0 to -70.0, -53.002 to -70.0, -53.002 to -70.002, -53.0 to -70.002)

        areaDao.replaceVertices(areaId, newRing)

        val stored = areaDao.getVertices(areaId)
        assertEquals(listOf(0, 1, 2, 3), stored.map { it.sequence })
        assertEquals(newRing, stored.map { it.latitude to it.longitude })
    }

    @Test
    fun replaceVertices_touchesUpdatedAtButKeepsOtherMetadata() = runBlocking {
        val areaDao = db.areaDao()
        val original = testArea(kind = AreaKind.EXCLUSION).copy(
            description = "Campo minado",
            strokeColor = 0xFFAA0000.toInt(),
            fillColor = 0xFFBB1111.toInt(),
            fillOpacity = 0.4,
            visible = false,
            createdAt = 1_000L,
            updatedAt = 1_000L
        )
        val areaId = areaDao.insertWithVertices(original, validRing)
        val newRing = listOf(-53.0 to -70.0, -53.002 to -70.0, -53.002 to -70.002, -53.0 to -70.002)

        areaDao.replaceVertices(areaId, newRing)

        val updated = areaDao.getById(areaId)!!
        assertTrue("updatedAt debería avanzar", updated.updatedAt > original.updatedAt)
        assertEquals(original.copy(id = areaId, updatedAt = updated.updatedAt), updated)
    }

    @Test
    fun replaceVertices_rejectsDegeneratePolygon_keepingOldGeometry() = runBlocking {
        val areaDao = db.areaDao()
        val areaId = areaDao.insertWithVertices(testArea(), validRing)

        try {
            areaDao.replaceVertices(areaId, listOf(0.0 to 0.0, 0.0 to 0.001, 0.0 to 0.002))
            fail("Un polígono colineal debería rechazarse")
        } catch (e: IllegalArgumentException) {
            // esperado
        }

        assertEquals(validRing, areaDao.getVertices(areaId).map { it.latitude to it.longitude })
    }

    @Test
    fun deletingArea_cascadesVertices() = runBlocking {
        val areaDao = db.areaDao()
        val areaId = areaDao.insertWithVertices(testArea(), validRing)

        areaDao.deleteById(areaId)

        assertTrue(areaDao.getVertices(areaId).isEmpty())
    }

    @Test
    fun deleteReplacingZoneLabel_reassignsPointsAndAreas() = runBlocking {
        val labelDao = db.labelDao()
        val oldZoneId = labelDao.insert(Label(kind = LabelKind.ZONE, name = "Estancia vieja", color = 0xFF000000.toInt()))
        val newZoneId = labelDao.insert(Label(kind = LabelKind.ZONE, name = "Estancia nueva", color = 0xFF111111.toInt()))
        db.pointDao().insert(Point(name = "P1", latitude = -53.0, longitude = -70.0, zoneLabelId = oldZoneId))
        val areaId = db.areaDao().insertWithVertices(testArea(zoneLabelId = oldZoneId), validRing)

        val oldZone = labelDao.getById(oldZoneId)!!
        val ok = labelDao.deleteReplacing(oldZone, newZoneId)

        assertTrue(ok)
        assertEquals(newZoneId, db.areaDao().getById(areaId)?.zoneLabelId)
        assertEquals(newZoneId, db.pointDao().observeAll().first().first().zoneLabelId)
    }

    @Test
    fun deleteZoneLabelWithoutReplacement_setsAreaZoneToNull() = runBlocking {
        val labelDao = db.labelDao()
        val zoneId = labelDao.insert(Label(kind = LabelKind.ZONE, name = "Estancia", color = 0xFF000000.toInt()))
        val areaId = db.areaDao().insertWithVertices(testArea(zoneLabelId = zoneId), validRing)

        val zone = labelDao.getById(zoneId)!!
        val ok = labelDao.deleteReplacing(zone, null)

        assertTrue(ok)
        assertNull(db.areaDao().getById(areaId)?.zoneLabelId)
    }

    @Test
    fun countAreasUsing_countsOnlyAreasOfThatZone() = runBlocking {
        val labelDao = db.labelDao()
        val zoneId = labelDao.insert(Label(kind = LabelKind.ZONE, name = "Estancia", color = 0xFF000000.toInt()))
        db.areaDao().insertWithVertices(testArea(zoneLabelId = zoneId), validRing)
        db.areaDao().insertWithVertices(testArea(zoneLabelId = null), validRing)

        assertEquals(1, labelDao.countAreasUsing(zoneId))
    }
}
