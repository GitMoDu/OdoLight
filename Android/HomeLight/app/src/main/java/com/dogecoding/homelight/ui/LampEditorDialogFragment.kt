package com.dogecoding.homelight.ui

import android.Manifest
import android.app.Dialog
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
import androidx.lifecycle.lifecycleScope
import com.dogecoding.homelight.R
import com.dogecoding.homelight.data.db.LampEntity
import com.dogecoding.homelight.databinding.DialogLampEditorBinding
import com.dogecoding.homelight.protocol.LampType
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.util.UUID

class LampEditorDialogFragment : DialogFragment() {

    private val lampsViewModel: LampsViewModel by activityViewModels()

    private var _binding: DialogLampEditorBinding? = null
    private val binding get() = _binding!!

    private var editingLampId: String? = null
    private var draftLampId: String = ""
    private var currentIconRef: String? = null
    private var pendingCameraUri: Uri? = null

    private val pickPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            importIconUri(uri)
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            importIconUri(uri)
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            Toast.makeText(requireContext(), "Camera permission is required to take a photo", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        _binding = DialogLampEditorBinding.inflate(layoutInflater)

        editingLampId = arguments?.getString(ARG_LAMP_ID)
        draftLampId = editingLampId ?: "lamp-${UUID.randomUUID()}"

        val existingLamp = editingLampId?.let { id ->
            lampsViewModel.lamps.value.firstOrNull { it.lamp.id == id }?.lamp
        }

        binding.tvDialogTitle.text = "Edit Lamp"
        if (existingLamp != null) {
            binding.etName.setText(existingLamp.name)
            binding.etLocation.setText(existingLamp.location)
            binding.etHardware.setText(existingLamp.hardwareSummary)
            binding.etNotes.setText(existingLamp.notes)
            currentIconRef = existingLamp.iconRef
            selectLampTypeChip(existingLamp.resolvedLampType())
            selectBlobLayoutChip(existingLamp.resolvedBlobLayout())
        } else {
            currentIconRef = null
            selectLampTypeChip(LampType.CUSTOM)
            selectBlobLayoutChip(BlobLayoutPreset.HORIZONTAL_STRIP)
        }

        refreshIconPreview()

        binding.chipGroupLampType.setOnCheckedStateChangeListener { _, _ ->
            refreshIconPreview()
        }

        binding.btnPickGallery.setOnClickListener {
            pickPhotoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }

        binding.btnTakePhoto.setOnClickListener {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED
            ) {
                launchCameraCapture()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        binding.btnResetIcon.setOnClickListener {
            currentIconRef = null
            refreshIconPreview()
        }

        binding.btnCancel.setOnClickListener { dismiss() }

        binding.btnSave.setOnClickListener {
            val name = binding.etName.text?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                binding.tilName.error = "Please enter a lamp name"
                return@setOnClickListener
            }
            binding.tilName.error = null

            val location = binding.etLocation.text?.toString()?.trim().orEmpty()
            val hardware = binding.etHardware.text?.toString()?.trim().orEmpty()
            val notes = binding.etNotes.text?.toString()?.trim().orEmpty()
            val lampType = selectedLampType()
            val blobLayout = selectedBlobLayout()

            val targetId = editingLampId ?: return@setOnClickListener
            lampsViewModel.updateLamp(
                lampId = targetId,
                name = name,
                location = location,
                lampType = lampType,
                hardwareSummary = hardware,
                notes = notes,
                preferredBlobLayout = blobLayout,
                iconRef = currentIconRef,
            )
            dismiss()
        }

        return MaterialAlertDialogBuilder(requireContext())
            .setView(binding.root)
            .create()
    }

    private fun launchCameraCapture() {
        val uri = lampsViewModel.iconStorage.createCameraCaptureUri()
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    private fun importIconUri(sourceUri: Uri) {
        lifecycleScope.launch {
            val newRef = lampsViewModel.iconStorage.saveIconFromUri(draftLampId, sourceUri)
            if (newRef != null) {
                currentIconRef = newRef
                if (newRef.startsWith(LampEntity.FILE_PREFIX)) {
                    LampIconLoader.invalidateCache(newRef.removePrefix(LampEntity.FILE_PREFIX))
                }
                refreshIconPreview()
            } else {
                Toast.makeText(requireContext(), "Could not read selected image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun refreshIconPreview() {
        LampIconLoader.bind(
            imageView = binding.ivEditorIcon,
            iconRef = currentIconRef,
            accentColorHex = selectedLampType().defaultAccentHex,
            iconStorage = lampsViewModel.iconStorage,
            scope = lifecycleScope,
        )
    }

    private fun selectLampTypeChip(type: LampType) {
        val chipId = when (type) {
            LampType.HALL_LAMP -> R.id.chip_type_hall
            LampType.COUCH_LIGHT -> R.id.chip_type_couch
            LampType.KITCHEN_LAMP -> R.id.chip_type_kitchen
            LampType.CUSTOM -> R.id.chip_type_custom
        }
        binding.chipGroupLampType.check(chipId)
    }

    private fun selectedLampType(): LampType = when (binding.chipGroupLampType.checkedChipId) {
        R.id.chip_type_hall -> LampType.HALL_LAMP
        R.id.chip_type_couch -> LampType.COUCH_LIGHT
        R.id.chip_type_kitchen -> LampType.KITCHEN_LAMP
        else -> LampType.CUSTOM
    }

    private fun selectBlobLayoutChip(preset: BlobLayoutPreset) {
        val chipId = when (preset) {
            BlobLayoutPreset.HORIZONTAL_STRIP -> R.id.chip_layout_horizontal
            BlobLayoutPreset.VERTICAL_STRIP -> R.id.chip_layout_vertical
        }
        binding.chipGroupBlobLayout.check(chipId)
    }

    private fun selectedBlobLayout(): BlobLayoutPreset =
        when (binding.chipGroupBlobLayout.checkedChipId) {
            R.id.chip_layout_vertical -> BlobLayoutPreset.VERTICAL_STRIP
            else -> BlobLayoutPreset.HORIZONTAL_STRIP
        }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "LampEditorDialogFragment"
        private const val ARG_LAMP_ID = "arg_lamp_id"

        fun newEditInstance(lampId: String): LampEditorDialogFragment =
            LampEditorDialogFragment().apply {
                arguments = bundleOf(ARG_LAMP_ID to lampId)
            }
    }
}
