package cl.bovinoapp.rumboaustral.data

/**
 * Un área ya guardada junto con su geometría, tal como la necesita `AreaImportPlanner` para
 * reconciliar una importación KML/KMZ (ver docs/areas-georreferenciadas-diseno.md §7) sin
 * depender de Room directamente.
 */
data class ExistingAreaGeometry(
    val id: Long,
    val name: String,
    val kind: AreaKind,
    val zoneLabelId: Long?,
    val ring: List<Pair<Double, Double>>
)
