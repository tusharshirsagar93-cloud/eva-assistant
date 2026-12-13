package com.eva.assistant.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.eva.assistant.core.model.PromptMode
import com.eva.assistant.core.ui.components.EvaBottomTab
import com.eva.assistant.feature.chat.ChatScreen
import com.eva.assistant.feature.chat.ChatViewModel
import com.eva.assistant.feature.home.HomeDashboardScreen
import com.eva.assistant.feature.home.HomeViewModel
import com.eva.assistant.feature.home.WelcomeScreen
import com.eva.assistant.feature.memory.MemoryScreen
import com.eva.assistant.feature.memory.MemoryViewModel
import com.eva.assistant.feature.settings.SettingsScreen
import com.eva.assistant.feature.settings.SettingsViewModel
import com.eva.assistant.feature.voice.CarModeScreen
import com.eva.assistant.feature.voice.VoiceAssistantScreen
import com.eva.assistant.feature.voice.VoiceViewModel
import com.eva.assistant.service.EvaListeningService

object EvaRoutes {
    const val WELCOME = "welcome"
    const val HOME = "home"
    const val VOICE = "voice"
    const val CAR_MODE = "car_mode"
    const val CHAT = "chat"
    const val MEMORY = "memory"
    const val SETTINGS = "settings"
}

