package com.fittrack.app.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.fittrack.app.R
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.ui.components.ConfirmDialog
import com.fittrack.app.ui.components.ErrorState
import com.fittrack.app.ui.components.FtScaffold
import com.fittrack.app.ui.components.LoadingState

/**
 * Shown when `profile.json` exists but cannot be used. Nothing is replaced automatically: the user
 * can retry, or explicitly start a new profile (the damaged file stays in quarantine). A file from
 * a newer app version can only be retried, never replaced.
 */
@Composable
fun StartupProblemScreen(
    status: DocumentState<Profile>,
    onRetry: () -> Unit,
    onStartNew: () -> Unit,
    onRecovered: () -> Unit,
) {
    LaunchedEffect(status) { if (status is DocumentState.Available) onRecovered() }
    var confirm by rememberSaveable { mutableStateOf(false) }
    FtScaffold(title = stringResource(R.string.app_name), modifier = Modifier.testTag("screen_startup_problem")) { _ ->
        when (status) {
            DocumentState.Loading -> LoadingState(stringResource(R.string.state_loading))
            is DocumentState.Available -> LoadingState(stringResource(R.string.state_loading))
            DocumentState.Missing -> ErrorState(stringResource(R.string.error_title), stringResource(R.string.msg_not_found), primaryLabel = stringResource(R.string.action_retry), onPrimary = onRetry)
            is DocumentState.Failed -> {
                val newer = status.error.kind == DataErrorKind.UNSUPPORTED_VERSION
                ErrorState(
                    title = stringResource(R.string.startup_problem_title),
                    body = stringResource(if (newer) R.string.startup_problem_newer else R.string.startup_problem_damaged),
                    primaryLabel = stringResource(R.string.action_retry),
                    onPrimary = onRetry,
                    secondaryLabel = if (newer) null else stringResource(R.string.action_start_new_profile),
                    onSecondary = if (newer) null else ({ confirm = true }),
                )
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.start_new_title),
            text = stringResource(R.string.start_new_text),
            confirmLabel = stringResource(R.string.action_start_new_profile),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = { confirm = false; onStartNew() },
            onDismiss = { confirm = false },
            destructive = true,
        )
    }
}
