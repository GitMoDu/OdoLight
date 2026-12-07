package com.dogecoding.homelight.protocol

import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.OpticalOutputProtocol
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * HomeLight Layer 2 optical report payload format transmitted over generic Layer 1
 * [OpticalOutputProtocol] (v1).
 *
 * Payload byte layout (mirrors `HallLamp/OpticalBoot.h`):
 * ```
 * [Version=2 (1 B)] [MessageKind=1 (1 B)] [InstallationId (4 B LE)]
 * [RecordFormat (2 B LE)] [ErrorCode (2 B LE)] [NameLen (1 B)] [LogLen (1 B)] [RecordLen (2 B LE)]
 * [Name UTF-8] [Log UTF-8] [Record bytes]
 * ```
 */
object HomeLightOpticalReportProtocol {
    const val REPORT_VERSION: Int = 2
    const val ODOMETRY_MESSAGE: Int = 1
    const val BODY_HEADER_SIZE: Int = 14
    const val MAX_NAME_BYTES: Int = 64
    const val MAX_LOG_BYTES: Int = 128
}

data class OpticalPacketMetadata(
    val protocolVersion: Int,
    val messageKind: Int,
    val installationId: Long,
    val installationName: String,
    val recordFormat: Int,
    val errorCode: Int,
    val errorLog: String,
) {
    val installationIdHex: String
        get() = String.format(Locale.US, "0x%08X", installationId and 0xFFFFFFFFL)

    val hasError: Boolean
        get() = errorCode != 0 || errorLog.isNotEmpty()
}

object HomeLightOpticalReportParser {
    sealed interface ParseResult {
        data class Valid(
            val metadata: OpticalPacketMetadata,
            val recordBytes: ByteArray,
        ) : ParseResult

        data class Invalid(val reason: String) : ParseResult
    }

    fun parse(payloadBytes: ByteArray): ParseResult {
        if (payloadBytes.size < HomeLightOpticalReportProtocol.BODY_HEADER_SIZE) {
            return ParseResult.Invalid(
                "HomeLight report too short: ${payloadBytes.size} B (need >= ${HomeLightOpticalReportProtocol.BODY_HEADER_SIZE} B)",
            )
        }

        val buf = ByteBuffer.wrap(payloadBytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = buf.get().toInt() and 0xFF
        val messageKind = buf.get().toInt() and 0xFF
        val installationId = buf.int.toLong() and 0xFFFFFFFFL
        val recordFormat = buf.short.toInt() and 0xFFFF
        val errorCode = buf.short.toInt() and 0xFFFF
        val nameLen = buf.get().toInt() and 0xFF
        val logLen = buf.get().toInt() and 0xFF
        val recordLen = buf.short.toInt() and 0xFFFF

        if (version != HomeLightOpticalReportProtocol.REPORT_VERSION) {
            return ParseResult.Invalid(
                "Unsupported HomeLight report version $version (expected ${HomeLightOpticalReportProtocol.REPORT_VERSION})",
            )
        }
        if (messageKind != HomeLightOpticalReportProtocol.ODOMETRY_MESSAGE) {
            return ParseResult.Invalid("Unsupported HomeLight report kind $messageKind")
        }
        if (nameLen > HomeLightOpticalReportProtocol.MAX_NAME_BYTES) {
            return ParseResult.Invalid("Installation name length $nameLen exceeds max ${HomeLightOpticalReportProtocol.MAX_NAME_BYTES}")
        }
        if (logLen > HomeLightOpticalReportProtocol.MAX_LOG_BYTES) {
            return ParseResult.Invalid("Error log length $logLen exceeds max ${HomeLightOpticalReportProtocol.MAX_LOG_BYTES}")
        }

        val expectedSize = HomeLightOpticalReportProtocol.BODY_HEADER_SIZE + nameLen + logLen + recordLen
        if (payloadBytes.size != expectedSize) {
            return ParseResult.Invalid(
                "HomeLight report size mismatch: got ${payloadBytes.size} B, expected $expectedSize B",
            )
        }

        val nameStart = HomeLightOpticalReportProtocol.BODY_HEADER_SIZE
        val logStart = nameStart + nameLen
        val recordStart = logStart + logLen

        val installationName = decodeStrictUtf8(payloadBytes, nameStart, nameLen)
            ?: return ParseResult.Invalid("Installation name contains invalid UTF-8")
        val errorLog = decodeStrictUtf8(payloadBytes, logStart, logLen)
            ?: return ParseResult.Invalid("Error log contains invalid UTF-8")
        val recordBytes = payloadBytes.copyOfRange(recordStart, recordStart + recordLen)

        return ParseResult.Valid(
            metadata = OpticalPacketMetadata(
                protocolVersion = version,
                messageKind = messageKind,
                installationId = installationId,
                installationName = installationName,
                recordFormat = recordFormat,
                errorCode = errorCode,
                errorLog = errorLog,
            ),
            recordBytes = recordBytes,
        )
    }

    private fun decodeStrictUtf8(bytes: ByteArray, offset: Int, length: Int): String? {
        if (length == 0) return ""
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }
}

object HomeLightOpticalReportBuilder {
    fun buildPayload(
        installationId: Long,
        installationName: String = "",
        recordFormat: Int = 0,
        errorCode: Int = 0,
        errorLog: String = "",
        recordBytes: ByteArray = ByteArray(0),
    ): ByteArray {
        val nameBytes = installationName.toByteArray(Charsets.UTF_8)
        val logBytes = errorLog.toByteArray(Charsets.UTF_8)
        require(nameBytes.size <= HomeLightOpticalReportProtocol.MAX_NAME_BYTES) {
            "installationName exceeds ${HomeLightOpticalReportProtocol.MAX_NAME_BYTES} UTF-8 bytes"
        }
        require(logBytes.size <= HomeLightOpticalReportProtocol.MAX_LOG_BYTES) {
            "errorLog exceeds ${HomeLightOpticalReportProtocol.MAX_LOG_BYTES} UTF-8 bytes"
        }

        val totalSize = HomeLightOpticalReportProtocol.BODY_HEADER_SIZE +
            nameBytes.size + logBytes.size + recordBytes.size
        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(HomeLightOpticalReportProtocol.REPORT_VERSION.toByte())
        buf.put(HomeLightOpticalReportProtocol.ODOMETRY_MESSAGE.toByte())
        buf.putInt((installationId and 0xFFFFFFFFL).toInt())
        buf.putShort((recordFormat and 0xFFFF).toShort())
        buf.putShort((errorCode and 0xFFFF).toShort())
        buf.put(nameBytes.size.toByte())
        buf.put(logBytes.size.toByte())
        buf.putShort(recordBytes.size.toShort())
        buf.put(nameBytes)
        buf.put(logBytes)
        buf.put(recordBytes)
        return buf.array()
    }

    fun buildOpticalFrameBytes(
        installationId: Long,
        installationName: String = "",
        recordFormat: Int = 0,
        errorCode: Int = 0,
        errorLog: String = "",
        recordBytes: ByteArray = ByteArray(0),
    ): ByteArray = OpticalOutputProtocol.encodeFrameBytes(
        buildPayload(
            installationId = installationId,
            installationName = installationName,
            recordFormat = recordFormat,
            errorCode = errorCode,
            errorLog = errorLog,
            recordBytes = recordBytes,
        ),
    )
}
