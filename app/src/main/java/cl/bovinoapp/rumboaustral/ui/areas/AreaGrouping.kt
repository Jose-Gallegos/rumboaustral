package cl.bovinoapp.rumboaustral.ui.areas

import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.Label
import java.util.Locale

/** Texto para mostrar cuando un área no tiene colección asignada (`zoneLabelId == null`). */
const val NO_COLLECTION_LABEL = "Sin colección"

/**
 * Un grupo de áreas de la misma colección, identificado por [zoneLabelId] (no por [title]): dos
 * etiquetas de Zona distintas pueden tener el mismo nombre, y agrupar por nombre las mezclaría en
 * una sola lista pese a ser colecciones distintas para el cálculo de superficie útil (ver
 * docs/areas-georreferenciadas-diseno.md §5). [color] es el de la etiqueta de Zona (`null` para
 * "Sin colección"), para poder distinguir dos colecciones homónimas también en la UI, no solo en
 * el agrupamiento.
 */
data class AreaGroup(val zoneLabelId: Long?, val title: String, val color: Int?, val items: List<AreaListItem>)

/**
 * Agrupa [items] por `zoneLabelId` y resuelve el nombre/color a mostrar contra [zoneLabels]. "Sin
 * colección" (zoneLabelId == null) siempre queda al final; el resto, alfabético por nombre de
 * colección.
 */
fun groupAreaListItems(items: List<AreaListItem>, zoneLabels: List<Label>): List<AreaGroup> {
    val labelsById = zoneLabels.associateBy { it.id }
    return items.groupBy { it.area.zoneLabelId }
        .map { (zoneLabelId, groupItems) ->
            val label = labelsById[zoneLabelId]
            AreaGroup(zoneLabelId, label?.name ?: NO_COLLECTION_LABEL, label?.color, groupItems)
        }
        .sortedWith(compareBy({ it.zoneLabelId == null }, { it.title }))
}

/**
 * "182 ha" o, si el potrero tiene colección, "182 ha totales · 165 ha útiles (17 ha excluidas)".
 * Con [Locale.US] explícito: el separador decimal no debe depender del idioma del dispositivo.
 */
fun hectaresText(item: AreaListItem): String {
    val total = item.totalHectares ?: return "Sin geometría"
    val useful = item.usefulHectares
    if (item.area.kind != AreaKind.PADDOCK || useful == null) return "%.1f ha".format(Locale.US, total)
    val excluded = item.excludedHectares ?: 0.0
    return if (excluded > 0.0) {
        "%.1f ha totales · %.1f ha útiles (%.1f ha excluidas)".format(Locale.US, total, useful, excluded)
    } else {
        "%.1f ha".format(Locale.US, total)
    }
}
