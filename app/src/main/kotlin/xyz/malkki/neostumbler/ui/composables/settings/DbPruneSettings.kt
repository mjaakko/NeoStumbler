package xyz.malkki.neostumbler.ui.composables.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import xyz.malkki.neostumbler.R
import xyz.malkki.neostumbler.constants.PreferenceKeys
import xyz.malkki.neostumbler.data.settings.Settings
import xyz.malkki.neostumbler.data.settings.getIntFlow
import xyz.malkki.neostumbler.db.DbPruneWorker
import xyz.malkki.neostumbler.ui.composables.shared.ConfirmationDialog

private const val ONE_MONTH = 30
private const val TWO_MONTHS = 60
private const val SIX_MONTHS = 180
private const val NEVER = -1

private val TITLES =
    mapOf(
        ONE_MONTH to R.string.db_prune_one_month,
        TWO_MONTHS to R.string.db_prune_two_months,
        SIX_MONTHS to R.string.db_prune_six_months,
        NEVER to R.string.db_prune_never,
    )

@Composable
fun DbPruneSettings(settings: Settings = koinInject()) {
    val coroutineScope = rememberCoroutineScope()

    var confirmationDialogOpen by rememberSaveable { mutableStateOf(false) }
    if (confirmationDialogOpen) {
        ConfirmationDialog(
            title = null,
            description = stringResource(id = R.string.db_prune_never_confirmation),
            positiveButtonText = stringResource(id = R.string.ok),
            negativeButtonText = stringResource(id = R.string.cancel),
            onPositiveAction = {
                confirmationDialogOpen = false

                coroutineScope.launch {
                    settings.edit { setInt(PreferenceKeys.DB_PRUNE_DATA_MAX_AGE_DAYS, NEVER) }
                }
            },
            onNegativeAction = { confirmationDialogOpen = false },
        )
    }

    val dbPruneMaxAgeDays by
        settings
            .getIntFlow(
                PreferenceKeys.DB_PRUNE_DATA_MAX_AGE_DAYS,
                DbPruneWorker.DEFAULT_MAX_AGE_DAYS,
            )
            .collectAsStateWithLifecycle(initialValue = null)

    dbPruneMaxAgeDays?.let { selectedValue ->
        MultiChoiceSettings(
            title = stringResource(id = R.string.db_prune_title),
            options = TITLES.keys,
            selectedOption = selectedValue,
            titleProvider = { value ->
                TITLES[value]?.let { resourceId -> stringResource(resourceId) }
                    ?:
                    // Fallback for unsupported values
                    pluralStringResource(R.plurals.db_prune_custom_days, value, value)
            },
            onValueSelected = { newValue ->
                if (newValue == NEVER && dbPruneMaxAgeDays != NEVER) {
                    confirmationDialogOpen = true
                } else {
                    settings.edit { setInt(PreferenceKeys.DB_PRUNE_DATA_MAX_AGE_DAYS, newValue) }
                }
            },
        )
    }
}
