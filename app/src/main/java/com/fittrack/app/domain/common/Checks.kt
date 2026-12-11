package com.fittrack.app.domain.common

/**
 * Reusable single-value checks. Each returns null when the value is acceptable, otherwise the
 * [DomainIssue] to report. Non-finite values (NaN, infinity) are always rejected first.
 */
object Checks {

    fun finite(field: String, value: Double): DomainIssue? =
        if (value.isFinite()) null else DomainIssue(IssueCode.INVALID_INPUT, field, "$field must be a finite number")

    fun positive(field: String, value: Double): DomainIssue? {
        finite(field, value)?.let { return it }
        return if (value > 0.0) null
        else DomainIssue(IssueCode.INVALID_INPUT, field, "$field must be greater than zero")
    }

    fun nonNegative(field: String, value: Double): DomainIssue? {
        finite(field, value)?.let { return it }
        return if (value >= 0.0) null
        else DomainIssue(IssueCode.INVALID_INPUT, field, "$field must not be negative")
    }

    fun range(field: String, value: Double, allowed: ClosedFloatingPointRange<Double>): DomainIssue? {
        finite(field, value)?.let { return it }
        return if (value in allowed) null
        else DomainIssue(
            IssueCode.OUT_OF_SUPPORTED_RANGE,
            field,
            "$field must be between ${allowed.start} and ${allowed.endInclusive}",
        )
    }

    fun intRange(field: String, value: Int, allowed: IntRange): DomainIssue? =
        if (value in allowed) null
        else DomainIssue(IssueCode.OUT_OF_SUPPORTED_RANGE, field, "$field must be between ${allowed.first} and ${allowed.last}")

    fun nonBlank(field: String, value: String?): DomainIssue? =
        if (value.isNullOrBlank()) DomainIssue(IssueCode.MISSING_REQUIRED_DATA, field, "$field is required") else null
}
