package com.dogecoding.odolight.ui

import android.view.View
import androidx.core.content.ContextCompat
import com.dogecoding.odolight.R
import com.dogecoding.odolight.data.OdoLightRepository
import com.dogecoding.odolight.databinding.ViewOpticalCaptureCardBinding
import com.dogecoding.odolight.protocol.CapturedInstallationReport
import com.dogecoding.odolight.protocol.CfsErrorReportFormatter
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
        val errorReport = report.errorReport

        binding.cardCaptureSummary.visibility = View.VISIBLE

        if (errorReport != null) {
            val coralColor = ContextCompat.getColor(ctx, R.color.accent_coral)
            binding.cardCaptureSummary.strokeColor = coralColor

            val deviceHex = CfsErrorReportFormatter.formatDeviceIdHex(errorReport.deviceId)
            val displayName = resolved?.lamp?.name
                ?: deviceHex?.let { "Device $it" }
                ?: "Anonymous Boot Error"
            binding.tvCaptureLampName.text = displayName

            val (matchLabel, matchColorRes) = when (resolved?.matchKind) {
                OdoLightRepository.LampMatchKind.MATCHED_EXISTING -> {
                    if (isCloudConnected) {
                        "ERROR SAVED • CLOUD" to R.color.accent_coral
                    } else {
                        "ERROR SAVED" to R.color.accent_coral
                    }
                }
                OdoLightRepository.LampMatchKind.UNMATCHED_DIAGNOSTIC ->
                    "DIAGNOSTIC" to R.color.accent_coral
                OdoLightRepository.LampMatchKind.CREATED_NEW ->
                    "NEW LAMP" to R.color.accent_amber
                null -> "SAVING..." to R.color.text_secondary
            }
            binding.tvCaptureMatchBadge.text = matchLabel
            binding.tvCaptureMatchBadge.setTextColor(ContextCompat.getColor(ctx, matchColorRes))

            binding.tvCaptureMetaLine.text = formatMetaLine(report)
            binding.tvCaptureDeviceError.visibility = View.VISIBLE
            binding.tvCaptureDeviceError.text = CfsErrorReportFormatter.formatOneLineSummary(errorReport)

            binding.tvCaptureResultBody.text = buildString {
                val entriesBlock = CfsErrorReportFormatter.formatLogEntriesBlock(errorReport)
                if (!entriesBlock.isNullOrBlank()) {
                    append(entriesBlock)
                } else if (errorReport.errorExtraChildren.isNotEmpty() || errorReport.extraChildren.isNotEmpty()) {
                    append(errorReport.document.formatPretty())
                } else {
                    append("No log entries attached.")
                }
                if (resolved?.matchKind == OdoLightRepository.LampMatchKind.UNMATCHED_DIAGNOSTIC) {
                    append("\n\n")
                    if (deviceHex != null) {
                        append("Not saved — $deviceHex does not match a known lamp.")
                    } else {
                        append("Not saved — anonymous error report (no device ID).")
                    }
                }
            }

            binding.btnCopyCaptureDiagnostic.visibility = View.VISIBLE
            val hasLamp = resolved?.lamp != null
            binding.btnOpenDetectedLamp.visibility = if (hasLamp) View.VISIBLE else View.GONE
            binding.btnOpenDetectedLamp.isEnabled = hasLamp
            return
        }

        binding.cardCaptureSummary.strokeColor = ContextCompat.getColor(ctx, R.color.accent_green)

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
            OdoLightRepository.LampMatchKind.UNMATCHED_DIAGNOSTIC -> "DIAGNOSTIC" to R.color.accent_coral
            null -> "SAVING..." to R.color.text_secondary
        }
        binding.tvCaptureMatchBadge.text = matchLabel
        binding.tvCaptureMatchBadge.setTextColor(ContextCompat.getColor(ctx, matchColorRes))

        binding.tvCaptureMetaLine.text = formatMetaLine(report)
        binding.tvCaptureDeviceError.visibility = View.GONE
        binding.btnCopyCaptureDiagnostic.visibility = View.GONE

        binding.tvCaptureResultBody.text = formatCaptureSummary(report)
        binding.btnOpenDetectedLamp.visibility = View.VISIBLE
        binding.btnOpenDetectedLamp.isEnabled = resolved?.lamp != null
    }

    fun formatMetaLine(report: CapturedInstallationReport): String = buildString {
        val errorReport = report.errorReport
        if (errorReport != null) {
            append("Boot Error")
            val deviceHex = CfsErrorReportFormatter.formatDeviceIdHex(errorReport.deviceId)
            append(if (deviceHex != null) " • ID $deviceHex" else " • No Device ID")
            CfsErrorReportFormatter.formatFirmwareLabel(errorReport.firmwareVersion)?.let {
                append(" • FW $it")
            }
            append(if (report.linkCrcValid) " • CRC OK" else " • CRC WARN")
            return@buildString
        }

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
        val errorReport = report.errorReport
        if (errorReport != null) {
            append(CfsErrorReportFormatter.formatDiagnosticBody(errorReport))
            return@buildString
        }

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
                is DecodedInstallationMetrics.CfsErrorReportMetrics -> {
                    append(CfsErrorReportFormatter.formatDiagnosticBody(decoded.report))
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
