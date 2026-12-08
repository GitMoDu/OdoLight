package com.dogecoding.homelight.ui

import android.view.View
import androidx.core.content.ContextCompat
import com.dogecoding.homelight.R
import com.dogecoding.homelight.data.HomeLightRepository
import com.dogecoding.homelight.databinding.FragmentOpticalReceiverBinding
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import com.dogecoding.homelight.protocol.DecodedInstallationMetrics
import com.dogecoding.homelight.protocol.InstallationOdometryCodec
import com.dogecoding.homelight.protocol.OpticalRecordFormats
import com.dogecoding.homelight.protocol.formatDurationSeconds

/**
 * Formats decoded [CapturedOdometryDump] summaries and renders the bottom capture summary card
 * in [OpticalReceiverFragment].
 */
internal object OpticalCaptureFormatter {

    fun renderCaptureCard(
        binding: FragmentOpticalReceiverBinding,
        dump: CapturedOdometryDump,
        resolved: HomeLightRepository.ResolvedOpticalCapture?,
        isCloudConnected: Boolean,
    ) {
        val ctx = binding.root.context
        val meta = dump.metadata

        binding.cardCaptureSummary.visibility = View.VISIBLE

        val displayLampName = resolved?.lamp?.name
            ?: meta?.installationName?.takeIf { it.isNotBlank() }
            ?: meta?.let { "Lamp ${it.installationIdHex}" }
            ?: "Scanned Lamp"
        binding.tvCaptureLampName.text = displayLampName

        val (matchLabel, matchColorRes) = when (resolved?.matchKind) {
            HomeLightRepository.LampMatchKind.MATCHED_EXISTING -> {
                if (isCloudConnected) {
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

    fun formatMetaLine(dump: CapturedOdometryDump): String = buildString {
        val meta = dump.metadata
        if (meta != null) {
            append("ID ${meta.installationIdHex} • Format ${OpticalRecordFormats.formatHex(meta.recordFormat)}")
        } else {
            append("Raw optical packet")
        }
        append(if (dump.linkCrcValid) " • CRC OK" else " • CRC WARN")
    }

    fun formatCaptureSummary(dump: CapturedOdometryDump): String = buildString {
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
}
