package xyz.malkki.neostumbler.ui.map

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import xyz.malkki.neostumbler.geography.LatLng

/**
 * Stores map viewport outside the ViewModel to retain it when navigating away from the map screen
 */
class MapLocationStore {
    private val _mapViewport = MutableStateFlow<Pair<LatLng, Double>?>(null)

    /** The current map viewport or null if not yet set */
    val mapViewport: StateFlow<Pair<LatLng, Double>?> = _mapViewport.asStateFlow()

    fun setMapViewport(center: LatLng, zoom: Double) {
        _mapViewport.value = center to zoom
    }
}
