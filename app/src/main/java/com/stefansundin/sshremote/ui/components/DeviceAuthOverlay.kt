package com.stefansundin.sshremote.ui.components

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.view.SoundEffectConstants
import androidx.biometric.AuthenticationResult
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.stefansundin.sshremote.R
import com.stefansundin.sshremote.ui.theme.SSHRemoteTheme

@Composable
fun DeviceAuthOverlay(error: AuthenticationResult.Error?, onUnlock: () -> Unit) {
    val view = LocalView.current
    val focusRequester = remember { FocusRequester() }

    // Take focus so hardware key events do not reach the content underneath.
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row {
                    Text(
                        text = stringResource(R.string.app_locked),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }

                if (error != null) {
                    if (error.errorCode != BiometricPrompt.ERROR_USER_CANCELED) {
                        Row {
                            Text(
                                text = error.errString.toString(),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                        Row {
                            Text(
                                text = stringResource(R.string.error_code_format, error.errorCode),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                    }

                    Row {
                        Button(
                            onClick = {
                                view.playSoundEffect(SoundEffectConstants.CLICK)
                                onUnlock()
                            },
                            modifier = Modifier.padding(top = 16.dp),
                        ) {
                            Text(stringResource(R.string.unlock))
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 400, heightDp = 600)
@Preview(
    showBackground = true,
    widthDp = 400,
    heightDp = 600,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    fontScale = 2.0f,
)
@Composable
private fun DeviceAuthOverlayPreview() {
    SSHRemoteTheme {
        Surface {
            DeviceAuthOverlay(error = null) {}
        }
    }
}

@SuppressLint("WrongConstant")
@Preview(showBackground = true, widthDp = 400, heightDp = 600)
@Preview(
    showBackground = true,
    widthDp = 400,
    heightDp = 600,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    fontScale = 2.0f,
)
@Composable
private fun DeviceAuthOverlayPreview_Error() {
    SSHRemoteTheme {
        Surface {
            DeviceAuthOverlay(
                error = AuthenticationResult.Error(11, "No fingerprints enrolled."),
            ) {}
        }
    }
}
