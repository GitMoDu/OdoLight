package com.dogecoding.homelight.ui

import android.content.Context
import android.util.Log
import androidx.camera.core.Preview
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dogecoding.android_embedded.inertia.components.optical_output.camera.CameraCaptureController
import com.dogecoding.android_embedded.inertia.components.optical_output.camera.CameraConfig
import com.dogecoding.android_embedded.inertia.components.optical_output.camera.CameraTelemetry
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.OpticalReceiverPipeline
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.ReceiverPipelineState
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.ReceiverStatus
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.ScannerNotificationEvent
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BitOrderMode
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BlobLayoutPreset
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.OpticalStripTracker
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.RoiBlobSampler
import com.dogecoding.homelight.data.HomeLightRepository
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

data class ReceiverUiState(
    val pipeline: ReceiverPipelineState = ReceiverPipelineState(),
    val camera: CameraTelemetry = CameraTelemetry(),
    val selectedLayoutPreset: BlobLayoutPreset = BlobLayoutPreset.HORIZONTAL_STRIP,
    val bitOrderMode: BitOrderMode = BitOrderMode.AUTO,
    val autoTrackingEnabled: Boolean = true,
    val dampenedManualCapture: Boolean = true,
    val shutterPresetIndex: Int = CameraConfig.DEFAULT_SHUTTER_PRESET_INDEX,
    val zoomFactor: Int = CameraConfig.DEFAULT_ZOOM_FACTOR,
    val controlsExpanded: Boolean = false,
    val rotationLocked: Boolean = true,
    val debugMode: Boolean = false,
    val lastHandledCaptureSeq: Long = 0L,
    val captureCardDismissed: Boolean = false,
    val lastCapturedDump: CapturedOdometryDump? = null,
    val lastResolvedCapture: HomeLightRepository.ResolvedOpticalCapture? = null,
)

class ReceiverViewModel : ViewModel() {

    private val cameraController: CameraCaptureController by lazy {
        CameraCaptureController(onLuminanceFrame = pipeline::onFrame)
    }

    private val pipeline = OpticalReceiverPipeline(
        blobSampler = RoiBlobSampler(autoAdaptive = true),
        blobDetector = OpticalStripTracker(),
        onDebugLog = { msg -> Log.d(DBG_TAG, msg) },
        onExposureLockRequested = { locked -> cameraController.setExposureLocked(locked) },
        onSeekExposureHint = { peak, median, allowAdjust, tsNs ->
            cameraController.updateSeekExposureHint(
                framePeakNorm = peak,
                frameMedianNorm = median,
                allowAdjust = allowAdjust,
                timestampNs = tsNs,
            )
        },
        alwaysBuildDebugTelemetry = false,
    )

    val scannerEvents: SharedFlow<ScannerNotificationEvent> = pipeline.events

    private data class ControlPrefs(
        val selectedLayoutPreset: BlobLayoutPreset = BlobLayoutPreset.HORIZONTAL_STRIP,
        val bitOrderMode: BitOrderMode = BitOrderMode.AUTO,
        val autoTrackingEnabled: Boolean = true,
        val dampenedManualCapture: Boolean = true,
        val shutterPresetIndex: Int = CameraConfig.DEFAULT_SHUTTER_PRESET_INDEX,
        val zoomFactor: Int = CameraConfig.DEFAULT_ZOOM_FACTOR,
        val controlsExpanded: Boolean = false,
        val rotationLocked: Boolean = true,
        val debugMode: Boolean = false,
        val lastHandledCaptureSeq: Long = 0L,
        val captureCardDismissed: Boolean = false,
        val lastResolvedCapture: HomeLightRepository.ResolvedOpticalCapture? = null,
        val simulatedDump: CapturedOdometryDump? = null,
    )

    private val controlPrefs = MutableStateFlow(ControlPrefs())

    private var cachedDumpSeq: Long = -1L
    private var cachedDump: CapturedOdometryDump? = null

