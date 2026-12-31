package com.dogecoding.odolight.protocol

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.documents.CfsErrorReport
import com.dogecoding.android_embedded.inertia.components.log.model.LogEntry
import java.util.Locale

/**
 * Pure-Kotlin formatting utilities for decoded Inertia CFS v1 [CfsErrorReport] payloads.
 */
object CfsErrorReportFormatter {

    fun formatDeviceIdHex(deviceId: UInt?): String? =
        deviceId?.let { String.format(Locale.US, "0x%08X", it.toLong() and 0xFFFF_FFFFL) }

    fun formatFirmwareLabel(firmwareVersion: CfsErrorReport.FirmwareVersion?): String? =
        firmwareVersion?.takeIf { !it.isEmpty }?.let { "v$it" }

    /**
     * Primary one-line title for the error report (e.g. `"Storage init failed"`,
     * `"Reset: Brown-out"`, or `"Boot Diagnostic (3 log entries)"`).
     */
    fun headline(report: CfsErrorReport): String {
        val boot = report.errorInfo?.bootLabel
        val reset = report.errorInfo?.resetLabel
        return when {
            boot != null -> boot
            reset != null -> "Reset: $reset"
            report.entries.isNotEmpty() -> {
                val n = report.entries.size
                "Boot Diagnostic ($n ${if (n == 1) "log entry" else "log entries"})"
            }
            else -> "Boot Error Report"
        }
    }

    /**
     * Concise single-line summary combining boot error, reset cause, and log entry count
     * (used in capture history rows and compact log storage).
     */
    fun formatOneLineSummary(report: CfsErrorReport): String {
        val parts = mutableListOf<String>()
        report.errorInfo?.bootLabel?.let { parts += it }
        report.errorInfo?.resetLabel?.let { parts += "Reset: $it" }
        if (report.entries.isNotEmpty()) {
            val n = report.entries.size
            parts += "$n ${if (n == 1) "log entry" else "log entries"}"
        }
        return if (parts.isEmpty()) "Boot Error Report" else parts.joinToString(" • ")
    }

    /**
     * Formats a single [LogEntry] with hex tag for readable firmware diagnostics.
     */
    fun formatLogEntry(entry: LogEntry): String = String.format(
        Locale.US,
        "[%s] [0x%08X:%d] Code(%d) Val(%d)",
        entry.type.name.uppercase(Locale.US),
        entry.tag.toLong() and 0xFFFF_FFFFL,
        entry.instance.toInt(),
        entry.code.toInt(),
        entry.value.toInt(),
    )

    /**
     * Formats all [LogEntry] items as newline-separated lines, or null if none are present.
     */
    fun formatLogEntriesBlock(report: CfsErrorReport): String? {
        if (report.entries.isEmpty()) return null
        return report.entries.joinToString("\n") { formatLogEntry(it) }
    }

    /**
     * Compact multi-line diagnostic text persisted into `OdometryCaptureEntity.errorLog`
     * so error captures remain human-readable in database and cloud JSON backups.
     */
    fun formatCompactLog(report: CfsErrorReport): String = buildString {
        append(formatOneLineSummary(report))
        val entriesBlock = formatLogEntriesBlock(report)
        if (!entriesBlock.isNullOrBlank()) {
            append('\n')
            append(entriesBlock)
        }
    }

    /**
     * Formats the scanner/detail body text showing boot error, reset cause, log entries, and
     * any extra CFS nodes attached to the error report.
     */
    fun formatDiagnosticBody(report: CfsErrorReport): String = buildString {
        val boot = report.errorInfo?.bootLabel
        val reset = report.errorInfo?.resetLabel
        if (boot != null) {
            append("Boot Error: ").append(boot)
            report.errorInfo?.bootCode?.let { append(" (#${it.toInt()})") }
        }
        if (reset != null) {
            if (isNotEmpty()) append('\n')
            append("Reset Cause: ").append(reset)
            report.errorInfo?.resetCode?.let { append(" (#${it.toInt()})") }
        }
        if (report.entries.isNotEmpty()) {
            if (isNotEmpty()) append("\n\n")
            val n = report.entries.size
            append("Log Entries ($n):\n")
            append(report.entries.joinToString("\n") { formatLogEntry(it) })
        } else if (isEmpty()) {
            append(report.document.formatPretty())
        }
    }

    /**
     * Formats a complete, clipboard-friendly diagnostic dump for sharing or debugging.
     */
    fun formatCopyableDiagnostic(
        report: CfsErrorReport,
        lampName: String? = null,
        capturedAtLabel: String? = null,
        linkCrcValid: Boolean = true,
    ): String = buildString {
        appendLine("=== Inertia Boot Error Report ===")
        if (!lampName.isNullOrBlank()) {
            appendLine("Lamp: $lampName")
        }
        val deviceHex = formatDeviceIdHex(report.deviceId)
        appendLine("Device ID: ${deviceHex ?: "Anonymous (none)"}")
        formatFirmwareLabel(report.firmwareVersion)?.let { appendLine("Firmware: $it") }
        if (!capturedAtLabel.isNullOrBlank()) {
            appendLine("Captured: $capturedAtLabel")
        }
        appendLine("Link CRC: ${if (linkCrcValid) "OK" else "WARN"}")
        report.errorInfo?.bootLabel?.let { label ->
            val code = report.errorInfo?.bootCode?.toInt()
            appendLine("Boot Error: $label${code?.let { " (#$it)" }.orEmpty()}")
        }
        report.errorInfo?.resetLabel?.let { label ->
            val code = report.errorInfo?.resetCode?.toInt()
            appendLine("Reset Cause: $label${code?.let { " (#$it)" }.orEmpty()}")
        }
        if (report.entries.isNotEmpty()) {
            appendLine("Log Entries (${report.entries.size}):")
            report.entries.forEach { entry ->
                appendLine("  ${formatLogEntry(entry)}")
            }
        }
        if (report.errorExtraChildren.isNotEmpty() || report.extraChildren.isNotEmpty()) {
            appendLine()
            appendLine("--- Raw CFS Document ---")
            appendLine(report.document.formatPretty())
        }
    }.trimEnd()
}
