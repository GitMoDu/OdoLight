package com.dogecoding.homelight.ui

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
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
import com.dogecoding.android_embedded.inertia.components.optical_output.camera.CameraCaptureController
import com.dogecoding.android_embedded.inertia.components.optical_output.camera.CameraConfig
import com.dogecoding.android_embedded.inertia.components.optical_output.camera.CameraTelemetry
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.DiscoveryStage
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.ReceiverStatus
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.ScannerEventKind
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.ScannerNotificationEvent
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BitOrderMode
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BlobLayoutPreset
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.DetectedBitDirection
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.TrackingStatus
import com.dogecoding.homelight.R
import com.dogecoding.homelight.cloud.HomeLightCloudViewModel
import com.dogecoding.homelight.data.HomeLightRepository
import com.dogecoding.homelight.databinding.FragmentOpticalReceiverBinding
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import com.dogecoding.homelight.protocol.DecodedInstallationMetrics
import com.dogecoding.homelight.protocol.InstallationOdometryCodec
import com.dogecoding.homelight.protocol.OpticalRecordFormats
import com.dogecoding.homelight.protocol.formatDurationSeconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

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
    private var isDraggingShutterSlider = false
    private var notifDismissJob: Job? = null

    private val slotCells = ArrayList<TextView>(4)

    // Discrete integer zoom UI presentation & smooth viewfinder transition state.
    private val fastOutSlowIn = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    private val decelerate = DecelerateInterpolator()
    private var availableZoomFactors: List<Int> = emptyList()
    private val zoomButtons = ArrayList<TextView>(4)
    private var highlightedZoomFactor: Int = CameraConfig.DEFAULT_ZOOM_FACTOR
    private var zoomIndicatorPositioned = false
    private var isPinchingZoom = false
    private var pinchEffectiveZoom = 1f
    private var viewfinderZoomAnimator: ValueAnimator? = null
    private var zoomToastDismissJob: Job? = null
    private var pendingZoomSyncJob: Job? = null
    private var pendingZoomInTarget: Int? = null
    private var pendingZoomOutTarget: Int? = null
    private var pendingZoomOutStartScale: Float = 1f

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

        buildBitStripCells()
        setupControls()
        setupPinchZoomGesture()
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

    private fun buildBitStripCells(laneCount: Int = 4) {
        val targetCount = laneCount.coerceIn(1, 8)
        if (slotCells.size == targetCount) return

        val container = binding.layoutBitStrip
        container.removeAllViews()
        slotCells.clear()

        val density = resources.displayMetrics.density
        val marginPx = (2 * density).toInt()
        val heightPx = (36 * density).toInt()

        for (slotIndex in 0 until targetCount) {
            val tv = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, heightPx, 1f).apply {
                    marginStart = marginPx
                    marginEnd = marginPx
                }
                gravity = Gravity.CENTER
                text = "$slotIndex"
                textSize = 11f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_bit_cell)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
            }
            container.addView(tv)
            slotCells.add(tv)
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

                if (isAdded && resolved.matchKind == HomeLightRepository.LampMatchKind.CREATED_NEW) {
                    val existing = childFragmentManager.findFragmentByTag(NewLampDiscoveredDialogFragment.TAG)
                    if (existing == null) {
                        receiverViewModel.setScanningPausedForDialog(true)
                        NewLampDiscoveredDialogFragment.newInstance(
                            lamp = resolved.lamp,
                            metaLine = formatMetaLine(dump),
                            packetSummary = formatCaptureSummary(dump),
                        ).show(childFragmentManager, NewLampDiscoveredDialogFragment.TAG)
                    }
                }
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
            object : com.google.android.material.slider.Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: com.google.android.material.slider.Slider) {
                    isDraggingShutterSlider = true
                }

                override fun onStopTrackingTouch(slider: com.google.android.material.slider.Slider) {
                    isDraggingShutterSlider = false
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
            performZoomTickHaptic()
            receiverViewModel.enableAutoShutterRanging()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPinchZoomGesture() {
        val scaleDetector = ScaleGestureDetector(
            requireContext(),
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    if (availableZoomFactors.size <= 1) return false
                    cancelPendingZoomTransitions()
                    isPinchingZoom = true
                    val cam = receiverViewModel.uiState.value.camera
                    val minZ = availableZoomFactors.first().toFloat()
                    val maxZ = availableZoomFactors.last().toFloat()
                    val confirmed = cam.confirmedZoomRatio.coerceAtLeast(minZ)
                    val curScale = binding.viewfinderContainer.scaleX.coerceAtLeast(1f)
                    pinchEffectiveZoom = (confirmed * curScale).coerceIn(minZ, maxZ)
                    showZoomToast(String.format(Locale.US, "%.1f×", pinchEffectiveZoom), autoDismiss = false)
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (!isPinchingZoom || availableZoomFactors.size <= 1) return false
                    val minZ = availableZoomFactors.first().toFloat()
                    val maxZ = availableZoomFactors.last().toFloat()
                    pinchEffectiveZoom = (pinchEffectiveZoom * detector.scaleFactor).coerceIn(minZ, maxZ)

                    // Always keep camera processing at an exact integer scale <= pinchEffectiveZoom
                    // so visual preview scaling stays >= 1.0 (no black borders) and no fractional
                    // zoom ever lingers on the camera pipeline.
                    val floorInt = availableZoomFactors.lastOrNull { it <= pinchEffectiveZoom + 1e-3f }
                        ?: availableZoomFactors.first()
                    if (floorInt != receiverViewModel.uiState.value.zoomFactor) {
                        receiverViewModel.setZoomFactor(floorInt)
                        performZoomTickHaptic()
                    }

                    val confirmed = receiverViewModel.uiState.value.camera.confirmedZoomRatio.coerceAtLeast(minZ)
                    applyViewfinderScale((pinchEffectiveZoom / confirmed).coerceIn(1f, maxZ))

                    val nearestInt = CameraCaptureController.nearestIntegerZoom(pinchEffectiveZoom, availableZoomFactors)
                    updateZoomPillHighlight(nearestInt, animate = true)
                    showZoomToast(String.format(Locale.US, "%.1f×", pinchEffectiveZoom), autoDismiss = false)
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    if (!isPinchingZoom) return
                    isPinchingZoom = false
                    if (availableZoomFactors.size <= 1) {
                        applyViewfinderScale(1f)
                        return
                    }
                    val finalInt = CameraCaptureController.nearestIntegerZoom(pinchEffectiveZoom, availableZoomFactors)
                    val committedInt = receiverViewModel.uiState.value.zoomFactor
                    updateZoomPillHighlight(finalInt, animate = true)
                    showZoomToast("${finalInt}×", autoDismiss = true)

                    when {
                        finalInt == committedInt -> {
                            animateViewfinderScale(
                                fromScale = binding.viewfinderContainer.scaleX.coerceAtLeast(1f),
                                toScale = 1f,
                                durationMs = ZOOM_SETTLE_DURATION_MS,
                                interpolator = decelerate,
                            )
                        }
                        finalInt > committedInt -> {
                            val currentScale = binding.viewfinderContainer.scaleX.coerceAtLeast(1f)
                            val targetScale = (finalInt.toFloat() / committedInt.toFloat()).coerceAtLeast(1f)
                            animateViewfinderScale(
                                fromScale = currentScale,
                                toScale = targetScale,
                                durationMs = ZOOM_IN_SNAP_DURATION_MS,
                                interpolator = fastOutSlowIn,
                                onEnd = { commitZoomInAndAwaitConfirmation(finalInt) },
                            )
                        }
                        else -> {
                            val visualNow = committedInt.toFloat() * binding.viewfinderContainer.scaleX.coerceAtLeast(1f)
                            val startScale = (visualNow / finalInt.toFloat()).coerceAtLeast(1f)
                            commitZoomOutAndAwaitConfirmation(finalInt, startScale)
                        }
                    }
                }
            },
        )
        binding.viewfinderContainer.setOnTouchListener { _, event ->
            if (availableZoomFactors.size > 1) {
                scaleDetector.onTouchEvent(event)
                true
            } else {
                false
            }
        }
    }

    private fun buildZoomSelectorButtons(zoomFactors: List<Int>, activeZoom: Int) {
        if (zoomFactors == availableZoomFactors) return
        availableZoomFactors = zoomFactors
        zoomIndicatorPositioned = false

        val container = binding.layoutZoomButtons
        container.removeAllViews()
        zoomButtons.clear()

        if (zoomFactors.size <= 1) {
            binding.cardZoomSelector.visibility = View.GONE
            return
        }

        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val btnWidthPx = (44 * density).toInt()
        val activeColor = ContextCompat.getColor(ctx, R.color.accent_cyan_on)
        val inactiveColor = ContextCompat.getColor(ctx, R.color.text_secondary)

        for (z in zoomFactors) {
            val tv = TextView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(btnWidthPx, ViewGroup.LayoutParams.MATCH_PARENT)
                gravity = Gravity.CENTER
                text = "${z}×"
                textSize = 11.5f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(if (z == activeZoom) activeColor else inactiveColor)
                contentDescription = "Zoom ${z}x"
                setOnClickListener { onZoomPillSelected(z) }
            }
            container.addView(tv)
            zoomButtons.add(tv)
        }

        binding.cardZoomSelector.visibility = View.VISIBLE
        highlightedZoomFactor = activeZoom
        binding.layoutZoomButtons.post {
            _binding?.let {
                updateZoomPillHighlight(highlightedZoomFactor, animate = false)
            }
        }
    }

    private fun onZoomPillSelected(targetZoom: Int) {
        if (isPinchingZoom) return
        val currentInt = receiverViewModel.uiState.value.zoomFactor
        if (targetZoom == currentInt) {
            cancelPendingZoomTransitions()
            if (abs(binding.viewfinderContainer.scaleX - 1f) > 0.01f) {
                animateViewfinderScale(
                    fromScale = binding.viewfinderContainer.scaleX.coerceAtLeast(1f),
                    toScale = 1f,
                    durationMs = ZOOM_SETTLE_DURATION_MS,
                    interpolator = decelerate,
                )
            }
            return
        }

        cancelPendingZoomTransitions()
        performZoomTickHaptic()
        updateZoomPillHighlight(targetZoom, animate = true)
        showZoomToast("${targetZoom}×", autoDismiss = true)

        if (targetZoom > currentInt) {
            val fromScale = binding.viewfinderContainer.scaleX.coerceAtLeast(1f)
            val toScale = (targetZoom.toFloat() / currentInt.toFloat()).coerceAtLeast(1f)
            animateViewfinderScale(
                fromScale = fromScale,
                toScale = toScale,
                durationMs = ZOOM_IN_TAP_DURATION_MS,
                interpolator = fastOutSlowIn,
                onEnd = { commitZoomInAndAwaitConfirmation(targetZoom) },
            )
        } else {
            val visualNow = currentInt.toFloat() * binding.viewfinderContainer.scaleX.coerceAtLeast(1f)
            val startScale = (visualNow / targetZoom.toFloat()).coerceAtLeast(1f)
            commitZoomOutAndAwaitConfirmation(targetZoom, startScale)
        }
    }

    private fun commitZoomInAndAwaitConfirmation(targetZoom: Int) {
        val b = _binding ?: return
        val applied = receiverViewModel.setZoomFactor(targetZoom)
        val confirmed = receiverViewModel.uiState.value.camera.confirmedZoomRatio
        if (abs(confirmed - applied.toFloat()) <= ZOOM_CONFIRM_TOLERANCE) {
            pendingZoomInTarget = null
            applyViewfinderScale(1f)
            return
        }
        pendingZoomInTarget = applied
        pendingZoomSyncJob?.cancel()
        pendingZoomSyncJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(ZOOM_CONFIRM_TIMEOUT_MS)
            if (pendingZoomInTarget == applied && _binding != null) {
                pendingZoomInTarget = null
                b.viewfinderContainer.scaleX = 1f
                b.viewfinderContainer.scaleY = 1f
            }
        }
    }

    private fun commitZoomOutAndAwaitConfirmation(targetZoom: Int, startScale: Float) {
        val applied = receiverViewModel.setZoomFactor(targetZoom)
        val confirmed = receiverViewModel.uiState.value.camera.confirmedZoomRatio
        if (abs(confirmed - applied.toFloat()) <= ZOOM_CONFIRM_TOLERANCE) {
            pendingZoomOutTarget = null
            applyViewfinderScale(startScale)
            animateViewfinderScale(
                fromScale = startScale,
                toScale = 1f,
                durationMs = ZOOM_OUT_TAP_DURATION_MS,
                interpolator = decelerate,
            )
            return
        }
        pendingZoomOutTarget = applied
        pendingZoomOutStartScale = startScale
        pendingZoomSyncJob?.cancel()
        pendingZoomSyncJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(ZOOM_CONFIRM_TIMEOUT_MS)
            if (pendingZoomOutTarget == applied && _binding != null) {
                val scale = pendingZoomOutStartScale
                pendingZoomOutTarget = null
                applyViewfinderScale(scale)
                animateViewfinderScale(
                    fromScale = scale,
                    toScale = 1f,
                    durationMs = ZOOM_OUT_TAP_DURATION_MS,
                    interpolator = decelerate,
                )
            }
        }
    }

    private fun handleConfirmedZoomRatioUpdate(confirmedZoomRatio: Float) {
        val inTarget = pendingZoomInTarget
        if (inTarget != null && abs(confirmedZoomRatio - inTarget.toFloat()) <= ZOOM_CONFIRM_TOLERANCE) {
            pendingZoomInTarget = null
            pendingZoomSyncJob?.cancel()
            applyViewfinderScale(1f)
        }

        val outTarget = pendingZoomOutTarget
        if (outTarget != null && abs(confirmedZoomRatio - outTarget.toFloat()) <= ZOOM_CONFIRM_TOLERANCE) {
            val startScale = pendingZoomOutStartScale
            pendingZoomOutTarget = null
            pendingZoomSyncJob?.cancel()
            applyViewfinderScale(startScale)
            animateViewfinderScale(
                fromScale = startScale,
                toScale = 1f,
                durationMs = ZOOM_OUT_TAP_DURATION_MS,
                interpolator = decelerate,
            )
        }

        if (isPinchingZoom && availableZoomFactors.size > 1) {
            val minZ = availableZoomFactors.first().toFloat()
            val maxZ = availableZoomFactors.last().toFloat()
            val safeConfirmed = confirmedZoomRatio.coerceAtLeast(minZ)
            applyViewfinderScale((pinchEffectiveZoom / safeConfirmed).coerceIn(1f, maxZ))
        }
    }

    private fun updateZoomPillHighlight(targetZoom: Int, animate: Boolean) {
        val b = _binding ?: return
        val idx = availableZoomFactors.indexOf(targetZoom)
        if (idx < 0 || idx >= zoomButtons.size) return
        if (highlightedZoomFactor == targetZoom && zoomIndicatorPositioned) return

        highlightedZoomFactor = targetZoom
        val ctx = requireContext()
        val activeColor = ContextCompat.getColor(ctx, R.color.accent_cyan_on)
        val inactiveColor = ContextCompat.getColor(ctx, R.color.text_secondary)
        for (i in zoomButtons.indices) {
            zoomButtons[i].setTextColor(if (i == idx) activeColor else inactiveColor)
        }

        val targetBtn = zoomButtons[idx]
        val targetX = targetBtn.left.toFloat()
        val btnW = targetBtn.width
        if (btnW > 0 && b.viewZoomIndicator.layoutParams.width != btnW) {
            b.viewZoomIndicator.layoutParams = b.viewZoomIndicator.layoutParams.apply {
                width = btnW
            }
        }

        b.viewZoomIndicator.animate().cancel()
        if (animate && zoomIndicatorPositioned) {
            b.viewZoomIndicator.animate()
                .translationX(targetX)
                .setDuration(ZOOM_PILL_SLIDE_MS)
                .setInterpolator(fastOutSlowIn)
                .start()
        } else {
            b.viewZoomIndicator.translationX = targetX
            if (btnW > 0) {
                zoomIndicatorPositioned = true
            }
        }
    }

    private fun showZoomToast(label: String, autoDismiss: Boolean) {
        val b = _binding ?: return
        b.tvZoomToast.text = label
        b.tvZoomToast.animate().cancel()
        if (b.tvZoomToast.visibility != View.VISIBLE || b.tvZoomToast.alpha < 0.99f) {
            b.tvZoomToast.visibility = View.VISIBLE
            b.tvZoomToast.animate()
                .alpha(1f)
                .setDuration(120L)
                .setInterpolator(decelerate)
                .start()
        }
        zoomToastDismissJob?.cancel()
        if (autoDismiss) {
            zoomToastDismissJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(ZOOM_TOAST_HOLD_MS)
                val cur = _binding ?: return@launch
                cur.tvZoomToast.animate()
                    .alpha(0f)
                    .setDuration(220L)
                    .withEndAction {
                        _binding?.tvZoomToast?.visibility = View.GONE
                    }
                    .start()
            }
        }
    }

    private fun applyViewfinderScale(scale: Float) {
        val b = _binding ?: return
        val s = scale.coerceAtLeast(1f)
        b.viewfinderContainer.scaleX = s
        b.viewfinderContainer.scaleY = s
    }

    private fun animateViewfinderScale(
        fromScale: Float,
        toScale: Float,
        durationMs: Long,
        interpolator: android.animation.TimeInterpolator,
        onEnd: (() -> Unit)? = null,
    ) {
        viewfinderZoomAnimator?.cancel()
        val start = fromScale.coerceAtLeast(1f)
        val end = toScale.coerceAtLeast(1f)
        if (abs(start - end) < 0.005f) {
            applyViewfinderScale(end)
            onEnd?.invoke()
            return
        }
        var cancelled = false
        viewfinderZoomAnimator = ValueAnimator.ofFloat(start, end).apply {
            duration = durationMs
            this.interpolator = interpolator
            addUpdateListener { anim ->
                applyViewfinderScale(anim.animatedValue as Float)
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled) {
                            onEnd?.invoke()
                        }
                    }
                },
            )
            start()
        }
    }

    private fun cancelPendingZoomTransitions() {
        viewfinderZoomAnimator?.cancel()
        viewfinderZoomAnimator = null
        pendingZoomSyncJob?.cancel()
        pendingZoomSyncJob = null
        pendingZoomInTarget = null
        pendingZoomOutTarget = null
    }

    private fun performZoomTickHaptic() {
        val root = _binding?.root ?: return
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
                        showSlideNotification(event)
                    }
                }
            }
        }
    }

    private fun showSlideNotification(event: ScannerNotificationEvent) {
        val b = _binding ?: return
        val ctx = requireContext()

        val (accentColorRes, bgHex, holdMs) = when (event.kind) {
            ScannerEventKind.PACKET_READ_OK -> Triple(R.color.accent_green, 0xEE0D2218.toInt(), 3600L)
            ScannerEventKind.CRC_FAILED -> Triple(R.color.accent_coral, 0xEE260E12.toInt(), 3400L)
            ScannerEventKind.FRAME_FAILED -> Triple(R.color.accent_coral, 0xEE260E12.toInt(), 3000L)
            ScannerEventKind.TRACKING_LOST -> Triple(R.color.accent_amber, 0xEE261C0A.toInt(), 2600L)
        }
        val accentColor = ContextCompat.getColor(ctx, accentColorRes)

        b.cardSlideNotification.strokeColor = accentColor
        b.cardSlideNotification.setCardBackgroundColor(bgHex)
        b.viewNotifAccent.setBackgroundColor(accentColor)
        b.tvNotifTitle.setTextColor(accentColor)
        b.tvNotifTitle.text = event.title
        b.tvNotifDetail.text = event.detail

        if (event.kind == ScannerEventKind.CRC_FAILED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            b.root.performHapticFeedback(HapticFeedbackConstants.REJECT)
        }

        val slideOffsetPx = -72f * resources.displayMetrics.density
        b.cardSlideNotification.animate().cancel()
        b.cardSlideNotification.visibility = View.VISIBLE
        b.cardSlideNotification.translationY = slideOffsetPx
        b.cardSlideNotification.alpha = 0f
        b.cardSlideNotification.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        notifDismissJob?.cancel()
        notifDismissJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(holdMs)
            val cur = _binding ?: return@launch
            cur.cardSlideNotification.animate()
                .translationY(slideOffsetPx * 0.8f)
                .alpha(0f)
                .setDuration(220L)
                .withEndAction {
                    _binding?.cardSlideNotification?.visibility = View.GONE
                }
                .start()
        }
    }

    private fun renderUiState(state: ReceiverUiState) {
        val ctx = requireContext()
        val pipeline = state.pipeline
        val camera = state.camera

        // 1. Update live Canvas viewfinder brackets, tracked cutout quad, reticles & debug luminance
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

        // 1a. Discrete integer zoom pill selector & confirmed sensor zoom sync
        buildZoomSelectorButtons(camera.availableZoomFactors, state.zoomFactor)
        if (!isPinchingZoom && pendingZoomInTarget == null && pendingZoomOutTarget == null) {
            updateZoomPillHighlight(state.zoomFactor, animate = true)
        }
        handleConfirmedZoomRatioUpdate(camera.confirmedZoomRatio)

        // 1b. Rotation lock & Debug mode buttons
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

        // 1c. Live Debug HUD card
        binding.cardDebugHud.visibility = if (state.debugMode) View.VISIBLE else View.GONE
        if (state.debugMode) {
            val dbg = pipeline.debug
            val fpsRangeStr = camera.appliedFpsRange?.let { "${it.lower}..${it.upper}" } ?: "auto"
            binding.tvDebugHeader.text = String.format(
                Locale.US,
                "DBG • %.1ffps (%s) %dx dt=%.1fms rot=%d° • %s→%s",
                camera.measuredFps,
                fpsRangeStr,
                camera.zoomFactor,
                dbg.frameDtMs,
                dbg.rotationDegrees,
                dbg.viewportResolution,
                dbg.uprightFrameResolution,
            )
            val adapt = dbg.adaptive
            val trackDesc = if (dbg.trackingStatus == TrackingStatus.LOCKED) {
                String.format(
                    Locale.US,
                    "LOCK %.0f° p=%.0f c=%+.2f",
                    dbg.stripAngleDeg,
                    dbg.stripPitchPx,
                    dbg.perspectiveC,
                )
            } else {
                dbg.trackingStatus.label
            }
            val adaptDesc = String.format(
                Locale.US,
                "AUTO(%s %d..%d t=%d)",
                if (adapt.calibrated) "CAL" else "EST",
                (adapt.globalOff * 255f).toInt(),
                (adapt.globalOn * 255f).toInt(),
                (adapt.effectiveThreshold * 255f).toInt(),
            )
            val expHud = if (camera.manualExposureActive) {
                String.format(
                    Locale.US,
                    "MAN:%.2fms ISO%d",
                    camera.currentExposureTimeNs / 1_000_000.0,
                    camera.currentIso,
                )
            } else {
                String.format(
                    Locale.US,
                    "AE:%s EV:%d",
                    if (camera.exposureLocked) "LOCK" else "AUTO",
                    camera.currentExposureCompensationIndex,
                )
            }
            binding.tvDebugTrackAdapt.text = String.format(
                Locale.US,
                "DSC:%s(%d) | TRK:%s | %s | %s",
                dbg.discoveryStage.label,
                (dbg.aggregateBrightness * 255f).toInt(),
                trackDesc,
                adaptDesc,
                expHud,
            )
            val laneTag = dbg.activeProfile?.label ?: "${pipeline.regions.size}pts"
            binding.tvDebugLiveBytes.text = String.format(
                Locale.US,
                "LIVE  lanes=0x%X | %s grps=%d bit=%d/5 | lit=%d",
                dbg.liveLaneMask,
                laneTag,
                dbg.parallelGroupsDecoded,
                dbg.parallelGroupBitCount,
                dbg.litSlotCount,
            )
            if (dbg.activeProfile?.isMonochrome == true ||
                (dbg.activeProfile?.isRgb != true && dbg.monochromeRecentHexBytes.isNotEmpty())
            ) {
                val monoTail = dbg.monochromeRecentHexBytes.takeLast(14).joinToString(" ").ifEmpty { "-" }
                binding.tvDebugFwdStream.text =
                    "1-LANE [${dbg.discoveryStage.label} ${dbg.monochromeBytesReceived}/${dbg.monochromeExpectedBytes ?: "?"}]: $monoTail"
                val fwdTail = dbg.forwardLane.recentHexBytes.takeLast(10).joinToString(" ").ifEmpty { "-" }
                binding.tvDebugRevStream.text =
                    "PAR  grps=${dbg.parallelGroupsDecoded} | $fwdTail"
            } else {
                val fwdTail = dbg.forwardLane.recentHexBytes.takeLast(14).joinToString(" ").ifEmpty { "-" }
                val revTail = dbg.reversedLane.recentHexBytes.takeLast(14).joinToString(" ").ifEmpty { "-" }
                binding.tvDebugFwdStream.text = buildString {
                    append("FWD [${dbg.forwardLane.status.name} g${dbg.forwardLane.groupsDecoded}]: $fwdTail")
                    dbg.forwardLane.lastError?.let { append(" ($it)") }
                }
                binding.tvDebugRevStream.text = buildString {
                    append("REV [${dbg.reversedLane.status.name} g${dbg.reversedLane.groupsDecoded}]: $revTail")
                    dbg.reversedLane.lastError?.let { append(" ($it)") }
                }
            }
        }

        // 2. Status badge, progress bar & telemetry
        val (statusLabel, statusColorRes) = when (pipeline.status) {
            ReceiverStatus.ARMED -> "SCANNING" to R.color.accent_cyan
            ReceiverStatus.SIGNAL_DETECTED -> when (pipeline.discoveryStage) {
                DiscoveryStage.TRAINING -> "TRAIN" to R.color.accent_amber
                DiscoveryStage.READING_DESCRIPTOR -> "DESC" to R.color.accent_amber
                DiscoveryStage.PAYLOAD_GUARD -> "GUARD" to R.color.accent_amber
                else -> "LOCK" to R.color.accent_amber
            }
            ReceiverStatus.RECEIVING -> (pipeline.activeProfile?.label ?: "RX") to R.color.accent_amber
            ReceiverStatus.CAPTURED -> "SCANNING" to R.color.accent_green
            ReceiverStatus.DISARMED -> "PAUSED" to R.color.text_muted
            ReceiverStatus.ERROR -> "RETRY" to R.color.accent_coral
        }
        if (binding.tvStatusBadge.text != statusLabel) {
            binding.tvStatusBadge.text = statusLabel
        }
        val statusColor = ContextCompat.getColor(ctx, statusColorRes)
        if (binding.tvStatusBadge.currentTextColor != statusColor) {
            binding.tvStatusBadge.setTextColor(statusColor)
        }

        val fpsText = String.format(Locale.US, "%.1f fps", camera.measuredFps)
        val telemetryText = buildString {
            append("$fpsText (${camera.analysisResolution})")
            if (camera.manualExposureActive && camera.currentExposureTimeNs > 0L) {
                append(String.format(Locale.US, " • %.2fms", camera.currentExposureTimeNs / 1_000_000.0))
            }
            pipeline.activeProfile?.let { profile ->
                append(" • ${profile.label}")
            } ?: append(" • ${pipeline.discoveryStage.label}")
            pipeline.activeDirection?.let { dir ->
                append(" • ${dir.label}")
            }
            if (pipeline.status == ReceiverStatus.RECEIVING) {
                val expected = pipeline.expectedBytesInBurst
                if (expected != null && expected > 0) {
                    append(" • ${pipeline.bytesReceivedInBurst}/$expected B")
                } else {
                    append(" • ${pipeline.bytesReceivedInBurst} B")
                }
            }
        }
        if (binding.tvTelemetryLine.text != telemetryText) {
            binding.tvTelemetryLine.text = telemetryText
        }

        when (pipeline.status) {
            ReceiverStatus.SIGNAL_DETECTED -> {
                binding.progressBurst.visibility = View.VISIBLE
                binding.progressBurst.isIndeterminate = true
            }
            ReceiverStatus.RECEIVING -> {
                binding.progressBurst.visibility = View.VISIBLE
                val expected = pipeline.expectedBytesInBurst
                if (expected != null && expected > 0) {
                    binding.progressBurst.isIndeterminate = false
                    binding.progressBurst.max = expected
                    binding.progressBurst.progress = pipeline.bytesReceivedInBurst.coerceIn(0, expected)
                } else {
                    binding.progressBurst.isIndeterminate = true
                }
            }
            else -> {
                binding.progressBurst.visibility = View.GONE
            }
        }

        val capture = state.lastCapturedDump
        val captureCardVisible = capture != null && pipeline.captureSequence > 0L && !state.captureCardDismissed

        // 3. Live scan prompt pill
        val (promptVisible, promptText, promptColorRes) = when (pipeline.status) {
            ReceiverStatus.ARMED,
            ReceiverStatus.CAPTURED,
            -> Triple(
                true,
                when {
                    captureCardVisible && pipeline.trackingStatus == TrackingStatus.LOCKED ->
                        "Strip locked — scanning for next read"
                    captureCardVisible ->
                        "Scanning — point at next lamp to read"
                    pipeline.trackingStatus == TrackingStatus.LOCKED && pipeline.activeProfile == null ->
                        "LEDs detected — waiting for discovery..."
                    pipeline.trackingStatus == TrackingStatus.LOCKED ->
                        "${pipeline.activeProfile?.label ?: "Strip"} locked — listening for signal"
                    pipeline.trackingStatus == TrackingStatus.SEARCHING ->
                        "Point at lamp LEDs — scanning automatically"
                    else ->
                        "Scanning (${state.bitOrderMode.displayName}) — waiting for signal"
                },
                if (pipeline.trackingStatus == TrackingStatus.LOCKED) R.color.accent_green else R.color.text_primary,
            )
            ReceiverStatus.SIGNAL_DETECTED -> Triple(
                true,
                when (pipeline.discoveryStage) {
                    DiscoveryStage.TRAINING -> "Discovery sync — locking version..."
                    DiscoveryStage.READING_DESCRIPTOR -> "Reading discovery profile..."
                    DiscoveryStage.PAYLOAD_GUARD -> {
                        val profileName = pipeline.activeProfile?.displayName ?: "payload"
                        "Discovery OK ($profileName) — 100 ms handover..."
                    }
                    DiscoveryStage.PAYLOAD_MONOCHROME -> "Receiving 1-lane 4B/5B payload..."
                    DiscoveryStage.PAYLOAD_PARALLEL -> {
                        val profileName = pipeline.activeProfile?.label ?: "multi-lane"
                        "Receiving $profileName 4B/5B payload..."
                    }
                    DiscoveryStage.SEEK_DISCOVERY -> "Optical signal detected — locking discovery..."
                },
                R.color.accent_amber,
            )
            ReceiverStatus.RECEIVING -> {
                val expected = pipeline.expectedBytesInBurst
                val modePrefix = pipeline.activeProfile?.let { "${it.label} 4B/5B" } ?: "Optical"
                Triple(
                    true,
                    if (expected != null && expected > 0) {
                        "$modePrefix — receiving ${pipeline.bytesReceivedInBurst}/$expected bytes..."
                    } else {
                        "$modePrefix — receiving optical packet..."
                    },
                    R.color.accent_amber,
                )
            }
            ReceiverStatus.ERROR -> Triple(
                true,
                pipeline.lastError ?: "Packet interrupted — listening for retry",
                R.color.accent_coral,
            )
            ReceiverStatus.DISARMED -> Triple(false, "", R.color.text_primary)
        }
        val promptVis = if (promptVisible) View.VISIBLE else View.GONE
        if (binding.tvScanPrompt.visibility != promptVis) {
            binding.tvScanPrompt.visibility = promptVis
        }
        if (promptVisible) {
            if (binding.tvScanPrompt.text != promptText) {
                binding.tvScanPrompt.text = promptText
            }
            val promptColor = ContextCompat.getColor(ctx, promptColorRes)
            if (binding.tvScanPrompt.currentTextColor != promptColor) {
                binding.tvScanPrompt.setTextColor(promptColor)
            }
        }

        // 4. Always-visible on-screen Shutter / Exposure bar (bottom user UI)
        renderOnScreenShutterBar(ctx, camera, state)

        // 4b. Collapsible advanced settings panel (skip child updates while collapsed)
        val controlsVis = if (state.controlsExpanded) View.VISIBLE else View.GONE
        if (binding.cardControlsPanel.visibility != controlsVis) {
            binding.cardControlsPanel.visibility = controlsVis
        }
        if (state.controlsExpanded) {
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

        // 5. Live logical-lane indicator strip: show a single DSC discovery indicator before
        //    Discovery v1 validates a profile, then adapt to the exact validated lane count.
        val snapshot = pipeline.latestSnapshot
        val validatedProfile = pipeline.activeProfile
        if (validatedProfile == null) {
            buildBitStripCells(1)
            val cell = slotCells.firstOrNull()
            if (cell != null) {
                val dbg = pipeline.debug
                val discContrast = dbg.discoveryHighLevel - dbg.discoveryLowLevel
                val discMid = (dbg.discoveryLowLevel + dbg.discoveryHighLevel) * 0.5f
                val isHigh = (discContrast >= 0.08f && dbg.aggregateBrightness >= discMid) ||
                    (snapshot?.channels?.any { it.isHigh } == true)
                cell.text = when (pipeline.discoveryStage) {
                    DiscoveryStage.TRAINING -> "TRAIN"
                    DiscoveryStage.READING_DESCRIPTOR -> "DESC"
                    else -> "DSC"
                }
                if (isHigh) {
                    cell.setBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_green))
                    cell.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan_on))
                } else {
                    cell.setBackgroundResource(R.drawable.bg_bit_cell)
                    cell.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                }
            }
        } else {
            val logicalLaneCount = validatedProfile.laneCount
            val displayedCells = logicalLaneCount.coerceIn(1, 8)
            buildBitStripCells(displayedCells)

            val effectiveDir = pipeline.activeDirection ?: when (state.bitOrderMode) {
                BitOrderMode.FORWARD -> DetectedBitDirection.FORWARD
                BitOrderMode.REVERSED -> DetectedBitDirection.REVERSED
                BitOrderMode.AUTO -> null
            }
            val channels = snapshot?.channels.orEmpty()
            val lastCell = slotCells.lastIndex
            slotCells.forEachIndexed { cellIdx, cell ->
                val isHigh = if (channels.isNotEmpty()) {
                    val start = (cellIdx * channels.size) / displayedCells
                    val end = (((cellIdx + 1) * channels.size) / displayedCells).coerceAtLeast(start + 1)
                        .coerceAtMost(channels.size)
                    var highCount = 0
                    for (s in start until end) {
                        if (channels[s].isHigh) highCount++
                    }
                    highCount * 2 >= (end - start)
                } else {
                    false
                }
                cell.text = when {
                    logicalLaneCount > displayedCells -> "${cellIdx * (logicalLaneCount / displayedCells)}"
                    logicalLaneCount == 1 -> if (validatedProfile.isRgb) "RGB" else "1L"
                    effectiveDir == DetectedBitDirection.FORWARD -> "L$cellIdx"
                    effectiveDir == DetectedBitDirection.REVERSED -> "L${lastCell - cellIdx}"
                    else -> "L$cellIdx"
                }
                if (isHigh) {
                    cell.setBackgroundColor(ContextCompat.getColor(ctx, R.color.accent_green))
                    cell.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan_on))
                } else {
                    cell.setBackgroundResource(R.drawable.bg_bit_cell)
                    cell.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                }
            }
        }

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

                    if (isAdded && resolved.matchKind == HomeLightRepository.LampMatchKind.CREATED_NEW) {
                        val existing = childFragmentManager.findFragmentByTag(NewLampDiscoveredDialogFragment.TAG)
                        if (existing == null) {
                            receiverViewModel.setScanningPausedForDialog(true)
                            val metaLine = formatMetaLine(capture)
                            val packetSummary = formatCaptureSummary(capture)
                            NewLampDiscoveredDialogFragment.newInstance(
                                lamp = resolved.lamp,
                                metaLine = metaLine,
                                packetSummary = packetSummary,
                            ).show(childFragmentManager, NewLampDiscoveredDialogFragment.TAG)
                        }
                    }
                }
            }

            if (captureCardVisible) {
                renderCaptureCard(capture, state.lastResolvedCapture)
            } else {
                binding.cardCaptureSummary.visibility = View.GONE
            }
        } else if (capture != null && captureCardVisible) {
            renderCaptureCard(capture, state.lastResolvedCapture)
        } else {
            binding.cardCaptureSummary.visibility = View.GONE
        }
    }

    private fun renderOnScreenShutterBar(
        ctx: Context,
        camera: CameraTelemetry,
        state: ReceiverUiState,
    ) {
        if (camera.manualExposureActive) {
            if (binding.cardShutterBar.visibility != View.VISIBLE) {
                binding.cardShutterBar.visibility = View.VISIBLE
            }
            val ms = camera.currentExposureTimeNs / 1_000_000.0
            val shutterText = if (ms >= 10.0) {
                String.format(Locale.US, "%.1fms", ms)
            } else {
                String.format(Locale.US, "%.2fms", ms)
            }
            if (binding.tvShutterValue.text != shutterText) {
                binding.tvShutterValue.text = shutterText
            }
            val isoText = "ISO ${camera.currentIso}"
            if (binding.tvShutterIso.text != isoText) {
                binding.tvShutterIso.text = isoText
            }
            if (binding.tvShutterIso.visibility != View.VISIBLE) {
                binding.tvShutterIso.visibility = View.VISIBLE
            }

            if (binding.btnShutterAuto.visibility != View.VISIBLE) {
                binding.btnShutterAuto.visibility = View.VISIBLE
            }
            val autoActive = camera.autoExposureRangingActive
            binding.btnShutterAuto.setBackgroundResource(
                if (autoActive) R.drawable.bg_zoom_indicator else R.drawable.bg_pill_chip,
            )
            binding.btnShutterAuto.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (autoActive) R.color.accent_cyan_on else R.color.text_secondary,
                ),
            )

            val maxIdx = CameraConfig.SHUTTER_PRESETS_US.lastIndex.toFloat()
            if (!binding.sliderExposure.isEnabled) {
                binding.sliderExposure.isEnabled = true
            }
            if (!isDraggingShutterSlider) {
                if (binding.sliderExposure.valueFrom != 0f || binding.sliderExposure.valueTo != maxIdx) {
                    binding.sliderExposure.value = 0f.coerceIn(binding.sliderExposure.valueFrom, binding.sliderExposure.valueTo)
                    binding.sliderExposure.valueFrom = 0f
                    binding.sliderExposure.valueTo = maxIdx
                }
                val presetVal = state.shutterPresetIndex.toFloat().coerceIn(0f, maxIdx)
                if (binding.sliderExposure.value != presetVal) {
                    binding.sliderExposure.value = presetVal
                }
            }
        } else {
            val evRange = camera.exposureCompensationRange
            val evSupported = evRange.upper > evRange.lower
            val barVis = if (evSupported) View.VISIBLE else View.GONE
            if (binding.cardShutterBar.visibility != barVis) {
                binding.cardShutterBar.visibility = barVis
            }
            if (!evSupported) return

            val evText = "EV ${camera.currentExposureCompensationIndex}"
            if (binding.tvShutterValue.text != evText) {
                binding.tvShutterValue.text = evText
            }
            if (binding.tvShutterIso.text != "AE") {
                binding.tvShutterIso.text = "AE"
            }
            if (binding.tvShutterIso.visibility != View.VISIBLE) {
                binding.tvShutterIso.visibility = View.VISIBLE
            }
            if (binding.btnShutterAuto.visibility != View.GONE) {
                binding.btnShutterAuto.visibility = View.GONE
            }
            if (!binding.sliderExposure.isEnabled) {
                binding.sliderExposure.isEnabled = true
            }
            if (!isDraggingShutterSlider) {
                if (binding.sliderExposure.valueFrom != evRange.lower.toFloat() ||
                    binding.sliderExposure.valueTo != evRange.upper.toFloat()
                ) {
                    binding.sliderExposure.value = evRange.lower.toFloat()
                        .coerceIn(binding.sliderExposure.valueFrom, binding.sliderExposure.valueTo)
                    binding.sliderExposure.valueFrom = evRange.lower.toFloat()
                    binding.sliderExposure.valueTo = evRange.upper.toFloat()
                }
                val evVal = camera.currentExposureCompensationIndex.toFloat()
                    .coerceIn(binding.sliderExposure.valueFrom, binding.sliderExposure.valueTo)
                if (binding.sliderExposure.value != evVal) {
                    binding.sliderExposure.value = evVal
                }
            }
        }
    }

    private fun renderCaptureCard(
        dump: CapturedOdometryDump,
        resolved: HomeLightRepository.ResolvedOpticalCapture?,
    ) {
        val ctx = requireContext()
        val meta = dump.metadata

        binding.cardCaptureSummary.visibility = View.VISIBLE

        val displayLampName = resolved?.lamp?.name
            ?: meta?.installationName?.takeIf { it.isNotBlank() }
            ?: meta?.let { "Lamp ${it.installationIdHex}" }
            ?: "Scanned Lamp"
        binding.tvCaptureLampName.text = displayLampName

        val (matchLabel, matchColorRes) = when (resolved?.matchKind) {
            HomeLightRepository.LampMatchKind.MATCHED_EXISTING -> {
                if (cloudViewModel.isCloudConnected()) {
                    "SAVED • CLOUD" to R.color.accent_green
                } else {
                    "SAVED" to R.color.accent_green
                }
            }
            HomeLightRepository.LampMatchKind.CREATED_NEW -> "NEW LAMP" to R.color.accent_amber
            null -> "SAVING..." to R.color.text_secondary
        }
        binding.tvCaptureMatchBadge.text = matchLabel
        binding.tvCaptureMatchBadge.setTextColor(ContextCompat.getColor(ctx, matchColorRes))

        binding.tvCaptureMetaLine.text = formatMetaLine(dump)

        if (meta != null && meta.hasError) {
            binding.tvCaptureDeviceError.visibility = View.VISIBLE
            binding.tvCaptureDeviceError.text = buildString {
                append("Lamp Error #${meta.errorCode}")
                if (meta.errorLog.isNotBlank()) {
                    append(": ")
                    append(meta.errorLog)
                }
            }
        } else {
            binding.tvCaptureDeviceError.visibility = View.GONE
        }

        binding.tvCaptureResultBody.text = formatCaptureSummary(dump)
        binding.btnOpenDetectedLamp.isEnabled = resolved != null
    }

    private fun formatMetaLine(dump: CapturedOdometryDump): String = buildString {
        val meta = dump.metadata
        if (meta != null) {
            append("ID ${meta.installationIdHex} • Format ${OpticalRecordFormats.formatHex(meta.recordFormat)}")
        } else {
            append("Raw optical packet")
        }
        append(if (dump.linkCrcValid) " • CRC OK" else " • CRC WARN")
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

    private fun formatCaptureSummary(
        dump: CapturedOdometryDump,
    ): String = buildString {
        val base = dump.base
        val recordFormat = dump.metadata?.recordFormat ?: 0
        if (base != null) {
            append("Up ${formatDurationSeconds(base.upTimeSeconds)} • ${base.bootCounter} boots")
            dump.header?.let { append(" • v${it.version}") }
            append("\nStart: ${base.startDate.toIsoString()}")
            append(if (dump.recordChecksumValid) " • Record OK" else " • Record CRC WARN")

            if (dump.installationPayload.isNotEmpty()) {
                when (val decoded = InstallationOdometryCodec.decode(recordFormat, dump.installationPayload)) {
                    is DecodedInstallationMetrics.HallLampMetrics -> {
                        append("\nActive ${formatDurationSeconds(decoded.activeSeconds)} • ${decoded.presenceDetectionCount} detections")
                    }
                    is DecodedInstallationMetrics.CouchLightMetrics -> {
                        append("\n${decoded.buttonPressCount} touches • White ${formatDurationSeconds(decoded.whiteLightingSeconds)}")
                    }
                    is DecodedInstallationMetrics.BaseLampMetrics -> {
                        append("\nOn ${formatDurationSeconds(decoded.onSeconds)} • Off ${formatDurationSeconds(decoded.offSeconds)}")
                    }
                    is DecodedInstallationMetrics.RawPayload -> {
                        append("\nInstallation payload: ${decoded.bytes.size} bytes")
                    }
                }
            }
        } else if (!dump.hasRecord) {
            if (dump.metadata?.hasError == true) {
                append("Diagnostic packet (no odometry record attached)")
            } else {
                append("Valid envelope (no odometry record attached)")
            }
        } else {
            append("Opaque record (${OpticalRecordFormats.formatHex(recordFormat)}): ${dump.installationPayload.size} bytes")
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cancelPendingZoomTransitions()
        zoomToastDismissJob?.cancel()
        zoomToastDismissJob = null
        notifDismissJob?.cancel()
        notifDismissJob = null
        availableZoomFactors = emptyList()
        zoomButtons.clear()
        zoomIndicatorPositioned = false
        isPinchingZoom = false
        val act = activity
        if (act != null && !act.isChangingConfigurations) {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        cameraBound = false
        _binding = null
    }

    companion object {
        private const val ZOOM_IN_TAP_DURATION_MS = 140L
        private const val ZOOM_IN_SNAP_DURATION_MS = 110L
        private const val ZOOM_OUT_TAP_DURATION_MS = 180L
        private const val ZOOM_SETTLE_DURATION_MS = 160L
        private const val ZOOM_PILL_SLIDE_MS = 190L
        private const val ZOOM_TOAST_HOLD_MS = 550L
        private const val ZOOM_CONFIRM_TIMEOUT_MS = 140L
        private const val ZOOM_CONFIRM_TOLERANCE = 0.12f
    }
}
