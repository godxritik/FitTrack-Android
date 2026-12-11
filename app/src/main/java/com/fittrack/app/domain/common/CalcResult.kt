package com.fittrack.app.domain.common

import java.util.Locale

/** Stable, machine-readable category of a domain problem. */
enum class IssueCode {
    /** Value is not a finite number, is out of the allowed sign/shape, or is malformed. */
    INVALID_INPUT,

    /** A value required for the calculation was not provided. Never replaced by a default. */
    MISSING_REQUIRED_DATA,

    /** Conversion data exists but cannot be used (for example an unverified serving weight). */
    UNSUPPORTED_CONVERSION,

    /** Plausible-looking but suspicious data. Usually a warning, not a failure. */
    SUSPICIOUS_DATA,

    /** A workout estimate cannot be made from the information supplied. */
    INSUFFICIENT_WORKOUT_INFO,

    /** Targets are inconsistent with each other (for example macros exceed the calorie budget). */
    INCOMPATIBLE_TARGET,

    /** Value is finite but outside the range this app supports. */
    OUT_OF_SUPPORTED_RANGE,
}

/**
 * A problem or warning. [message] names fields and limits only. It never contains user-entered
 * values, food names, notes or other personal data, so it is safe to log or display.
 */
data class DomainIssue(val code: IssueCode, val field: String?, val message: String)

/** Outcome of a deterministic domain calculation or validation. */
sealed interface CalcResult<out T> {
    val warnings: List<DomainIssue>

    data class Success<out T>(val value: T, override val warnings: List<DomainIssue> = emptyList()) : CalcResult<T>

    /** A failed result carries only errors; warnings collected before the failure are not kept. */
    data class Failure(val issues: List<DomainIssue>) : CalcResult<Nothing> {
        override val warnings: List<DomainIssue> get() = emptyList()
    }
}

fun <T> CalcResult<T>.getOrNull(): T? = (this as? CalcResult.Success<T>)?.value

fun <T, R> CalcResult<T>.map(transform: (T) -> R): CalcResult<R> = when (this) {
    is CalcResult.Success -> CalcResult.Success(transform(value), warnings)
    is CalcResult.Failure -> this
}

/** Chains a step; warnings from both steps are kept in order. */
fun <T, R> CalcResult<T>.flatMap(transform: (T) -> CalcResult<R>): CalcResult<R> = when (this) {
    is CalcResult.Failure -> this
    is CalcResult.Success -> when (val next = transform(value)) {
        is CalcResult.Success -> CalcResult.Success(next.value, warnings + next.warnings)
        is CalcResult.Failure -> next
    }
}

fun fail(code: IssueCode, field: String?, message: String): CalcResult.Failure =
    CalcResult.Failure(listOf(DomainIssue(code, field, message)))

/** Fixed-point text for explanations. Locale-independent so output is deterministic. */
fun Double.fixed(decimals: Int): String = String.format(Locale.ROOT, "%.${decimals}f", this)
