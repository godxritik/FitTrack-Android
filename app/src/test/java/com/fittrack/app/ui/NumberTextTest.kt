package com.fittrack.app.ui

import com.fittrack.app.ui.common.NumberText
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NumberTextTest {

    @Test
    fun parsesDotAndCommaDecimalsWithoutRounding() {
        assertEquals(72.35, NumberText.parse("72.35") ?: 0.0, 0.0)
        assertEquals(72.35, NumberText.parse("72,35") ?: 0.0, 0.0)
        assertEquals(0.5, NumberText.parse(".5") ?: 0.0, 0.0)
        assertEquals(180.0, NumberText.parse(" 180 ") ?: 0.0, 0.0)
        assertEquals(5.0, NumberText.parse("5.") ?: 0.0, 0.0)
    }

    @Test
    fun rejectsInvalidText() {
        listOf("", " ", ".", "-5", "+5", "1e3", "1,234.5", "12.34.5", "abc", "NaN", "Infinity", "12 3", "1.23456").forEach {
            assertNull("'$it'", NumberText.parse(it))
        }
    }

    @Test
    fun sanitizeKeepsDigitsAndOneSeparator() {
        assertEquals("12.5", NumberText.sanitize("1a2.5"))
        assertEquals("12.53", NumberText.sanitize("12.5.3"))
        assertEquals("72,5", NumberText.sanitize("72,5"))
        assertEquals("123", NumberText.sanitize("123456", maxLength = 3))
        assertEquals("", NumberText.sanitize("-"))
    }

    @Test
    fun formatsForInputAndDisplayByLocale() {
        assertEquals("72.4", NumberText.input(72.36, 1, Locale.US))
        assertEquals("1,234", NumberText.display(1234.4, 0, Locale.US))
        assertEquals("1.234", NumberText.display(1234.4, 0, Locale.GERMANY))
        assertEquals("72,5", NumberText.input(72.5, 1, Locale.GERMANY))
        assertEquals("1234.5", NumberText.input(1234.5, 1, Locale.US))
        assertEquals("80", NumberText.input(80.0, 1, Locale.US))
    }

    @Test
    fun signedChangesHaveSignsAndZeroHasNone() {
        assertEquals("+1.2", NumberText.signed(1.234, 1, Locale.US))
        assertEquals("−0.4", NumberText.signed(-0.4, 1, Locale.US))
        assertEquals("0", NumberText.signed(0.04, 1, Locale.US))
        assertEquals("0", NumberText.signed(-0.0, 1, Locale.US))
    }
}
