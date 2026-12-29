package com.dogecoding.odolight.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.util.LruCache
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.dogecoding.odolight.R
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.PlaceContextEnum
import java.util.Locale

/**
 * Generates dynamic multi-layer composite icons for OdoLight lamps and provides tightly cropped,
 * optically centered standalone badge icons for locale, fixture, and strip layout indicators.
 */
object DynamicLampIconBuilder {

    private const val RASTER_SIZE_PX = 160
    private val croppedBadgeCache = object : LruCache<String, Bitmap>(64) {}

    fun buildDrawable(
        context: Context,
        @ColorInt accentColor: Int,
        fixture: LampFixtureEnum,
        placeContext: PlaceContextEnum,
        layout: LampLayoutEnum,
    ): Drawable {
        val layers = mutableListOf<Drawable>()

        // 1. Place Context Background Layer
        val placeResId = getPlaceDrawableResId(context, placeContext)
        if (placeResId != 0) {
            ContextCompat.getDrawable(context, placeResId)?.mutate()?.let { layers.add(it) }
        }

        // 2. Fixture Silhouette Layer (Tinted with Lamp Accent Color)
        val fixtureResId = getFixtureDrawableResId(context, fixture)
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

    @DrawableRes
    fun getPlaceDrawableResId(context: Context, placeContext: PlaceContextEnum): Int {
        if (placeContext == PlaceContextEnum.UNKNOWN) return 0
        return getLayerDrawableResId(context, "place", placeContext.name)
    }

    @DrawableRes
    fun getFixtureDrawableResId(context: Context, fixture: LampFixtureEnum): Int {
        if (fixture == LampFixtureEnum.UNKNOWN) return 0
        return getLayerDrawableResId(context, "fixture", fixture.name)
    }

    @DrawableRes
    fun getStripLayoutDrawableResId(layout: LampLayoutEnum): Int = when (layout) {
        LampLayoutEnum.SINGLE -> R.drawable.ic_strip_layout_single
        LampLayoutEnum.PARALLEL -> R.drawable.ic_strip_layout_parallel
        LampLayoutEnum.OPPOSITE -> R.drawable.ic_strip_layout_opposite
        LampLayoutEnum.L_SHAPE -> R.drawable.ic_strip_layout_l_shape
        LampLayoutEnum.U_SHAPE -> R.drawable.ic_strip_layout_u_shape
        LampLayoutEnum.ROW -> R.drawable.ic_strip_layout_row
        LampLayoutEnum.CLUSTER -> R.drawable.ic_strip_layout_cluster
        LampLayoutEnum.PERIMETER -> R.drawable.ic_strip_layout_perimeter
        LampLayoutEnum.RING -> R.drawable.ic_strip_layout_ring
        LampLayoutEnum.TIERED -> R.drawable.ic_strip_layout_tiered
        LampLayoutEnum.GRID -> R.drawable.ic_strip_layout_grid
        LampLayoutEnum.UNKNOWN -> 0
    }

    /**
     * Renders a layer vector drawable (whose artwork may be offset inside its 192x192 canvas for
     * composite layering), trims transparent margins to its tight visual bounds, and caches the
     * cropped bitmap so standalone badges are optically centered and uniformly scaled.
     */
    fun loadCenteredBadgeBitmap(
        context: Context,
        @DrawableRes resId: Int,
        forceWhite: Boolean = false,
    ): Bitmap? {
        if (resId == 0) return null
        val cacheKey = "$resId:$forceWhite"
        croppedBadgeCache.get(cacheKey)?.let { return it }

        val drawable = ContextCompat.getDrawable(context, resId)?.mutate() ?: return null
        if (forceWhite) {
            drawable.setTint(Color.WHITE)
        }

        val full = createBitmap(RASTER_SIZE_PX, RASTER_SIZE_PX)
        val canvas = Canvas(full)
        drawable.setBounds(0, 0, RASTER_SIZE_PX, RASTER_SIZE_PX)
        drawable.draw(canvas)

        val pixels = IntArray(RASTER_SIZE_PX * RASTER_SIZE_PX)
        full.getPixels(pixels, 0, RASTER_SIZE_PX, 0, 0, RASTER_SIZE_PX, RASTER_SIZE_PX)

        var minX = RASTER_SIZE_PX
        var minY = RASTER_SIZE_PX
        var maxX = -1
        var maxY = -1

        for (y in 0 until RASTER_SIZE_PX) {
            val rowOffset = y * RASTER_SIZE_PX
            for (x in 0 until RASTER_SIZE_PX) {
                val alpha = (pixels[rowOffset + x] ushr 24) and 0xFF
                if (alpha > 8) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        if (maxX < minX || maxY < minY) {
            full.recycle()
            return null
        }

        // Preserve a tiny 2px anti-aliasing margin inside bounds
        val pad = 2
        val left = (minX - pad).coerceAtLeast(0)
        val top = (minY - pad).coerceAtLeast(0)
        val right = (maxX + pad).coerceAtMost(RASTER_SIZE_PX - 1)
        val bottom = (maxY + pad).coerceAtMost(RASTER_SIZE_PX - 1)
        val cropW = (right - left + 1).coerceAtLeast(1)
        val cropH = (bottom - top + 1).coerceAtLeast(1)

        val cropped = Bitmap.createBitmap(full, left, top, cropW, cropH)
        if (cropped !== full) {
            full.recycle()
        }

        croppedBadgeCache.put(cacheKey, cropped)
        return cropped
    }

    private fun getLayerDrawableResId(context: Context, category: String, enumName: String): Int {
        val resourceName = "ic_layer_${category}_${enumName.lowercase(Locale.US)}"
        return context.resources.getIdentifier(resourceName, "drawable", context.packageName)
    }
}
