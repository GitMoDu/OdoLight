package com.dogecoding.odolight.ui

import android.graphics.Bitmap
import android.util.LruCache
import android.widget.ImageView
import androidx.core.content.ContextCompat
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
 * Lightweight, memory-cached loader for lamp icons (user photos or self-describing dynamic layerable icons).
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
        (imageView.getTag(R.id.iv_lamp_icon) as? Job)?.cancel()
        imageView.setTag(R.id.iv_lamp_icon, null)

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
                imageView.setTag(R.id.iv_lamp_icon, job)
            }

            fixture != LampFixtureEnum.UNKNOWN || placeContext != PlaceContextEnum.UNSPECIFIED -> {
                bindDynamicLampIcon(imageView, accentColorHex, fixture, placeContext, layout)
            }

            else -> {
                bindDefaultLampVector(imageView, accentColorHex)
            }
        }
    }

    fun invalidateCache(fileName: String?) {
        if (!fileName.isNullOrBlank()) {
            bitmapCache.remove(fileName)
        }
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
