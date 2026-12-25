package com.dogecoding.odolight.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.dogecoding.odolight.R
import com.dogecoding.odolight.cloud.OdoLightCloudViewModel
import com.dogecoding.odolight.data.LampDetail
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.databinding.FragmentLampDetailBinding
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationRecordFormats
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.formatDurationSeconds
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.util.Locale

class LampDetailFragment : Fragment() {

    private var _binding: FragmentLampDetailBinding? = null
    private val binding get() = _binding!!

    private val lampsViewModel: LampsViewModel by activityViewModels()
    private val cloudViewModel: OdoLightCloudViewModel by activityViewModels()

    private lateinit var lampId: String
    private lateinit var capturesAdapter: CapturesAdapter
    private var currentLamp: LampEntity? = null
    private var pendingCameraUri: Uri? = null

    private val pickPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            lampsViewModel.updateLampIcon(lampId, uri)
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            lampsViewModel.updateLampIcon(lampId, uri)
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCameraForIcon()
        } else {
            Toast.makeText(requireContext(), "Camera permission is required to take a photo", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lampId = requireArguments().getString("lampId").orEmpty()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentLampDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        capturesAdapter = CapturesAdapter()
        binding.rvCaptures.adapter = capturesAdapter

        binding.toolbar.overflowIcon?.mutate()?.setTint(
            ContextCompat.getColor(requireContext(), R.color.text_primary),
        )
        binding.toolbar.setNavigationOnClickListener {
            findNavController().navigateUp()
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit_lamp -> {
                    LampEditorDialogFragment.newEditInstance(lampId)
                        .show(childFragmentManager, LampEditorDialogFragment.TAG)
                    true
                }
                R.id.action_clear_history -> {
                    confirmClearHistory()
                    true
                }
                R.id.action_delete_lamp -> {
                    confirmRemoveLamp()
                    true
                }
                else -> false
            }
        }

        binding.frameIconPicker.setOnClickListener {
            showIconPickerDialog()
        }

        binding.btnCaptureOdometry.setOnClickListener {
            val lamp = currentLamp
            val args = if (lamp != null) {
                bundleOf(
                    "lampId" to lamp.id,
                    "initialLayout" to lamp.preferredBlobLayout,
                )
            } else {
                bundleOf("lampId" to lampId)
            }
            findNavController().navigate(R.id.action_detail_to_receiver, args)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                lampsViewModel.observeLampDetail(lampId).collect { detail ->
                    if (detail == null) return@collect
                    renderDetail(detail)
                }
            }
        }
    }

    private fun renderDetail(detail: LampDetail) {
        val lamp = detail.lamp
        currentLamp = lamp
        val lampType = lamp.resolvedLampType()
        val blobLayout = lamp.resolvedBlobLayout()

        binding.toolbar.title = lamp.name
        binding.tvDetailName.text = lamp.name
        binding.tvDetailLocationType.text = buildString {
            if (lamp.location.isNotBlank()) {
                append(lamp.location)
                append(" • ")
            }
            append(lampType.displayName)
            lamp.formattedInstallationId()?.let { idHex ->
                append(" • ID ")
                append(idHex)
            }
            append(" • ")
            append(blobLayout.displayName)
        }
        binding.tvDetailHardware.text = lamp.hardwareSummary
        binding.tvDetailHardware.visibility =
            if (lamp.hardwareSummary.isNotBlank()) View.VISIBLE else View.GONE

        binding.tvDetailNotes.text = lamp.notes
        binding.tvDetailNotes.visibility =
            if (lamp.notes.isNotBlank()) View.VISIBLE else View.GONE

        LampIconLoader.bind(
            imageView = binding.ivDetailIcon,
            iconRef = lamp.iconRef,
            accentColorHex = lamp.accentColorHex,
            iconStorage = lampsViewModel.iconStorage,
            scope = viewLifecycleOwner.lifecycleScope,
            fixture = lamp.resolvedFixture(),
            placeContext = lamp.resolvedPlaceContext(),
            layout = lamp.resolvedLayout(),
        )

        capturesAdapter.submitList(detail.captures)
        binding.toolbar.menu.findItem(R.id.action_clear_history)?.isEnabled = detail.captures.isNotEmpty()

        val latest = detail.captures.firstOrNull()
        if (latest != null) {
            binding.cardLatestMetrics.visibility = View.VISIBLE
            binding.cardNoCaptures.visibility = View.GONE

            val crcOk = latest.linkCrcValid && latest.recordChecksumValid
            binding.tvLatestBadge.text = when {
                latest.isDemo -> "DEMO SAMPLE"
                crcOk -> "CRC OK"
                else -> "CRC WARN"
            }
            binding.tvLatestBadge.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    when {
                        latest.isDemo -> R.color.accent_amber
                        crcOk -> R.color.accent_green
                        else -> R.color.accent_coral
                    },
                ),
            )

            val payloadBytes = latest.installationPayloadBytes()
            val hasParsedBase = latest.recordVersion > 0 || !latest.startDateIso.isNullOrBlank() ||
                latest.upTimeSeconds > 0L || latest.bootCounter > 0L
            binding.tvLatestBaseSummary.text = buildString {
                when {
                    hasParsedBase -> {
                        append("Uptime: ${formatDurationSeconds(latest.upTimeSeconds.toULong())}")
                        append("\nBoots: ${latest.bootCounter}  •  Record v${latest.recordVersion}")
                        if (!latest.startDateIso.isNullOrBlank()) {
                            append("\nStart Date: ${latest.startDateIso}")
                        }
                    }
                    payloadBytes.isNotEmpty() -> {
                        append("Opaque record (Format ${InstallationRecordFormats.formatHex(latest.recordFormat)}): ${payloadBytes.size} bytes")
                    }
                    else -> {
                        append("Valid envelope (no odometry record attached)")
                    }
                }
            }

            val decoded = InstallationReportCodec.decode(payloadBytes)
            renderInstallationMetrics(decoded)
        } else {
            binding.cardLatestMetrics.visibility = View.GONE
            binding.cardNoCaptures.visibility = View.VISIBLE
        }
    }

    private fun renderInstallationMetrics(
        decoded: DecodedInstallationMetrics,
    ) {
        when (decoded) {
            is DecodedInstallationMetrics.CfsDocumentMetrics -> {
                showInstallSection(true)
                binding.tvInstallMetricsTitle.text = "CFS INSTALLATION REPORT (v${decoded.document.version})"
                binding.tvInstallMetricsBody.text = decoded.document.formatPretty()
            }

            is DecodedInstallationMetrics.RawPayload -> {
                if (decoded.bytes.isNotEmpty()) {
                    showInstallSection(true)
                    binding.tvInstallMetricsTitle.text = "INSTALLATION PAYLOAD (${decoded.bytes.size} B)"
                    binding.tvInstallMetricsBody.text = decoded.bytes.joinToString(" ") { b ->
                        String.format(Locale.US, "%02X", b.toInt() and 0xFF)
                    }
                } else {
                    showInstallSection(false)
                }
            }
        }
    }

    private fun showInstallSection(visible: Boolean) {
        val vis = if (visible) View.VISIBLE else View.GONE
        binding.dividerInstallMetrics.visibility = vis
        binding.tvInstallMetricsTitle.visibility = vis
        binding.tvInstallMetricsBody.visibility = vis
    }

    private fun showIconPickerDialog() {
        val options = arrayOf("Choose from Gallery", "Take Photo with Camera", "Reset to Default Icon")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Lamp Icon")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> pickPhotoLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                    1 -> {
                        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED
                        ) {
                            launchCameraForIcon()
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                    2 -> lampsViewModel.clearLampIcon(lampId)
                }
            }
            .show()
    }

    private fun launchCameraForIcon() {
        val uri = lampsViewModel.iconStorage.createCameraCaptureUri()
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    private fun confirmClearHistory() {
        val name = currentLamp?.name ?: "this lamp"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Clear capture history?")
            .setMessage("This removes all saved odometry captures for $name locally and in cloud sync.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                lampsViewModel.clearCaptureHistory(lampId) {
                    cloudViewModel.syncImmediately(silent = true)
                }
            }
            .show()
    }

    private fun confirmRemoveLamp() {
        val name = currentLamp?.name ?: "this lamp"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Remove $name?")
            .setMessage("This removes the lamp and its odometry captures locally and in cloud sync. Shipped demos can be restored later from Settings.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ ->
                lampsViewModel.removeLamp(lampId) {
                    cloudViewModel.syncImmediately(silent = true)
                    if (isAdded) {
                        findNavController().navigateUp()
                    }
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
