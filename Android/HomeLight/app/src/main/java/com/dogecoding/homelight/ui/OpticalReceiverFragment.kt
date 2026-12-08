package com.dogecoding.homelight.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BitOrderMode
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BlobLayoutPreset
import com.dogecoding.homelight.R
import com.dogecoding.homelight.cloud.HomeLightCloudViewModel
import com.dogecoding.homelight.data.HomeLightRepository
import com.dogecoding.homelight.databinding.FragmentOpticalReceiverBinding
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import com.google.android.material.slider.Slider
import kotlinx.coroutines.launch

/**
 * Standalone, lamp-agnostic automatic-continuous optical scanner.
 *
 * Continuously scans for OpticalOutput v1 discovery (`1 0 1 0 1 1 0` + 5-cell profile, 1..64 regions)
 * with dual-direction (`0→N-1` and `N-1→0`) candidate decoding and ambiguity rejection — no manual
 * arming or re-arming required.
 */
class OpticalReceiverFragment : Fragment() {

    private var _binding: FragmentOpticalReceiverBinding? = null
    private val binding get() = _binding!!

    private val lampsViewModel: LampsViewModel by activityViewModels()
    private val cloudViewModel: HomeLightCloudViewModel by activityViewModels()
    private val receiverViewModel: ReceiverViewModel by viewModels()

    private var cameraBound = false
    private var suppressControlCallbacks = false

