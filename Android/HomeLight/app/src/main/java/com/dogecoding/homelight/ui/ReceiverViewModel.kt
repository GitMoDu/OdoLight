package com.dogecoding.homelight.ui

import androidx.lifecycle.ViewModel
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.homelight.data.HomeLightRepository
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * HomeLight-specific capture card presentation state layered on top of
 * [com.dogecoding.android_embedded.inertia.components.optical_output.ui.OpticalScannerViewModel].
 */
data class ReceiverCaptureUiState(
    val captureSequence: Long = 0L,
    val lastCapturedDump: CapturedOdometryDump? = null,
    val lastResolvedCapture: HomeLightRepository.ResolvedOpticalCapture? = null,
    val captureCardDismissed: Boolean = false,
) {
    val isCardVisible: Boolean
        get() = lastCapturedDump != null && !captureCardDismissed
}

class ReceiverViewModel : ViewModel() {

    private val _captureState = MutableStateFlow(ReceiverCaptureUiState())
    val captureState: StateFlow<ReceiverCaptureUiState> = _captureState.asStateFlow()

    fun onOpticalPacketCaptured(
        packet: CapturedOpticalPacket,
        captureSequence: Long,
    ): CapturedOdometryDump {
        val dump = CapturedOdometryDump.fromOpticalPacket(packet)
        _captureState.value = ReceiverCaptureUiState(
            captureSequence = captureSequence,
            lastCapturedDump = dump,
            lastResolvedCapture = null,
            captureCardDismissed = false,
        )
        return dump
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
        dump: CapturedOdometryDump,
        resolved: HomeLightRepository.ResolvedOpticalCapture,
    ) {
        _captureState.update { state ->
            state.copy(
                captureSequence = -1L,
                lastCapturedDump = dump,
                lastResolvedCapture = resolved,
                captureCardDismissed = false,
            )
        }
    }

    fun dismissCaptureSummary() {
        _captureState.update { it.copy(captureCardDismissed = true) }
    }
}
