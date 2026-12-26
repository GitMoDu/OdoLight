package com.dogecoding.odolight.ui

import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import com.dogecoding.odolight.R
import com.dogecoding.odolight.data.LampIconStorage
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.databinding.ViewLampHeroContentBinding
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.LampLayoutEnum
import kotlinx.coroutines.CoroutineScope

/**
 * Binds the shared lamp hero banner layout ([ViewLampHeroContentBinding]) used by both
 * home screen lamp cards and the lamp detail screen header.
 */
object LampHeroBannerBinder {

    fun bind(
        binding: ViewLampHeroContentBinding,
        lamp: LampEntity,
        decodedLatestMetrics: DecodedInstallationMetrics?,
        iconStorage: LampIconStorage,
        scope: CoroutineScope,
        isDetailHeader: Boolean = false,
        rotationStaggerMs: Long = 0L,
        onEditPhotoClick: (() -> Unit)? = null,
    ) {
        val context = binding.root.context
        val heroMeta = LampMetaFeaturesFormatter.resolve(
            lamp = lamp,
            decodedLatestMetrics = decodedLatestMetrics,
        )

        // 1. Full-bleed background photo (kept clear in the center)
        LampIconLoader.bindFullBleedPhoto(
            imageView = binding.ivLampPhoto,
            iconRef = lamp.iconRef,
            accentColorHex = lamp.accentColorHex,
            iconStorage = iconStorage,
            scope = scope,
        )

        // 2. Top-left: colored locale icon
        val placeResId = DynamicLampIconBuilder.getPlaceDrawableResId(context, heroMeta.placeContext)
        val placeBitmap = if (placeResId != 0) {
            DynamicLampIconBuilder.loadCenteredBadgeBitmap(context, placeResId, forceWhite = false)
        } else {
            null
        }
        if (placeBitmap != null) {
            binding.frameLocaleBadge.visibility = View.VISIBLE
            binding.ivLocaleIcon.clearColorFilter()
            binding.ivLocaleIcon.setImageBitmap(placeBitmap)
            binding.ivLocaleIcon.contentDescription = heroMeta.placeContext.displayName
        } else {
            binding.frameLocaleBadge.visibility = View.GONE
        }

        // 3. Directly below locale icon: white fixture icon
        val fixtureResId = DynamicLampIconBuilder.getFixtureDrawableResId(context, heroMeta.fixture)
        val fixtureBitmap = if (fixtureResId != 0) {
            DynamicLampIconBuilder.loadCenteredBadgeBitmap(context, fixtureResId, forceWhite = true)
        } else {
            null
        }
        binding.frameFixtureBadge.visibility = View.VISIBLE
        if (fixtureBitmap != null) {
            binding.ivFixtureIcon.clearColorFilter()
            binding.ivFixtureIcon.setImageBitmap(fixtureBitmap)
            binding.ivFixtureIcon.contentDescription = heroMeta.fixture.displayName
        } else {
            binding.ivFixtureIcon.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_lamp))
            binding.ivFixtureIcon.setColorFilter(android.graphics.Color.WHITE)
            binding.ivFixtureIcon.contentDescription = lamp.resolvedLampType().displayName
        }

        // 4. Top-right: strip layout pill
        if (heroMeta.layout != LampLayoutEnum.UNKNOWN) {
            val layoutIconRes = DynamicLampIconBuilder.getStripLayoutDrawableResId(heroMeta.layout)
            binding.layoutStripPill.visibility = View.VISIBLE
            binding.tvLayoutLabel.text = heroMeta.layout.displayName
            if (layoutIconRes != 0) {
                binding.ivLayoutIcon.visibility = View.VISIBLE
                binding.ivLayoutIcon.setImageResource(layoutIconRes)
            } else {
                binding.ivLayoutIcon.visibility = View.GONE
            }
        } else {
            binding.layoutStripPill.visibility = View.GONE
        }

        // 5. Bottom-anchored lamp name & optional detail camera / demo badges
        binding.tvHeroName.text = lamp.name
        binding.tvHeroName.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (isDetailHeader) 22f else 20f,
        )

        binding.tvHeroDemoBadge.visibility =
            if (lamp.isShippedDemo && !isDetailHeader) View.VISIBLE else View.GONE

        if (isDetailHeader && onEditPhotoClick != null) {
            binding.btnHeroEditPhoto.visibility = View.VISIBLE
            binding.btnHeroEditPhoto.setOnClickListener { onEditPhotoClick() }
        } else {
            binding.btnHeroEditPhoto.visibility = View.GONE
            binding.btnHeroEditPhoto.setOnClickListener(null)
        }

        // 6. Rotating declared meta-features subtitle directly beneath the lamp name
        binding.viewMetaFeatures.setSubtitleTextSizeSp(if (isDetailHeader) 13.5f else 13f)
        binding.viewMetaFeatures.setMetaFeaturePages(
            newPages = heroMeta.rotatingPages,
            initialDelayOffsetMs = rotationStaggerMs,
        )
    }
}
