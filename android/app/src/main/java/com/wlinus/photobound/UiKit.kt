package com.wlinus.photobound

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

object UiKit {

    const val ACCENT = 0xFF1F6FEB.toInt()
    const val TEXT_PRIMARY = 0xFF1B1B1F.toInt()
    const val TEXT_SECONDARY = 0xFF6B7280.toInt()
    const val TEXT_TERTIARY = 0xFF9AA0A6.toInt()
    const val PAGE_BG = 0xFFF3F4F6.toInt()
    const val CARD_BG = Color.WHITE
    const val PREVIEW_BG = 0xFF1D1E20.toInt()
    const val BORDER = 0xFFD5D7DD.toInt()

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    fun rounded(context: Context, color: Int, radiusDp: Int = 10): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(context, radiusDp).toFloat()
        }

    fun bordered(context: Context, color: Int, stroke: Int, radiusDp: Int = 10): GradientDrawable =
        rounded(context, color, radiusDp).apply {
            setStroke(dp(context, 1), stroke)
        }

    fun text(
        context: Context,
        value: String,
        sizeSp: Float,
        color: Int = TEXT_PRIMARY,
        bold: Boolean = false
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        includeFontPadding = false
    }

    fun button(context: Context, value: String, primary: Boolean = false): Button =
        Button(context).apply {
            text = value
            isAllCaps = false
            textSize = 14f
            minHeight = dp(context, 44)
            setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
            stateListAnimator = null
            if (primary) {
                background = rounded(context, ACCENT, 10)
                setTextColor(Color.WHITE)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            } else {
                background = bordered(context, Color.WHITE, BORDER, 10)
                setTextColor(TEXT_PRIMARY)
            }
        }

    fun section(context: Context, title: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
            background = rounded(context, CARD_BG, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(context, 10) }
            addView(text(context, title, 15.5f, TEXT_PRIMARY, true))
        }

    fun row(context: Context, gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity
        }

    fun spacer(context: Context, heightDp: Int): View =
        View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, heightDp)
            )
        }

    fun weightSpacer(context: Context): View =
        View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

    fun divider(context: Context): View =
        View(context).apply {
            setBackgroundColor(0xFFE7E8EC.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)
            ).apply {
                topMargin = dp(context, 10)
                bottomMargin = dp(context, 10)
            }
        }

    fun matchParams(context: Context, topMarginDp: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, topMarginDp) }
}