    private var zoomController: ViewfinderZoomController? = null
    private var hudRenderer: OpticalReceiverHudRenderer? = null

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            binding.layoutPermissionOverlay.visibility = View.GONE
            bindCameraIfPermitted()
        } else {
            binding.layoutPermissionOverlay.visibility = View.VISIBLE
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentOpticalReceiverBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Keep ImageAnalysis fillCenter viewport transform synced to exact PreviewView pixels.
        binding.previewView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            receiverViewModel.updateViewportSize(v.width, v.height)
        }
        binding.previewView.post {
            _binding?.previewView?.let { pv ->
                receiverViewModel.updateViewportSize(pv.width, pv.height)
            }
        }

        childFragmentManager.setFragmentResultListener(
            NewLampDiscoveredDialogFragment.RESULT_KEY,
            viewLifecycleOwner,
        ) { _, result ->
            val action = result.getString(NewLampDiscoveredDialogFragment.RESULT_ACTION)
            val discoveredLampId = result.getString(NewLampDiscoveredDialogFragment.RESULT_LAMP_ID)
            when (action) {
                NewLampDiscoveredDialogFragment.ACTION_OPEN_LAMP -> {
                    if (!discoveredLampId.isNullOrBlank()) {
                        findNavController().navigate(
                            R.id.action_receiver_to_detail,
                            bundleOf("lampId" to discoveredLampId),
                        )
                    }
                }
                NewLampDiscoveredDialogFragment.ACTION_SCAN_ANOTHER -> {
                    receiverViewModel.dismissCaptureSummary()
                    receiverViewModel.setScanningPausedForDialog(false)
                }
                NewLampDiscoveredDialogFragment.ACTION_DISMISSED -> {
                    receiverViewModel.setScanningPausedForDialog(false)
                }
            }
        }

        val viewScope = viewLifecycleOwner.lifecycleScope
        zoomController = ViewfinderZoomController(
            binding = binding,
            lifecycleScope = viewScope,
            currentZoomFactor = { receiverViewModel.uiState.value.zoomFactor },
            confirmedZoomRatio = { receiverViewModel.uiState.value.camera.confirmedZoomRatio },
            onRequestZoomFactor = { receiverViewModel.setZoomFactor(it) },
        ).also { it.attachPinchGesture() }

        hudRenderer = OpticalReceiverHudRenderer(
            binding = binding,
            lifecycleScope = viewScope,
        ).also { it.buildBitStripCells() }

        setupControls()
        checkCameraPermissionAndBind()
        observeFlows()
    }

    override fun onResume() {
        super.onResume()
        requireActivity().window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyRotationLock(receiverViewModel.uiState.value.rotationLocked)
        if (childFragmentManager.findFragmentByTag(NewLampDiscoveredDialogFragment.TAG) == null) {
            receiverViewModel.setScanningPausedForDialog(false)
        }
    }

    override fun onPause() {
        super.onPause()
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun applyRotationLock(locked: Boolean) {
        val act = activity ?: return
        val desired = if (locked) {
            ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (act.requestedOrientation != desired) {
            act.requestedOrientation = desired
        }
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnToggleControls.setOnClickListener {
            receiverViewModel.toggleControlsExpanded()
        }

        binding.btnSimulateScan.setOnClickListener {
            triggerCaptureHaptic()
            lampsViewModel.simulateOpticalScan { dump, resolved ->
                receiverViewModel.showSimulatedCapture(dump, resolved)
                cloudViewModel.syncImmediately(silent = true)
                presentNewLampDialogIfNeeded(dump, resolved)
            }
        }

        binding.btnToggleDebug.setOnClickListener {
            val enabled = receiverViewModel.toggleDebugMode()
            Toast.makeText(
                requireContext(),
                if (enabled) "Debug mode ON (live luminance + hex stream)" else "Debug mode OFF",
                Toast.LENGTH_SHORT,
            ).show()
        }

        binding.btnDebugCopy.setOnClickListener {
            val report = receiverViewModel.buildDebugReport()
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("HomeLight Optical Debug", report))
            Toast.makeText(requireContext(), "Debug snapshot copied to clipboard", Toast.LENGTH_SHORT).show()
        }

        binding.btnDebugClear.setOnClickListener {
            receiverViewModel.clearDebugBuffers()
        }

        binding.btnRotationLock.setOnClickListener {
            val nowLocked = receiverViewModel.toggleRotationLocked()
            applyRotationLock(nowLocked)
            Toast.makeText(
                requireContext(),
                if (nowLocked) "Rotation locked" else "Rotation unlocked — rotate freely",
                Toast.LENGTH_SHORT,
            ).show()
        }

        binding.btnDismissCapture.setOnClickListener {
            receiverViewModel.dismissCaptureSummary()
        }

        binding.btnOpenDetectedLamp.setOnClickListener {
            val resolved = receiverViewModel.uiState.value.lastResolvedCapture ?: return@setOnClickListener
            findNavController().navigate(
                R.id.action_receiver_to_detail,
                bundleOf("lampId" to resolved.lamp.id),
            )
        }

        binding.btnGrantCamera.setOnClickListener {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        binding.switchAutoTrack.setOnCheckedChangeListener { _, isChecked ->
            if (suppressControlCallbacks) return@setOnCheckedChangeListener
            receiverViewModel.setAutoTrackingEnabled(isChecked)
        }

        binding.switchDampenedCapture.setOnCheckedChangeListener { _, isChecked ->
            if (suppressControlCallbacks) return@setOnCheckedChangeListener
            receiverViewModel.setDampenedManualCapture(isChecked)
        }

        binding.chipGroupRxLayout.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressControlCallbacks) return@setOnCheckedStateChangeListener
            val preset = when (checkedIds.firstOrNull()) {
                R.id.chip_rx_vertical -> BlobLayoutPreset.VERTICAL_STRIP
                else -> BlobLayoutPreset.HORIZONTAL_STRIP
            }
            receiverViewModel.selectLayoutPreset(preset)
        }

        binding.chipGroupBitOrder.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressControlCallbacks) return@setOnCheckedStateChangeListener
            val mode = when (checkedIds.firstOrNull()) {
                R.id.chip_order_fwd -> BitOrderMode.FORWARD
                R.id.chip_order_rev -> BitOrderMode.REVERSED
                else -> BitOrderMode.AUTO
            }
            receiverViewModel.selectBitOrderMode(mode)
        }

        binding.sliderExposure.addOnSliderTouchListener(
            object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {
                    hudRenderer?.isDraggingShutterSlider = true
                }

                override fun onStopTrackingTouch(slider: Slider) {
                    hudRenderer?.isDraggingShutterSlider = false
                }
            },
        )

        binding.sliderExposure.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val cam = receiverViewModel.uiState.value.camera
                if (cam.manualExposureActive) {
                    receiverViewModel.updateShutterPresetIndex(value.toInt())
                } else {
                    receiverViewModel.updateExposureCompensation(value.toInt())
                }
            }
        }

        binding.btnShutterAuto.setOnClickListener {
            zoomController?.performTickHaptic()
            receiverViewModel.enableAutoShutterRanging()
        }
    }

    private fun checkCameraPermissionAndBind() {
        val granted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            binding.layoutPermissionOverlay.visibility = View.GONE
            bindCameraIfPermitted()
        } else {
            binding.layoutPermissionOverlay.visibility = View.VISIBLE
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun bindCameraIfPermitted() {
        if (cameraBound) return
        cameraBound = true
        receiverViewModel.bindCamera(
            context = requireContext(),
            lifecycleOwner = viewLifecycleOwner,
            surfaceProvider = binding.previewView.surfaceProvider,
        )
    }

    private fun observeFlows() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    receiverViewModel.uiState.collect { state ->
                        renderUiState(state)
                    }
                }
                launch {
                    receiverViewModel.scannerEvents.collect { event ->
                        hudRenderer?.showSlideNotification(event)
                    }
                }
            }
        }
    }

    private fun renderUiState(state: ReceiverUiState) {
        val ctx = requireContext()
        val pipeline = state.pipeline
        val camera = state.camera

        // 1. Live Canvas viewfinder brackets, tracked cutout quad, reticles & debug luminance
        binding.blobOverlayView.updateState(
            newRegions = pipeline.regions,
            newSnapshot = pipeline.latestSnapshot,
            newStatus = pipeline.status,
            newBitOrderMode = state.bitOrderMode,
            newActiveDirection = pipeline.activeDirection,
            newCutoutQuad = pipeline.cutoutQuad,
            newTrackingStatus = pipeline.trackingStatus,
            newActiveProfile = pipeline.activeProfile,
            newDebugMode = state.debugMode,
        )

        // 2. Discrete integer zoom pill selector & confirmed sensor zoom sync
        zoomController?.render(
            zoomFactors = camera.availableZoomFactors,
            activeZoom = state.zoomFactor,
            confirmedRatio = camera.confirmedZoomRatio,
        )

        // 3. Rotation lock & Debug mode buttons
        applyRotationLock(state.rotationLocked)
        binding.btnRotationLock.setImageResource(
            if (state.rotationLocked) R.drawable.ic_screen_lock_rotation else R.drawable.ic_screen_rotation,
        )
        binding.btnRotationLock.setColorFilter(
            ContextCompat.getColor(
                ctx,
                if (state.rotationLocked) R.color.accent_cyan else R.color.text_secondary,
            ),
        )
        binding.btnRotationLock.contentDescription =
            if (state.rotationLocked) "Unlock screen rotation" else "Lock screen rotation"

        binding.btnToggleDebug.setTextColor(
            ContextCompat.getColor(
                ctx,
                if (state.debugMode) R.color.accent_amber else R.color.text_secondary,
            ),
        )

        val capture = state.lastCapturedDump
        val captureCardVisible = capture != null && pipeline.captureSequence > 0L && !state.captureCardDismissed

        // 4. Live HUD: debug card, status badge, telemetry, prompt pill, shutter bar, lane strip
        hudRenderer?.render(state, captureCardVisible)

        // 5. Collapsible advanced settings panel (skip child updates while collapsed)
        renderAdvancedControlsPanel(state)

        // 6. Continuous Capture Reaction: resolve lamp by InstallationId, vibrate, sync
        //    immediately, and present the "New lamp found!" flow whenever a new InstallationId
        //    is seen — without stopping continuous scanning.
        val captureSeq = pipeline.captureSequence
        if (capture != null && captureSeq > 0L) {
            if (state.lastHandledCaptureSeq != captureSeq) {
                receiverViewModel.markCaptureHandlingStarted(captureSeq)
                triggerCaptureHaptic()
                lampsViewModel.saveScannedOpticalPacket(capture) { resolved ->
                    receiverViewModel.setResolvedCapture(captureSeq, resolved)
                    cloudViewModel.syncImmediately(silent = true)
                    presentNewLampDialogIfNeeded(capture, resolved)
                }
            }

            if (captureCardVisible) {
                OpticalCaptureFormatter.renderCaptureCard(
                    binding = binding,
                    dump = capture,
                    resolved = state.lastResolvedCapture,
                    isCloudConnected = cloudViewModel.isCloudConnected(),
                )
            } else {
                binding.cardCaptureSummary.visibility = View.GONE
            }
        } else if (capture != null && captureCardVisible) {
            OpticalCaptureFormatter.renderCaptureCard(
                binding = binding,
                dump = capture,
                resolved = state.lastResolvedCapture,
                isCloudConnected = cloudViewModel.isCloudConnected(),
            )
        } else {
            binding.cardCaptureSummary.visibility = View.GONE
        }
    }

    private fun renderAdvancedControlsPanel(state: ReceiverUiState) {
        val controlsVis = if (state.controlsExpanded) View.VISIBLE else View.GONE
        if (binding.cardControlsPanel.visibility != controlsVis) {
            binding.cardControlsPanel.visibility = controlsVis
        }
        if (!state.controlsExpanded) return

        val camera = state.camera
        suppressControlCallbacks = true
        if (binding.switchAutoTrack.isChecked != state.autoTrackingEnabled) {
            binding.switchAutoTrack.isChecked = state.autoTrackingEnabled
        }
        val manualGuideVis = if (state.autoTrackingEnabled) View.GONE else View.VISIBLE
        if (binding.layoutManualGuideOrientation.visibility != manualGuideVis) {
            binding.layoutManualGuideOrientation.visibility = manualGuideVis
        }
        if (binding.switchDampenedCapture.isEnabled != camera.supportsManualExposure) {
            binding.switchDampenedCapture.isEnabled = camera.supportsManualExposure
        }
        val dampChecked = camera.supportsManualExposure && camera.manualExposureActive
        if (binding.switchDampenedCapture.isChecked != dampChecked) {
            binding.switchDampenedCapture.isChecked = dampChecked
        }
        val layoutChipId = when (state.selectedLayoutPreset) {
            BlobLayoutPreset.HORIZONTAL_STRIP -> R.id.chip_rx_horizontal
            BlobLayoutPreset.VERTICAL_STRIP -> R.id.chip_rx_vertical
        }
        if (binding.chipGroupRxLayout.checkedChipId != layoutChipId) {
            binding.chipGroupRxLayout.check(layoutChipId)
        }
        val bitOrderChipId = when (state.bitOrderMode) {
            BitOrderMode.AUTO -> R.id.chip_order_auto
            BitOrderMode.FORWARD -> R.id.chip_order_fwd
            BitOrderMode.REVERSED -> R.id.chip_order_rev
        }
        if (binding.chipGroupBitOrder.checkedChipId != bitOrderChipId) {
            binding.chipGroupBitOrder.check(bitOrderChipId)
        }
        suppressControlCallbacks = false
    }

    private fun presentNewLampDialogIfNeeded(
        dump: CapturedOdometryDump,
        resolved: HomeLightRepository.ResolvedOpticalCapture,
    ) {
        if (!isAdded || resolved.matchKind != HomeLightRepository.LampMatchKind.CREATED_NEW) return
        val existing = childFragmentManager.findFragmentByTag(NewLampDiscoveredDialogFragment.TAG)
        if (existing == null) {
            receiverViewModel.setScanningPausedForDialog(true)
            NewLampDiscoveredDialogFragment.newInstance(
                lamp = resolved.lamp,
                metaLine = OpticalCaptureFormatter.formatMetaLine(dump),
                packetSummary = OpticalCaptureFormatter.formatCaptureSummary(dump),
            ).show(childFragmentManager, NewLampDiscoveredDialogFragment.TAG)
        }
    }

    private fun triggerCaptureHaptic() {
        val root = _binding?.root ?: return
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        root.performHapticFeedback(constant)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        zoomController?.destroy()
        zoomController = null
        hudRenderer?.destroy()
        hudRenderer = null
        val act = activity
        if (act != null && !act.isChangingConfigurations) {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        cameraBound = false
        _binding = null
    }
}