    val uiState: StateFlow<ReceiverUiState> = combine(
        pipeline.state,
        cameraController.telemetry,
        controlPrefs,
    ) { pipelineState, cameraTelemetry, prefs ->
        val syncedShutterIdx = if (cameraTelemetry.manualExposureActive && cameraTelemetry.currentExposureTimeNs > 0L) {
            CameraConfig.nearestShutterPresetIndex(cameraTelemetry.currentExposureTimeNs)
        } else {
            prefs.shutterPresetIndex
        }
        val packet = pipelineState.lastCapturedPacket
        val decodedDump = when {
            packet == null -> {
                cachedDumpSeq = -1L
                cachedDump = null
                null
            }
            cachedDumpSeq == pipelineState.captureSequence && cachedDump != null -> cachedDump
            else -> CapturedOdometryDump.fromOpticalPacket(packet).also {
                cachedDumpSeq = pipelineState.captureSequence
                cachedDump = it
            }
        }
        ReceiverUiState(
            pipeline = pipelineState,
            camera = cameraTelemetry,
            selectedLayoutPreset = prefs.selectedLayoutPreset,
            bitOrderMode = prefs.bitOrderMode,
            autoTrackingEnabled = prefs.autoTrackingEnabled,
            dampenedManualCapture = prefs.dampenedManualCapture,
            shutterPresetIndex = syncedShutterIdx,
            zoomFactor = if (cameraTelemetry.isBound) cameraTelemetry.zoomFactor else prefs.zoomFactor,
            controlsExpanded = prefs.controlsExpanded,
            rotationLocked = prefs.rotationLocked,
            debugMode = prefs.debugMode,
            lastHandledCaptureSeq = prefs.lastHandledCaptureSeq,
            captureCardDismissed = prefs.captureCardDismissed,
            lastCapturedDump = prefs.simulatedDump ?: decodedDump,
            lastResolvedCapture = prefs.lastResolvedCapture,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ReceiverUiState(),
    )

    fun bindCamera(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider,
    ) {
        val prefs = controlPrefs.value
        val shutterUs = CameraConfig.SHUTTER_PRESETS_US[
            prefs.shutterPresetIndex.coerceIn(CameraConfig.SHUTTER_PRESETS_US.indices),
        ]
        viewModelScope.launch {
            cameraController.bind(
                context = context.applicationContext,
                lifecycleOwner = lifecycleOwner,
                surfaceProvider = surfaceProvider,
                config = CameraConfig(
                    targetFps = 60,
                    manualExposureEnabled = prefs.dampenedManualCapture,
                    manualExposureTimeNs = shutterUs * 1_000L,
                    autoNegativeEvBias = true,
                    zoomFactor = prefs.zoomFactor,
                ),
            )
        }
    }

    fun updateViewportSize(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            cameraController.setViewportSize(width, height)
        }
    }

    fun dismissCaptureSummary() {
        controlPrefs.update { it.copy(captureCardDismissed = true, simulatedDump = null) }
    }

    fun showSimulatedCapture(
        dump: CapturedOdometryDump,
        resolved: HomeLightRepository.ResolvedOpticalCapture,
    ) {
        controlPrefs.update {
            it.copy(
                captureCardDismissed = false,
                simulatedDump = dump,
                lastResolvedCapture = resolved,
            )
        }
    }

    /**
     * Temporarily pauses frame decoding only while a modal dialog (such as new-lamp onboarding)
     * covers the scanner, automatically resuming continuous scanning when dismissed.
     */
    fun setScanningPausedForDialog(paused: Boolean) {
        if (paused) {
            pipeline.setArmed(false)
        } else {
            val currentlyPaused = pipeline.state.value.status == ReceiverStatus.DISARMED
            if (currentlyPaused) {
                pipeline.setArmed(true)
            }
        }
    }

    fun selectLayoutPreset(preset: BlobLayoutPreset) {
        controlPrefs.update { it.copy(selectedLayoutPreset = preset) }
        pipeline.setRegions(preset.defaultRegions(BlobLayoutPreset.DEFAULT_SPAN))
    }

    fun setAutoTrackingEnabled(enabled: Boolean) {
        controlPrefs.update { it.copy(autoTrackingEnabled = enabled) }
        pipeline.setAutoTrackingEnabled(enabled)
    }

    fun setDampenedManualCapture(enabled: Boolean) {
        controlPrefs.update { it.copy(dampenedManualCapture = enabled) }
        cameraController.setManualExposureEnabled(enabled)
    }

    fun updateShutterPresetIndex(index: Int) {
        val clamped = index.coerceIn(CameraConfig.SHUTTER_PRESETS_US.indices)
        val exposureNs = CameraConfig.SHUTTER_PRESETS_US[clamped] * 1_000L
        controlPrefs.update {
            it.copy(
                dampenedManualCapture = true,
                shutterPresetIndex = clamped,
            )
        }
        cameraController.setManualExposureTimeNs(exposureNs)
    }

    fun enableAutoShutterRanging() {
        controlPrefs.update {
            it.copy(
                dampenedManualCapture = true,
                shutterPresetIndex = CameraConfig.DEFAULT_SHUTTER_PRESET_INDEX,
            )
        }
        cameraController.resetAutoExposureRanging()
    }

    fun selectBitOrderMode(mode: BitOrderMode) {
        controlPrefs.update { it.copy(bitOrderMode = mode) }
        pipeline.setBitOrderMode(mode)
    }

    fun updateExposureCompensation(index: Int) {
        cameraController.setExposureCompensationIndex(index)
    }

    fun setZoomFactor(zoomFactor: Int): Int {
        val applied = cameraController.setIntegerZoom(zoomFactor)
        controlPrefs.update { it.copy(zoomFactor = applied) }
        return applied
    }

    fun toggleControlsExpanded() {
        controlPrefs.update { it.copy(controlsExpanded = !it.controlsExpanded) }
    }

    fun toggleRotationLocked(): Boolean {
        var nowLocked = true
        controlPrefs.update {
            nowLocked = !it.rotationLocked
            it.copy(rotationLocked = nowLocked)
        }
        return nowLocked
    }

