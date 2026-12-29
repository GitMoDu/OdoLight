package com.dogecoding.odolight.ui

import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProfile
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.ui.OpticalScannerConfig
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.ui.OpticalScannerFragment
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.LaneCountMode
import com.dogecoding.odolight.R
import com.dogecoding.odolight.cloud.OdoLightCloudViewModel
import com.dogecoding.odolight.data.OdoLightRepository
import com.dogecoding.odolight.databinding.ViewOpticalCaptureCardBinding
import com.dogecoding.odolight.protocol.CapturedInstallationReport
import kotlinx.coroutines.launch

/**
 * OdoLight optical installation report scanner screen built on top of [OpticalScannerFragment].
 *
 * Adds OdoLight-specific report decoding, lamp matching/cloud sync, new-lamp onboarding dialog,
 * capture summary card, and the `SIM` demo scan action.
 */
class OpticalReceiverFragment : OpticalScannerFragment() {

    private val lampsViewModel: LampsViewModel by activityViewModels()
    private val cloudViewModel: OdoLightCloudViewModel by activityViewModels()
    private val receiverViewModel: ReceiverViewModel by viewModels()

    private var captureCardBinding: ViewOpticalCaptureCardBinding? = null

    override val scannerConfig: OpticalScannerConfig = OpticalScannerConfig(
        title = "Optical Scanner",
        targetLabel = "lamp LEDs",
        targetLabelShort = "lamp",
        debugReportTitle = "OdoLight Optical Debug",
        debugLogTag = "OdoLightOpticalDbg",
        permissionRationale =
            "OdoLight uses the rear camera at 60 fps to automatically detect and decode optical output packets from any OdoLight lamp.",
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (savedInstanceState == null) {
            val initialLayoutStr = arguments?.getString("initialLayout")
            if (!initialLayoutStr.isNullOrBlank()) {
                val preset = BlobLayoutPreset.entries.firstOrNull {
                    it.name.equals(initialLayoutStr, ignoreCase = true)
                }
                if (preset != null) {
                    scannerViewModel.selectLayoutPreset(preset)
                }
            }

            val argLaneCount = arguments?.getInt("initialLaneCount", 0) ?: 0
            val initialLaneCount = if (argLaneCount > 0) {
                argLaneCount
            } else {
                val profileStr = arguments?.getString("initialOpticalProfile")
                OpticalProfile.entries.firstOrNull {
                    it.name.equals(profileStr, ignoreCase = true)
                }?.laneCount
            }
            val initialLaneMode = LaneCountMode.fromLaneCount(initialLaneCount)
            if (initialLaneMode != LaneCountMode.AUTO) {
                scannerViewModel.selectLaneCountMode(initialLaneMode)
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
                    setScanningPaused(false)
                }
                NewLampDiscoveredDialogFragment.ACTION_DISMISSED -> {
                    setScanningPaused(false)
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                receiverViewModel.captureState.collect { captureState ->
                    renderCaptureState(captureState)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (childFragmentManager.findFragmentByTag(NewLampDiscoveredDialogFragment.TAG) == null) {
            setScanningPaused(false)
        }
    }

    override fun onNavigateBack() {
        findNavController().navigateUp()
    }

    override fun onConfigureTopBarActions(container: LinearLayout) {
        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val simButton = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (30 * density).toInt(),
            ).apply {
                marginEnd = (4 * density).toInt()
            }
            setBackgroundResource(R.drawable.bg_pill_chip)
            isClickable = true
            isFocusable = true
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            val padH = (8 * density).toInt()
            setPadding(padH, 0, padH, 0)
            text = "SIM"
            setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setOnClickListener { onSimulateScanClicked() }
        }
        container.addView(simButton)
    }

    override fun onCreateCaptureCardView(
        inflater: LayoutInflater,
        container: ViewGroup,
    ): View {
        val cardBinding = ViewOpticalCaptureCardBinding.inflate(inflater, container, false)
        captureCardBinding = cardBinding

        cardBinding.btnDismissCapture.setOnClickListener {
            receiverViewModel.dismissCaptureSummary()
        }
        cardBinding.btnOpenDetectedLamp.setOnClickListener {
            val resolved = receiverViewModel.captureState.value.lastResolvedCapture ?: return@setOnClickListener
            findNavController().navigate(
                R.id.action_receiver_to_detail,
                bundleOf("lampId" to resolved.lamp.id),
            )
        }
        return cardBinding.root
    }

    override fun isCaptureCardVisible(): Boolean = receiverViewModel.captureState.value.isCardVisible

    override fun onPacketCaptured(
        packet: CapturedOpticalPacket,
        captureSequence: Long,
    ) {
        val report = receiverViewModel.onOpticalPacketCaptured(packet, captureSequence)
        lampsViewModel.saveScannedOpticalPacket(report) { resolved ->
            receiverViewModel.setResolvedCapture(captureSequence, resolved)
            cloudViewModel.syncImmediately(silent = true)
            presentNewLampDialogIfNeeded(report, resolved)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        captureCardBinding = null
    }

    private fun onSimulateScanClicked() {
        triggerCaptureHaptic()
        lampsViewModel.simulateOpticalScan { report, resolved ->
            receiverViewModel.showSimulatedCapture(report, resolved)
            cloudViewModel.syncImmediately(silent = true)
            presentNewLampDialogIfNeeded(report, resolved)
        }
    }

    private fun renderCaptureState(captureState: ReceiverCaptureUiState) {
        val cardBinding = captureCardBinding ?: return
        val report = captureState.lastCapturedReport
        if (report != null && captureState.isCardVisible) {
            InstallationReportFormatter.renderCaptureCard(
                binding = cardBinding,
                report = report,
                resolved = captureState.lastResolvedCapture,
                isCloudConnected = cloudViewModel.isCloudConnected(),
            )
        } else {
            cardBinding.cardCaptureSummary.visibility = View.GONE
        }
        refreshScannerHud()
    }

    private fun presentNewLampDialogIfNeeded(
        report: CapturedInstallationReport,
        resolved: OdoLightRepository.ResolvedOpticalCapture,
    ) {
        if (!isAdded || resolved.matchKind != OdoLightRepository.LampMatchKind.CREATED_NEW) return
        val existing = childFragmentManager.findFragmentByTag(NewLampDiscoveredDialogFragment.TAG)
        if (existing == null) {
            setScanningPaused(true)
            NewLampDiscoveredDialogFragment.newInstance(
                lamp = resolved.lamp,
                metaLine = InstallationReportFormatter.formatMetaLine(report),
                packetSummary = InstallationReportFormatter.formatCaptureSummary(report),
            ).show(childFragmentManager, NewLampDiscoveredDialogFragment.TAG)
        }
    }
}
