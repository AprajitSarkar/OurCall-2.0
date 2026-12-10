package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

/**
 * Signal / WhatsApp-inspired ultra-minimal onboarding, adaptive across Portrait and Landscape:
 * zero cluttered cards—clean 2-column side-by-side layout in landscape and scrollable vertical stack in portrait.
 */
@Composable
fun OnboardingScreen(
    isValidUsername: (String) -> Boolean,
    onContinue: (username: String, onResultError: (message: String, canContinueOffline: Boolean) -> Unit) -> Unit,
    onContinueOffline: (username: String) -> Unit = {}
) {
    var username by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var allowOfflineContinue by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun submitUsername() {
        if (isSubmitting) return
        val candidate = username.trim()
        if (isValidUsername(candidate)) {
            isSubmitting = true
            showError = false
            serverError = null
            allowOfflineContinue = false
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onContinue(candidate) { errorMsg, canOffline ->
                isSubmitting = false
                serverError = errorMsg
                allowOfflineContinue = canOffline
            }
        } else {
            showError = true
            serverError = null
            allowOfflineContinue = false
        }
    }

    fun submitOffline() {
        if (isSubmitting) return
        val candidate = username.trim()
        if (isValidUsername(candidate)) {
            isSubmitting = true
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onContinueOffline(candidate)
        }
    }

    LaunchedEffect(Unit) { entered = true }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .displayCutoutPadding()
            .systemBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        val isLandscape = maxWidth > maxHeight
        val scrollState = rememberScrollState()

        AnimatedVisibility(
            visible = entered,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 16 })
        ) {
            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 820.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 32.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(36.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_pulsecall_emblem),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.onboarding_title),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.onboarding_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OnboardingUsernameForm(
                            username = username,
                            showError = showError,
                            serverError = serverError,
                            allowOfflineContinue = allowOfflineContinue,
                            isSubmitting = isSubmitting,
                            onUsernameChange = { next ->
                                if (!isSubmitting) {
                                    username = next.filter { it.isLetterOrDigit() || it == '_' }.take(24)
                                    showError = false
                                    serverError = null
                                    allowOfflineContinue = false
                                }
                            },
                            onSubmit = ::submitUsername,
                            onSubmitOffline = ::submitOffline
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 28.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_pulsecall_emblem),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Text(
                        text = stringResource(R.string.onboarding_title),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = stringResource(R.string.onboarding_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(32.dp))

                    OnboardingUsernameForm(
                        username = username,
                        showError = showError,
                        serverError = serverError,
                        allowOfflineContinue = allowOfflineContinue,
                        isSubmitting = isSubmitting,
                        onUsernameChange = { next ->
                            if (!isSubmitting) {
                                username = next.filter { it.isLetterOrDigit() || it == '_' }.take(24)
                                showError = false
                                serverError = null
                                allowOfflineContinue = false
                            }
                        },
                        onSubmit = ::submitUsername,
                        onSubmitOffline = ::submitOffline
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingUsernameForm(
    username: String,
    showError: Boolean,
    serverError: String?,
    allowOfflineContinue: Boolean,
    isSubmitting: Boolean,
    onUsernameChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onSubmitOffline: () -> Unit
) {
    TextField(
        value = username,
        onValueChange = onUsernameChange,
        enabled = !isSubmitting,
        placeholder = {
            Text(
                text = stringResource(R.string.username_placeholder),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        prefix = {
            Text(
                text = "@",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.primary
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        modifier = Modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) {
                    if (keyEvent.type == KeyEventType.KeyUp) {
                        onSubmit()
                    }
                    true
                } else {
                    false
                }
            }
            .testTag("username_input")
    )

    Spacer(modifier = Modifier.height(8.dp))

    val hasError = showError || !serverError.isNullOrBlank()
    Text(
        text = when {
            !serverError.isNullOrBlank() -> serverError
            showError -> stringResource(R.string.error_username_invalid)
            else -> "Each username is unique to one active device. Reinstalling on this device? Enter your previous username to recover friends & calls."
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .testTag("username_status_text")
    )

    Spacer(modifier = Modifier.height(24.dp))

    Button(
        onClick = onSubmit,
        enabled = username.length >= 3 && !isSubmitting,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("continue_button")
    ) {
        if (isSubmitting) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Text(
                    text = "Checking availability…",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            Text(
                text = stringResource(R.string.username_continue),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    if (allowOfflineContinue && !isSubmitting && username.length >= 3) {
        Spacer(modifier = Modifier.height(6.dp))
        TextButton(
            onClick = onSubmitOffline,
            modifier = Modifier.testTag("continue_offline_button")
        ) {
            Text(
                text = "Continue Offline (Wi-Fi Only)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = "End-to-end encrypted • On-device keys",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
