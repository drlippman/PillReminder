package com.example.pillminder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ceil

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** Bold, centered text that grows to fill whatever space it's given without breaking words. */
fun bigText(ctx: Context, maxSp: Int, lines: Int): AutoFitTextView =
    AutoFitTextView(ctx, maxSp).apply {
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = lines
    }

/**
 * TextView that binary-searches the largest font size between [minSp] and [maxSp]
 * that fits within [getMaxLines] and the view bounds without splitting any word.
 */
@SuppressLint("ViewConstructor")
class AutoFitTextView(
    ctx: Context,
    private val maxSp: Int,
    private val minSp: Int = 14
) : TextView(ctx) {

    private data class FitKey(
        val text: String,
        val width: Int,
        val height: Int,
        val maxLines: Int,
        val maxSp: Int,
        val fontFeatureSettings: String?
    )

    private var lastKey: FitKey? = null

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            breakStrategy = LineBreaker.BREAK_STRATEGY_BALANCED
        }
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        if (width > 0 && height > 0) fit()
    }

    override fun setMaxLines(maxLines: Int) {
        val changed = getMaxLines() != maxLines
        super.setMaxLines(maxLines)
        if (changed && width > 0 && height > 0) fit()
    }

    private fun fit() {
        val content = text?.toString().orEmpty()
        val availWidth = width - compoundPaddingLeft - compoundPaddingRight
        val availHeight = height - compoundPaddingTop - compoundPaddingBottom
        if (content.isEmpty() || availWidth <= 0 || availHeight <= 0) return

        val allowedLines = maxLines.coerceAtLeast(1)
        val key = FitKey(content, availWidth, availHeight, allowedLines, maxSp, fontFeatureSettings)
        if (key == lastKey) return
        lastKey = key

        val dm = resources.displayMetrics
        val minPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, minSp.toFloat(), dm).toInt()
        val maxPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, maxSp.toFloat(), dm).toInt()
        val measurePaint = TextPaint(paint)

        var lo = minPx
        var hi = maxPx.coerceAtLeast(minPx)
        var best = minPx

        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (fits(content, mid.toFloat(), measurePaint, availWidth, availHeight, allowedLines)) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }

        if (abs(textSize - best) > 0.5f) {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, best.toFloat())
        }
    }

    private fun fits(
        content: String,
        sizePx: Float,
        measurePaint: TextPaint,
        availWidth: Int,
        availHeight: Int,
        allowedLines: Int
    ): Boolean {
        measurePaint.textSize = sizePx

        // Fast reject: if any single word is wider than the line, it would wrap mid-word.
        var wordStart = 0
        for (i in 0..content.length) {
            if (i == content.length || isBreakableSpace(content[i])) {
                if (i > wordStart && ceil(measurePaint.measureText(content, wordStart, i)) > availWidth) {
                    return false
                }
                wordStart = i + 1
            }
        }

        val layout = StaticLayout.Builder
            .obtain(content, 0, content.length, measurePaint, availWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
            .setIncludePad(includeFontPadding)
            .setBreakStrategy(breakStrategy)
            .setHyphenationFrequency(hyphenationFrequency)
            .build()

        if (layout.lineCount > allowedLines || layout.height > availHeight) return false

        // Verify StaticLayout itself did not break inside a word (or across a non-breaking space).
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            if (end > 0 && end < content.length &&
                !isBreakableSpace(content[end - 1]) &&
                !isBreakableSpace(content[end])
            ) {
                return false
            }
        }
        return true
    }

    private fun isBreakableSpace(c: Char): Boolean = c != '\u00A0' && c.isWhitespace()
}
