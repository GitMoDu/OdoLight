package com.dogecoding.odolight.ui

import android.Manifest
import android.app.Dialog
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import com.dogecoding.android_components.cloud.preferences.CloudPreferences
import com.dogecoding.odolight.R
import com.dogecoding.odolight.cloud.OdoLightCloudViewModel
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.databinding.DialogNewLampDiscoveredBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Capture-driven onboarding dialog shown whenever the optical scanner detects a lamp
 * with a previously unseen `InstallationId`.
 *
 * Lets the user immediately attach a photo icon (Camera or Gallery), optionally refine the
 * lamp's name/room, and syncs everything immediately to Google Drive or OneDrive.
 */
class NewLampDiscoveredDialogFragment : DialogFragment() {

    private val lampsViewModel: LampsViewModel by activityViewModels()
    private val cloudViewModel: OdoLightCloudViewModel by activityViewModels()

    private var _binding: DialogNewLampDiscoveredBinding? = null
    private val binding get() = _binding!!

    private lateinit var lampId: String
    private var pendingCameraUri: Uri? = null
    private var initialFieldsPopulated = false
    private var resultDispatched = false

    private val pickPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            saveIconAndSync(uri)
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            saveIconAndSync(uri)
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

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        _binding = DialogNewLampDiscoveredBinding.inflate(layoutInflater)
        val args = requireArguments()
        lampId = args.getString(ARG_LAMP_ID).orEmpty()
        val initialName = args.getString(ARG_INITIAL_NAME).orEmpty()
        val metaLine = args.getString(ARG_META_LINE).orEmpty()
        val packetSummary = args.getString(ARG_PACKET_SUMMARY).orEmpty()

        binding.tvDiscoveredTitle.text = initialName.ifBlank { "New OdoLight Lamp" }
        binding.tvDiscoveredIdLine.text = metaLine
        binding.tvDiscoveredPacketSummary.text = packetSummary
        binding.etDiscoveredName.setText(initialName)

        binding.btnDiscoveredCamera.setOnClickListener {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED
            ) {
                launchCameraForIcon()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        binding.btnDiscoveredGallery.setOnClickListener {
            pickPhotoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }

        binding.btnDiscoveredScanAnother.setOnClickListener {
            persistNameAndLocationAndSync {
                resultDispatched = true
                dismissAllowingStateLoss()
                setFragmentResult(
                    RESULT_KEY,
                    bundleOf(RESULT_ACTION to ACTION_SCAN_ANOTHER, RESULT_LAMP_ID to lampId),
                )
            }
        }

        binding.btnDiscoveredOpenLamp.setOnClickListener {
            persistNameAndLocationAndSync {
                resultDispatched = true
                dismissAllowingStateLoss()
                setFragmentResult(
                    RESULT_KEY,
                    bundleOf(RESULT_ACTION to ACTION_OPEN_LAMP, RESULT_LAMP_ID to lampId),
                )
            }
        }

        observeLampAndCloudState()

        return MaterialAlertDialogBuilder(requireContext())
            .setView(binding.root)
            .create()
    }

