package xyz.malkki.neostumbler.ui.composables.settings

import androidx.compose.runtime.Composable

@Composable
fun FusedLocationToggle() {
    FusedLocationProviderToggle(defaultEnabled = false)
}
