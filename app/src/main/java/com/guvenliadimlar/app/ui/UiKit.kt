package com.guvenliadimlar.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Space
import android.widget.Switch
import android.widget.TextView
import com.guvenliadimlar.app.model.DailySummary

object UiKit {

    val COLOR_CANVAS = Color.parseColor("#0B1120")
    val COLOR_SURFACE = Color.parseColor("#161E2E")
    val COLOR_SURFACE_ALT = Color.parseColor("#1E293B")
    val COLOR_BORDER = Color.parseColor("#2A3447")
    val COLOR_TEXT_PRIMARY = Color.parseColor("#F8FAFC")
    val COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8")
    val COLOR_EMERALD = Color.parseColor("#10B981")
    val COLOR_BLUE = Color.parseColor("#3B82F6")
    val COLOR_AMBER = Color.parseColor("#F59E0B")
    val COLOR_RED = Color.parseColor("#EF4444")
    val COLOR_VIOLET = Color.parseColor("#8B5CF6")
    val COLOR_SLATE = Color.parseColor("#475569")

    fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    fun roundedBg(
        context: Context,
        fillColor: Int,
        cornerDp: Int = 14,
        strokeColor: Int? = null,
        strokeDp: Int = 1
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = dp(context, cornerDp).toFloat()
            if (strokeColor != null) setStroke(dp(context, strokeDp), strokeColor)
        }
    }

    fun card(
        context: Context,
        fillColor: Int = COLOR_SURFACE,
        strokeColor: Int = COLOR_BORDER,
        paddingDp: Int = 14
    ): LinearLayout {
        val pad = dp(context, paddingDp)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = roundedBg(context, fillColor, cornerDp = 16, strokeColor = strokeColor)
        }
    }

    fun sectionTitle(context: Context, text: String, color: Int = COLOR_TEXT_PRIMARY): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(color)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }
    }

    fun bodyText(context: Context, text: String, color: Int = COLOR_TEXT_SECONDARY, sizeSp: Float = 13f): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(color)
            textSize = sizeSp
        }
    }

    fun badge(context: Context, text: String, bgColor: Int, textColor: Int = Color.WHITE): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(textColor)
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(context, 9), dp(context, 3), dp(context, 9), dp(context, 3))
            background = roundedBg(context, bgColor, cornerDp = 99)
        }
    }

    fun button(
        context: Context,
        label: String,
        bgColor: Int,
        strokeColor: Int? = null,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = dp(context, 44)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            background = roundedBg(context, bgColor, cornerDp = 12, strokeColor = strokeColor)
            setOnClickListener { onClick() }
        }
    }

    fun tabButton(context: Context, label: String, selected: Boolean, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 11.5f
            setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (selected) Color.WHITE else COLOR_TEXT_SECONDARY)
            gravity = Gravity.CENTER
            minHeight = dp(context, 38)
            setPadding(dp(context, 4), dp(context, 6), dp(context, 4), dp(context, 6))
            background = roundedBg(
                context,
                fillColor = if (selected) COLOR_BLUE else COLOR_SURFACE,
                cornerDp = 10,
                strokeColor = if (selected) COLOR_BLUE else COLOR_BORDER
            )
            setOnClickListener { onClick() }
        }
    }

    fun chipButton(context: Context, label: String, selected: Boolean, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (selected) Color.WHITE else COLOR_TEXT_SECONDARY)
            minHeight = dp(context, 34)
            minWidth = 0
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            background = roundedBg(
                context,
                fillColor = if (selected) COLOR_EMERALD else COLOR_SURFACE_ALT,
                cornerDp = 99,
                strokeColor = if (selected) COLOR_EMERALD else COLOR_BORDER
            )
            setOnClickListener { onClick() }
        }
    }

    fun editText(
        context: Context,
        hintText: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT
    ): EditText {
        return EditText(context).apply {
            hint = hintText
            setHintTextColor(COLOR_TEXT_SECONDARY)
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 14f
            this.inputType = inputType
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            background = roundedBg(context, COLOR_CANVAS, cornerDp = 12, strokeColor = COLOR_BORDER)
        }
    }

    fun spacer(context: Context, heightDp: Int): View {
        return Space(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, heightDp)
            )
        }
    }

    /**
     * Explicit Aktif / Pasif toggle row with Android Switch and live status badge.
     */
    fun featureToggleRow(
        context: Context,
        title: String,
        subtitle: String,
        checked: Boolean,
        accentColor: Int = COLOR_EMERALD,
        onToggle: (Boolean) -> Unit
    ): LinearLayout {
        val row = card(
            context,
            fillColor = COLOR_SURFACE_ALT,
            strokeColor = if (checked) accentColor else COLOR_BORDER,
            paddingDp = 12
        )
        val topLine = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(context, 8)
            }
        }
        val titleLine = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleLine.addView(TextView(context).apply {
            text = title
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleLine.addView(
            badge(
                context,
                if (checked) "AKTİF" else "PASİF",
                if (checked) Color.parseColor("#065F46") else Color.parseColor("#334155"),
                if (checked) Color.parseColor("#6EE7B7") else COLOR_TEXT_SECONDARY
            )
        )
        textCol.addView(titleLine)
        textCol.addView(bodyText(context, subtitle, sizeSp = 11.5f).apply {
            setPadding(0, dp(context, 4), 0, 0)
        })

        val toggle = Switch(context).apply {
            isChecked = checked
            thumbTintList = ColorStateList.valueOf(if (checked) Color.WHITE else COLOR_TEXT_SECONDARY)
            trackTintList = ColorStateList.valueOf(if (checked) accentColor else Color.parseColor("#334155"))
            setOnCheckedChangeListener { _, isNowChecked ->
                onToggle(isNowChecked)
            }
        }
        topLine.addView(textCol)
        topLine.addView(toggle)
        row.addView(topLine)
        return row
    }

    fun weeklyBarChart(context: Context, history: List<DailySummary>): LinearLayout {
        val chart = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(context, 4), dp(context, 12), dp(context, 4), dp(context, 4))
        }
        val maxMins = (history.maxOfOrNull { it.minutes } ?: 60L).coerceAtLeast(30L)
        val maxBarHeightPx = dp(context, 92)

        for (day in history.takeLast(7)) {
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(context).apply {
                text = "${day.minutes}d"
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = 10f
                gravity = Gravity.CENTER
            })
            val barH = ((day.minutes.toDouble() / maxMins.toDouble()) * maxBarHeightPx).toInt()
                .coerceAtLeast(dp(context, 6))
            val barView = View(context).apply {
                background = roundedBg(context, COLOR_BLUE, cornerDp = 6)
            }
            col.addView(barView, LinearLayout.LayoutParams(dp(context, 22), barH).apply {
                topMargin = dp(context, 4)
                bottomMargin = dp(context, 6)
            })
            col.addView(TextView(context).apply {
                text = day.dayLabel
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            })
            chart.addView(col)
        }
        return chart
    }

    fun permissionRow(
        context: Context,
        title: String,
        subtitle: String,
        granted: Boolean,
        actionLabel: String? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val row = card(
            context,
            fillColor = COLOR_SURFACE_ALT,
            strokeColor = if (granted) Color.parseColor("#065F46") else COLOR_BORDER,
            paddingDp = 12
        )
        val topLine = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(context).apply {
            text = title
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val statusBadge = badge(
            context,
            if (granted) "✅ Hazır" else "⚠️ Gerekli",
            if (granted) Color.parseColor("#065F46") else Color.parseColor("#78350F"),
            if (granted) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A")
        )
        topLine.addView(titleView)
        topLine.addView(statusBadge)
        row.addView(topLine)

        row.addView(bodyText(context, subtitle, sizeSp = 12f).apply {
            setPadding(0, dp(context, 4), 0, 0)
        })

        if (actionLabel != null && onClick != null) {
            row.addView(spacer(context, 8))
            row.addView(button(context, actionLabel, if (granted) COLOR_SLATE else COLOR_BLUE, onClick = onClick))
        }
        return row
    }

    fun usageProgressRow(
        context: Context,
        appName: String,
        usedMins: Long,
        limitMins: Long?,
        onClick: () -> Unit
    ): LinearLayout {
        val row = card(context, fillColor = COLOR_SURFACE_ALT, paddingDp = 13).apply {
            setOnClickListener { onClick() }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameTv = TextView(context).apply {
            text = appName
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val badgeText = if (limitMins != null && limitMins > 0L) "$usedMins / $limitMins dk" else "$usedMins dk"
        val pct = if (limitMins != null && limitMins > 0L) ((usedMins * 100L) / limitMins).toInt().coerceIn(0, 100) else 0
        val accentColor = when {
            limitMins == null || limitMins <= 0L -> COLOR_BLUE
            pct >= 100 -> COLOR_RED
            pct >= 80 -> COLOR_AMBER
            else -> COLOR_EMERALD
        }
        header.addView(nameTv)
        header.addView(badge(context, badgeText, Color.parseColor("#0F172A"), accentColor))
        row.addView(header)

        if (limitMins != null && limitMins > 0L) {
            row.addView(spacer(context, 8))
            val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                progressTintList = ColorStateList.valueOf(accentColor)
                progressBackgroundTintList = ColorStateList.valueOf(COLOR_BORDER)
            }
            row.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 8)))
        }

        row.addView(
            bodyText(
                context,
                if (limitMins != null && limitMins > 0L) "Sınırı düzenlemek veya kaldırmak için dokunun" else "Günlük süre sınırı koymak için dokunun",
                sizeSp = 11.5f
            ).apply {
                setPadding(0, dp(context, 6), 0, 0)
            }
        )
        return row
    }
}
