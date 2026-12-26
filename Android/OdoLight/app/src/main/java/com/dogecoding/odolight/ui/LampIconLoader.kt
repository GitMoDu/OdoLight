package com.dogecoding.odolight.ui

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt
import com.dogecoding.odolight.R
import com.dogecoding.odolight.data.LampIconStorage
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.PlaceContextEnum
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Lightweight, memory-cached loader for lamp icons and full-bleed lamp card/header photos.
 */
object LampIconLoader {
    private val bitmapCache = object : LruCache<String, Bitmap>(16) {}

    fun bind(
        imageView: ImageView,
        iconRef: String?,
        accentColorHex: Long,
        iconStorage: LampIconStorage,
        scope: CoroutineScope,
        fixture: LampFixtureEnum = LampFixtureEnum.UNKNOWN,
        placeContext: PlaceContextEnum = PlaceContextEnum.UNSPECIFIED,
        layout: LampLayoutEnum = LampLayoutEnum.SINGLE,
    ) {
        cancelPendingLoad(imageView)

        when {
            iconRef != null && iconRef.startsWith(LampEntity.FILE_PREFIX) -> {
                val fileName = iconRef.removePrefix(LampEntity.FILE_PREFIX)
                val cached = bitmapCache.get(fileName)
                if (cached != null) {
                    imageView.clearColorFilter()
                    imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                    imageView.setPadding(0, 0, 0, 0)
                    imageView.setImageBitmap(cached)
                    return
                }

                bindDefaultLampVector(imageView, accentColorHex)
                val job = scope.launch {
                    val decoded = iconStorage.loadBitmap(fileName)
                    if (decoded != null) {
                        bitmapCache.put(fileName, decoded)
                        imageView.clearColorFilter()
                        imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                        imageView.setPadding(0, 0, 0, 0)
                        imageView.setImageBitmap(decoded)
                    }
                }
                imageView.setTag(R.id.tag_lamp_icon_load_job, job)
            }

            fixture != LampFixtureEnum.UNKNOWN || placeContext != PlaceContextEnum.UNSPECIFIED -> {
                bindDynamicLampIcon(imageView, accentColorHex, fixture, placeContext, layout)
            }

            else -> {
                bindDefaultLampVector(imageView, accentColorHex)
            }
        }
    }

    /**
     * Binds a full-bleed background photo to a lamp card or detail screen header.
     * When no custom photo has been assigned yet, renders a subtle dark-ambient gradient
     * tinted softly with the lamp's accent color so the center stays clean and uncluttered.
     */
    fun bindFullBleedPhoto(
        imageView: ImageView,
        iconRef: String?,
        accentColorHex: Long,
        iconStorage: LampIconStorage,
        scope: CoroutineScope,
    ) {
        cancelPendingLoad(imageView)
        imageView.clearColorFilter()
        imageView.setPadding(0, 0, 0, 0)
        imageView.scaleType = ImageView.ScaleType.CENTER_CROP

        if (iconRef != null && iconRef.startsWith(LampEntity.FILE_PREFIX)) {
            val fileName = iconRef.removePrefix(LampEntity.FILE_PREFIX)
            val cached = bitmapCache.get(fileName)
            if (cached != null) {
                imageView.setImageBitmap(cached)
                return
            }

            imageView.setImageDrawable(buildAmbientBackdropDrawable(accentColorHex))
            val job = scope.launch {
                val decoded = iconStorage.loadBitmap(fileName)
                if (decoded != null) {
                    bitmapCache.put(fileName, decoded)
                    imageView.setImageBitmap(decoded)
                }
            }
            imageView.setTag(R.id.tag_lamp_icon_load_job, job)
        } else {
            imageView.setImageDrawable(buildAmbientBackdropDrawable(accentColorHex))
        }
    }

    fun invalidateCache(fileName: String?) {
        if (!fileName.isNullOrBlank()) {
            bitmapCache.remove(fileName)
        }
    }

    private fun cancelPendingLoad(imageView: ImageView) {
        (imageView.getTag(R.id.tag_lamp_icon_load_job) as? Job)?.cancel()
        imageView.setTag(R.id.tag_lamp_icon_load_job, null)
    }

    private fun buildAmbientBackdropDrawable(accentColorHex: Long): GradientDrawable {
        val accent = accentColorHex.toInt()
        val baseDark = "#11151C".toColorInt()
        val warmGlow = ColorUtils.blendARGB(baseDark, accent, 0.24f)
        val midTone = ColorUtils.blendARGB(baseDark, accent, 0.10f)
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(warmGlow, midTone, baseDark),
        )
    }

    private fun bindDefaultLampVector(imageView: ImageView, accentColorHex: Long) {
        val pad = (12 * imageView.resources.displayMetrics.density).toInt()
        imageView.setPadding(pad, pad, pad, pad)
        imageView.scaleType = ImageView.ScaleType.FIT_CENTER
        imageView.setImageDrawable(ContextCompat.getDrawable(imageView.context, R.drawable.ic_lamp))
        imageView.setColorFilter(accentColorHex.toInt())
    }

    private fun bindDynamicLampIcon(
        imageView: ImageView,
        accentColorHex: Long,
        fixture: LampFixtureEnum,
        placeContext: PlaceContextEnum,
        layout: LampLayoutEnum,
    ) {
        imageView.clearColorFilter()
        imageView.scaleType = ImageView.ScaleType.FIT_CENTER
        imageView.setPadding(0, 0, 0, 0)
        val drawable = DynamicLampIconBuilder.buildDrawable(
            context = imageView.context,
            accentColor = accentColorHex.toInt(),
            fixture = fixture,
            placeContext = placeContext,
            layout = layout,
        )
        imageView.setImageDrawable(drawable)
    }
}
