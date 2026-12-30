package com.dogecoding.odolight.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.content.res.ColorStateList
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.widget.ImageViewCompat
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
import com.dogecoding.odolight.databinding.ItemDetailSpecRowBinding
import com.dogecoding.odolight.databinding.ItemSpecificMetricGroupBinding
import com.dogecoding.odolight.databinding.ItemSpecificMetricRowBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class LampDetailFragment : Fragment() {

    private var _binding: FragmentLampDetailBinding? = null
    private val binding get() = _binding!!

    private val lampsViewModel: LampsViewModel by activityViewModels()
    private val cloudViewModel: OdoLightCloudViewModel by activityViewModels()

    private lateinit var lampId: String
    private lateinit var capturesAdapter: CapturesAdapter
    private var currentLamp: LampEntity? = null
    private var pendingCameraUri: Uri? = null
    private var isRawCfsExpanded: Boolean = false

    private val captureDateFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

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

        val cyanColor = ContextCompat.getColor(requireContext(), R.color.accent_cyan)
        val secondaryColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        setSizedStartIcon(binding.tvKpiUptimeLabel, R.drawable.ic_metric_uptime, 14, cyanColor)
        setSizedStartIcon(binding.tvKpiBootsLabel, R.drawable.ic_metric_boots, 14, secondaryColor)
        setSizedStartIcon(binding.tvKpiStartedLabel, R.drawable.ic_metric_calendar, 14, secondaryColor)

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

        binding.cardDetailHero.setOnClickListener {
            showIconPickerDialog()
        }

        binding.btnToggleRawCfs.setOnClickListener {
            isRawCfsExpanded = !isRawCfsExpanded
            updateRawCfsExpansionUi()
        }

        binding.btnCaptureOdometry.setOnClickListener {
            val lamp = currentLamp
            val args = if (lamp != null) {
                bundleOf(
                    "lampId" to lamp.id,
                    "initialLayout" to lamp.preferredBlobLayout,
                    "initialOpticalProfile" to lamp.opticalProfileName,
                    "initialLaneCount" to (lamp.resolvedOpticalProfile()?.laneCount ?: 0),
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

        binding.toolbar.title = lamp.name

        LampHeroBannerBinder.bind(
            binding = binding.heroHeader,
            lamp = lamp,
            decodedLatestMetrics = detail.decodedLatestMetrics,
            iconStorage = lampsViewModel.iconStorage,
            scope = viewLifecycleOwner.lifecycleScope,
            isDetailHeader = true,
            onEditPhotoClick = { showIconPickerDialog() },
        )

        binding.tvDetailNotes.text = lamp.notes
        binding.tvDetailNotes.visibility =
            if (lamp.notes.isNotBlank()) View.VISIBLE else View.GONE

        capturesAdapter.submitList(detail.captures)
        binding.toolbar.menu.findItem(R.id.action_clear_history)?.isEnabled = detail.captures.isNotEmpty()

        val reportUi = LampReportUiParser.buildDetailUi(detail)
        renderCommonOdometry(reportUi.commonOdometry)
        renderSpecificMetrics(reportUi)
        renderInstallationProfile(reportUi)
    }

    private fun renderCommonOdometry(common: CommonOdometryUi?) {
        if (common == null) {
            binding.cardLatestMetrics.visibility = View.GONE
            binding.cardNoCaptures.visibility = View.VISIBLE
            return
        }

        binding.cardLatestMetrics.visibility = View.VISIBLE
        binding.cardNoCaptures.visibility = View.GONE

        binding.tvOdometryCapturedAt.text =
            "Last capture ${captureDateFormatter.format(Date(common.capturedAtEpochMs))}"
        binding.tvLatestBadge.text = common.statusBadgeText
        binding.tvLatestBadge.setTextColor(resolveToneColor(common.statusTone))

        if (common.hasParsedBase) {
            binding.layoutOdometryKpis.visibility = View.VISIBLE
            binding.tvOdometryOpaqueFallback.visibility = View.GONE

            binding.tvKpiUptime.text = common.uptimeText
            binding.tvKpiBoots.text = common.bootsText
            binding.tvKpiStartDate.text = common.startDateText
            binding.tvKpiFourthLabel.text = common.fourthTileLabel
            setSizedStartIcon(
                textView = binding.tvKpiFourthLabel,
                iconRes = resolveMetricIconRes(common.fourthTileIcon),
                sizeDp = 14,
                tintColor = ContextCompat.getColor(requireContext(), R.color.accent_green),
            )
            binding.tvKpiFourthValue.text = common.fourthTileValue
        } else {
            binding.layoutOdometryKpis.visibility = View.GONE
            binding.tvOdometryOpaqueFallback.visibility = View.VISIBLE
            binding.tvOdometryOpaqueFallback.text = common.opaqueFallbackText.orEmpty()
        }
    }

    private fun renderSpecificMetrics(reportUi: LampDetailReportUi) {
        val hasGroups = reportUi.specificGroups.isNotEmpty()
        val hasOpaque = !reportUi.opaquePayloadHex.isNullOrBlank()
        val hasRaw = !reportUi.rawReportText.isNullOrBlank()

        if (!hasGroups && !hasOpaque && !hasRaw) {
            binding.cardSpecificMetrics.visibility = View.GONE
            return
        }

        binding.cardSpecificMetrics.visibility = View.VISIBLE

        if (reportUi.cfsVersionLabel != null) {
            binding.tvCfsVersionBadge.visibility = View.VISIBLE
            binding.tvCfsVersionBadge.text = reportUi.cfsVersionLabel
        } else if (hasOpaque) {
            binding.tvCfsVersionBadge.visibility = View.VISIBLE
            binding.tvCfsVersionBadge.text = "${reportUi.opaquePayloadSizeBytes} B"
        } else {
            binding.tvCfsVersionBadge.visibility = View.GONE
        }

        val inflater = LayoutInflater.from(requireContext())
        binding.containerSpecificGroups.removeAllViews()
        for (group in reportUi.specificGroups) {
            val groupBinding = ItemSpecificMetricGroupBinding.inflate(
                inflater,
                binding.containerSpecificGroups,
                false,
            )
            groupBinding.tvMetricGroupTitle.text = group.title
            setSizedStartIcon(
                textView = groupBinding.tvMetricGroupTitle,
                iconRes = resolveMetricIconRes(group.icon),
                sizeDp = 15,
                tintColor = ContextCompat.getColor(requireContext(), R.color.accent_cyan),
            )

            group.items.forEachIndexed { idx, item ->
                val rowBinding = ItemSpecificMetricRowBinding.inflate(
                    inflater,
                    groupBinding.containerMetricItems,
                    false,
                )
                rowBinding.ivMetricRowIcon.setImageResource(resolveMetricIconRes(item.icon))
                val toneColor = resolveToneColor(item.tone)
                val iconTintColor = if (item.tone == MetricTone.DEFAULT) {
                    ContextCompat.getColor(requireContext(), R.color.text_secondary)
                } else {
                    toneColor
                }
                ImageViewCompat.setImageTintList(
                    rowBinding.ivMetricRowIcon,
                    ColorStateList.valueOf(iconTintColor),
                )
                rowBinding.tvMetricLabel.text = item.label
                rowBinding.tvMetricValue.text = item.value
                rowBinding.tvMetricValue.setTextColor(toneColor)

                if (!item.secondaryNote.isNullOrBlank()) {
                    rowBinding.tvMetricSecondary.visibility = View.VISIBLE
                    rowBinding.tvMetricSecondary.text = item.secondaryNote
                } else {
                    rowBinding.tvMetricSecondary.visibility = View.GONE
                }

                val ratio = item.progressRatio
                if (ratio != null) {
                    rowBinding.progressMetricRatio.visibility = View.VISIBLE
                    rowBinding.progressMetricRatio.progress = (ratio * 1000f).roundToInt().coerceIn(0, 1000)
                    rowBinding.progressMetricRatio.setIndicatorColor(toneColor)
                } else {
                    rowBinding.progressMetricRatio.visibility = View.GONE
                }

                rowBinding.dividerMetricRow.visibility =
                    if (idx == group.items.lastIndex) View.GONE else View.VISIBLE

                groupBinding.containerMetricItems.addView(rowBinding.root)
            }

            binding.containerSpecificGroups.addView(groupBinding.root)
        }

        if (hasOpaque) {
            binding.tvOpaquePayloadHex.visibility = View.VISIBLE
            binding.tvOpaquePayloadHex.text = reportUi.opaquePayloadHex
        } else {
            binding.tvOpaquePayloadHex.visibility = View.GONE
        }

        if (hasRaw) {
            binding.btnToggleRawCfs.visibility = View.VISIBLE
            binding.tvRawCfsBody.text = reportUi.rawReportText
            updateRawCfsExpansionUi()
        } else {
            binding.btnToggleRawCfs.visibility = View.GONE
            binding.tvRawCfsBody.visibility = View.GONE
        }
    }

    private fun renderInstallationProfile(reportUi: LampDetailReportUi) {
        if (reportUi.installationProfile.isEmpty()) {
            binding.cardInstallationProfile.visibility = View.GONE
            return
        }

        binding.cardInstallationProfile.visibility = View.VISIBLE

        if (!reportUi.installationIdBadge.isNullOrBlank()) {
            binding.tvProfileInstallId.visibility = View.VISIBLE
            binding.tvProfileInstallId.text = reportUi.installationIdBadge
        } else {
            binding.tvProfileInstallId.visibility = View.GONE
        }

        val inflater = LayoutInflater.from(requireContext())
        binding.containerInstallationProfile.removeAllViews()
        reportUi.installationProfile.forEachIndexed { idx, spec ->
            val rowBinding = ItemDetailSpecRowBinding.inflate(
                inflater,
                binding.containerInstallationProfile,
                false,
            )
            bindSpecRowIcon(rowBinding.ivSpecIcon, spec)
            rowBinding.tvSpecLabel.text = spec.label
            rowBinding.tvSpecValue.text = spec.value
            rowBinding.dividerSpecRow.visibility =
                if (idx == reportUi.installationProfile.lastIndex) View.GONE else View.VISIBLE
            binding.containerInstallationProfile.addView(rowBinding.root)
        }
    }

    private fun bindSpecRowIcon(iconView: ImageView, spec: SpecRowUi) {
        val ctx = requireContext()
        val mutedTint = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.text_muted))

        when (val badge = spec.badge) {
            is SpecRowBadge.Place -> {
                val resId = DynamicLampIconBuilder.getPlaceDrawableResId(ctx, badge.placeContext)
                val bitmap = if (resId != 0) {
                    DynamicLampIconBuilder.loadCenteredBadgeBitmap(ctx, resId, forceWhite = false)
                } else {
                    null
                }
                if (bitmap != null) {
                    ImageViewCompat.setImageTintList(iconView, null)
                    iconView.clearColorFilter()
                    iconView.setImageBitmap(bitmap)
                    return
                }
            }

            is SpecRowBadge.Fixture -> {
                val resId = DynamicLampIconBuilder.getFixtureDrawableResId(ctx, badge.fixture)
                val bitmap = if (resId != 0) {
                    DynamicLampIconBuilder.loadCenteredBadgeBitmap(ctx, resId, forceWhite = true)
                } else {
                    null
                }
                if (bitmap != null) {
                    ImageViewCompat.setImageTintList(iconView, mutedTint)
                    iconView.setImageBitmap(bitmap)
                    return
                }
            }

            is SpecRowBadge.Layout -> {
                val resId = DynamicLampIconBuilder.getStripLayoutDrawableResId(badge.layout)
                if (resId != 0) {
                    ImageViewCompat.setImageTintList(iconView, mutedTint)
                    iconView.setImageResource(resId)
                    return
                }
            }

            null -> Unit
        }

        ImageViewCompat.setImageTintList(iconView, mutedTint)
        iconView.setImageResource(resolveMetricIconRes(spec.icon))
    }

    private fun updateRawCfsExpansionUi() {
        binding.tvRawCfsBody.visibility = if (isRawCfsExpanded) View.VISIBLE else View.GONE
        binding.btnToggleRawCfs.setText(
            if (isRawCfsExpanded) R.string.detail_inspect_raw_hide else R.string.detail_inspect_raw_show,
        )
    }

    private fun setSizedStartIcon(
        textView: TextView,
        @DrawableRes iconRes: Int,
        sizeDp: Int,
        @ColorInt tintColor: Int,
    ) {
        val drawable = ContextCompat.getDrawable(requireContext(), iconRes)?.mutate() ?: return
        val sizePx = (sizeDp * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.setTint(tintColor)
        textView.setCompoundDrawablesRelative(drawable, null, null, null)
    }

    @DrawableRes
    private fun resolveMetricIconRes(icon: MetricIcon): Int = when (icon) {
        MetricIcon.UPTIME -> R.drawable.ic_metric_uptime
        MetricIcon.BOOTS -> R.drawable.ic_metric_boots
        MetricIcon.CALENDAR -> R.drawable.ic_metric_calendar
        MetricIcon.LIGHT -> R.drawable.ic_metric_light
        MetricIcon.COLOR -> R.drawable.ic_metric_color
        MetricIcon.SENSOR -> R.drawable.ic_metric_sensor
        MetricIcon.POWER -> R.drawable.ic_metric_power
        MetricIcon.BATTERY -> R.drawable.ic_metric_battery
        MetricIcon.TEMPERATURE -> R.drawable.ic_metric_temperature
        MetricIcon.CONTROL -> R.drawable.ic_metric_control
        MetricIcon.ALERT -> R.drawable.ic_metric_alert
        MetricIcon.ENVIRONMENT -> R.drawable.ic_metric_environment
        MetricIcon.COMMS -> R.drawable.ic_metric_comms
        MetricIcon.HARDWARE -> R.drawable.ic_metric_hardware
        MetricIcon.COUNTER -> R.drawable.ic_metric_counter
    }

    @ColorInt
    private fun resolveToneColor(tone: MetricTone): Int {
        val colorRes = when (tone) {
            MetricTone.CYAN -> R.color.accent_cyan
            MetricTone.GREEN -> R.color.accent_green
            MetricTone.AMBER -> R.color.accent_amber
            MetricTone.CORAL -> R.color.accent_coral
            MetricTone.DEFAULT -> R.color.text_primary
        }
        return ContextCompat.getColor(requireContext(), colorRes)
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
