package com.fittrack.app.ui.common

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Text ↔ number for form fields and display. Parsing accepts either `.` or `,` as the decimal
 * separator (so it works with any keyboard locale) and rejects anything else, including grouping
 * separators, signs, exponents, NaN and infinity. Values are never rounded when parsed; rounding is
 * applied only by [display] / [input] at the presentation boundary.
 */
object NumberText {
    private val PATTERN = Regex("^\\d{1,7}([.,]\\d{0,4})?$|^[.,]\\d{1,4}$")

    /** Null for empty or invalid text. */
    fun parse(text: String): Double? {
        val trimmed = text.trim()
        if (!PATTERN.matches(trimmed)) return null
        return trimmed.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Keeps only characters that can form a valid number, so typing cannot produce garbage. */
    fun sanitize(text: String, maxLength: Int = 9): String {
        val filtered = StringBuilder()
        var separatorSeen = false
        for (c in text) {
            when {
                c.isDigit() -> filtered.append(c)
                (c == '.' || c == ',') && !separatorSeen -> {
                    separatorSeen = true
                    filtered.append(c)
                }
            }
            if (filtered.length >= maxLength) break
        }
        return filtered.toString()
    }

    /** For prefilled input fields: no grouping, locale decimal separator, up to [maxDecimals] places. */
    fun input(value: Double, maxDecimals: Int = 1, locale: Locale = Locale.getDefault()): String =
        formatter(maxDecimals, grouping = false, locale).format(value)

    /** For display: locale grouping and separator, exactly [decimals] places at most (trailing zeros dropped). */
    fun display(value: Double, decimals: Int = 0, locale: Locale = Locale.getDefault()): String =
        formatter(decimals, grouping = true, locale).format(value)

    /** Signed display (+1.2 / −0.4) for changes. Zero has no sign. */
    fun signed(value: Double, decimals: Int = 1, locale: Locale = Locale.getDefault()): String {
        val text = display(kotlin.math.abs(value), decimals, locale)
        val roundedZero = text.all { it == '0' || !it.isDigit() }
        return when {
            roundedZero -> text
            value > 0 -> "+$text"
            else -> "−$text"
        }
    }

    private fun formatter(decimals: Int, grouping: Boolean, locale: Locale): DecimalFormat =
        DecimalFormat(if (decimals > 0) "#,##0." + "#".repeat(decimals) else "#,##0", DecimalFormatSymbols.getInstance(locale)).apply {
            isGroupingUsed = grouping
            isDecimalSeparatorAlwaysShown = false
            maximumFractionDigits = decimals
            minimumFractionDigits = 0
        }
}
