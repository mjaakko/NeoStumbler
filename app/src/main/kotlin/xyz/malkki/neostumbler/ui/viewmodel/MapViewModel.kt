package xyz.malkki.neostumbler.ui.viewmodel

import android.Manifest
import android.app.Application
import androidx.collection.LongSet
import androidx.collection.MutableLongObjectMap
import androidx.collection.MutableLongSet
import androidx.collection.MutableObjectList
import androidx.collection.MutableScatterMap
import androidx.collection.ObjectList
import androidx.collection.emptyLongSet
import androidx.collection.emptyObjectList
import androidx.collection.mutableLongSetOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonObject
import java.io.IOException
import java.time.Instant
import kotlin.math.abs
import kotlin.math.floor
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.geohex.geohex4j.GeoHex
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import timber.log.Timber
import xyz.malkki.neostumbler.StumblerApplication
import xyz.malkki.neostumbler.constants.PreferenceKeys
import xyz.malkki.neostumbler.core.report.ReportWithLocation
import xyz.malkki.neostumbler.data.location.LocationSourceProvider
import xyz.malkki.neostumbler.data.reports.ReportProvider
import xyz.malkki.neostumbler.data.settings.Settings
import xyz.malkki.neostumbler.extensions.checkMissingPermissions
import xyz.malkki.neostumbler.geography.LatLng
import xyz.malkki.neostumbler.network.HttpCallFactoryProvider
import xyz.malkki.neostumbler.ui.map.MapLocationStore
import xyz.malkki.neostumbler.ui.map.MapSettingsManager
import xyz.malkki.neostumbler.ui.map.OverrideMapTheme
import xyz.malkki.neostumbler.utils.getTileJsonLayerIds

// The "size" of one report relative to the geohex size. The idea is that hexes with lower
// resolution need more reports to show the same color
private const val REPORT_SIZE = 4

private const val DEFAULT_MAP_ZOOM = 12.0

private const val MIN_GEOHEX_RESOLUTION = 3
private const val MAX_GEOHEX_RESOLUTION = 9

private val TILEJSON_RETRY_DELAY = 30.seconds

private val SharingStartedStrategy = SharingStarted.WhileSubscribed(5.seconds)

