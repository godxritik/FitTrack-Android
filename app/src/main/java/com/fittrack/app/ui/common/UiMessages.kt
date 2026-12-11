package com.fittrack.app.ui.common

import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.repository.DataError
import com.fittrack.app.domain.repository.DataErrorKind

/**
 * Field-level problems shown inline. Screens turn them into localised text; ViewModels never hold
 * strings, so they stay JVM-testable and locale-independent.
 */
enum class FieldError {
    REQUIRED,
    NOT_A_NUMBER,
    OUT_OF_RANGE,
    IN_FUTURE,
    TOO_LONG,
    MACROS_EXCEED_TARGET,
    DATE_TAKEN,
}

/** One-off feedback (snackbars) and screen-level errors. */
enum class UserMessage {
    SAVED,
    DELETED,
    SAVE_FAILED,
    STORAGE_FULL,
    LOAD_FAILED,
    DAMAGED_FILE,
    NEWER_VERSION,
    PROFILE_EXISTS,
    DATE_TAKEN,
    LAST_ENTRY,
    NOT_FOUND,
    INVALID_DATA,
}

fun DataError.toUserMessage(): UserMessage = when (kind) {
    DataErrorKind.CORRUPTED, DataErrorKind.MIGRATION_FAILED -> UserMessage.DAMAGED_FILE
    DataErrorKind.UNSUPPORTED_VERSION -> UserMessage.NEWER_VERSION
    DataErrorKind.READ_FAILED -> UserMessage.LOAD_FAILED
    DataErrorKind.WRITE_FAILED -> UserMessage.SAVE_FAILED
    DataErrorKind.INSUFFICIENT_STORAGE -> UserMessage.STORAGE_FULL
    DataErrorKind.CONFLICT -> UserMessage.PROFILE_EXISTS
    DataErrorKind.NOT_FOUND -> UserMessage.NOT_FOUND
    DataErrorKind.INVALID -> UserMessage.INVALID_DATA
}

/** Maps a domain issue to an inline error. */
fun DomainIssue.toFieldError(): FieldError = when (code) {
    IssueCode.MISSING_REQUIRED_DATA -> FieldError.REQUIRED
    IssueCode.INCOMPATIBLE_TARGET -> FieldError.MACROS_EXCEED_TARGET
    IssueCode.INVALID_INPUT -> if (field == "birthDate" || field == "date") FieldError.IN_FUTURE else FieldError.OUT_OF_RANGE
    else -> FieldError.OUT_OF_RANGE
}