    private fun observeLampAndCloudState() {
        lifecycleScope.launch {
            lampsViewModel.observeLampDetail(lampId).collect { detail ->
                val lamp = detail?.lamp ?: return@collect
                if (_binding == null) return@collect

                binding.tvDiscoveredTitle.text = lamp.name
                if (!initialFieldsPopulated) {
                    initialFieldsPopulated = true
                    if (binding.etDiscoveredName.text.isNullOrBlank()) {
                        binding.etDiscoveredName.setText(lamp.name)
                    }
                    if (binding.etDiscoveredLocation.text.isNullOrBlank() && lamp.location.isNotBlank()) {
                        binding.etDiscoveredLocation.setText(lamp.location)
                    }
                }

                LampIconLoader.bind(
                    imageView = binding.ivDiscoveredIcon,
                    iconRef = lamp.iconRef,
                    accentColorHex = lamp.accentColorHex,
                    iconStorage = lampsViewModel.iconStorage,
                    scope = lifecycleScope,
                    fixture = lamp.resolvedFixture(),
                    placeContext = lamp.resolvedPlaceContext(),
                    layout = lamp.resolvedLayout(),
                )

                val hasPhoto = lamp.localIconFileName() != null
                binding.tvDiscoveredIconPrompt.text = if (hasPhoto) {
                    "Looking sharp! Icon saved."
                } else {
                    "Want to add a picture for its icon?"
                }
            }
        }

        lifecycleScope.launch {
            combine(
                cloudViewModel.cloudProvider,
                cloudViewModel.isSyncing,
                cloudViewModel.lastSyncStatus,
            ) { provider, syncing, status -> Triple(provider, syncing, status) }.collect { (provider, syncing, status) ->
                if (_binding == null) return@collect
                val ctx = requireContext()
                when {
                    provider == CloudPreferences.PROVIDER_NONE -> {
                        binding.tvDiscoveredCloudStatus.text = "Saved locally (connect cloud in Settings to back up)"
                        binding.tvDiscoveredCloudStatus.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                    }
                    syncing -> {
                        binding.tvDiscoveredCloudStatus.text = "Saving to ${cloudViewModel.providerDisplayName()}..."
                        binding.tvDiscoveredCloudStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
                    }
                    status?.startsWith("Sync failed", ignoreCase = true) == true -> {
                        binding.tvDiscoveredCloudStatus.text = status
                        binding.tvDiscoveredCloudStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_coral))
                    }
                    else -> {
                        binding.tvDiscoveredCloudStatus.text = "Saved to ${cloudViewModel.providerDisplayName()}"
                        binding.tvDiscoveredCloudStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green))
                    }
                }
            }
        }
    }

    private fun launchCameraForIcon() {
        val uri = lampsViewModel.iconStorage.createCameraCaptureUri()
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    private fun saveIconAndSync(sourceUri: Uri) {
        lampsViewModel.updateLampIcon(lampId, sourceUri) { ok ->
            if (!isAdded) return@updateLampIcon
            if (ok) {
                val updatedLamp = lampsViewModel.lamps.value.firstOrNull { it.lamp.id == lampId }?.lamp
                updatedLamp?.localIconFileName()?.let { LampIconLoader.invalidateCache(it) }
                cloudViewModel.syncImmediately(silent = true)
            } else {
                Toast.makeText(requireContext(), "Could not read selected image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun persistNameAndLocationAndSync(onDone: () -> Unit) {
        val name = binding.etDiscoveredName.text?.toString()?.trim().orEmpty()
        val location = binding.etDiscoveredLocation.text?.toString()?.trim().orEmpty()
        lampsViewModel.updateLampBasics(
            lampId = lampId,
            name = name,
            location = location,
        ) {
            cloudViewModel.syncImmediately(silent = true)
            if (isAdded) {
                onDone()
            }
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        if (!resultDispatched && isAdded) {
            resultDispatched = true
            setFragmentResult(
                RESULT_KEY,
                bundleOf(RESULT_ACTION to ACTION_DISMISSED, RESULT_LAMP_ID to lampId),
            )
        }
        super.onDismiss(dialog)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "NewLampDiscoveredDialog"
        const val RESULT_KEY = "new_lamp_discovered_result"
        const val RESULT_ACTION = "action"
        const val RESULT_LAMP_ID = "lamp_id"
        const val ACTION_SCAN_ANOTHER = "scan_another"
        const val ACTION_OPEN_LAMP = "open_lamp"
        const val ACTION_DISMISSED = "dismissed"

        private const val ARG_LAMP_ID = "arg_lamp_id"
        private const val ARG_INITIAL_NAME = "arg_initial_name"
        private const val ARG_META_LINE = "arg_meta_line"
        private const val ARG_PACKET_SUMMARY = "arg_packet_summary"

        fun newInstance(
            lamp: LampEntity,
            metaLine: String,
            packetSummary: String,
        ): NewLampDiscoveredDialogFragment = NewLampDiscoveredDialogFragment().apply {
            arguments = bundleOf(
                ARG_LAMP_ID to lamp.id,
                ARG_INITIAL_NAME to lamp.name,
                ARG_META_LINE to metaLine,
                ARG_PACKET_SUMMARY to packetSummary,
            )
        }
    }
}
