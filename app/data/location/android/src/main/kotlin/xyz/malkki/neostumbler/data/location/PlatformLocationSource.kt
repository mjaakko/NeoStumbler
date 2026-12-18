package xyz.malkki.neostumbler.data.location

import android.Manifest
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.annotation.RequiresPermission
import androidx.core.content.getSystemService
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import kotlin.time.Duration
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import timber.log.Timber
import xyz.malkki.neostumbler.core.Position
import xyz.malkki.neostumbler.core.observation.PositionObservation
import xyz.malkki.neostumbler.executors.ImmediateExecutor
import xyz.malkki.neostumbler.mapper.toPositionObservation

class PlatformLocationSource(
    context: Context,
    private val preferFusedProvider: Boolean = false,
) : LocationSource {
    private val appContext = context.applicationContext

    @RequiresPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    override fun getLocations(
        interval: Duration,
        usePassiveProvider: Boolean,
    ): Flow<PositionObservation> {
        val locationManager = appContext.getSystemService<LocationManager>() ?: return emptyFlow()

        return callbackFlow {
            val locationListener =
                object : LocationListenerCompat {
                    override fun onLocationChanged(location: Location) {
                        trySendBlocking(
                            location.toPositionObservation(
                                source = location.provider.locationProviderToPositionSource()
                            )
                        )
                    }

                    override fun onProviderDisabled(provider: String) {
                        Timber.w("Location provider $provider disabled")
                    }

                    override fun onProviderEnabled(provider: String) {
                        Timber.i("Location provider $provider enabled")
                    }
                }

            val locationIntervalMillis = interval.inWholeMilliseconds

            val provider =
                if (usePassiveProvider) {
                    LocationManager.PASSIVE_PROVIDER
                } else {
                    locationManager.fusedProviderOrNull().takeIf { preferFusedProvider }
                        ?: LocationManager.GPS_PROVIDER
                }

            Timber.i("Using %s provider for location updates", provider)

            locationManager
                .getLastKnownLocation(provider)
                ?.toPositionObservation(source = provider.locationProviderToPositionSource())
                ?.let { send(it) }

            val locationRequest =
                LocationRequestCompat.Builder(locationIntervalMillis)
                    .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
                    .setMinUpdateIntervalMillis(locationIntervalMillis)
                    .setMaxUpdateDelayMillis(0)
                    .setMinUpdateDistanceMeters(0.0f)
                    .setMaxUpdates(Int.MAX_VALUE)
                    .setDurationMillis(Long.MAX_VALUE)
                    .build()

            LocationManagerCompat.requestLocationUpdates(
                locationManager,
                provider,
                locationRequest,
                ImmediateExecutor,
                locationListener,
            )

            awaitClose { LocationManagerCompat.removeUpdates(locationManager, locationListener) }
        }
    }
}

/** Name of the fused location provider or null if not available */
private fun LocationManager.fusedProviderOrNull(): String? {
    val fusedProviderName =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            LocationManager.FUSED_PROVIDER
        } else {
            "fused"
        }

    return fusedProviderName.takeIf { it in getProviders(true) }
}

private fun String?.locationProviderToPositionSource(): Position.Source {
    return when (this) {
        LocationManager.NETWORK_PROVIDER -> Position.Source.NETWORK
        LocationManager.GPS_PROVIDER -> Position.Source.GPS
        else -> Position.Source.FUSED
    }
}
