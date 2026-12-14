package com.eva.assistant.feature.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import java.io.File
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eva.assistant.core.ai.EvaAccessibilityBridge
import com.eva.assistant.core.ai.EvaNotificationBus
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.core.model.EvaModelOption
import com.eva.assistant.core.ui.components.EvaGlassCard
import com.eva.assistant.core.ui.components.EvaTopBar
import com.eva.assistant.core.ui.theme.EvaColors

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleBackgroundListening: (Boolean) -> Unit,
    onToggleAutoStartVoice: (Boolean) -> Unit = {},
    onToggleAutoStartBoot: (Boolean) -> Unit = {},
    onSelectLanguage: (EvaLanguage) -> Unit,
    onSelectConnectionMode: (EvaConnectionMode) -> Unit,
    onSelectModel: (EvaModelOption) -> Unit,
    onSelectVoice: (String) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSpeechPitchChange: (Float) -> Unit,
    onTestVoice: () -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleMemory: (Boolean) -> Unit,
    onOpenMemoryManager: () -> Unit,
    onClearAllData: () -> Unit,
    onSaveCustomAiConfig: (String, String, String) -> Unit = { _, _, _ -> },
    onSaveGeminiLiveConfig: (String, String) -> Unit
) {
    val context = LocalContext.current
    val prefs = state.preferences
    val notificationAccess by EvaNotificationBus.isConnected.collectAsStateWithLifecycle()

    var hasMicPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var hasPhonePerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var hasContactsPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val phoneContactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPhonePerm = results[Manifest.permission.CALL_PHONE] ?: hasPhonePerm
        hasContactsPerm = results[Manifest.permission.READ_CONTACTS] ?: hasContactsPerm
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPerm = granted
        if (!granted) {
            onToggleBackgroundListening(false)
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onToggleNotifications(granted)
    }

    val powerManager = context.getSystemService(PowerManager::class.java)
    val isBatteryExempt = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false

    var showLanguageMenu by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }
    var showModelMenu by remember { mutableStateOf(false) }
    var showVoiceMenu by remember { mutableStateOf(false) }

    Scaffold(containerColor = Color.Transparent) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(EvaColors.BackgroundBrush)
                .systemBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                EvaTopBar(
                    versionLabel = prefs.selectedModel.badge,
                    isOnline = state.isOnline,
                    showBackButton = true,
                    onLeadingClick = onBack,
                    onVersionClick = { showModelMenu = true },
                    onNotificationsClick = {}
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text(
                            text = "EVA Settings",
                            style = MaterialTheme.typography.headlineMedium,
                            color = EvaColors.TextPrimary
                        )
                    }

                    // Wake Word & Background Listening
                    item {
                        SettingsSectionCard(title = "Voice & Wake Word (Hey EVA)") {
                            SwitchRow(
                                title = "Wake Word (\"Hey EVA\")",
                                subtitle = state.wakeWordEngineName,
                                checked = prefs.wakeWordEnabled,
                                onCheckedChange = onToggleWakeWord
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            SwitchRow(
                                title = "Compliant Background Listening",
                                subtitle = "Runs a visible foreground microphone service with Stop button.",
                                checked = prefs.backgroundListeningEnabled,
                                onCheckedChange = { enable ->
                                    if (enable && !hasMicPerm) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        onToggleBackgroundListening(enable)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            SwitchRow(
                                title = "Auto-Start Voice on Launch",
                                subtitle = "Opens the Voice screen and starts listening when EVA launches.",
                                checked = prefs.autoStartVoiceOnLaunch,
                                onCheckedChange = onToggleAutoStartVoice
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            SwitchRow(
                                title = "Auto-Start \"Hey EVA\" After Reboot",
                                subtitle = "Re-arms the wake word on boot; Android 14 may require one tap.",
                                checked = prefs.autoStartWakeWordOnBoot,
                                onCheckedChange = onToggleAutoStartBoot
                            )
                        }
                    }

                    // Voice & Language
                    item {
                        SettingsSectionCard(title = "Female Voice & Language") {
                            Box {
                                ClickableSettingRow(
                                    title = "Preferred Language",
                                    value = prefs.preferredLanguage.displayName,
                                    onClick = { showLanguageMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showLanguageMenu,
                                    onDismissRequest = { showLanguageMenu = false }
                                ) {
                                    EvaLanguage.entries.forEach { lang ->
                                        DropdownMenuItem(
                                            text = { Text(lang.displayName) },
                                            onClick = {
                                                onSelectLanguage(lang)
                                                showLanguageMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Box {
                                ClickableSettingRow(
                                    title = "Female Voice",
                                    value = prefs.selectedVoiceName.ifBlank { "Auto Female (en / hi / ru)" },
                                    onClick = { showVoiceMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showVoiceMenu,
                                    onDismissRequest = { showVoiceMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Auto Female") },
                                        onClick = {
                                            onSelectVoice("")
                                            showVoiceMenu = false
                                        }
                                    )
                                    state.availableFemaleVoices.forEach { vName ->
                                        DropdownMenuItem(
                                            text = { Text(vName) },
                                            onClick = {
                                                onSelectVoice(vName)
                                                showVoiceMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Speaking Speed: ${String.format("%.2fx", prefs.speechRate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = EvaColors.TextSecondary
                            )
                            Slider(
                                value = prefs.speechRate,
                                onValueChange = onSpeechRateChange,
                                valueRange = 0.6f..1.6f,
                                colors = SliderDefaults.colors(
                                    thumbColor = EvaColors.CyanGlow,
                                    activeTrackColor = EvaColors.PurplePrimary
                                )
                            )

                            Text(
                                text = "Voice Pitch: ${String.format("%.2f", prefs.speechPitch)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = EvaColors.TextSecondary
                            )
                            Slider(
                                value = prefs.speechPitch,
                                onValueChange = onSpeechPitchChange,
                                valueRange = 0.8f..1.4f,
                                colors = SliderDefaults.colors(
                                    thumbColor = EvaColors.PinkGlow,
                                    activeTrackColor = EvaColors.PurplePrimary
                                )
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = onTestVoice) {
                                    Text("Test EVA Voice", color = EvaColors.CyanGlow)
                                }
                                TextButton(
                                    onClick = {
                                        val ttsDataIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        val ttsSettingsIntent = Intent("com.android.settings.TTS_SETTINGS").apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        val fallbackIntent = Intent(Settings.ACTION_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { context.startActivity(ttsDataIntent) }
                                            .recoverCatching { context.startActivity(ttsSettingsIntent) }
                                            .recoverCatching { context.startActivity(fallbackIntent) }
                                    }
                                ) {
                                    Text("Download Voice Packs", color = EvaColors.PinkGlow)
                                }
                            }
                        }
                    }

                    // Gemini Live Real-Time Multilingual Voice
                    item {
                        var liveKey by remember(prefs.geminiApiKey) { mutableStateOf(prefs.geminiApiKey) }
                        var liveVoice by remember(prefs.liveVoiceName) { mutableStateOf(prefs.liveVoiceName.ifBlank { "Aoede" }) }
                        var showLiveVoiceMenu by remember { mutableStateOf(false) }
                        var liveSaved by remember { mutableStateOf(false) }
                        val liveVoices = listOf(
                            "Aoede" to "Aoede (Warm Female)",
                            "Kore" to "Kore (Clear Female)",
                            "Leda" to "Leda (Soft Female)",
                            "Zephyr" to "Zephyr (Bright Female)"
                        )

                        SettingsSectionCard(title = "Gemini Live Voice (Auto EN / HI / RU)") {
                            Text(
                                text = "Paste your Google AI Studio Gemini API Key for JARVIS-grade real-time voice that understands & speaks English, Hindi, and Russian automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = EvaColors.TextSecondary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (prefs.geminiApiKey.isNotBlank()) {
                                    "Status: Live Key Active (${prefs.geminiApiKey.take(8)}...)"
                                } else {
                                    "Status: No Live Key saved yet"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (prefs.geminiApiKey.isNotBlank()) EvaColors.OnlineGreen else EvaColors.OfflineAmber
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = liveKey,
                                onValueChange = { liveKey = it; liveSaved = false },
                                label = { Text("Gemini API Key") },
                                placeholder = { Text("AIzaSy...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box {
                                ClickableSettingRow(
                                    title = "EVA Live Female Voice",
                                    value = liveVoices.firstOrNull { it.first == liveVoice }?.second ?: liveVoice,
                                    onClick = { showLiveVoiceMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showLiveVoiceMenu,
                                    onDismissRequest = { showLiveVoiceMenu = false }
                                ) {
                                    liveVoices.forEach { (id, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = {
                                                liveVoice = id
                                                liveSaved = false
                                                showLiveVoiceMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Get API Key", color = EvaColors.CyanGlow)
                                }
                                Button(
                                    onClick = {
                                        onSaveGeminiLiveConfig(liveKey, liveVoice)
                                        liveSaved = true
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = EvaColors.PurplePrimary),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (liveSaved) "Live Key Saved!" else "Save Live Key", color = Color.White)
                                }
                            }
                        }
                    }

                    // Gemini & Hybrid AI Configuration
                    item {
                        SettingsSectionCard(title = "Gemini AI & Offline Mode") {
                            Box {
                                ClickableSettingRow(
                                    title = "Connection Mode",
                                    value = prefs.connectionMode.displayName,
                                    onClick = { showModeMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showModeMenu,
                                    onDismissRequest = { showModeMenu = false }
                                ) {
                                    EvaConnectionMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = { Text(mode.displayName) },
                                            onClick = {
                                                onSelectConnectionMode(mode)
                                                showModeMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Box {
                                ClickableSettingRow(
                                    title = "Gemini Model",
                                    value = prefs.selectedModel.displayName,
                                    onClick = { showModelMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showModelMenu,
                                    onDismissRequest = { showModelMenu = false }
                                ) {
                                    EvaModelOption.entries.forEach { model ->
                                        DropdownMenuItem(
                                            text = { Text("${model.displayName} (${model.modelId})") },
                                            onClick = {
                                                onSelectModel(model)
                                                showModelMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (state.isFirebaseConfigured) {
                                    "Firebase AI Logic + App Check: Linked"
                                } else {
                                    "Firebase AI Logic: Template google-services.json detected — add your Firebase google-services.json to enable cloud Gemini."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.isFirebaseConfigured) EvaColors.OnlineGreen else EvaColors.OfflineAmber
                            )

                            val clipboardManager = LocalClipboardManager.current
                            var tokenCopied by remember { mutableStateOf(false) }
                            val debugToken = remember {
                                runCatching {
                                    val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
                                    val storeFile = prefsDir.listFiles()?.firstOrNull {
                                        it.name.startsWith("com.google.firebase.appcheck.debug.store.") && it.name.endsWith(".xml")
                                    }
                                    storeFile?.let { file ->
                                        val prefName = file.name.removeSuffix(".xml")
                                        context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                                            .getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
                                    }
                                }.getOrNull()
                            }
                            if (!debugToken.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "App Check Debug Token: $debugToken",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EvaColors.TextSecondary
                                )
                                TextButton(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(debugToken))
                                        tokenCopied = true
                                    }
                                ) {
                                    Text(
                                        text = if (tokenCopied) "Debug Token Copied!" else "Copy App Check Debug Token",
                                        color = EvaColors.CyanGlow
                                    )
                                }
                            }
                        }
                    }

                    // Memory & Notifications
                    item {
                        SettingsSectionCard(title = "Memory & Notifications") {
                            SwitchRow(
                                title = "Remember User-Approved Context",
                                subtitle = "Stores preferences, routines, and notes locally in Room.",
                                checked = prefs.memoryEnabled,
                                onCheckedChange = onToggleMemory
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(onClick = onOpenMemoryManager) {
                                Text("Manage Memories, Notes & Reminders", color = EvaColors.CyanGlow)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            SwitchRow(
                                title = "Notifications & Listening Alerts",
                                subtitle = "Required on Android 13+ for foreground listening control.",
                                checked = prefs.notificationsEnabled,
                                onCheckedChange = { enable ->
                                    if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        onToggleNotifications(enable)
                                    }
                                }
                            )
                        }
                    }

                    // Permissions, Battery Optimization & Privacy
                    item {
                        var proxyUrl by remember(prefs.customAiEndpointUrl) { mutableStateOf(prefs.customAiEndpointUrl) }
                        var proxyKey by remember(prefs.customAiApiKey) { mutableStateOf(prefs.customAiApiKey) }
                        var proxyModel by remember(prefs.customAiModelName) { mutableStateOf(prefs.customAiModelName) }
                        var proxySaved by remember { mutableStateOf(false) }

                        SettingsSectionCard(title = "Russian / Custom AI Proxy (Optional)") {
                            Text(
                                text = "If Google/Gemini is blocked on Russian internet without VPN, add any OpenAI-compatible proxy URL (DeepSeek, YandexGPT proxy, or your own server).",
                                style = MaterialTheme.typography.bodySmall,
                                color = EvaColors.TextSecondary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = proxyUrl,
                                onValueChange = { proxyUrl = it; proxySaved = false },
                                label = { Text("Endpoint URL") },
                                placeholder = { Text("https://api.deepseek.com/v1/chat/completions") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = proxyKey,
                                onValueChange = { proxyKey = it; proxySaved = false },
                                label = { Text("API Key (Optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = proxyModel,
                                onValueChange = { proxyModel = it; proxySaved = false },
                                label = { Text("Model Name") },
                                placeholder = { Text("deepseek-chat") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onSaveCustomAiConfig(proxyUrl, proxyKey, proxyModel)
                                    proxySaved = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EvaColors.PurplePrimary),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (proxySaved) "Proxy Saved!" else "Save Custom AI Proxy", color = Color.White)
                            }
                        }
                    }

                    item {
                        SettingsSectionCard(title = "Permissions, Battery & Privacy") {
                            ClickableSettingRow(
                                title = "Microphone Permission",
                                value = if (hasMicPerm) "Granted" else "Tap to Grant",
                                onClick = {
                                    if (!hasMicPerm) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        context.startActivity(intent)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            ClickableSettingRow(
                                title = "Phone & Contacts (Call & WhatsApp)",
                                value = if (hasPhonePerm && hasContactsPerm) "Granted" else "Tap to Grant",
                                onClick = {
                                    if (!hasPhonePerm || !hasContactsPerm) {
                                        phoneContactsPermLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.CALL_PHONE,
                                                Manifest.permission.READ_CONTACTS
                                            )
                                        )
                                    } else {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        context.startActivity(intent)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            ClickableSettingRow(
                                title = "Notification Access (Read & Summarize)",
                                value = if (notificationAccess) "Connected" else "Tap to Enable",
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        )
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            ClickableSettingRow(
                                title = "Display Over Other Apps (Wake opens Voice)",
                                value = if (Settings.canDrawOverlays(context)) "Allowed" else "Tap to Allow",
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.fromParts("package", context.packageName, null)
                                            )
                                        )
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            ClickableSettingRow(
                                title = "Battery Optimization",
                                value = if (isBatteryExempt) "Unrestricted (Recommended)" else "Tap to Exempt EVA",
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        )
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            ClickableSettingRow(
                                title = "Accessibility Assistant (Optional)",
                                value = if (EvaAccessibilityBridge.isConnected.value) "Enabled" else "Tap to Enable",
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        )
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            ClickableSettingRow(
                                title = "Switch greyed out? (App Restricted)",
                                value = "Open App Info",
                                onClick = {
                                    runCatching {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        context.startActivity(intent)
                                    }
                                }
                            )
                            Text(
                                text = "If EVA shows 'App restricted' in Accessibility: tap Open App Info > ⋮ (top-right) > Allow restricted settings, then turn ON EVA Accessibility.",
                                style = MaterialTheme.typography.bodySmall,
                                color = EvaColors.TextSecondary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onClearAllData,
                                colors = ButtonDefaults.buttonColors(containerColor = EvaColors.ErrorRed.copy(alpha = 0.85f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Clear All Conversations & Memories", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    EvaGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = EvaColors.CyanGlow
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = EvaColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = EvaColors.TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ClickableSettingRow(
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = EvaColors.TextPrimary)
        Text(value, style = MaterialTheme.typography.bodySmall, color = EvaColors.CyanSoft)
    }
}