@Composable
fun EvaNavHost(
    wakeTriggerAt: Long,
    autoStartVoiceOnLaunch: Boolean,
    onRequestGoogleSignIn: (onSuccess: (String) -> Unit, onFailure: (String) -> Unit) -> Unit,
    authStatusMessage: String?
) {
    val navController = rememberNavController()
    val homeViewModel: HomeViewModel = hiltViewModel()
    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()

    val startDest = if (homeState.isOnboarded) EvaRoutes.HOME else EvaRoutes.WELCOME
    var autoStartHandled by remember { mutableStateOf(false) }

    // Every "Hey EVA" / ASSIST intent bumps wakeTriggerAt; singleTop no longer swallows it.
    LaunchedEffect(wakeTriggerAt) {
        if (wakeTriggerAt > 0L) {
            navController.navigate(EvaRoutes.VOICE) {
                launchSingleTop = true
            }
        }
    }

    // Optional hands-free launch: land on Voice and start listening once, after onboarding.
    LaunchedEffect(startDest, autoStartVoiceOnLaunch, homeState.isOnboarded) {
        if (!autoStartHandled && autoStartVoiceOnLaunch && homeState.isOnboarded) {
            autoStartHandled = true
            navController.navigate(EvaRoutes.VOICE) {
                launchSingleTop = true
            }
        }
    }

    NavHost(navController = navController, startDestination = startDest) {
        composable(EvaRoutes.WELCOME) {
            WelcomeScreen(
                authStatusMessage = authStatusMessage,
                onContinueWithGoogle = {
                    onRequestGoogleSignIn(
                        { displayName ->
                            homeViewModel.completeGoogleSignIn(displayName)
                            navController.navigate(EvaRoutes.HOME) {
                                popUpTo(EvaRoutes.WELCOME) { inclusive = true }
                            }
                        },
                        {
                            // Keep user informed via authStatusMessage
                        }
                    )
                },
                onContinueAsGuest = {
                    homeViewModel.continueAsGuest()
                    navController.navigate(EvaRoutes.HOME) {
                        popUpTo(EvaRoutes.WELCOME) { inclusive = true }
                    }
                }
            )
        }

        composable(EvaRoutes.HOME) {
            val handleBottomTab: (EvaBottomTab) -> Unit = { tab ->
                when (tab) {
                    EvaBottomTab.HOME -> Unit
                    EvaBottomTab.SEARCH -> navController.navigate(EvaRoutes.MEMORY)
                    EvaBottomTab.CHAT -> navController.navigate(EvaRoutes.CAR_MODE)
                    EvaBottomTab.PROFILE -> navController.navigate(EvaRoutes.SETTINGS)
                }
            }

            HomeDashboardScreen(
                state = homeState,
                onSelectModel = homeViewModel::selectModel,
                onToggleConnectionMode = homeViewModel::toggleConnectionMode,
                onSubmitPrompt = { prompt, mode ->
                    val encoded = android.net.Uri.encode(prompt)
                    navController.navigate("${EvaRoutes.CHAT}?conversationId=-1&prompt=$encoded&mode=${mode.name}")
                },
                onOpenVoiceAssistant = { navController.navigate(EvaRoutes.VOICE) },
                onOpenCarMode = { navController.navigate(EvaRoutes.CAR_MODE) },
                onOpenConversation = { id ->
                    navController.navigate("${EvaRoutes.CHAT}?conversationId=$id")
                },
                onDeleteConversation = homeViewModel::deleteConversation,
                onOpenMemory = { navController.navigate(EvaRoutes.MEMORY) },
                onOpenSettings = { navController.navigate(EvaRoutes.SETTINGS) },
                onToggleReminder = homeViewModel::toggleReminder,
                onTabSelected = handleBottomTab
            )
        }

        composable(EvaRoutes.VOICE) {
            val voiceViewModel: VoiceViewModel = hiltViewModel()
            val voiceState by voiceViewModel.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current

            /*
             * The foreground wake-word service and this screen both need the microphone.
             * Always release it while the user is talking to EVA, then re-arm afterwards
             * only when background listening is enabled.
             */
            androidx.compose.runtime.DisposableEffect(Unit) {
                EvaListeningService.pause(context)
                onDispose {
                    if (homeState.preferences.backgroundListeningEnabled) {
                        EvaListeningService.start(context)
                    }
                }
            }

            LaunchedEffect(wakeTriggerAt) {
                if (wakeTriggerAt > 0L) {
                    voiceViewModel.startListeningInternal()
                }
            }

            LaunchedEffect(voiceState.shouldOpenCarMode) {
                if (voiceState.shouldOpenCarMode) {
                    voiceViewModel.consumeCarModeNavigation()
                    navController.navigate(EvaRoutes.CAR_MODE) {
                        launchSingleTop = true
                    }
                }
            }

            VoiceAssistantScreen(
                state = voiceState,
                onBack = { navController.popBackStack() },
                onAutoStartLive = voiceViewModel::ensureLiveListening,
                onStopVoiceOnLeave = voiceViewModel::stopAllVoice,
                onMicClick = voiceViewModel::onMicButtonPressed,
                onPauseClick = voiceViewModel::togglePause,
                onCycleLanguage = voiceViewModel::cycleLanguage,
                onToggleTranscriptConverter = voiceViewModel::toggleTranscriptConverter,
                onSaveTranscriptNote = voiceViewModel::saveTranscriptAsNote,
                onOpenSettings = { navController.navigate(EvaRoutes.SETTINGS) },
                onOpenCarMode = { navController.navigate(EvaRoutes.CAR_MODE) },
                onSuggestionClick = voiceViewModel::submitPromptDirectly,
                onTabSelected = { tab ->
                    when (tab) {
                        EvaBottomTab.HOME -> navController.navigate(EvaRoutes.HOME) {
                            popUpTo(EvaRoutes.HOME) { inclusive = true }
                        }
                        EvaBottomTab.SEARCH, EvaBottomTab.CHAT ->
                            navController.navigate("${EvaRoutes.CHAT}?conversationId=-1")
                        EvaBottomTab.PROFILE -> navController.navigate(EvaRoutes.SETTINGS)
                    }
                }
            )
        }

        composable(EvaRoutes.CAR_MODE) {
            val voiceViewModel: VoiceViewModel = hiltViewModel()
            val voiceState by voiceViewModel.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current

            androidx.compose.runtime.DisposableEffect(Unit) {
                EvaListeningService.pause(context)
                onDispose {
                    if (homeState.preferences.backgroundListeningEnabled) {
                        EvaListeningService.start(context)
                    }
                }
            }

            CarModeScreen(
                state = voiceState,
                onExitCarMode = { navController.popBackStack() },
                onAutoStartLive = voiceViewModel::ensureLiveListening,
                onStopVoiceOnLeave = voiceViewModel::stopAllVoice,
                onMicClick = voiceViewModel::onMicButtonPressed,
                onPauseClick = voiceViewModel::togglePause,
                onQuickAction = voiceViewModel::runQuickAutomation
            )
        }

        composable(
            route = "${EvaRoutes.CHAT}?conversationId={conversationId}&prompt={prompt}&mode={mode}",
            arguments = listOf(
                navArgument("conversationId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("prompt") { type = NavType.StringType; defaultValue = "" },
                navArgument("mode") { type = NavType.StringType; defaultValue = PromptMode.CHAT.name }
            )
        ) { backStackEntry ->
            val chatViewModel: ChatViewModel = hiltViewModel()
            val chatState by chatViewModel.uiState.collectAsStateWithLifecycle()

            val convId = backStackEntry.arguments?.getLong("conversationId") ?: -1L
            val initialPrompt = backStackEntry.arguments?.getString("prompt").orEmpty()
            val modeName = backStackEntry.arguments?.getString("mode") ?: PromptMode.CHAT.name
            val mode = runCatching { PromptMode.valueOf(modeName) }.getOrDefault(PromptMode.CHAT)

            LaunchedEffect(convId, initialPrompt) {
                if (convId > 0L) {
                    chatViewModel.loadConversation(convId)
                } else if (initialPrompt.isNotBlank()) {
                    chatViewModel.sendMessage(initialPrompt, mode)
                }
            }

            ChatScreen(
                state = chatState,
                onBack = { navController.popBackStack() },
                onSendMessage = { msg -> chatViewModel.sendMessage(msg, mode) },
                onOpenVoice = { navController.navigate(EvaRoutes.VOICE) },
                onConfirmAction = chatViewModel::confirmPendingAction,
                onOpenSettings = { navController.navigate(EvaRoutes.SETTINGS) }
            )
        }

        composable(EvaRoutes.MEMORY) {
            val memoryViewModel: MemoryViewModel = hiltViewModel()
            val memoryState by memoryViewModel.uiState.collectAsStateWithLifecycle()

            MemoryScreen(
                state = memoryState,
                isOnline = homeState.isOnline,
                versionLabel = homeState.preferences.selectedModel.badge,
                onBack = { navController.popBackStack() },
                onSaveMemory = memoryViewModel::saveMemory,
                onUpdateMemory = memoryViewModel::updateMemory,
                onDeleteMemory = memoryViewModel::deleteMemory,
                onDeleteNote = memoryViewModel::deleteNote,
                onToggleReminder = memoryViewModel::toggleReminder,
                onDeleteReminder = memoryViewModel::deleteReminder,
                onClearHistory = memoryViewModel::clearConversationHistory,
                onOpenSettings = { navController.navigate(EvaRoutes.SETTINGS) }
            )
        }

        composable(EvaRoutes.SETTINGS) {
            val settingsViewModel: SettingsViewModel = hiltViewModel()
            val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current

            SettingsScreen(
                state = settingsState,
                onBack = { navController.popBackStack() },
                onToggleWakeWord = settingsViewModel::setWakeWordEnabled,
                onToggleBackgroundListening = { enable ->
                    settingsViewModel.setBackgroundListeningEnabled(enable)
                    if (enable) {
                        EvaListeningService.start(context)
                    } else {
                        EvaListeningService.stop(context)
                    }
                },
                onToggleAutoStartVoice = settingsViewModel::setAutoStartVoiceOnLaunch,
                onToggleAutoStartBoot = settingsViewModel::setAutoStartWakeWordOnBoot,
                onSelectLanguage = settingsViewModel::setLanguage,
                onSelectConnectionMode = settingsViewModel::setConnectionMode,
                onSelectModel = settingsViewModel::setModel,
                onSelectVoice = settingsViewModel::setVoiceName,
                onSpeechRateChange = settingsViewModel::setSpeechRate,
                onSpeechPitchChange = settingsViewModel::setSpeechPitch,
                onTestVoice = settingsViewModel::testFemaleVoice,
                onToggleNotifications = settingsViewModel::setNotificationsEnabled,
                onToggleMemory = settingsViewModel::setMemoryEnabled,
                onOpenMemoryManager = { navController.navigate(EvaRoutes.MEMORY) },
                onClearAllData = settingsViewModel::clearAllPrivacyData,
                onSaveCustomAiConfig = settingsViewModel::setCustomAiConfig,
                onSaveGeminiLiveConfig = settingsViewModel::setGeminiLiveConfig
            )
        }
    }
}