class MapViewModel(
    application: Application,
    settings: Settings,
    mapSettingsManager: MapSettingsManager,
    httpClientProvider: HttpCallFactoryProvider,
    reportProvider: ReportProvider,
    locationSourceProvider: LocationSourceProvider,
    private val mapLocationStore: MapLocationStore,
) : AndroidViewModel(application) {
    val mapThemeOverride =
        mapSettingsManager.mapThemeOverride.stateIn(
            viewModelScope,
            started = SharingStartedStrategy,
            initialValue = OverrideMapTheme.SYSTEM,
        )

    val coverageTileJsonUrl: StateFlow<String?> =
        settings
            .getSnapshotFlow()
            .map { prefs ->
                val coverageLayerEnabled = prefs.getBoolean(PreferenceKeys.COVERAGE_LAYER_ENABLED)

                if (coverageLayerEnabled != false) {
                    prefs.getString(PreferenceKeys.COVERAGE_TILE_JSON_URL)
                } else {
                    null
                }
            }
            .stateIn(viewModelScope, started = SharingStartedStrategy, initialValue = null)

    val coverageTileJsonLayerIds: StateFlow<List<String>> =
        coverageTileJsonUrl
            .mapLatest { coverageTileJsonUrl ->
                coverageTileJsonUrl
                    ?.let { getTileJsonLayerIds(it, httpClientProvider.getHttpCallFactory()) }
                    .orEmpty()
            }
            .retryWhen { cause, _ ->
                if (cause is IOException) {
                    Timber.w(cause, "Failed to load TileJSON for coverage layer")

                    delay(TILEJSON_RETRY_DELAY)

                    true
                } else {
                    throw cause
                }
            }
            .stateIn(viewModelScope, started = SharingStartedStrategy, initialValue = emptyList())

    private val showMyLocation =
        MutableStateFlow(
            getApplication<StumblerApplication>()
                .checkMissingPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
                .isEmpty()
        )

    val mapViewport: StateFlow<Pair<LatLng, Double>> =
        mapLocationStore.mapViewport
            .filterNotNull()
            .stateIn(
                viewModelScope,
                started = SharingStartedStrategy,
                initialValue = LatLng.ORIGIN to DEFAULT_MAP_ZOOM,
            )

    private val mapBounds = Channel<Pair<LatLng, LatLng>>(capacity = Channel.CONFLATED)

    private val reportsInsideMapBounds =
        mapBounds
            .receiveAsFlow()
            .debounce(0.2.seconds)
            .flatMapLatest { bounds ->
                val (minLat, minLon) = bounds.first
                val (maxLat, maxLon) = bounds.second

                reportProvider.getReportsInsideBoundingBox(
                    minLatitude = minLat,
                    minLongitude = minLon,
                    maxLatitude = maxLat,
                    maxLongitude = maxLon,
                )
            }
            .stateIn(viewModelScope, started = SharingStartedStrategy, initialValue = emptyList())

    private val heatMapTiles =
        reportsInsideMapBounds
            .combine(
                mapViewport
                    .map { (_, zoom) -> mapZoomToGeohexResolution(zoom) }
                    .distinctUntilChanged()
            ) { reportsWithLocation, resolution ->
                reportsWithLocation.calculateHeatMapTiles(resolution)
            }
            .stateIn(
                viewModelScope,
                started = SharingStartedStrategy,
                initialValue = emptyObjectList(),
            )

    val heatMapPolygons =
        heatMapTiles
            .mapLatest { hexagons -> withContext(Dispatchers.Default) { hexagons.mapToFeatures() } }
            .stateIn(viewModelScope, started = SharingStartedStrategy, initialValue = emptyArray())

    val myLocation =
        showMyLocation
            .flatMapLatest {
                if (it) {
                    locationSourceProvider
                        .getLocationSource()
                        .getLocations(0.seconds, usePassiveProvider = false)
                } else {
                    emptyFlow()
                }
            }
            .shareIn(
                viewModelScope,
                started = SharingStartedStrategy,
                replay = 1,
            )

    private val _showReportDetailOptions = MutableStateFlow(emptyList<ReportWithTimestamp>())
    val showReportDetailOptions = _showReportDetailOptions.asStateFlow()

    init {
        viewModelScope.launch {
            if (mapLocationStore.mapViewport.value == null) {
                val latestReportLocation =
                    reportProvider
                        .getLatestReportLocation()
                        .map { report -> report?.let { LatLng(it.latitude, it.longitude) } }
                        .first()

                if (latestReportLocation != null) {
                    mapLocationStore.setMapViewport(latestReportLocation, DEFAULT_MAP_ZOOM)
                }
            }
        }
    }

    fun setShowMyLocation(value: Boolean) {
        showMyLocation.value = value
    }

    fun setMapViewport(center: LatLng, zoom: Double) {
        if (center != LatLng.ORIGIN || zoom != DEFAULT_MAP_ZOOM) {
            mapLocationStore.setMapViewport(center, zoom)
        }
    }

    @Suppress("MagicNumber")
    fun setMapBounds(
        minLatitude: Double,
        minLongitude: Double,
        maxLatitude: Double,
        maxLongitude: Double,
    ) {
        // Make the bounds slightly larger so that data in the map edges will be visible
        val latAdjust = abs(maxLatitude - minLatitude) * 0.1
        val lngAdjust =
            if (minLongitude > maxLongitude) {
                (360.0 + maxLongitude) - minLongitude
            } else {
                maxLongitude - minLongitude
            } * 0.1

        val bounds =
            LatLng(minLatitude - latAdjust, minLongitude - lngAdjust) to
                LatLng(maxLatitude + latAdjust, maxLongitude + lngAdjust)

        mapBounds.trySendBlocking(bounds)
    }

    fun closeReportSelectDialog() {
        _showReportDetailOptions.value = emptyList()
    }

    fun onHeatmapTileClicked(id: String) {
        viewModelScope.launch {
            val reportIds =
                heatMapTiles.value.firstOrNull { it.id == id }?.reportIds ?: emptyLongSet()

            val options =
                withContext(Dispatchers.Default) {
                    reportsInsideMapBounds.value
                        .filter { it.id in reportIds }
                        .sortedByDescending { it.timestamp }
                        .map { ReportWithTimestamp(reportId = it.id, timestamp = it.timestamp) }
                }

            _showReportDetailOptions.value = options
        }
    }
}

