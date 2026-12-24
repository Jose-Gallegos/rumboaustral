package cl.bovinoapp.rumboaustral.ui.areas

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.bovinoapp.rumboaustral.data.Area
import cl.bovinoapp.rumboaustral.data.AreaKind
import cl.bovinoapp.rumboaustral.data.AreasRepository
import cl.bovinoapp.rumboaustral.data.Label
import cl.bovinoapp.rumboaustral.data.LabelKind
import cl.bovinoapp.rumboaustral.data.LabelsRepository
import cl.bovinoapp.rumboaustral.data.computeUsefulAreas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Un área con su superficie ya calculada para la lista — ver docs/areas-georreferenciadas-diseno.md
 * §9, punto 6. [usefulHectares]/[excludedHectares] solo existen para un potrero con colección (ver
 * [computeUsefulAreas]); para una exclusión, o un potrero sin colección, quedan en null.
 */
data class AreaListItem(
    val area: Area,
    val totalHectares: Double?,
    val usefulHectares: Double?,
    val excludedHectares: Double?
)

class AreasViewModel(
    private val areasRepository: AreasRepository,
    labelsRepository: LabelsRepository
) : ViewModel() {

    val zoneLabels: StateFlow<List<Label>> = labelsRepository.observeAll()
        .map { labels -> labels.filter { it.kind == LabelKind.ZONE } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Geometría por área, cacheada por (id, geometryUpdatedAt) — igual que el caché de
    // `AreaPolygonsEffect` en el mapa (ver PolygonLayer.kt): un cambio que no toca la geometría
    // (p. ej. alternar `visible`, o editar nombre/estilo) no debe volver a pedirle los vértices a
    // la base de datos a cada área. `observeAll()` tiene un único colector (este `stateIn`), así
    // que no hace falta sincronizar el acceso a este mapa mutable.
    private val verticesCache = HashMap<Long, Pair<Long, List<Pair<Double, Double>>>>()

    private suspend fun verticesFor(area: Area): List<Pair<Double, Double>> {
        val cached = verticesCache[area.id]
        if (cached != null && cached.first == area.geometryUpdatedAt) return cached.second
        val vertices = areasRepository.getVertices(area.id).map { it.latitude to it.longitude }
        verticesCache[area.id] = area.geometryUpdatedAt to vertices
        return vertices
    }

    // Ver AreaMetricsCache: evita recalcular las intersecciones JTS de computeUsefulAreas en
    // cada emisión cuando ninguna geometría cambió (alternar `visible`, renombrar, cambiar
    // estilo).
    private val metricsCache = AreaMetricsCache()

    /** Superficie de cada área, calculada fuera del hilo principal (misma idea que `MapViewModel.markers`). */
    val items: StateFlow<List<AreaListItem>> = areasRepository.observeAll()
        .map { areas ->
            verticesCache.keys.retainAll(areas.map { it.id }.toSet())
            metricsCache.compute(areas) { area -> verticesFor(area) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleVisible(area: Area) {
        viewModelScope.launch { areasRepository.toggleVisible(area.id) }
    }

    fun delete(area: Area) {
        viewModelScope.launch { areasRepository.delete(area.id) }
    }

    fun saveDetails(
        area: Area,
        name: String,
        description: String,
        kind: AreaKind,
        zoneLabelId: Long?,
        strokeColor: Int,
        fillColor: Int
    ) {
        viewModelScope.launch {
            areasRepository.updateDetails(
                area.copy(
                    name = name,
                    description = description,
                    kind = kind,
                    zoneLabelId = zoneLabelId,
                    strokeColor = strokeColor,
                    fillColor = fillColor
                )
            )
        }
    }
}
