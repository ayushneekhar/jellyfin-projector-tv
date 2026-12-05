package com.neekhar.jellyfinprojectortv.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neekhar.jellyfinprojectortv.core.theme.MonoCodeStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.RequestInitialFocus
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvNavPill

@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val initialTabFocus = remember { FocusRequester() }

    RequestInitialFocus(focusRequester = initialTabFocus)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.bg)
            .padding(horizontal = 56.dp, vertical = 36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 960.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left panel: Brand & Server connection
            Column(
                modifier = Modifier
                    .weight(0.9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvColors.surface)
                    .border(1.dp, TvColors.hairline, RoundedCornerShape(16.dp))
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(TvColors.accent),
                    )
                    Text(
                        text = "Jellyfin TV",
                        color = TvColors.text,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Text(
                    text = "Native Android TV client with full SyncPlay support for Watch Together and PC Control.",
                    color = TvColors.textDim,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "JELLYFIN SERVER",
                        color = TvColors.textFaint,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                    )
                    OutlinedTextField(
                        value = state.serverUrl,
                        onValueChange = viewModel::onServerUrlChange,
                        singleLine = true,
                        placeholder = { Text("http://192.168.0.7:8096", color = TvColors.textFaint) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { viewModel.connectToServer(true) }),
                        colors = tvTextFieldColors(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvButton(
                        label = if (state.serverChecked) "Reconnect" else "Connect",
                        onClick = { viewModel.connectToServer(autoStartQuickConnect = true) },
                        variant = TvButtonVariant.Secondary,
                        icon = Icons.Rounded.Link,
                        busy = state.checkingServer,
                        compact = true,
                    )
                    if (state.serverChecked && !state.serverName.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = TvColors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = buildString {
                                    append(state.serverName)
                                    if (!state.serverVersion.isNullOrBlank()) {
                                        append(" · v")
                                        append(state.serverVersion)
                                    }
                                },
                                color = TvColors.textDim,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }

            // Right panel: Quick Connect or Username/Password
            Column(
                modifier = Modifier
                    .weight(1.1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvColors.surface)
                    .border(1.dp, TvColors.hairline, RoundedCornerShape(16.dp))
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvNavPill(
                        label = "Quick Connect",
                        selected = state.activeTab == LoginTab.QUICK_CONNECT,
                        icon = Icons.Rounded.QrCode2,
                        onClick = { viewModel.selectTab(LoginTab.QUICK_CONNECT) },
                        modifier = Modifier.focusRequester(initialTabFocus),
                    )
                    TvNavPill(
                        label = "Password",
                        selected = state.activeTab == LoginTab.PASSWORD,
                        icon = Icons.Rounded.Password,
                        onClick = { viewModel.selectTab(LoginTab.PASSWORD) },
                    )
                }

                if (state.activeTab == LoginTab.QUICK_CONNECT) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = "Open Jellyfin on your phone or laptop → Quick Connect and enter this code:",
                            color = TvColors.textDim,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(TvColors.bg)
                                .border(1.dp, TvColors.hairline, RoundedCornerShape(12.dp))
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                state.quickConnectBusy -> {
                                    CircularProgressIndicator(
                                        color = TvColors.accent,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                                !state.quickConnectCode.isNullOrBlank() -> {
                                    Text(
                                        text = state.quickConnectCode!!.chunked(3).joinToString(" "),
                                        color = TvColors.accent,
                                        style = MonoCodeStyle.copy(
                                            fontSize = 42.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 6.sp,
                                        ),
                                    )
                                }
                                else -> {
                                    Text(
                                        text = "— — —  — — —",
                                        color = TvColors.textFaint,
                                        style = MonoCodeStyle.copy(fontSize = 30.sp),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.quickConnectStatus.orEmpty(),
                                color = TvColors.textDim,
                                fontSize = 13.sp,
                            )
                            TvButton(
                                label = "New Code",
                                onClick = { viewModel.startQuickConnect() },
                                variant = TvButtonVariant.Primary,
                                icon = Icons.Rounded.Refresh,
                                busy = state.quickConnectBusy,
                                compact = true,
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        OutlinedTextField(
                            value = state.username,
                            onValueChange = viewModel::onUsernameChange,
                            singleLine = true,
                            label = { Text("Username", color = TvColors.textDim) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            colors = tvTextFieldColors(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.password,
                            onValueChange = viewModel::onPasswordChange,
                            singleLine = true,
                            label = { Text("Password", color = TvColors.textDim) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { viewModel.signInWithPassword() }),
                            colors = tvTextFieldColors(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(4.dp))
                        TvButton(
                            label = "Sign In",
                            onClick = { viewModel.signInWithPassword() },
                            variant = TvButtonVariant.Primary,
                            icon = Icons.Rounded.Key,
                            busy = state.signingIn,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (!state.error.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(TvColors.badSoft)
                            .border(1.dp, TvColors.bad.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = state.error!!,
                            color = TvColors.bad,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun tvTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TvColors.text,
    unfocusedTextColor = TvColors.text,
    cursorColor = TvColors.accent,
    focusedBorderColor = TvColors.accent,
    unfocusedBorderColor = TvColors.hairline,
    focusedContainerColor = TvColors.bg,
    unfocusedContainerColor = TvColors.bg,
)
