package com.dogecoding.odolight.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import com.dogecoding.odolight.R
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.PlaceContextEnum
import java.util.Locale

/**
 * Generates dynamic multi-layer composite icons for OdoLight lamps based on self-describing
 * metadata layers ([LampFixtureEnum], [PlaceContextEnum], [LampLayoutEnum], and accent color).
 *
 * Composites SVG VectorDrawable resources (`ic_layer_place_<name>`, `ic_layer_fixture_<name>`,
 * `ic_layer_layout_<name>`) in `res/drawable/` via [LayerDrawable].
 */
object DynamicLampIconBuilder {

    fun buildDrawable(
        context: Context,
        @ColorInt accentColor: Int,
        fixture: LampFixtureEnum,
        placeContext: PlaceContextEnum,
        layout: LampLayoutEnum,
    ): Drawable {
        val layers = mutableListOf<Drawable>()

        // 1. Place Context Background Layer
        val placeResId = getLayerDrawableResId(context, "place", placeContext.name)
        if (placeResId != 0) {
            ContextCompat.getDrawable(context, placeResId)?.mutate()?.let { layers.add(it) }
        }

        // 2. Fixture Silhouette Layer (Tinted with Lamp Accent Color)
        val fixtureResId = getLayerDrawableResId(context, "fixture", fixture.name)
        if (fixtureResId != 0) {
            ContextCompat.getDrawable(context, fixtureResId)?.mutate()?.let {
                it.setTint(accentColor)
                layers.add(it)
            }
        }

        // 3. Layout Pattern Overlay Layer
        val layoutResId = getLayerDrawableResId(context, "layout", layout.name)
        if (layoutResId != 0) {
            ContextCompat.getDrawable(context, layoutResId)?.mutate()?.let { layers.add(it) }
        }

        return if (layers.isNotEmpty()) {
            LayerDrawable(layers.toTypedArray())
        } else {
            ContextCompat.getDrawable(context, R.drawable.ic_lamp)!!
        }
    }

    private fun getLayerDrawableResId(context: Context, category: String, enumName: String): Int {
        val resourceName = "ic_layer_${category}_${enumName.lowercase(Locale.US)}"
        return context.resources.getIdentifier(resourceName, "drawable", context.packageName)
    }
}