private data class HeatMapTile(
    /** GeoHex id */
    val id: String,
    val outline: List<LatLng>,
    /** From 0.0 to 1.0 */
    val heatPct: Float,
    /** Reports inside this heat map tile */
    val reportIds: LongSet,
)

data class ReportWithTimestamp(val reportId: Long, val timestamp: Instant)

private const val COORDINATE_PRECISION = 0.0001f

@Suppress("MagicNumber")
private suspend fun List<ReportWithLocation>.calculateHeatMapTiles(
    resolution: Int
): ObjectList<HeatMapTile> =
    withContext(Dispatchers.Default) {
        val truncatedCoords = MutableLongObjectMap<MutableLongSet>(size)

        forEach {
            currentCoroutineContext().ensureActive()

            // Calculating the hexagons is relatively expensive -> truncate coordinates first to
            // avoid unnecessary calculations
            val lat = it.latitude.toFloat()
            val lng = it.longitude.toFloat()

            val truncatedLat = lat - (lat % COORDINATE_PRECISION)
            val truncatedLng = lng - (lng % COORDINATE_PRECISION)

            val packedCoords =
                (truncatedLat.toRawBits().toLong() shl 32) or
                    (truncatedLng.toRawBits().toLong() and 0xFFFFFFFF)

            truncatedCoords.put(
                packedCoords,
                truncatedCoords.getOrDefault(packedCoords, mutableLongSetOf()).apply { add(it.id) },
            )
        }

        val reportsByHexagon = MutableScatterMap<String, MutableLongSet>()

        truncatedCoords.forEach { packedCoord, reportIds ->
            currentCoroutineContext().ensureActive()

            val lat = Float.fromBits((packedCoord shr 32).toInt()).toDouble()
            val lng = Float.fromBits((packedCoord and 0xFFFFFFFF).toInt()).toDouble()

            val hexKey = GeoHex.encode(lat, lng, resolution)!!

            reportsByHexagon.put(
                hexKey,
                reportsByHexagon.getOrDefault(hexKey, mutableLongSetOf()).apply {
                    addAll(reportIds)
                },
            )
        }

        MutableObjectList<HeatMapTile>(reportsByHexagon.size).apply {
            reportsByHexagon.forEach { hexKey, reportIds ->
                currentCoroutineContext().ensureActive()

                val zone = GeoHex.getZoneByCode(hexKey)

                add(
                    HeatMapTile(
                        id = hexKey,
                        outline = zone.hexCoords.map { coord -> LatLng(coord.lat, coord.lon) },
                        heatPct =
                            ((reportIds.size * REPORT_SIZE) / zone.hexSize)
                                .coerceAtMost(1.0)
                                .toFloat(),
                        reportIds = reportIds,
                    )
                )
            }
        }
    }

@Suppress("MagicNumber")
private fun mapZoomToGeohexResolution(mapZoom: Double): Int {
    // Convert map zoom level to a suitable geohex resolution
    return floor(mapZoom * 0.5 + 3).toInt().coerceIn(MIN_GEOHEX_RESOLUTION, MAX_GEOHEX_RESOLUTION)
}

private fun ObjectList<HeatMapTile>.mapToFeatures(): Array<Feature> {
    return Array(size) { index ->
        val heatMapTile = this[index]

        val geometry =
            Polygon.fromLngLats(
                listOf(heatMapTile.outline.map { (lat, lng) -> Point.fromLngLat(lng, lat) })
            )

        Feature.fromGeometry(
            geometry,
            JsonObject().apply { addProperty("pct", heatMapTile.heatPct) },
            heatMapTile.id,
        )
    }
}
