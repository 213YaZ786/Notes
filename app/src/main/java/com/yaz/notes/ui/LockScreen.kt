package com.yaz.notes.ui

import androidx.compose.ui.graphics.Color
import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaz.notes.R
import com.yaz.notes.model.LockMethod
import com.yaz.notes.security.BiometricGate
import com.yaz.notes.ui.component.BoldButton

/**
 * Covers everything while the app is locked. It shows the app name and
 * nothing else: no note, no count, no preview.
 */
@Composable
fun LockScreen(method: LockMethod, onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    var message by remember { mutableStateOf<CharSequence?>(null) }
    var asking by remember { mutableStateOf(false) }

    fun ask() {
        val host = activity ?: return
        if (asking) return
        asking = true
        BiometricGate.authenticate(
            activity = host,
            method = method,
            onSuccess = {
                asking = false
                onUnlocked()
            },
            onFailure = { reason ->
                asking = false
                message = reason
            },
        )
    }

    // Asked once when the screen appears, then on the button.
    LaunchedEffect(Unit) { ask() }

    Scaffold(modifier = Modifier.fillMaxSize(), containerColor = Color.Transparent) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.lock_locked),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            // The page's one action: the kit's BoldButton, filled.
            BoldButton(onClick = { ask() }, filled = true, modifier = Modifier.padding(top = 24.dp)) {
                Text(stringResource(R.string.lock_unlock))
            }
            // A failed or cancelled unlock says so in one line of the app's own words, never the system's error
            // text, which names sensors and error codes.
            if (message != null) {
                Text(
                    text = stringResource(R.string.lock_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
}
