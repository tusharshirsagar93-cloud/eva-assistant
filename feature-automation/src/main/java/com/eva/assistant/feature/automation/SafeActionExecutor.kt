package com.eva.assistant.feature.automation

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.eva.assistant.core.ai.AccessibilityCommand
import com.eva.assistant.core.ai.AccessibilityTask
import com.eva.assistant.core.ai.AutomationExecutionResult
import com.eva.assistant.core.ai.AutomationRequest
import com.eva.assistant.core.ai.EvaAccessibilityBridge
import com.eva.assistant.core.ai.EvaNotificationBus
import com.eva.assistant.core.ai.ScreenStep
import com.eva.assistant.core.ai.VolumeDirection
import com.eva.assistant.core.data.network.NetworkMonitor
import com.eva.assistant.core.data.preferences.EvaPreferencesRepository
import com.eva.assistant.core.data.repository.EvaDataRepository
import com.eva.assistant.core.model.EvaConnectionMode
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SafeActionExecutor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataRepository: EvaDataRepository,
    private val preferencesRepository: EvaPreferencesRepository,
    private val networkMonitor: NetworkMonitor
) {
    suspend fun execute(
        request: AutomationRequest,
        userConfirmed: Boolean = false,
        languageCode: String? = null
    ): AutomationExecutionResult {
        val isRu = languageCode == "ru"
        return when (request) {
            is AutomationRequest.TellTime -> {
                val locale = if (isRu) Locale("ru", "RU") else Locale.getDefault()
                val pattern = if (isRu) "HH:mm" else "hh:mm a"
                val timeStr = SimpleDateFormat(pattern, locale).format(Date())
                AutomationExecutionResult(
                    true,
                    if (isRu) "Сейчас $timeStr, Босс." else "It's $timeStr, Boss."
                )
            }

            is AutomationRequest.TellDate -> {
                val locale = if (isRu) Locale("ru", "RU") else Locale.getDefault()
                val pattern = if (isRu) "EEEE, d MMMM yyyy" else "EEEE, dd MMMM yyyy"
                val dateStr = SimpleDateFormat(pattern, locale).format(Date())
                AutomationExecutionResult(
                    true,
                    if (isRu) "Сегодня $dateStr, Босс." else "Today is $dateStr, Boss."
                )
            }

            is AutomationRequest.OpenApp -> openApp(request.appName, request.packageHint).let { res ->
                if (isRu && res.success) {
                    res.copy(message = "Открываю ${request.appName}, Босс.")
                } else {
                    res
                }
            }

            is AutomationRequest.CloseApp -> closeApp(request.appName)

            is AutomationRequest.OpenSettings -> openSystemSettings(request.section).let { res ->
                if (isRu && res.success) res.copy(message = "Открываю настройки устройства, Босс.") else res
            }

            is AutomationRequest.AdjustVolume -> adjustMediaVolume(request.direction).let { res ->
                if (!isRu) res else when (request.direction) {
                    VolumeDirection.UP -> res.copy(message = "Громкость увеличена, Босс.")
                    VolumeDirection.DOWN -> res.copy(message = "Громкость уменьшена, Босс.")
                    VolumeDirection.MUTE -> res.copy(message = "Звук выключен, Босс.")
                }
            }

            is AutomationRequest.SaveNote -> {
                dataRepository.saveNote(request.title, request.content)
                AutomationExecutionResult(
                    true,
                    if (isRu) "Заметка сохранена, Босс: \"${request.title}\"." else "Note saved, Boss: \"${request.title}\"."
                )
            }

            is AutomationRequest.CreateReminder -> {
                val cal = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, 1)
                    set(Calendar.HOUR_OF_DAY, request.hour ?: 9)
                    set(Calendar.MINUTE, request.minute ?: 0)
                    set(Calendar.SECOND, 0)
                }
                dataRepository.saveReminder(request.title, cal.timeInMillis)
                val formatted = SimpleDateFormat("EEE, dd MMM 'at' hh:mm a", Locale.getDefault())
                    .format(Date(cal.timeInMillis))
                AutomationExecutionResult(
                    true,
                    if (isRu) "Напоминание создано, Босс: \"${request.title}\"." else "Reminder created for $formatted, Boss: \"${request.title}\"."
                )
            }

            is AutomationRequest.WebSearch -> {
                val url = "https://www.google.com/search?q=${Uri.encode(request.query)}"
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    context.startActivity(intent)
                    AutomationExecutionResult(
                        true,
                        if (isRu) "Ищу \"${request.query}\", Босс." else "Opening search for \"${request.query}\", Boss."
                    )
                }.getOrElse {
                    AutomationExecutionResult(false, "I couldn't open a browser for that search, Boss.")
                }
            }

            is AutomationRequest.SearchYouTube -> searchYouTube(request.query).let { res ->
                if (isRu && res.success) res.copy(message = "Ищу на YouTube: \"${request.query}\", Босс.") else res
            }

            is AutomationRequest.PlayYouTube -> playYouTube(request.query).let { res ->
                if (isRu && res.success) res.copy(message = "Включаю \"${request.query}\" на YouTube, Босс.") else res
            }

            is AutomationRequest.NavigateTo -> navigateTo(request.destination).let { res ->
                if (isRu && res.success) res.copy(message = "Строю маршрут до ${request.destination}, Босс.") else res
            }

            is AutomationRequest.SkipAd -> skipAd()

            is AutomationRequest.TapOnScreen -> tapOnScreen(request.targetText)

            is AutomationRequest.OpenCarMode -> {
                AutomationExecutionResult(
                    true,
                    if (isRu) "Режим автомобиля включён, Босс. Удачной поездки!" else "Car Mode ON, Boss. Safe driving!"
                )
            }

            is AutomationRequest.AccessibilityAction -> runAccessibilityCommand(request.command)

            is AutomationRequest.DraftWhatsApp -> draftWhatsApp(request.recipient, request.message)

            is AutomationRequest.SearchLocalFiles -> searchLocalFiles(request.query)

            is AutomationRequest.SetAlarm -> setAlarm(request.hour, request.minute, request.label).let { res ->
                val alarmHour = request.hour
                val alarmMinute = request.minute
                if (isRu && res.success && alarmHour != null && alarmMinute != null) {
                    val timeLabel = SimpleDateFormat("HH:mm", Locale("ru", "RU")).format(
                        Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, alarmHour.coerceIn(0, 23))
                            set(Calendar.MINUTE, alarmMinute.coerceIn(0, 59))
                        }.time
                    )
                    res.copy(message = "Будильник поставлен на $timeLabel, Босс.")
                } else {
                    res
                }
            }

            is AutomationRequest.OpenUrl -> openUrl(request.url, request.browserPackage)

            is AutomationRequest.RunScreenPlan -> runScreenPlan(request.goal, request.steps)

            is AutomationRequest.ReadNotifications -> {
                val digest = EvaNotificationBus.digest(request.limit)
                AutomationExecutionResult(true, digest)
            }

            is AutomationRequest.SetAutomationFlags -> {
                request.autoStartVoiceOnLaunch?.let { preferencesRepository.setAutoStartVoiceOnLaunch(it) }
                request.autoStartWakeWordOnBoot?.let { preferencesRepository.setAutoStartWakeWordOnBoot(it) }
                AutomationExecutionResult(true, "Auto-start preferences updated, Boss.")
            }

            is AutomationRequest.SetConnectionMode -> setConnectionMode(request.mode)
            is AutomationRequest.SetTorch -> setTorch(request.enabled, isRu)
            is AutomationRequest.MakeCall -> makeCall(request.target, isRu)
            is AutomationRequest.TypeOnScreen -> typeOnScreen(request.text, request.intoHint)
            is AutomationRequest.ReadScreen -> readCurrentScreen()
        }
    }

    private fun playYouTube(query: String): AutomationExecutionResult {
        if (EvaAccessibilityBridge.isConnected.value) {
            val ok = EvaAccessibilityBridge.performTask(AccessibilityTask.PlayYouTube(query))
            if (ok) {
                return AutomationExecutionResult(true, "Playing \"$query\" on YouTube, Boss.")
            }
        }
        return searchYouTube(query)
    }

    private fun closeApp(appName: String): AutomationExecutionResult {
        if (!EvaAccessibilityBridge.isConnected.value) {
            return AutomationExecutionResult(
                false,
                "EVA Accessibility Service is off, Boss. Enable it in Settings to close $appName."
            )
        }
        val ok = EvaAccessibilityBridge.performTask(AccessibilityTask.CloseApp(appName))
        return if (ok) {
            AutomationExecutionResult(true, "Closing $appName from background, Boss.")
        } else {
            AutomationExecutionResult(false, "Couldn't close $appName right now, Boss.")
        }
    }

    private fun skipAd(): AutomationExecutionResult {
        if (!EvaAccessibilityBridge.isConnected.value) {
            return AutomationExecutionResult(
                false,
                "EVA Accessibility Service is off, Boss. Enable it in Settings to skip ads."
            )
        }
        val ok = EvaAccessibilityBridge.performTask(AccessibilityTask.SkipAd)
        return if (ok) {
            AutomationExecutionResult(true, "Ad skipped, Boss.")
        } else {
            AutomationExecutionResult(false, "No Skip Ad button found on screen right now, Boss.")
        }
    }

    private fun tapOnScreen(targetText: String): AutomationExecutionResult {
        if (!EvaAccessibilityBridge.isConnected.value) {
            return AutomationExecutionResult(
                false,
                "EVA Accessibility Service is off, Boss. Enable it in Settings first."
            )
        }
        val ok = EvaAccessibilityBridge.performTask(AccessibilityTask.TapText(targetText))
        return if (ok) {
            AutomationExecutionResult(true, "Tapped \"$targetText\", Boss.")
        } else {
            AutomationExecutionResult(false, "Couldn't find \"$targetText\" on screen, Boss.")
        }
    }

    private fun navigateTo(destination: String): AutomationExecutionResult {
        val uri = Uri.parse("google.navigation:q=${Uri.encode(destination)}")
        val navIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(navIntent)
            AutomationExecutionResult(true, "Starting navigation to $destination, Boss.")
        }.getOrElse {
            val webUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destination)}")
            val fallback = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(fallback)
                AutomationExecutionResult(true, "Opening directions to $destination, Boss.")
            }.getOrElse {
                AutomationExecutionResult(false, "Couldn't launch navigation right now, Boss.")
            }
        }
    }

    private fun searchYouTube(query: String): AutomationExecutionResult {
        val url = "https://www.youtube.com/results?search_query=${Uri.encode(query)}"
        val ytIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(ytIntent)
            AutomationExecutionResult(true, "Searching YouTube for \"$query\", Boss.")
        }.getOrElse {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(fallback)
                AutomationExecutionResult(true, "Opening YouTube search for \"$query\", Boss.")
            }.getOrElse {
                AutomationExecutionResult(false, "Couldn't open YouTube search right now, Boss.")
            }
        }
    }

    private fun runAccessibilityCommand(command: AccessibilityCommand): AutomationExecutionResult {
        if (command == AccessibilityCommand.GO_HOME) {
            val ok = if (EvaAccessibilityBridge.isConnected.value) {
                EvaAccessibilityBridge.perform(command)
            } else {
                false
            }
            if (!ok) {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = runCatching { context.startActivity(homeIntent) }.isSuccess
                return if (launched) {
                    AutomationExecutionResult(true, "Going to Home screen, Boss.")
                } else {
                    AutomationExecutionResult(false, "Couldn't minimize right now, Boss.")
                }
            }
            return AutomationExecutionResult(true, "Going to Home screen, Boss.")
        }
        if (!EvaAccessibilityBridge.isConnected.value) {
            return AutomationExecutionResult(
                false,
                "EVA Accessibility Service is off, Boss. Enable it in Settings > Accessibility Assistant."
            )
        }
        val ok = EvaAccessibilityBridge.perform(command)
        return if (ok) {
            val label = when (command) {
                AccessibilityCommand.GO_BACK -> "Going back, Boss."
                AccessibilityCommand.GO_HOME -> "Going to Home screen, Boss."
                AccessibilityCommand.OPEN_RECENTS -> "Opening recent apps, Boss."
                AccessibilityCommand.SCROLL_DOWN -> "Scrolling down, Boss."
                AccessibilityCommand.SCROLL_UP -> "Scrolling up, Boss."
            }
            AutomationExecutionResult(true, label)
        } else {
            AutomationExecutionResult(false, "Couldn't perform that screen action right now, Boss.")
        }
    }

    private fun setAlarm(hour: Int?, minute: Int?, label: String?): AutomationExecutionResult {
        if (hour == null || minute == null) {
            val setupIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                if (!label.isNullOrBlank() && label != "EVA Alarm") {
                    putExtra(AlarmClock.EXTRA_MESSAGE, label)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(setupIntent)
                AutomationExecutionResult(
                    true,
                    "Opening the alarm screen, Boss. Tell me the time (e.g., 7:30 AM) or save it on screen."
                )
            }.getOrElse {
                val showIntent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(showIntent) }.fold(
                    onSuccess = {
                        AutomationExecutionResult(
                            true,
                            "Opening your Clock alarms, Boss. What time should I set the alarm for?"
                        )
                    },
                    onFailure = {
                        AutomationExecutionResult(
                            false,
                            "No alarm app accepted the request, Boss. Check that the Clock app is enabled and SET_ALARM permission is granted."
                        )
                    }
                )
            }
        }

        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, safeHour)
            putExtra(AlarmClock.EXTRA_MINUTES, safeMinute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!label.isNullOrBlank() && label != "EVA Alarm") {
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val timeLabel = formatClock(safeHour, safeMinute)
        return try {
            context.startActivity(intent)
            AutomationExecutionResult(
                true,
                "Alarm set for $timeLabel, Boss${if (label.isNullOrBlank() || label == "EVA Alarm") "." else " ($label)."}"
            )
        } catch (e: ActivityNotFoundException) {
            // Some ROMs only expose the picker UI; retry without SKIP_UI.
            val fallback = Intent(intent).apply { removeExtra(AlarmClock.EXTRA_SKIP_UI) }
            runCatching { context.startActivity(fallback) }.fold(
                onSuccess = {
                    AutomationExecutionResult(true, "Opening the alarm screen for $timeLabel, Boss. Tap Save to finish.")
                },
                onFailure = {
                    AutomationExecutionResult(
                        false,
                        "No alarm app accepted the request, Boss. Check that the Clock app is enabled and SET_ALARM permission is granted."
                    )
                }
            )
        } catch (e: SecurityException) {
            AutomationExecutionResult(
                false,
                "Android blocked the alarm intent, Boss. Reinstall this build so com.android.alarm.permission.SET_ALARM is registered."
            )
        }
    }

    private fun formatClock(hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
        }
        return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(cal.time)
    }

    private fun openUrl(url: String, browserPackage: String?): AutomationExecutionResult {
        val uri = Uri.parse(url)
        val attempts = buildList {
            if (!browserPackage.isNullOrBlank()) {
                add(Intent(Intent.ACTION_VIEW, uri).setPackage(browserPackage))
            }
            add(Intent(Intent.ACTION_VIEW, uri))
        }
        var lastError: Exception? = null
        for (base in attempts) {
            val intent = Intent(base).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            try {
                context.startActivity(intent)
                val target = if (!browserPackage.isNullOrBlank()) "Chrome" else "your browser"
                return AutomationExecutionResult(true, "Opening ${prettyUrl(url)} in $target, Boss.")
            } catch (e: ActivityNotFoundException) {
                lastError = e
            } catch (e: SecurityException) {
                lastError = e
            }
        }
        return AutomationExecutionResult(
            false,
            "I couldn't open ${prettyUrl(url)}${lastError?.message?.let { " ($it)" } ?: ""}, Boss."
        )
    }

    private fun prettyUrl(url: String): String = url
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .trimEnd('/')

    private fun runScreenPlan(goal: String, steps: List<ScreenStep>): AutomationExecutionResult {
        if (!EvaAccessibilityBridge.isConnected.value) {
            return AutomationExecutionResult(
                false,
                "I need the EVA Accessibility Service to run multi-step tasks, Boss. Enable it in Settings > Accessibility."
            )
        }
        val started = EvaAccessibilityBridge.startPlan(goal, steps)
        return if (started) {
            AutomationExecutionResult(
                true,
                "On it, Boss. Running ${steps.size} steps for: ${goal.take(80)}."
            )
        } else {
            AutomationExecutionResult(false, "I couldn't start that screen task, Boss. Please try again.")
        }
    }

    private fun openApp(appName: String, packageHint: String?): AutomationExecutionResult {
        val pm = context.packageManager
        val normalized = appName.lowercase(Locale.ROOT).trim()
        val knownPackages = mapOf(
            "youtube" to "com.google.android.youtube",
            "chrome" to "com.android.chrome",
            "whatsapp" to "com.whatsapp",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "camera" to "com.android.camera",
            "calculator" to "com.android.calculator",
            "calendar" to "com.android.calendar",
            "clock" to "com.google.android.deskclock",
            "alarm" to "com.google.android.deskclock",
            "alarm clock" to "com.google.android.deskclock",
            "घड़ी" to "com.google.android.deskclock",
            "часы" to "com.google.android.deskclock",
            "files" to "com.google.android.documentsui",
            "contacts" to "com.google.android.contacts",
            "phone" to "com.google.android.dialer",
            "messages" to "com.google.android.apps.messaging",
            "play store" to "com.android.vending",
            "bookmyshow" to "com.bt.bms",
            "book my show" to "com.bt.bms",
            "paytm" to "net.one97.paytm",
            "pay tm" to "net.one97.paytm",
            "phonepe" to "com.phonepe.app",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "google pay" to "com.google.android.apps.nbu.paisa.user",
            "spotify" to "com.spotify.music",
            "jiosaavn" to "com.jio.media.jiobeats",
            "saavn" to "com.jio.media.jiobeats",
            "uber" to "com.ubercab",
            "ola" to "com.olacabs.customer",
            "swiggy" to "in.swiggy.android",
            "zomato" to "com.application.zomato",
            "instagram" to "com.instagram.android",
            "telegram" to "org.telegram.messenger",
            // Hindi Devanagari aliases
            "यूट्यूब" to "com.google.android.youtube",
            "व्हाट्सएप" to "com.whatsapp",
            "वाट्सएप" to "com.whatsapp",
            "मैप" to "com.google.android.apps.maps",
            "मैप्स" to "com.google.android.apps.maps",
            "गूगल मैप" to "com.google.android.apps.maps",
            "गूगल मैप्स" to "com.google.android.apps.maps",
            "क्रोम" to "com.android.chrome",
            "गूगल क्रोम" to "com.android.chrome",
            "इंस्टाग्राम" to "com.instagram.android",
            "टेलीग्राम" to "org.telegram.messenger",
            "स्पॉटिफाई" to "com.spotify.music",
            "पेटीएम" to "net.one97.paytm",
            "फोनपे" to "com.phonepe.app",
            "गूगल पे" to "com.google.android.apps.nbu.paisa.user",
            "बुकमायशो" to "com.bt.bms",
            "कैमरा" to "com.android.camera",
            "कैलकुलेटर" to "com.android.calculator",
            "कैलेंडर" to "com.android.calendar",
            "उबर" to "com.ubercab",
            "ओला" to "com.olacabs.customer",
            "स्विगी" to "in.swiggy.android",
            "ज़ोमैटो" to "com.application.zomato",
            // Russian Cyrillic aliases
            "ютуб" to "com.google.android.youtube",
            "ватсап" to "com.whatsapp",
            "карты" to "com.google.android.apps.maps",
            "хром" to "com.android.chrome",
            "инстаграм" to "com.instagram.android",
            "телеграм" to "org.telegram.messenger",
            "спотифай" to "com.spotify.music",
            "яндекс карты" to "ru.yandex.yandexmaps",
            "навигатор" to "ru.yandex.yandexnavi"
        )
        val webFallbacks = mapOf(
            "bookmyshow" to "https://in.bookmyshow.com",
            "book my show" to "https://in.bookmyshow.com",
            "paytm" to "https://paytm.com",
            "amazon" to "https://www.amazon.in",
            "flipkart" to "https://www.flipkart.com",
            "myntra" to "https://www.myntra.com",
            "youtube" to "https://www.youtube.com",
            "spotify" to "https://open.spotify.com",
            "zomato" to "https://www.zomato.com",
            "swiggy" to "https://www.swiggy.com"
        )

        val pkg = packageHint ?: knownPackages[normalized]
        if (pkg != null) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                return AutomationExecutionResult(true, "Opening $appName, Boss.")
            }
        }

        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val compactTarget = normalized.replace(" ", "")
        val match = apps.firstOrNull {
            val label = it.loadLabel(pm).toString()
            label.contains(appName, ignoreCase = true) ||
                label.replace(" ", "").contains(compactTarget, ignoreCase = true)
        }
        if (match != null) {
            val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return AutomationExecutionResult(true, "Opening ${match.loadLabel(pm)}, Boss.")
            }
        }

        val webUrl = webFallbacks[normalized]
        if (webUrl != null) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching { context.startActivity(webIntent) }.isSuccess
            if (opened) {
                return AutomationExecutionResult(true, "$appName app isn't installed, opening $appName in browser, Boss.")
            }
        }

        return AutomationExecutionResult(false, "I couldn't find $appName installed on your device, Boss.")
    }

    private fun openSystemSettings(section: String?): AutomationExecutionResult {
        val action = when (section?.lowercase(Locale.ROOT)) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "battery" -> Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
            "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return runCatching {
            val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(intent)
            AutomationExecutionResult(true, "Opening device settings, Boss.")
        }.getOrElse {
            AutomationExecutionResult(false, "Unable to open device settings right now, Boss.")
        }
    }

    private fun adjustMediaVolume(direction: VolumeDirection): AutomationExecutionResult {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val flag = AudioManager.FLAG_SHOW_UI
        return when (direction) {
            VolumeDirection.UP -> {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, flag)
                AutomationExecutionResult(true, "Media volume increased, Boss.")
            }
            VolumeDirection.DOWN -> {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, flag)
                AutomationExecutionResult(true, "Media volume decreased, Boss.")
            }
            VolumeDirection.MUTE -> {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, flag)
                AutomationExecutionResult(true, "Media volume muted, Boss.")
            }
        }
    }

    private fun setTorch(enabled: Boolean, isRu: Boolean): AutomationExecutionResult {
        val camManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return AutomationExecutionResult(false, "Camera hardware is not available on this device, Boss.")
        val torchCameraId = runCatching {
            camManager.cameraIdList.firstOrNull { id ->
                val chars = camManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val lens = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && lens == CameraCharacteristics.LENS_FACING_BACK
            } ?: camManager.cameraIdList.firstOrNull { id ->
                camManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
        if (torchCameraId == null) {
            return AutomationExecutionResult(false, "No flashlight hardware found on this device, Boss.")
        }
        return runCatching {
            camManager.setTorchMode(torchCameraId, enabled)
            val msg = when {
                isRu && enabled -> "Фонарик включён, Босс."
                isRu && !enabled -> "Фонарик выключен, Босс."
                enabled -> "Torch ON hai, Boss."
                else -> "Torch OFF kar diya, Boss."
            }
            AutomationExecutionResult(true, msg)
        }.getOrElse { e ->
            AutomationExecutionResult(false, "Torch toggle failed (${e.localizedMessage ?: "camera busy"}), Boss.")
        }
    }

    private fun typeOnScreen(text: String, intoHint: String?): AutomationExecutionResult {
        if (!EvaAccessibilityBridge.isConnected.value) {
            return AutomationExecutionResult(
                false,
                "EVA Accessibility Service is off, Boss. Enable it in Settings to type on screen."
            )
        }
        val ok = EvaAccessibilityBridge.performTask(AccessibilityTask.TypeText(text, intoHint))
        return if (ok) {
            AutomationExecutionResult(true, "Typed "$text" on screen, Boss.")
        } else {
            AutomationExecutionResult(false, "Couldn't find a text input box on screen, Boss.")
        }
    }

    private fun readCurrentScreen(): AutomationExecutionResult {
        if (!EvaAccessibilityBridge.isConnected.value) {
            return AutomationExecutionResult(
                false,
                "EVA Accessibility Service is off, Boss. Enable it in Settings to read the screen."
            )
        }
        val text = EvaAccessibilityBridge.captureScreen(3_500)
        return if (text.isBlank()) {
            AutomationExecutionResult(false, "Screen text couldn't be read right now, Boss.")
        } else {
            AutomationExecutionResult(true, "On screen: ${text.take(600)}")
        }
    }

    private fun extractDirectPhoneNumber(raw: String): String? {
        val cleaned = raw.trim().replace(Regex("[\\s\\-()]"), "")
        val digits = cleaned.filter { it.isDigit() }
        return if (digits.length >= 3 && cleaned.all { it.isDigit() || it == "+"[0] }) cleaned else null
    }

    private fun lookupContactPhone(name: String): Pair<String, String>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val q = name.trim()
        if (q.isEmpty()) return null
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        return runCatching {
            var exact: Pair<String, String>? = null
            var partial: Pair<String, String>? = null
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$q%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameIdx).orEmpty()
                    val num = cursor.getString(numIdx).orEmpty().trim()
                    if (num.isNotEmpty()) {
                        if (displayName.equals(q, ignoreCase = true)) {
                            exact = displayName to num
                            break
                        } else if (partial == null) {
                            partial = displayName to num
                        }
                    }
                }
            }
            exact ?: partial
        }.getOrNull()
    }

    private fun makeCall(target: String, isRu: Boolean): AutomationExecutionResult {
        val cleanTarget = target.trim()
        if (cleanTarget.isEmpty()) {
            return AutomationExecutionResult(false, "Please tell me the contact name or phone number to call, Boss.")
        }
        val directNumber = extractDirectPhoneNumber(cleanTarget)
        val hasContactsPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        val resolved = if (directNumber != null) {
            cleanTarget to directNumber
        } else {
            if (!hasContactsPerm) {
                return AutomationExecutionResult(
                    false,
                    "Contacts permission needed to call "$cleanTarget", Boss. Settings > Permissions > Phone & Contacts grant karo."
                )
            }
            lookupContactPhone(cleanTarget)
                ?: return AutomationExecutionResult(
                    false,
                    "Contact "$cleanTarget" phonebook mein nahi mila, Boss."
                )
        }

        val (label, number) = resolved
        val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(number)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val msg = when {
                isRu && hasCallPerm -> "Звоню $label ($number), Босс."
                isRu -> "Открываю набор номера $label ($number), Босс."
                hasCallPerm -> "Calling $label ($number), Boss."
                else -> "Dialer khol diya $label ($number) ke liye, Boss. (Direct call ke liye Settings mein Phone permission do.)"
            }
            AutomationExecutionResult(true, msg)
        }.getOrElse {
            AutomationExecutionResult(false, "Couldn't start the call to $label, Boss.")
        }
    }

    private fun draftWhatsApp(recipient: String?, message: String): AutomationExecutionResult {
        val target = recipient?.trim().takeIf { !it.isNullOrBlank() }
        val msgText = message.trim()
        if (target != null) {
            val directNum = extractDirectPhoneNumber(target)
            val phoneRaw = directNum ?: lookupContactPhone(target)?.second
            if (phoneRaw != null) {
                var digits = phoneRaw.filter { it.isDigit() }
                if (digits.length == 10) digits = "91$digits"
                if (digits.length >= 10) {
                    val encodedMsg = if (msgText.isNotEmpty()) "&text=${Uri.encode(msgText)}" else ""
                    val url = "https://api.whatsapp.com/send?phone=$digits$encodedMsg"
                    val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        setPackage("com.whatsapp")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val opened = runCatching { context.startActivity(waIntent) }.isSuccess ||
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        }.isSuccess
                    if (opened) {
                        return AutomationExecutionResult(
                            true,
                            if (msgText.isNotEmpty()) {
                                "WhatsApp chat khol ke "$msgText" type kar diya $target ke liye, Boss."
                            } else {
                                "Opening WhatsApp chat with $target, Boss."
                            }
                        )
                    }
                }
            }
            if (EvaAccessibilityBridge.isConnected.value) {
                val ok = EvaAccessibilityBridge.performTask(AccessibilityTask.DraftWhatsApp(target, msgText))
                if (ok) {
                    return AutomationExecutionResult(
                        true,
                        "WhatsApp mein "$target" search karke message type kar rahi hoon, Boss."
                    )
                }
            }
            if (directNum == null && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return AutomationExecutionResult(
                    false,
                    ""$target" ke liye Settings > Permissions > Phone & Contacts ya Accessibility ON karo, Boss."
                )
            }
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            `package` = "com.whatsapp"
            putExtra(Intent.EXTRA_TEXT, msgText)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            AutomationExecutionResult(true, "Opened WhatsApp with your draft message, Boss.")
        }.getOrElse {
            AutomationExecutionResult(false, "WhatsApp is not installed or couldn't be opened, Boss.")
        }
    }

    private fun searchLocalFiles(query: String): AutomationExecutionResult {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val hasPerm = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            return AutomationExecutionResult(
                false,
                "Storage/Media permission is needed to search local files, Boss. You can grant it in Settings."
            )
        }

        val results = mutableListOf<String>()
        val projection = arrayOf(MediaStore.Files.FileColumns.DISPLAY_NAME)
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%$query%")
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            projection,
            selection,
            args,
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            while (cursor.moveToNext() && results.size < 5) {
                cursor.getString(nameIdx)?.let { results.add(it) }
            }
        }
        return if (results.isEmpty()) {
            AutomationExecutionResult(true, "No local files matched \"$query\", Boss.")
        } else {
            AutomationExecutionResult(
                true,
                "Found ${results.size} file(s) matching \"$query\": ${results.joinToString(", ")}"
            )
        }
    }

    private suspend fun setConnectionMode(mode: EvaConnectionMode): AutomationExecutionResult {
        preferencesRepository.setConnectionMode(mode)
        return if (mode == EvaConnectionMode.OFFLINE_ONLY) {
            AutomationExecutionResult(true, "Offline mode is now ON, Boss. Using local commands only.")
        } else {
            if (networkMonitor.isCurrentlyOnline()) {
                AutomationExecutionResult(true, "Online mode is now ON, Boss. Gemini AI is ready!")
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        val panelIntent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(panelIntent)
                    }
                }
                AutomationExecutionResult(
                    true,
                    "Online mode is ON, Boss, but your internet is off. Please enable Wi-Fi or Mobile Data in the panel."
                )
            }
        }
    }
}
