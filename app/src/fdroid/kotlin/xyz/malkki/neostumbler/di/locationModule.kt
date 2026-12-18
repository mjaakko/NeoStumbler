package xyz.malkki.neostumbler.di

import android.content.Context
import kotlinx.coroutines.flow.first
import org.koin.core.module.Module
import org.koin.dsl.module
import timber.log.Timber
import xyz.malkki.neostumbler.constants.PreferenceKeys
import xyz.malkki.neostumbler.data.location.LocationSourceProvider
import xyz.malkki.neostumbler.data.location.PlatformLocationSource
import xyz.malkki.neostumbler.data.settings.Settings
import xyz.malkki.neostumbler.data.settings.getBooleanFlow

private suspend fun Settings.preferFusedLocation(): Boolean =
    getBooleanFlow(PreferenceKeys.PREFER_FUSED_LOCATION, false).first()

val locationModule: Module = module {
    single<LocationSourceProvider> {
        val context: Context = get()
        val settings: Settings = get()

        LocationSourceProvider {
            if (settings.preferFusedLocation()) {
                Timber.i("Using fused location source")
                PlatformLocationSource(context, preferFusedProvider = true)
            } else {
                Timber.i("Using platform location source")
                PlatformLocationSource(context)
            }
        }
    }
}
