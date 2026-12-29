package com.dogecoding.odolight.ui

import android.view.View
import androidx.core.content.ContextCompat
import com.dogecoding.odolight.R
import com.dogecoding.odolight.data.OdoLightRepository
import com.dogecoding.odolight.databinding.ViewOpticalCaptureCardBinding
import com.dogecoding.odolight.protocol.CapturedInstallationReport
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationRecordFormats
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.formatDurationSeconds

/**
 * Formats decoded [CapturedInstallationReport] summaries and renders the OdoLight lamp capture card.
 */
internal object InstallationReportFormatter {

    fun renderCaptureCard(
        binding: ViewOpticalCaptureCardBinding,
        report: CapturedInstallationReport,
        resolved: OdoLightRepository.ResolvedOpticalCapture?,
        isCloudConnected: Boolean,
    ) {
        val ctx = binding.root.context
        val meta = report.metadata

        binding.cardCaptureSummary.visibility = View.VISIBLE

        val displayLampName = resolved?.lamp?.name
            ?: meta?.installationName?.takeIf { it.isNotBlank() }
            ?: meta?.let { "Lamp ${it.installationIdHex}" }
            ?: "Scanned Lamp"
        binding.tvCaptureLampName.text = displayLampName

        val (matchLabel, matchColorRes) = when (resolved?.matchKind) {
            OdoLightRepository.LampMatchKind.MATCHED_EXISTING -> {
                if (isCloudConnected) {
                    "SAVED • CLOUD" to R.color.accent_green
                } else {
                    "SAVED" to R.color.accent_green
                }
            }
            OdoLightRepository.LampMatchKind.CREATED_NEW -> "NEW LAMP" to R.color.accent_amber
            null -> "SAVING..." to R.color.text_secondary
        }
        binding.tvCaptureMatchBadge.text = matchLabel
        binding.tvCaptureMatchBadge.setTextColor(ContextCompat.getColor(ctx, matchColorRes))

        binding.tvCaptureMetaLine.text = formatMetaLine(report)
        binding.tvCaptureDeviceError.visibility = View.GONE

        binding.tvCaptureResultBody.text = formatCaptureSummary(report)
        binding.btnOpenDetectedLamp.isEnabled = resolved != null
    }

    fun formatMetaLine(report: CapturedInstallationReport): String = buildString {
        val meta = report.metadata
        if (meta != null) {
            append("ID ${meta.installationIdHex}")
            meta.firmwareVersionLabel?.let { append(" • FW $it") }
            append(" • Format ${InstallationRecordFormats.formatHex(meta.recordFormat)}")
        } else {
            append("Raw report packet")
        }
        append(if (report.linkCrcValid) " • CRC OK" else " • CRC WARN")
    }

    fun formatCaptureSummary(report: CapturedInstallationReport): String = buildString {
        val base = report.base
        val recordFormat = report.metadata?.recordFormat ?: 0
        val cfsDoc = report.cfsDocument

        if (base != null) {
            append("Up ${formatDurationSeconds(base.upTimeSeconds)} • ${base.bootCounter} boots")
            val versionTag = report.metadata?.firmwareVersionLabel?.let { "FW $it" }
                ?: report.header?.let { "v${it.version}" }
            versionTag?.let { append(" • $it") }
            if (base.startDate.year > 0) {
                append("\nStart: ${base.startDate.toIsoString()}")
            }
            append(if (report.recordChecksumValid) " • Record OK" else " • Record CRC WARN")
        }

        if (cfsDoc != null) {
            if (base != null) append("\n\n")
            append("--- CFS Installation Report (v${cfsDoc.version}) ---\n")
            append(cfsDoc.formatPretty())
        } else if (report.installationPayload.isNotEmpty()) {
            when (val decoded = InstallationReportCodec.decode(report.installationPayload)) {
                is DecodedInstallationMetrics.CfsDocumentMetrics -> {
                    append("\n--- CFS Installation Report (v${decoded.document.version}) ---\n")
                    append(decoded.document.formatPretty())
                }
                is DecodedInstallationMetrics.RawPayload -> {
                    append("\nInstallation payload: ${decoded.bytes.size} bytes")
                }
            }
        } else if (!report.hasRecord) {
            append("Valid envelope (no installation report attached)")
        } else {
            append("Opaque record (${InstallationRecordFormats.formatHex(recordFormat)}): ${report.installationPayload.size} bytes")
        }
    }
}
