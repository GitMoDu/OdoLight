package com.dogecoding.odolight.ui

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.TranslateAnimation
import android.widget.TextSwitcher
import android.widget.TextView
import androidx.core.view.isVisible

/**
 * Lifecycle-safe [TextSwitcher] that smoothly cycles through a lamp's declared meta-feature pages.
 * Automatically pauses rotation when detached or hidden and preserves its cycle when bound with
 * unchanged pages (e.g., on LiveData/Flow emissions or RecyclerView updates).
 */
class RotatingMetaFeaturesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : TextSwitcher(context, attrs) {

    private var pages: List<String> = emptyList()
    private var currentIndex: Int = 0
    private var isWindowAttached: Boolean = false
    private var rotationIntervalMs: Long = DEFAULT_ROTATION_INTERVAL_MS
    private var textSizeSp: Float = DEFAULT_TEXT_SIZE_SP

    private val rotateRunnable = object : Runnable {
        override fun run() {
            if (!shouldRotate()) return
            currentIndex = (currentIndex + 1) % pages.size
            setText(pages[currentIndex])
            postDelayed(this, rotationIntervalMs)
        }
    }

    init {
        setFactory {
            TextView(context).apply {
                layoutParams = LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                    Gravity.START or Gravity.CENTER_VERTICAL,
                )
                setTextColor(SUBTITLE_TEXT_COLOR)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                setShadowLayer(3f, 0f, 1f, SHADOW_COLOR)
            }
        }
        inAnimation = createInAnimation()
        outAnimation = createOutAnimation()
    }

    fun setSubtitleTextSizeSp(sizeSp: Float) {
        if (textSizeSp == sizeSp) return
        textSizeSp = sizeSp
        for (i in 0 until childCount) {
            (getChildAt(i) as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        }
    }

    /**
     * Binds a new list of rotating feature pages.
     *
     * @param newPages formatted single-line meta-feature slides
     * @param initialDelayOffsetMs optional small stagger (e.g. per card position) so multiple
     *                             cards on screen rotate naturally
     */
    fun setMetaFeaturePages(
        newPages: List<String>,
        initialDelayOffsetMs: Long = 0L,
    ) {
        if (newPages == pages) {
            if (shouldRotate()) {
                // Keep running smoothly without resetting index
                removeCallbacks(rotateRunnable)
                postDelayed(rotateRunnable, rotationIntervalMs)
            }
            return
        }

        stopRotation()
        pages = newPages
        currentIndex = 0

        if (pages.isEmpty()) {
            setCurrentText("")
            visibility = GONE
            return
        }

        visibility = VISIBLE
        setCurrentText(pages[0])

        if (shouldRotate()) {
            postDelayed(rotateRunnable, rotationIntervalMs + initialDelayOffsetMs.coerceAtLeast(0L))
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isWindowAttached = true
        if (shouldRotate()) {
            removeCallbacks(rotateRunnable)
            postDelayed(rotateRunnable, rotationIntervalMs)
        }
    }

    override fun onDetachedFromWindow() {
        isWindowAttached = false
        stopRotation()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isShown && shouldRotate()) {
            removeCallbacks(rotateRunnable)
            postDelayed(rotateRunnable, rotationIntervalMs)
        } else {
            stopRotation()
        }
    }

    private fun shouldRotate(): Boolean =
        isWindowAttached && isVisible && pages.size > 1

    private fun stopRotation() {
        removeCallbacks(rotateRunnable)
    }

    private fun createInAnimation(): Animation = AnimationSet(true).apply {
        duration = ANIMATION_DURATION_MS
        interpolator = DecelerateInterpolator()
        addAnimation(AlphaAnimation(0f, 1f))
        addAnimation(
            TranslateAnimation(
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0.35f,
                Animation.RELATIVE_TO_SELF, 0f,
            ),
        )
    }

    private fun createOutAnimation(): Animation = AnimationSet(true).apply {
        duration = ANIMATION_DURATION_MS
        interpolator = AccelerateDecelerateInterpolator()
        addAnimation(AlphaAnimation(1f, 0f))
        addAnimation(
            TranslateAnimation(
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, -0.35f,
            ),
        )
    }

    companion object {
        private const val DEFAULT_ROTATION_INTERVAL_MS = 3_600L
        private const val ANIMATION_DURATION_MS = 340L
        private const val DEFAULT_TEXT_SIZE_SP = 13f
        private val SUBTITLE_TEXT_COLOR = Color.argb(0xCC, 0xEA, 0xF0, 0xF6)
        private val SHADOW_COLOR = Color.argb(0x99, 0x00, 0x00, 0x00)
    }
}
