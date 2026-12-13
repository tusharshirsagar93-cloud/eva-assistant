package com.eva.assistant.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eva.assistant.core.model.ChatMessage
import com.eva.assistant.core.model.EvaConstants
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.MessageRole
import com.eva.assistant.core.ui.components.EvaCircleIconButton
import com.eva.assistant.core.ui.components.EvaGlassCard
import com.eva.assistant.core.ui.components.EvaMiniRobotAvatar
import com.eva.assistant.core.ui.theme.EvaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    state: ChatUiState,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onOpenVoice: () -> Unit,
    onConfirmAction: (Boolean) -> Unit,
    onOpenSettings: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val isRussian = state.preferences.preferredLanguage == EvaLanguage.RUSSIAN

    LaunchedEffect(state.messages.size, state.streamingText) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            EvaGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                shape = RoundedCornerShape(28.dp),
                backgroundColor = EvaColors.GlassSurfaceElevated,
                borderColor = EvaColors.GlassBorderBright
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (inputText.isEmpty()) {
                            Text(
                                text = if (isRussian) "Введите сообщение..." else "Type your message...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = EvaColors.TextMuted
                            )
                        }
                        BasicTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            textStyle = TextStyle(color = EvaColors.TextPrimary, fontSize = 15.sp),
                            cursorBrush = SolidColor(EvaColors.CyanGlow),
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Voice Mode",
                        tint = EvaColors.CyanGlow,
                        modifier = Modifier
                            .size(26.dp)
                            .clickable(onClick = onOpenVoice)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(EvaColors.ButtonGradient)
                            .clickable {
                                val trimmed = inputText.trim()
                                if (trimmed.isNotEmpty()) {
                                    inputText = ""
                                    onSendMessage(trimmed)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(EvaColors.BackgroundBrush)
                .systemBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header matching target mockup
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EvaCircleIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        onClick = onBack
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = EvaColors.CyanGlow,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isRussian) "EVA Чат" else "EVA Chat",
                            style = MaterialTheme.typography.titleMedium,
                            color = EvaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    EvaCircleIconButton(
                        icon = Icons.Rounded.MoreHoriz,
                        contentDescription = "Settings",
                        onClick = onOpenSettings
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.messages.isEmpty()) {
                        item {
                            MessageBubble(
                                message = ChatMessage(
                                    conversationId = 0L,
                                    role = MessageRole.ASSISTANT,
                                    content = if (isRussian) {
                                        "Привет, Босс! Я EVA — чем могу помочь сегодня?"
                                    } else {
                                        EvaConstants.DEFAULT_GREETING
                                    },
                                    modelUsed = if (state.isOnline) state.preferences.selectedModel.displayName else "Offline Engine"
                                )
                            )
                        }
                    }

                    items(state.messages, key = { it.id }) { msg ->
                        MessageBubble(message = msg)
                    }

                    if (state.streamingText.isNotEmpty()) {
                        item {
                            MessageBubble(
                                message = ChatMessage(
                                    conversationId = state.conversationId ?: 0L,
                                    role = MessageRole.ASSISTANT,
                                    content = state.streamingText,
                                    modelUsed = state.preferences.selectedModel.displayName
                                )
                            )
                        }
                    } else if (state.isGenerating) {
                        item {
                            Text(
                                text = if (isRussian) "EVA думает..." else "EVA is thinking...",
                                style = MaterialTheme.typography.bodySmall,
                                color = EvaColors.CyanGlow,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.pendingConfirmation != null) {
        AlertDialog(
            onDismissRequest = { onConfirmAction(false) },
            containerColor = Color(0xFF0C1252),
            title = { Text("Confirm Action", color = EvaColors.TextPrimary) },
            text = { Text(state.pendingConfirmationPrompt, color = EvaColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { onConfirmAction(true) }) {
                    Text("Confirm", color = EvaColors.CyanGlow)
                }
            },
            dismissButton = {
                TextButton(onClick = { onConfirmAction(false) }) {
                    Text("Cancel", color = EvaColors.TextMuted)
                }
            }
        )
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    val isUser = message.role == MessageRole.USER
    val clipboard = LocalClipboardManager.current
    val timeStr = remember(message.timestampMillis) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(message.timestampMillis))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            EvaMiniRobotAvatar(size = 32.dp, modifier = Modifier.padding(top = 4.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }

        EvaGlassCard(
            modifier = Modifier.widthIn(max = 290.dp),
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 20.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 20.dp
            ),
            backgroundColor = if (isUser) EvaColors.PurplePrimary.copy(alpha = 0.72f) else EvaColors.GlassSurfaceElevated,
            borderColor = if (isUser) EvaColors.PurpleSoft.copy(alpha = 0.75f) else EvaColors.GlassBorder
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = EvaColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = timeStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = EvaColors.TextSecondary,
                        fontSize = 10.sp
                    )
                    if (isUser) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = "Sent",
                            tint = EvaColors.CyanGlow,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy",
                            tint = EvaColors.TextSecondary,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable {
                                    clipboard.setText(AnnotatedString(message.content))
                                }
                        )
                    }
                }
            }
        }
    }
}
