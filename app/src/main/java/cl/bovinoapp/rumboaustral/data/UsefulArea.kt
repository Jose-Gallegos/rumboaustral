package cl.bovinoapp.rumboaustral.data

import cl.bovinoapp.rumboaustral.geo.overlapAreaSqMeters
import cl.bovinoapp.rumboaustral.geo.polygonAreaSqMeters

/**
 * Superficie util de un potrero (ver docs/areas-georreferenciadas-diseno.md §5): la superficie
 * total de [area] menos la de las zonas de exclusion de su misma coleccion que se le superponen.
 */
data class PaddockUsefulArea(
    val area: Area,
    val totalHectares: Double,
    val excludedHectares: Double
) {
    val usefulHectares: Double get() = totalHectares - excludedHectares
}

/**
 * Calcula la superficie util de cada potrero (`Area.kind == PADDOCK`) de [areas], descontando la
 * union de las zonas de exclusion (`Area.kind == EXCLUSION`) de su misma coleccion
 * (`zoneLabelId`) que se le superponen — ver §5 del diseno. [verticesByAreaId] trae la geometria
 * (anillo abierto, lat/lon) de cada area por su id; un `Area` sin vertices o con menos de 3 se
 * trata como superficie 0.
 *
 * Un area sin coleccion (`zoneLabelId == null`) no participa de ningun descuento automatico, ni
 * como potrero (no se le resta nada) ni como exclusion (no descuenta a ningun potrero): "misma
 * coleccion" nunca se cumple entre dos valores `null`. El descuento se aplica aunque la exclusion
 * este oculta (`visible` es solo de presentacion en el mapa, no entra en este calculo).
 */
fun computeUsefulAreas(
    areas: List<Area>,
    verticesByAreaId: Map<Long, List<Pair<Double, Double>>>
): List<PaddockUsefulArea> {
    val exclusionsByCollection: Map<Long, List<Area>> = areas
        .filter { it.kind == AreaKind.EXCLUSION && it.zoneLabelId != null }
        .groupBy { it.zoneLabelId!! }

    return areas.filter { it.kind == AreaKind.PADDOCK }.map { paddock ->
        val paddockRing = verticesByAreaId[paddock.id].orEmpty()
        if (paddockRing.size < 3) {
            return@map PaddockUsefulArea(paddock, totalHectares = 0.0, excludedHectares = 0.0)
        }

        val totalSqMeters = polygonAreaSqMeters(paddockRing)
        val exclusionRings = paddock.zoneLabelId?.let { collectionId ->
            exclusionsByCollection[collectionId].orEmpty()
                .mapNotNull { verticesByAreaId[it.id] }
                .filter { it.size >= 3 }
        }.orEmpty()

        val excludedSqMeters = if (exclusionRings.isEmpty()) {
            0.0
        } else {
            // Acotado a [0, totalSqMeters]: con exclusiones que cubren el potrero entero, un
            // pequeño error de precisión en la proyección/reproyección de JTS podría dar una
            // superficie de solapamiento apenas mayor que la del potrero, y una superficie util
            // negativa no tiene sentido.
            overlapAreaSqMeters(paddockRing, exclusionRings).coerceIn(0.0, totalSqMeters)
        }

        PaddockUsefulArea(
            area = paddock,
            totalHectares = totalSqMeters / 10_000.0,
            excludedHectares = excludedSqMeters / 10_000.0
        )
    }
}