    fun toggleDebugMode(): Boolean {
        var enabled = false
        controlPrefs.update {
            enabled = !it.debugMode
            it.copy(debugMode = enabled)
        }
        pipeline.debugLoggingEnabled = enabled
        return enabled
    }

    fun clearDebugBuffers() {
        pipeline.clearDebugHistory()
    }

    fun buildDebugReport(): String {
        val s = uiState.value
        val p = s.pipeline
        val d = p.debug
        val lums = p.latestSnapshot?.channels?.mapIndexed { idx, ch ->
            val net = (ch.luminance * 255f).toInt()
            val raw = (ch.rawLuminance * 255f).toInt()
            val bg = (ch.backgroundLuminance * 255f).toInt()
            "S$idx:$net(r$raw/b$bg)${if (ch.isHigh) "*" else ""}"
        }?.joinToString(" ") ?: "(none)"

        val expDesc = if (s.camera.manualExposureActive) {
            String.format(
                Locale.US,
                "MAN(%.2fms ISO%d)",
                s.camera.currentExposureTimeNs / 1_000_000.0,
                s.camera.currentIso,
            )
        } else {
            "AE(${if (s.camera.exposureLocked) "LOCK" else "AUTO"} EV=${s.camera.currentExposureCompensationIndex})"
        }

        return buildString {
            appendLine("=== HomeLight Optical Debug ===")
            appendLine(
                String.format(
                    Locale.US,
                    "FPS=%.1f (applied=%s) dt=%.1fms rot=%d° zoom=%dx view=%s img=%s exp=%s",
                    s.camera.measuredFps,
                    s.camera.appliedFpsRange?.toString() ?: "default",
                    d.frameDtMs,
                    d.rotationDegrees,
                    s.camera.zoomFactor,
                    d.viewportResolution,
                    d.uprightFrameResolution,
                    expDesc,
                ),
            )
            appendLine(
                String.format(
                    Locale.US,
                    "Discovery=%s profile=%s agg=%d (lo=%d hi=%d)",
                    d.discoveryStage.label,
                    d.activeProfile?.label ?: "-",
                    (d.aggregateBrightness * 255f).toInt(),
                    (d.discoveryLowLevel * 255f).toInt(),
                    (d.discoveryHighLevel * 255f).toInt(),
                ),
            )
            appendLine(
                String.format(
                    Locale.US,
                    "Track=%s (ang=%.1f° pitch=%.1fpx c=%.2f lit=%d) | AutoBright=%s (cal=%s off=%d on=%d thr=%d)",
                    d.trackingStatus.label,
                    d.stripAngleDeg,
                    d.stripPitchPx,
                    d.perspectiveC,
                    d.litSlotCount,
                    if (d.adaptive.enabled) "ON" else "OFF",
                    if (d.adaptive.calibrated) "Y" else "N",
                    (d.adaptive.globalOff * 255f).toInt(),
                    (d.adaptive.globalOn * 255f).toInt(),
                    (d.adaptive.effectiveThreshold * 255f).toInt(),
                ),
            )
            appendLine(
                String.format(
                    Locale.US,
                    "Layout=%s bitOrder=%s",
                    s.selectedLayoutPreset.name,
                    s.bitOrderMode.name,
                ),
            )
            appendLine("Lanes: $lums")
            appendLine(
                String.format(
                    Locale.US,
                    "Parallel: mask=0x%X groups=%d bit=%d/5",
                    d.liveLaneMask,
                    d.parallelGroupsDecoded,
                    d.parallelGroupBitCount,
                ),
            )
            if (d.monochromeRecentHexBytes.isNotEmpty()) {
                appendLine("MONO [rx=${d.monochromeBytesReceived}/${d.monochromeExpectedBytes ?: "?"}]: ${d.monochromeRecentHexBytes.joinToString(" ")}")
            }
            appendLine("FWD [${d.forwardLane.status} grps=${d.forwardLane.groupsDecoded} err=${d.forwardLane.lastError ?: "-"}]: ${d.forwardLane.recentHexBytes.joinToString(" ")}")
            appendLine("REV [${d.reversedLane.status} grps=${d.reversedLane.groupsDecoded} err=${d.reversedLane.lastError ?: "-"}]: ${d.reversedLane.recentHexBytes.joinToString(" ")}")
        }
    }

    fun markCaptureHandlingStarted(captureSeq: Long) {
        controlPrefs.update {
            it.copy(
                lastHandledCaptureSeq = captureSeq,
                captureCardDismissed = false,
                lastResolvedCapture = null,
                simulatedDump = null,
            )
        }
    }

    fun setResolvedCapture(
        captureSeq: Long,
        resolved: HomeLightRepository.ResolvedOpticalCapture,
    ) {
        controlPrefs.update { prefs ->
            if (prefs.lastHandledCaptureSeq == captureSeq) {
                prefs.copy(lastResolvedCapture = resolved)
            } else {
                prefs
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cameraController.shutdown()
    }

    companion object {
        private const val DBG_TAG = "HomeLightOpticalDbg"
    }
}
