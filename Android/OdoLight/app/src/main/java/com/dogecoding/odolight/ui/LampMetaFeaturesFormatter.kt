package com.dogecoding.odolight.ui

import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.protocol.AutoSensorEnum
import com.dogecoding.odolight.protocol.ColorCapabilityEnum
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationReportMetadata
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.OdoLightCfsReportDecoder
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.odolight.protocol.PowerLifecycleEnum

/**
 * Resolved visual and declared metadata model used to render lamp cards and the detail header.
 */
data class LampHeroMetadata(
    val placeContext: PlaceContextEnum,
    val fixture: LampFixtureEnum,
    val layout: LampLayoutEnum,
    val declaredFeatures: List<String>,
    val rotatingPages: List<String>,
)

/**
 * Resolves a lamp's effective locale, fixture, strip layout, and declared meta-features
 * (combining persisted [LampEntity] fields with decoded CFS report metadata when available)
 * and formats the features into clean, single-line rotating subtitle pages.
 */
object LampMetaFeaturesFormatter {

    private const val SEPARATOR = " • "
    private const val DEFAULT_MAX_CHARS_PER_PAGE = 42
    private const val DEFAULT_MAX_ITEMS_PER_PAGE = 3

    fun resolve(
        lamp: LampEntity,
        decodedLatestMetrics: DecodedInstallationMetrics?,
        maxCharsPerPage: Int = DEFAULT_MAX_CHARS_PER_PAGE,
        maxItemsPerPage: Int = DEFAULT_MAX_ITEMS_PER_PAGE,
    ): LampHeroMetadata {
        val cfsMeta: InstallationReportMetadata? = when (decodedLatestMetrics) {
            is DecodedInstallationMetrics.CfsDocumentMetrics ->
                OdoLightCfsReportDecoder.extractMetadata(decodedLatestMetrics.document)
            else -> null
        }

        val effectivePlace = lamp.resolvedPlaceContext()
            .takeIf { it != PlaceContextEnum.UNSPECIFIED }
            ?: cfsMeta?.placeContext
            ?: PlaceContextEnum.UNSPECIFIED

        val effectiveFixture = lamp.resolvedFixture()
            .takeIf { it != LampFixtureEnum.UNKNOWN }
            ?: cfsMeta?.fixture
            ?: LampFixtureEnum.UNKNOWN

        val storedLayout = lamp.resolvedLayout()
        val effectiveLayout = when {
            storedLayout != LampLayoutEnum.UNKNOWN &&
                (storedLayout != LampLayoutEnum.SINGLE || cfsMeta == null || cfsMeta.layout == LampLayoutEnum.UNKNOWN) ->
                storedLayout
            cfsMeta != null && cfsMeta.layout != LampLayoutEnum.UNKNOWN ->
                cfsMeta.layout
            else -> storedLayout
        }

        val features = collectDeclaredFeatures(
            lamp = lamp,
            cfsMeta = cfsMeta,
            effectiveFixture = effectiveFixture,
            effectivePlace = effectivePlace,
        )

        val pages = groupIntoRotatingPages(
            features = features,
            maxCharsPerPage = maxCharsPerPage,
            maxItemsPerPage = maxItemsPerPage,
        )

        return LampHeroMetadata(
            placeContext = effectivePlace,
            fixture = effectiveFixture,
            layout = effectiveLayout,
            declaredFeatures = features,
            rotatingPages = pages,
        )
    }

    internal fun collectDeclaredFeatures(
        lamp: LampEntity,
        cfsMeta: InstallationReportMetadata?,
        effectiveFixture: LampFixtureEnum,
        effectivePlace: PlaceContextEnum,
    ): List<String> {
        val features = ArrayList<String>(7)
        val seenLower = HashSet<String>(8)

        fun addUnique(raw: String?) {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isNotEmpty() && seenLower.add(trimmed.lowercase())) {
                features.add(trimmed)
            }
        }

        // Primary declared hardware meta-features from CFS installation metadata
        if (cfsMeta != null) {
            if (cfsMeta.colorCapability != ColorCapabilityEnum.UNKNOWN) {
                addUnique(cfsMeta.colorCapability.displayName)
            }
            if (cfsMeta.autoSensor != AutoSensorEnum.NONE) {
                addUnique(cfsMeta.autoSensor.displayName)
            }
            if (cfsMeta.powerLifecycle != PowerLifecycleEnum.UNKNOWN) {
                addUnique(cfsMeta.powerLifecycle.displayName)
            }
            addUnique(cfsMeta.controlMode.displayName)
        }

        // Declared physical fixture & locale descriptors
        if (effectiveFixture != LampFixtureEnum.UNKNOWN) {
            addUnique(effectiveFixture.displayName)
        }
        if (effectivePlace != PlaceContextEnum.UNSPECIFIED) {
            addUnique(effectivePlace.displayName)
        }

        // User-assigned location label if distinct from locale
        addUnique(lamp.location)

        // Fallback when a lamp has no declared hardware metadata yet
        if (features.isEmpty()) {
            addUnique(lamp.hardwareSummary)
            if (features.isEmpty()) {
                addUnique(lamp.resolvedLampType().displayName)
            }
        }

        return features
    }

    /**
     * Groups declared meta-features into concise single-line pages joined with `" • "`.
     * Keeps the first page rich (up to [maxItemsPerPage] items fitting within [maxCharsPerPage])
     * and rotates cleanly through remaining declared features.
     */
    internal fun groupIntoRotatingPages(
        features: List<String>,
        maxCharsPerPage: Int = DEFAULT_MAX_CHARS_PER_PAGE,
        maxItemsPerPage: Int = DEFAULT_MAX_ITEMS_PER_PAGE,
    ): List<String> {
        if (features.isEmpty()) return emptyList()

        val pages = mutableListOf<String>()
        val current = StringBuilder()
        var currentCount = 0

        for (feature in features) {
            if (currentCount == 0) {
                current.append(feature)
                currentCount = 1
            } else {
                val candidateLength = current.length + SEPARATOR.length + feature.length
                if (currentCount < maxItemsPerPage && candidateLength <= maxCharsPerPage) {
                    current.append(SEPARATOR).append(feature)
                    currentCount++
                } else {
                    pages.add(current.toString())
                    current.clear()
                    current.append(feature)
                    currentCount = 1
                }
            }
        }

        if (current.isNotEmpty()) {
            pages.add(current.toString())
        }

        return pages
    }
}
