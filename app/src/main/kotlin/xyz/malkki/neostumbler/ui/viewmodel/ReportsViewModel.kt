package xyz.malkki.neostumbler.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import xyz.malkki.neostumbler.activescan.ActiveScanManager
import xyz.malkki.neostumbler.activescan.ScanState
import xyz.malkki.neostumbler.core.report.ReportWithStats
import xyz.malkki.neostumbler.data.location.GpsStatus
import xyz.malkki.neostumbler.data.location.GpsStatusSource
import xyz.malkki.neostumbler.data.reports.ReportProvider
import xyz.malkki.neostumbler.data.reports.ReportRemover
import xyz.malkki.neostumbler.utils.review.ReviewRequester

private const val MIN_REPORTS_FOR_REVIEW = 1000

private val SharingStartedStrategy = SharingStarted.WhileSubscribed(5.seconds)

class ReportsViewModel(
    reviewRequester: ReviewRequester,
    reportProvider: ReportProvider,
    private val reportRemover: ReportRemover,
    activeScanManager: ActiveScanManager,
    gpsStatusSource: GpsStatusSource,
) : ViewModel() {
    val reportsTotal =
        reportProvider
            .getReportCount()
            .stateIn(
                viewModelScope,
                started = SharingStartedStrategy,
                initialValue = 0,
            )

    val reportsNotUploaded =
        reportProvider
            .getNotUploadedReportCount()
            .stateIn(
                viewModelScope,
                started = SharingStartedStrategy,
                initialValue = 0,
            )
    val lastUpload =
        reportProvider
            .getLastReportUploadTime()
            .stateIn(
                viewModelScope,
                started = SharingStartedStrategy,
                initialValue = null,
            )

    val scanState: StateFlow<ScanState> = activeScanManager.state

    /** Number of reports created in the current scanning session */
    val reportsCreated: StateFlow<Int> = activeScanManager.reportsCreated

    val gpsStatus: StateFlow<GpsStatus?> = activeScanManager.gpsStatus

    val gpsAvailable: StateFlow<Boolean> =
        gpsStatusSource
            .isGpsAvailable()
            .stateIn(
                viewModelScope,
                started = SharingStartedStrategy,
                initialValue = false,
            )

    val reports: Flow<PagingData<ReportWithStats>> =
        reportProvider.getReportsWithStats().cachedIn(viewModelScope)

    val canRequestReview =
        if (!reviewRequester.isReviewSupported) {
                flowOf(false)
            } else {
                reportsTotal.map { it >= MIN_REPORTS_FOR_REVIEW }
            }
            .stateIn(
                viewModelScope,
                started = SharingStartedStrategy,
                initialValue = false,
            )

    fun deleteReport(reportId: Long) = viewModelScope.launch {
        reportRemover.deleteReport(reportId)
    }
}
