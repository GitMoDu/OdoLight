package com.dogecoding.homelight.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dogecoding.homelight.R
import com.dogecoding.homelight.data.db.OdometryCaptureEntity
import com.dogecoding.homelight.databinding.ItemCaptureRowBinding
import com.dogecoding.homelight.protocol.DecodedInstallationMetrics
import com.dogecoding.homelight.protocol.InstallationOdometryCodec
import com.dogecoding.homelight.protocol.LampType
import com.dogecoding.homelight.protocol.OpticalRecordFormats
import com.dogecoding.homelight.protocol.formatDurationSeconds
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CapturesAdapter : ListAdapter<OdometryCaptureEntity, CapturesAdapter.CaptureViewHolder>(DiffCallback) {

    var lampType: LampType = LampType.CUSTOM

    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CaptureViewHolder {
        val binding = ItemCaptureRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return CaptureViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CaptureViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class CaptureViewHolder(
        private val binding: ItemCaptureRowBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(capture: OdometryCaptureEntity) {
            val ctx = binding.root.context
            binding.tvCaptureTimestamp.text = dateFormatter.format(Date(capture.capturedAtEpochMs))

            when {
                capture.isDemo -> {
                    binding.tvCaptureSourceBadge.text = "DEMO"
                    binding.tvCaptureSourceBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber))
                }
                capture.syncedToCloud -> {
                    binding.tvCaptureSourceBadge.text = "CLOUD"
                    binding.tvCaptureSourceBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green))
                }
                else -> {
                    binding.tvCaptureSourceBadge.text = "LOCAL"
                    binding.tvCaptureSourceBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
                }
            }

            val crcLabel = if (capture.linkCrcValid && capture.recordChecksumValid) "CRC OK" else "CRC WARN"
            val payloadBytes = capture.installationPayloadBytes()
            val hasParsedBase = capture.recordVersion > 0 || !capture.startDateIso.isNullOrBlank() ||
                capture.upTimeSeconds > 0L || capture.bootCounter > 0L
            binding.tvCaptureMetrics.text = when {
                capture.errorCode != 0 && !hasParsedBase ->
                    "Diagnostic Error #${capture.errorCode} • $crcLabel"
                !hasParsedBase && payloadBytes.isNotEmpty() ->
                    "Opaque record (${OpticalRecordFormats.formatHex(capture.recordFormat)}) • ${payloadBytes.size} B • $crcLabel"
                !hasParsedBase ->
                    "No-record capture • $crcLabel"
                else ->
                    "Up ${formatDurationSeconds(capture.upTimeSeconds.toULong())} • " +
                        "${capture.bootCounter} boots • v${capture.recordVersion} • $crcLabel"
            }

            val decoded = InstallationOdometryCodec.decodeForStoredCapture(
                recordFormat = capture.recordFormat,
                payload = payloadBytes,
                isDemo = capture.isDemo,
                demoLampType = lampType,
            )
            val summary = buildList {
                if (capture.errorCode != 0 || !capture.errorLog.isNullOrBlank()) {
                    add(
                        buildString {
                            append("Error #${capture.errorCode}")
                            if (!capture.errorLog.isNullOrBlank()) {
                                append(": ")
                                append(capture.errorLog)
                            }
                        },
                    )
                }
                formatDecodedSummaryLine(decoded)?.let { add(it) }
            }.joinToString(" • ").takeIf { it.isNotBlank() }

            if (summary != null) {
                binding.tvCaptureInstallSummary.visibility = View.VISIBLE
                binding.tvCaptureInstallSummary.text = summary
            } else {
                binding.tvCaptureInstallSummary.visibility = View.GONE
            }
        }
    }

    private fun formatDecodedSummaryLine(metrics: DecodedInstallationMetrics): String? = when (metrics) {
        is DecodedInstallationMetrics.HallLampMetrics ->
            "Active ${formatDurationSeconds(metrics.activeSeconds)} • ${metrics.presenceDetectionCount} presence detections"
        is DecodedInstallationMetrics.CouchLightMetrics ->
            "${metrics.buttonPressCount} touches • White ${formatDurationSeconds(metrics.whiteLightingSeconds)} • Color ${formatDurationSeconds(metrics.coloredDimSeconds + metrics.coloredBrightSeconds)}"
        is DecodedInstallationMetrics.BaseLampMetrics ->
            "On ${formatDurationSeconds(metrics.onSeconds)} • Off ${formatDurationSeconds(metrics.offSeconds)}"
        is DecodedInstallationMetrics.RawPayload ->
            if (metrics.bytes.isNotEmpty()) "${metrics.bytes.size} bytes raw payload" else null
    }

    private object DiffCallback : DiffUtil.ItemCallback<OdometryCaptureEntity>() {
        override fun areItemsTheSame(
            oldItem: OdometryCaptureEntity,
            newItem: OdometryCaptureEntity,
        ): Boolean = oldItem.id == newItem.id

        override fun areContentsTheSame(
            oldItem: OdometryCaptureEntity,
            newItem: OdometryCaptureEntity,
        ): Boolean = oldItem == newItem
    }
}
