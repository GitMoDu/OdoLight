package com.dogecoding.odolight.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dogecoding.odolight.R
import com.dogecoding.odolight.data.db.OdometryCaptureEntity
import com.dogecoding.odolight.databinding.ItemCaptureRowBinding
import com.dogecoding.odolight.protocol.CfsErrorReportFormatter
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationRecordFormats
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.OdoLightCfsReportDecoder
import com.dogecoding.odolight.protocol.formatDurationSeconds
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CapturesAdapter(
    private val onErrorCaptureClick: ((OdometryCaptureEntity) -> Unit)? = null,
) : ListAdapter<OdometryCaptureEntity, CapturesAdapter.CaptureViewHolder>(DiffCallback) {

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

            val payloadBytes = capture.installationPayloadBytes()
            val decoded = InstallationReportCodec.decode(payloadBytes)
            val isError = capture.isErrorReport || decoded is DecodedInstallationMetrics.CfsErrorReportMetrics
            val crcLabel = if (capture.linkCrcValid && capture.recordChecksumValid) "CRC OK" else "CRC WARN"

            if (isError) {
                val coral = ContextCompat.getColor(ctx, R.color.accent_coral)
                binding.root.strokeColor = coral
                binding.tvCaptureSourceBadge.text = if (capture.syncedToCloud) "ERROR • CLOUD" else "ERROR"
                binding.tvCaptureSourceBadge.setTextColor(coral)

                val errorReport = (decoded as? DecodedInstallationMetrics.CfsErrorReportMetrics)?.report
                val fwLabel = errorReport?.let { CfsErrorReportFormatter.formatFirmwareLabel(it.firmwareVersion) }
                binding.tvCaptureMetrics.text = buildString {
                    append("Boot Error")
                    fwLabel?.let { append(" • FW $it") }
                    append(" • $crcLabel")
                }

                val summary = errorReport?.let { CfsErrorReportFormatter.formatOneLineSummary(it) }
                    ?: capture.errorLog?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: if (capture.errorCode != 0) "Boot Error #${capture.errorCode}" else "Boot Error Report"
                binding.tvCaptureInstallSummary.visibility = View.VISIBLE
                binding.tvCaptureInstallSummary.setTextColor(coral)
                binding.tvCaptureInstallSummary.text = summary

                if (onErrorCaptureClick != null) {
                    binding.root.isClickable = true
                    binding.root.isFocusable = true
                    binding.root.setOnClickListener { onErrorCaptureClick.invoke(capture) }
                } else {
                    binding.root.setOnClickListener(null)
                    binding.root.isClickable = false
                    binding.root.isFocusable = false
                }
                return
            }

            binding.root.strokeColor = ContextCompat.getColor(ctx, R.color.stroke_subtle)
            binding.root.setOnClickListener(null)
            binding.root.isClickable = false
            binding.root.isFocusable = false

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

            val firmwareLabel = (decoded as? DecodedInstallationMetrics.CfsDocumentMetrics)
                ?.let { OdoLightCfsReportDecoder.extractMetadata(it.document)?.firmwareVersionLabel }
            val hasParsedBase = capture.recordVersion > 0 || !capture.startDateIso.isNullOrBlank() ||
                capture.upTimeSeconds > 0L || capture.bootCounter > 0L
            val versionTag = firmwareLabel?.let { "FW $it" } ?: "v${capture.recordVersion}"
            binding.tvCaptureMetrics.text = when {
                !hasParsedBase && payloadBytes.isNotEmpty() ->
                    "Opaque record (${InstallationRecordFormats.formatHex(capture.recordFormat)}) • ${payloadBytes.size} B • $crcLabel"
                !hasParsedBase ->
                    "No-record capture • $crcLabel"
                else ->
                    "Up ${formatDurationSeconds(capture.upTimeSeconds.toULong())} • " +
                        "${capture.bootCounter} boots • $versionTag • $crcLabel"
            }

            val summary = LampReportUiParser.summarizeCaptureSpecifics(capture, decoded)

            if (summary != null) {
                binding.tvCaptureInstallSummary.visibility = View.VISIBLE
                binding.tvCaptureInstallSummary.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green))
                binding.tvCaptureInstallSummary.text = summary
            } else {
                binding.tvCaptureInstallSummary.visibility = View.GONE
            }
        }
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
