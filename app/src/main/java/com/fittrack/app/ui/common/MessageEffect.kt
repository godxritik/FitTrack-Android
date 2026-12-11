package com.fittrack.app.ui.common

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState

/**
 * Shows a one-off [message] in the snackbar and acknowledges it once the snackbar is gone (or
 * replaced by a newer message). Acknowledging only afterwards matters: clearing the message
 * changes this effect's key, which would cancel a snackbar that is still being shown.
 */
@Composable
fun MessageEffect(message: UserMessage?, host: SnackbarHostState, onShown: () -> Unit) {
    val text = message?.let { Labels.message(it) }
    val shown = rememberUpdatedState(onShown)
    LaunchedEffect(message) {
        if (text != null) {
            try {
                host.showSnackbar(text)
            } finally {
                shown.value()
            }
        }
    }
}
