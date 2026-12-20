package com.dogecoding.homelight.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import com.dogecoding.homelight.protocol.LampFixtureEnum
import com.dogecoding.homelight.protocol.LampLayoutEnum
import com.dogecoding.homelight.protocol.PlaceContextEnum
import java.util.Locale

/**
 * Generates dynamic multi-layer composite icons for HomeLight lamps based on self-describing
 * metadata layers ([LampFixtureEnum], [PlaceContextEnum], [LampLayoutEnum], and accent color).
 *
 * Checks for SVG VectorDrawable resources (`ic_layer_place_<name>`, `ic_layer_fixture_<name>`,
 * `ic_layer_layout_<name>`) in `res/drawable/` to stack via [LayerDrawable], giving full
 * artistic vector control, with seamless programmatic canvas drawing fallback.
 */
object DynamicLampIconBuilder {

    private const val BITMAP_SIZE_PX = 192

    fun buildDrawable(
        context: Context,
        @ColorInt accentColor: Int,
        fixture: LampFixtureEnum,
        placeContext: PlaceContextEnum,
        layout: LampLayoutEnum,
    ): Drawable {
        // 1. Try vector layer composition from SVG drawable resources
        val layers = mutableListOf<Drawable>()

        val placeResId = getLayerDrawableResId(context, "place", placeContext.name)
        if (placeResId != 0) {
            ContextCompat.getDrawable(context, placeResId)?.mutate()?.let { layers.add(it) }
        }

        val fixtureResId = getLayerDrawableResId(context, "fixture", fixture.name)
        if (fixtureResId != 0) {
            ContextCompat.getDrawable(context, fixtureResId)?.mutate()?.let {
                it.setTint(accentColor)
                layers.add(it)
            }
        }

        val layoutResId = getLayerDrawableResId(context, "layout", layout.name)
        if (layoutResId != 0) {
            ContextCompat.getDrawable(context, layoutResId)?.mutate()?.let { layers.add(it) }
        }

        if (layers.isNotEmpty()) {
            return LayerDrawable(layers.toTypedArray())
        }

        // 2. Fallback: Programmatic multi-layer canvas rendering
        val bitmap = Bitmap.createBitmap(BITMAP_SIZE_PX, BITMAP_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        drawPlaceContextLayer(canvas, fillPaint, strokePaint, placeContext, accentColor)
        drawFixtureLayer(canvas, fillPaint, strokePaint, fixture, accentColor)
        drawLayoutOverlay(canvas, strokePaint, layout, accentColor)

        return BitmapDrawable(context.resources, bitmap)
    }

    private fun getLayerDrawableResId(context: Context, category: String, enumName: String): Int {
        val resourceName = "ic_layer_${category}_${enumName.lowercase(Locale.US)}"
        return context.resources.getIdentifier(resourceName, "drawable", context.packageName)
    }

    private fun drawPlaceContextLayer(
        canvas: Canvas,
        fillPaint: Paint,
        strokePaint: Paint,
        placeContext: PlaceContextEnum,
        @ColorInt accentColor: Int,
    ) {
        val size = BITMAP_SIZE_PX.toFloat()
        val bgPadding = size * 0.05f
        val rect = RectF(bgPadding, bgPadding, size - bgPadding, size - bgPadding)
        val cornerRadius = size * 0.30f

        val baseBgColor = getPlaceContextColor(placeContext, accentColor)
        val colorWithAlpha = Color.argb(0x50, Color.red(baseBgColor), Color.green(baseBgColor), Color.blue(baseBgColor))

        fillPaint.color = colorWithAlpha
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fillPaint)

        strokePaint.color = Color.argb(0x88, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        strokePaint.strokeWidth = size * 0.035f
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, strokePaint)
    }

    private fun drawFixtureLayer(
        canvas: Canvas,
        fillPaint: Paint,
        strokePaint: Paint,
        fixture: LampFixtureEnum,
        @ColorInt accentColor: Int,
    ) {
        val cx = BITMAP_SIZE_PX / 2f
        val cy = BITMAP_SIZE_PX / 2f
        val r = BITMAP_SIZE_PX * 0.32f

        strokePaint.color = accentColor
        strokePaint.strokeWidth = BITMAP_SIZE_PX * 0.055f
        fillPaint.color = Color.argb(0xDD, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))

