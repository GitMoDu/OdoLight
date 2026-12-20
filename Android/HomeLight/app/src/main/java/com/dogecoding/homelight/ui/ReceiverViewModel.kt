package com.dogecoding.homelight.ui

import androidx.lifecycle.ViewModel
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.homelight.data.HomeLightRepository
import com.dogecoding.homelight.protocol.CapturedInstallationReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * HomeLight-specific capture card presentation state layered on top of
 * [com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.ui.OpticalScannerViewModel].
 */
data class ReceiverCaptureUiState(
    val captureSequence: Long = 0L,
    val lastCapturedReport: CapturedInstallationReport? = null,
    val lastResolvedCapture: HomeLightRepository.ResolvedOpticalCapture? = null,
    val captureCardDismissed: Boolean = false,
) {
    val lastCapturedDump: CapturedInstallationReport? get() = lastCapturedReport

    val isCardVisible: Boolean
        get() = lastCapturedReport != null && !captureCardDismissed
}

class ReceiverViewModel : ViewModel() {

    private val _captureState = MutableStateFlow(ReceiverCaptureUiState())
    val captureState: StateFlow<ReceiverCaptureUiState> = _captureState.asStateFlow()

    fun onOpticalPacketCaptured(
        packet: CapturedOpticalPacket,
        captureSequence: Long,
    ): CapturedInstallationReport {
        val report = CapturedInstallationReport.fromOpticalPacket(packet)
        _captureState.value = ReceiverCaptureUiState(
            captureSequence = captureSequence,
            lastCapturedReport = report,
            lastResolvedCapture = null,
            captureCardDismissed = false,
        )
        return report
    }

    fun setResolvedCapture(
        captureSequence: Long,
        resolved: HomeLightRepository.ResolvedOpticalCapture,
    ) {
        _captureState.update { state ->
            if (state.captureSequence == captureSequence) {
                state.copy(lastResolvedCapture = resolved)
            } else {
                state
            }
        }
    }

    fun showSimulatedCapture(
        report: CapturedInstallationReport,
        resolved: HomeLightRepository.ResolvedOpticalCapture,
    ) {
        _captureState.update { state ->
            state.copy(
                captureSequence = -1L,
                lastCapturedReport = report,
                lastResolvedCapture = resolved,
                captureCardDismissed = false,
            )
        }
    }

    fun dismissCaptureSummary() {
        _captureState.update { it.copy(captureCardDismissed = true) }
    }
}
