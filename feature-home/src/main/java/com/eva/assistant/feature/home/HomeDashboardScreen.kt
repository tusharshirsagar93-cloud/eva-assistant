package com.eva.assistant.feature.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eva.assistant.core.model.ConversationSummary
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.EvaConstants
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.model.PromptMode
import com.eva.assistant.core.ui.components.EvaAuroraWave
import com.eva.assistant.core.ui.components.EvaBottomNavBar
import com.eva.assistant.core.ui.components.EvaBottomTab
import com.eva.assistant.core.ui.components.EvaGlassCard
import com.eva.assistant.core.ui.components.EvaTopBar
import com.eva.assistant.core.ui.theme.EvaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class FeatureCardData(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val mode: PromptMode,
    val seedPrompt: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDashboardScreen(
    state: HomeUiState,
    onSelectModel: (EvaModelOption) -> Unit,
    onToggleConnectionMode: () -> Unit = {},
    onSubmitPrompt: (String, PromptMode) -> Unit,
    onOpenVoiceAssistant: () -> Unit,
    onOpenCarMode: () -> Unit = {},
    onOpenConversation: (Long) -> Unit,
    onDeleteConversation: (Long) -> Unit,
    onOpenMemory: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleReminder: (Long, Boolean) -> Unit,
    onTabSelected: (EvaBottomTab) -> Unit
) {
    var queryText by remember { mutableStateOf("") }
    var activeMode by remember { mutableStateOf(PromptMode.CHAT) }
    var showModelMenu by remember { mutableStateOf(false) }
    var showDrawerSheet by remember { mutableStateOf(false) }
    var showRemindersSheet by remember { mutableStateOf(false) }
    var showQuickActionsSheet by remember { mutableStateOf(false) }

    val featureCards = remember {
        listOf(
            FeatureCardData(
                title = "Research",
                subtitle = "Generate and refine content instantly",
                icon = Icons.Outlined.Description,
                mode = PromptMode.RESEARCH,
                seedPrompt = "Help me research "
            ),
            FeatureCardData(
                title = "Visualise",
                subtitle = "Create or edit visuals in seconds",
                icon = Icons.Outlined.Image,
                mode = PromptMode.VISUALISE,
                seedPrompt = "Help me visualise "
            ),
            FeatureCardData(
                title = "Analyse",
                subtitle = "Analyze data with AI power",
                icon = Icons.Outlined.Analytics,
                mode = PromptMode.ANALYSE,
                seedPrompt = "Analyse this for me: "
            )
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            EvaBottomNavBar(
                selectedTab = EvaBottomTab.HOME,
                onTabSelected = onTabSelected,
                onCenterOrbClick = onOpenVoiceAssistant
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(EvaColors.BackgroundBrush)
                .systemBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            EvaAuroraWave(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .padding(top = 24.dp),
                alpha = 0.55f
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    Box {
                        EvaTopBar(
                            versionLabel = if (state.isOnline) {
                                state.preferences.selectedModel.badge
                            } else {
                                "Offline Mode"
                            },
                            isOnline = state.isOnline,
                            showBackButton = false,
                            onLeadingClick = { showDrawerSheet = true },
                            onVersionClick = { showModelMenu = true },
                            onNotificationsClick = { showRemindersSheet = true }
                        )
                        Box(modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp)) {
                            DropdownMenu(
                                expanded = showModelMenu,
                                onDismissRequest = { showModelMenu = false }
                            ) {
                                EvaModelOption.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text("${option.displayName} (${option.badge})")
                                        },
                                        onClick = {
                                            onSelectModel(option)
                                            showModelMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Greeting
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        val isRussian = state.preferences.preferredLanguage == EvaLanguage.RUSSIAN
                        Text(
                            text = if (isRussian) "Привет, ${state.preferences.userName} 👋" else "Hello ${state.preferences.userName} 👋",
                            style = MaterialTheme.typography.headlineMedium,
                            color = EvaColors.TextPrimary
                        )
                        Text(
                            text = if (isRussian) "Чем я могу помочь сегодня?" else "How can I help you today?",
                            style = MaterialTheme.typography.bodyMedium,
                            color = EvaColors.TextSecondary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        val isForcedOffline = state.preferences.connectionMode == EvaConnectionMode.OFFLINE_ONLY
                        val effectiveOnline = state.isOnline && !isForcedOffline
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onToggleConnectionMode),
                            shape = RoundedCornerShape(50),
                            color = EvaColors.GlassSurface,
                            border = BorderStroke(
                                1.dp,
                                if (effectiveOnline) EvaColors.OnlineGreen.copy(alpha = 0.5f)
                                else EvaColors.OfflineAmber.copy(alpha = 0.6f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (effectiveOnline) EvaColors.OnlineGreen
                                            else EvaColors.OfflineAmber
                                        )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        isForcedOffline -> "Offline Mode (Tap to switch Online)"
                                        state.isOnline -> "Online • ${state.preferences.selectedModel.displayName}"
                                        else -> "Offline • No Internet"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EvaColors.TextPrimary
                                )
                            }
                        }
                    }
                }

                // Glassmorphic AI Chat Input Card
                item {
                    EvaGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(24.dp),
                        backgroundColor = EvaColors.GlassSurfaceElevated,
                        borderColor = EvaColors.GlassBorderBright
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = EvaColors.TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (queryText.isEmpty()) {
                                        Text(
                                            text = when (activeMode) {
                                                PromptMode.WRITE -> "What should I write for you, Boss?"
                                                PromptMode.SEARCH -> "Search web or local files..."
                                                else -> "Ask anything..."
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = EvaColors.TextMuted
                                        )
                                    }
                                    BasicTextField(
                                        value = queryText,
                                        onValueChange = { queryText = it },
                                        textStyle = TextStyle(
                                            color = EvaColors.TextPrimary,
                                            fontSize = 15.sp
                                        ),
                                        cursorBrush = SolidColor(EvaColors.CyanGlow),
                                        maxLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(EvaColors.ButtonGradient)
                                        .clickable {
                                            val text = queryText.trim()
                                            if (text.isNotEmpty()) {
                                                queryText = ""
                                                onSubmitPrompt(text, activeMode)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Send",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // + Quick Action button
                                    Surface(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable { showQuickActionsSheet = true },
                                        shape = CircleShape,
                                        color = EvaColors.GlassSurface,
                                        border = BorderStroke(1.dp, EvaColors.GlassBorder)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = "Quick Actions",
                                                tint = EvaColors.TextPrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    ModePillChip(
                                        label = "Write",
                                        icon = Icons.Rounded.Edit,
                                        selected = activeMode == PromptMode.WRITE,
                                        onClick = {
                                            activeMode = if (activeMode == PromptMode.WRITE) {
                                                PromptMode.CHAT
                                            } else {
                                                PromptMode.WRITE
                                            }
                                        }
                                    )

                                    ModePillChip(
                                        label = "Search",
                                        icon = Icons.Outlined.Language,
                                        selected = activeMode == PromptMode.SEARCH,
                                        onClick = {
                                            activeMode = if (activeMode == PromptMode.SEARCH) {
                                                PromptMode.CHAT
                                            } else {
                                                PromptMode.SEARCH
                                            }
                                        }
                                    )
                                }

                                // Mic button -> Screen 3 Voice Assistant
                                Surface(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .clickable(onClick = onOpenVoiceAssistant),
                                    shape = CircleShape,
                                    color = EvaColors.GlassSurface,
                                    border = BorderStroke(1.dp, EvaColors.CyanGlow.copy(alpha = 0.45f))
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Voice Assistant",
                                            tint = EvaColors.TextPrimary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3x2 Quick Actions Glass Grid (matching target theme)
                item {
                    val isRussian = state.preferences.preferredLanguage == EvaLanguage.RUSSIAN
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isRussian) "Быстрые действия" else "Quick Actions",
                                style = MaterialTheme.typography.titleMedium,
                                color = EvaColors.TextPrimary
                            )
                            Text(
                                text = if (isRussian) "Авто режим" else "Car Mode",
                                style = MaterialTheme.typography.labelMedium,
                                color = EvaColors.CyanGlow,
                                modifier = Modifier.clickable(onClick = onOpenCarMode)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            QuickActionTile(
                                title = if (isRussian) "AI Чат" else "AI Chat",
                                icon = Icons.Outlined.AutoAwesome,
                                accent = EvaColors.PurpleSoft,
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitPrompt(if (isRussian) "Привет EVA, давай пообщаемся" else "Hi EVA, let's chat", PromptMode.CHAT) }
                            )
                            QuickActionTile(
                                title = if (isRussian) "Авто режим" else "Car Mode",
                                icon = Icons.Rounded.DirectionsCar,
                                accent = EvaColors.CyanGlow,
                                modifier = Modifier.weight(1f),
                                onClick = onOpenCarMode
                            )
                            QuickActionTile(
                                title = if (isRussian) "Кратко" else "Summarize",
                                icon = Icons.Rounded.Edit,
                                accent = EvaColors.OnlineGreen,
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitPrompt(if (isRussian) "Сделай краткое резюме" else "Summarize my key points clearly", PromptMode.ANALYSE) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            QuickActionTile(
                                title = if (isRussian) "Перевод" else "Translate",
                                icon = Icons.Rounded.Translate,
                                accent = EvaColors.CyanSoft,
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitPrompt(if (isRussian) "Переведи текст на русский и хинди" else "Translate this text cleanly", PromptMode.WRITE) }
                            )
                            QuickActionTile(
                                title = if (isRussian) "Письмо" else "Write Email",
                                icon = Icons.Rounded.Email,
                                accent = EvaColors.PurplePrimary,
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitPrompt(if (isRussian) "Напиши деловое письмо" else "Write a professional email", PromptMode.WRITE) }
                            )
                            QuickActionTile(
                                title = if (isRussian) "Код" else "Code Helper",
                                icon = Icons.Rounded.Code,
                                accent = EvaColors.PinkGlow,
                                modifier = Modifier.weight(1f),
                                onClick = { onSubmitPrompt(if (isRussian) "Помоги с кодом" else "Help me write clean code", PromptMode.ANALYSE) }
                            )
                        }
                    }
                }

                // History section
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "History",
                            style = MaterialTheme.typography.titleMedium,
                            color = EvaColors.TextPrimary
                        )
                        Text(
                            text = "See all",
                            style = MaterialTheme.typography.labelMedium,
                            color = EvaColors.TextSecondary,
                            modifier = Modifier.clickable {
                                onTabSelected(EvaBottomTab.CHAT)
                            }
                        )
                    }
                }

                if (state.conversations.isEmpty()) {
                    item {
                        EvaGlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                            onClick = { onSubmitPrompt("Yes Boss, I'm ready! Introduce yourself.", PromptMode.CHAT) }
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = EvaColors.PurpleSoft,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Start your first conversation with EVA",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = EvaColors.TextPrimary
                                    )
                                    Text(
                                        text = "Tap here or say \"Hey EVA\" in Voice mode",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = EvaColors.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                } else {
                    items(state.conversations.take(5), key = { it.id }) { convo ->
                        HistoryRowCard(
                            conversation = convo,
                            onClick = { onOpenConversation(convo.id) },
                            onDelete = { onDeleteConversation(convo.id) }
                        )
                    }
                }
            }
        }
    }

    if (showDrawerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDrawerSheet = false },
            containerColor = Color(0xFF0A0F45)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "EVA Menu",
                    style = MaterialTheme.typography.titleMedium,
                    color = EvaColors.TextPrimary
                )
                DrawerActionRow("Voice Assistant (Hey EVA)") {
                    showDrawerSheet = false
                    onOpenVoiceAssistant()
                }
                DrawerActionRow("Car Driving Mode (Hands-Free)") {
                    showDrawerSheet = false
                    onOpenCarMode()
                }
                DrawerActionRow("Memory, Notes & Reminders") {
                    showDrawerSheet = false
                    onOpenMemory()
                }
                DrawerActionRow("Settings & Permissions") {
                    showDrawerSheet = false
                    onOpenSettings()
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showRemindersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRemindersSheet = false },
            containerColor = Color(0xFF0A0F45)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Reminders & Alerts",
                    style = MaterialTheme.typography.titleMedium,
                    color = EvaColors.TextPrimary
                )
                if (state.reminders.isEmpty()) {
                    Text(
                        text = "No active reminders yet, Boss. Try saying \"Hey EVA, create a reminder for tomorrow\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = EvaColors.TextSecondary
                    )
                } else {
                    state.reminders.forEach { reminder ->
                        EvaGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onToggleReminder(reminder.id, !reminder.isCompleted) }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = if (reminder.isCompleted) EvaColors.OnlineGreen else EvaColors.TextMuted
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = reminder.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = EvaColors.TextPrimary
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showQuickActionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQuickActionsSheet = false },
            containerColor = Color(0xFF0A0F45)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Quick Commands for Boss",
                    style = MaterialTheme.typography.titleMedium,
                    color = EvaColors.TextPrimary
                )
                val quickCommands = listOf(
                    "Open YouTube",
                    "What time is it?",
                    "Create a reminder for tomorrow",
                    "Save a note: Project EVA review",
                    "Increase media volume"
                )
                quickCommands.forEach { cmd ->
                    DrawerActionRow(cmd) {
                        showQuickActionsSheet = false
                        onSubmitPrompt(cmd, PromptMode.CHAT)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ModePillChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) EvaColors.PurplePrimary.copy(alpha = 0.45f) else EvaColors.GlassSurface,
        border = BorderStroke(1.dp, if (selected) EvaColors.CyanGlow else EvaColors.GlassBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = EvaColors.TextPrimary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = EvaColors.TextPrimary
            )
        }
    }
}

@Composable
private fun HistoryRowCard(
    conversation: ConversationSummary,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val timeText = remember(conversation.updatedAtMillis) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(conversation.updatedAtMillis))
    }

    EvaGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp),
        shape = RoundedCornerShape(16.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = null,
                tint = EvaColors.TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = conversation.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = EvaColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = EvaColors.TextMuted
                )
            }
            Box {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Options",
                    tint = EvaColors.TextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { showMenu = true }
                )
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = {
                            showMenu = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerActionRow(label: String, onClick: () -> Unit) {
    EvaGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        onClick = onClick
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = EvaColors.TextPrimary,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    EvaGlassCard(
        modifier = modifier.height(94.dp),
        shape = RoundedCornerShape(18.dp),
        backgroundColor = EvaColors.GlassSurface,
        borderColor = EvaColors.GlassBorder,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = EvaColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
