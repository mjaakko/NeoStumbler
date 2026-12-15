package xyz.malkki.neostumbler.ui.composables.reports

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DecimalFormat
import xyz.malkki.neostumbler.R
import xyz.malkki.neostumbler.data.location.GpsStatus
import xyz.malkki.neostumbler.extensions.toLtr
import xyz.malkki.neostumbler.ui.composables.shared.Gauge

@Composable
fun GpsStatus(gpsStatus: GpsStatus?) {
    val decimalFormat = DecimalFormat("#")

    val inUsePercentage =
        gpsStatus?.let { it.satellitesUsedInFix / it.satellitesTotal.toFloat() } ?: 0f

    val description =
        stringResource(
            R.string.satellites_in_use,
            gpsStatus?.satellitesUsedInFix ?: 0,
            gpsStatus?.satellitesTotal ?: 0,
        )

    Column(
        modifier =
            Modifier.size(48.dp).semantics(mergeDescendants = true) {
                contentDescription = description
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.size(32.dp)) {
            Gauge(
                modifier = Modifier.fillMaxSize(),
                percentage = inUsePercentage,
                backgroundColor = MaterialTheme.colorScheme.surfaceDim,
            )

            Icon(
                modifier = Modifier.fillMaxSize().padding(8.dp),
                painter = painterResource(id = R.drawable.satellite_alt_24px),
                contentDescription = null,
            )
        }

        val text = buildString {
            val satellitesInUse = gpsStatus?.satellitesUsedInFix?.let { decimalFormat.format(it) }

            append(satellitesInUse ?: "-")

            append(" / ")

            val satellitesTotal = gpsStatus?.satellitesTotal?.let { decimalFormat.format(it) }

            append(satellitesTotal ?: "-")
        }

        Text(text = text.toLtr(), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