        when (fixture) {
            LampFixtureEnum.PENDANT, LampFixtureEnum.CHANDELIER -> {
                // Cord & Shade
                canvas.drawLine(cx, cy - r * 1.1f, cx, cy - r * 0.2f, strokePaint)
                val path = Path().apply {
                    moveTo(cx - r * 0.65f, cy + r * 0.45f)
                    lineTo(cx + r * 0.65f, cy + r * 0.45f)
                    lineTo(cx + r * 0.35f, cy - r * 0.2f)
                    lineTo(cx - r * 0.35f, cy - r * 0.2f)
                    close()
                }
                canvas.drawPath(path, fillPaint)
            }

            LampFixtureEnum.FLUSH_MOUNT, LampFixtureEnum.RECESSED_DOWNLIGHT, LampFixtureEnum.TROFFER_OR_PANEL -> {
                // Ceiling housing & light cone
                canvas.drawRoundRect(
                    RectF(cx - r * 0.8f, cy - r * 0.7f, cx + r * 0.8f, cy - r * 0.4f),
                    r * 0.15f,
                    r * 0.15f,
                    fillPaint,
                )
                val beam = Path().apply {
                    moveTo(cx - r * 0.5f, cy - r * 0.4f)
                    lineTo(cx + r * 0.5f, cy - r * 0.4f)
                    lineTo(cx + r * 0.85f, cy + r * 0.6f)
                    lineTo(cx - r * 0.85f, cy + r * 0.6f)
                    close()
                }
                fillPaint.color = Color.argb(0x55, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                canvas.drawPath(beam, fillPaint)
            }

            LampFixtureEnum.WALL_SCONCE, LampFixtureEnum.UP_DOWN_WALL_WASHER -> {
                // Wall fixture with up/down wash
                canvas.drawRoundRect(
                    RectF(cx - r * 0.35f, cy - r * 0.5f, cx + r * 0.35f, cy + r * 0.5f),
                    r * 0.15f,
                    r * 0.15f,
                    fillPaint,
                )
            }

            LampFixtureEnum.DESK_TASK_LAMP, LampFixtureEnum.TABLE_OR_BEDSIDE_LAMP, LampFixtureEnum.TORCHIERE_FLOOR_LAMP -> {
                // Standing lamp
                canvas.drawRoundRect(
                    RectF(cx - r * 0.5f, cy + r * 0.6f, cx + r * 0.5f, cy + r * 0.8f),
                    r * 0.1f,
                    r * 0.1f,
                    fillPaint,
                )
                canvas.drawLine(cx, cy + r * 0.6f, cx, cy - r * 0.3f, strokePaint)
                canvas.drawCircle(cx, cy - r * 0.4f, r * 0.35f, fillPaint)
            }

            else -> {
                // Default Strip / Tube / Custom Fixture
                val path = Path().apply {
                    moveTo(cx - r * 0.7f, cy + r * 0.2f)
                    lineTo(cx - r * 0.2f, cy - r * 0.5f)
                    lineTo(cx + r * 0.7f, cy + r * 0.2f)
                }
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx - r * 0.7f, cy + r * 0.2f, r * 0.18f, fillPaint)
                canvas.drawCircle(cx - r * 0.2f, cy - r * 0.5f, r * 0.20f, fillPaint)
                canvas.drawCircle(cx + r * 0.7f, cy + r * 0.2f, r * 0.18f, fillPaint)
            }
        }
    }

    private fun drawLayoutOverlay(
        canvas: Canvas,
        strokePaint: Paint,
        layout: LampLayoutEnum,
        @ColorInt accentColor: Int,
    ) {
        val cx = BITMAP_SIZE_PX / 2f
        val cy = BITMAP_SIZE_PX / 2f
        val r = BITMAP_SIZE_PX * 0.32f

        strokePaint.color = Color.argb(0xAA, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        strokePaint.strokeWidth = BITMAP_SIZE_PX * 0.04f

        when (layout) {
            LampLayoutEnum.DUAL_PARALLEL -> {
                canvas.drawLine(cx - r * 0.8f, cy - r * 0.3f, cx + r * 0.8f, cy - r * 0.3f, strokePaint)
                canvas.drawLine(cx - r * 0.8f, cy + r * 0.3f, cx + r * 0.8f, cy + r * 0.3f, strokePaint)
            }

            LampLayoutEnum.DUAL_CORNER_L -> {
                val path = Path().apply {
                    moveTo(cx - r * 0.6f, cy - r * 0.6f)
                    lineTo(cx - r * 0.6f, cy + r * 0.6f)
                    lineTo(cx + r * 0.6f, cy + r * 0.6f)
                }
                canvas.drawPath(path, strokePaint)
            }

            LampLayoutEnum.PERIMETER_OR_FULL_RADIUS -> {
                canvas.drawCircle(cx, cy, r * 0.85f, strokePaint)
            }

            LampLayoutEnum.ARRAY, LampLayoutEnum.QUAD_OR_GRID -> {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = strokePaint.color
                    style = Paint.Style.FILL
                }
                val step = r * 0.5f
                for (dx in listOf(-step, step)) {
                    for (dy in listOf(-step, step)) {
                        canvas.drawCircle(cx + dx, cy + dy, BITMAP_SIZE_PX * 0.035f, dotPaint)
                    }
                }
            }

            else -> {
                // SINGLE / LINEAR_RUN: single accent indicator bar at bottom
                canvas.drawLine(cx - r * 0.6f, cy + r * 0.85f, cx + r * 0.6f, cy + r * 0.85f, strokePaint)
            }
        }
    }

    private fun getPlaceContextColor(
        placeContext: PlaceContextEnum,
        @ColorInt fallbackColor: Int,
    ): Int = when (placeContext) {
        PlaceContextEnum.BEDROOM, PlaceContextEnum.NURSERY_OR_KIDS_ROOM -> Color.parseColor("#7C4DFF") // Violet
        PlaceContextEnum.LIVING_ROOM, PlaceContextEnum.LOUNGE_OR_MEDIA_ROOM -> Color.parseColor("#FF9100") // Amber
        PlaceContextEnum.KITCHEN, PlaceContextEnum.DINING_ROOM -> Color.parseColor("#00B0FF") // Cyan
        PlaceContextEnum.BATHROOM -> Color.parseColor("#00E5FF") // Light Cyan
        PlaceContextEnum.YARD_OR_GARDEN, PlaceContextEnum.PATIO_OR_DECK, PlaceContextEnum.PATHWAY_OR_DRIVEWAY -> Color.parseColor("#00E676") // Green
        PlaceContextEnum.STUDY_OR_HOME_OFFICE, PlaceContextEnum.COMMERCIAL_OFFICE -> Color.parseColor("#2979FF") // Blue
        PlaceContextEnum.GARAGE_OR_WORKSHOP, PlaceContextEnum.WAREHOUSE_OR_AISLE -> Color.parseColor("#78909C") // Blue Gray
        else -> fallbackColor
    }
}
