package com.fittrack.app.domain.units

import com.fittrack.app.domain.model.workout.WeightUnit
import kotlin.math.floor
import kotlin.math.roundToInt

/** How height is entered and displayed. Storage is always centimetres. */
enum class HeightUnit { CM, FT_IN }

/** Feet and inches for display, with inches possibly fractional. */
data class FeetInches(val feet: Int, val inches: Double)

/**
 * Body-measurement conversions at the UI boundary. Canonical units are centimetres and kilograms;
 * these functions never round, so a value converted for display and back may differ only by the
 * display rounding the caller chooses.
 */
object BodyMeasurements {
    const val CM_PER_INCH = 2.54
    const val INCHES_PER_FOOT = 12

    fun feetInchesToCm(feet: Double, inches: Double): Double = (feet * INCHES_PER_FOOT + inches) * CM_PER_INCH

    /**
     * Splits [cm] into whole feet and remaining inches rounded to [inchDecimals] places. If rounding
     * produces 12 inches, it carries into the next foot (5 ft 12 in becomes 6 ft 0 in).
     */
    fun cmToFeetInches(cm: Double, inchDecimals: Int = 0): FeetInches {
        val totalInches = cm / CM_PER_INCH
        var feet = floor(totalInches / INCHES_PER_FOOT).toInt()
        val factor = Math.pow(10.0, inchDecimals.toDouble())
        var inches = (((totalInches - feet * INCHES_PER_FOOT) * factor).roundToInt()) / factor
        if (inches >= INCHES_PER_FOOT) {
            feet += 1
            inches -= INCHES_PER_FOOT
        }
        return FeetInches(feet, inches)
    }

    fun toKg(value: Double, unit: WeightUnit): Double = unit.toKg(value)

    fun fromKg(kg: Double, unit: WeightUnit): Double = kg / unit.kgPerUnit
}
