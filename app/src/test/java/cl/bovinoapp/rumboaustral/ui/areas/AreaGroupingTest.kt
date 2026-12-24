package cl.bovinoapp.rumboaustral.ui.areas

import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.Label
import cl.bovinoapp.rumboaustral.data.LabelKind
import org.junit.Assert.assertEquals
import org.junit.Test

private fun paddockItem(id: Long, zoneLabelId: Long?, totalHectares: Double = 10.0) = AreaListItem(
    area = Area(id = id, name = "Campo $id", kind = AreaKind.PADDOCK, zoneLabelId = zoneLabelId),
    totalHectares = totalHectares,
    usefulHectares = null,
    excludedHectares = null
)

class AreaGroupingTest {
    @Test
    fun agrupaPorIdDeColeccionNoPorNombre() {
        // Dos etiquetas de Zona distintas, con el mismo nombre (caso real: dos estancias
        // importadas en momentos distintos que terminaron llamandose igual). Agrupar por nombre
        // las mezclaria en una sola lista, aunque el calculo de superficie util (§5) las trata
        // como colecciones distintas.
        val zonaA = Label(id = 1, kind = LabelKind.ZONE, name = "Santa Florencia", color = 0xFF000000.toInt())
        val zonaB = Label(id = 2, kind = LabelKind.ZONE, name = "Santa Florencia", color = 0xFF000000.toInt())
        val items = listOf(paddockItem(1, zoneLabelId = 1L), paddockItem(2, zoneLabelId = 2L))

        val groups = groupAreaListItems(items, listOf(zonaA, zonaB))

        assertEquals(2, groups.size)
        assertEquals(setOf(1L, 2L), groups.map { it.zoneLabelId }.toSet())
    }

    @Test
    fun sinColeccionQuedaAlFinalSinImportarElOrdenAlfabetico() {
        val zonaZ = Label(id = 1, kind = LabelKind.ZONE, name = "Zeta", color = 0xFF000000.toInt())
        val items = listOf(paddockItem(1, zoneLabelId = null), paddockItem(2, zoneLabelId = 1L))

        val groups = groupAreaListItems(items, listOf(zonaZ))

        assertEquals(listOf("Zeta", NO_COLLECTION_LABEL), groups.map { it.title })
    }

    @Test
    fun coleccionesSeOrdenanAlfabeticamentePorNombre() {
        val zonaB = Label(id = 1, kind = LabelKind.ZONE, name = "Beta", color = 0xFF000000.toInt())
        val zonaA = Label(id = 2, kind = LabelKind.ZONE, name = "Alfa", color = 0xFF000000.toInt())
        val items = listOf(paddockItem(1, zoneLabelId = 1L), paddockItem(2, zoneLabelId = 2L))

        val groups = groupAreaListItems(items, listOf(zonaB, zonaA))

        assertEquals(listOf("Alfa", "Beta"), groups.map { it.title })
    }

    @Test
    fun hectaresTextMuestraSoloElTotalParaUnaExclusion() {
        val item = AreaListItem(
            area = Area(id = 1, name = "Minado", kind = AreaKind.EXCLUSION, zoneLabelId = 1L),
            totalHectares = 5.0,
            usefulHectares = null,
            excludedHectares = null
        )
        assertEquals("5.0 ha", hectaresText(item))
    }

    @Test
    fun hectaresTextMuestraUtilYExcluidaCuandoHayExclusionesDescontadas() {
        val item = AreaListItem(
            area = Area(id = 1, name = "Campo 1", kind = AreaKind.PADDOCK, zoneLabelId = 1L),
            totalHectares = 100.0,
            usefulHectares = 80.0,
            excludedHectares = 20.0
        )
        assertEquals("100.0 ha totales · 80.0 ha útiles (20.0 ha excluidas)", hectaresText(item))
    }

    @Test
    fun hectaresTextSinGeometriaLoIndicaExplicitamente() {
        val item = AreaListItem(
            area = Area(id = 1, name = "Campo sin geometria", kind = AreaKind.PADDOCK, zoneLabelId = null),
            totalHectares = null,
            usefulHectares = null,
            excludedHectares = null
        )
        assertEquals("Sin geometría", hectaresText(item))
    }
}
