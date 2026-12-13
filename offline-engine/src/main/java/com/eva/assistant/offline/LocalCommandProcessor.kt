package com.eva.assistant.offline

import com.eva.assistant.core.ai.AccessibilityCommand
import com.eva.assistant.core.ai.AutomationRequest
import com.eva.assistant.core.ai.EvaActionTagParser
import com.eva.assistant.core.ai.EvaUrlResolver
import com.eva.assistant.core.ai.OfflineAiEngine
import com.eva.assistant.core.ai.OfflineResponse
import com.eva.assistant.core.ai.ScreenKey
import com.eva.assistant.core.ai.ScreenStep
import com.eva.assistant.core.ai.VolumeDirection
import com.eva.assistant.core.model.EvaConnectionMode
import com.eva.assistant.core.model.EvaLanguage
import com.eva.assistant.feature.automation.SafeActionExecutor
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalCommandProcessor @Inject constructor(
    private val actionExecutor: SafeActionExecutor
) : OfflineAiEngine {

    fun parseAutomationCommand(rawInput: String): AutomationRequest? {
        val cleaned = rawInput
            .replace(Regex("(?i)^((hello|hi|hey|ok)\\s+)?(eva|ईवा|इवा)[,\\s]*"), "")
            .trim()
        val lower = cleaned.lowercase(Locale.ROOT)

        // Deterministic, high-confidence device intents are resolved before the generic
        // patterns below so "8:30 ka alarm" never degrades into "open Clock".
        parseAlarmCommand(cleaned, lower)?.let { return it }
        // Chained goals ("open Chrome and search X") must win over the single URL intent.
        parseScreenPlanCommand(cleaned, lower)?.let { return it }
        parseOpenUrlCommand(cleaned, lower)?.let { return it }
        parseNotificationCommand(lower)?.let { return it }

        return when {
            lower.contains("car mode") || lower.contains("driving mode") ||
                lower.contains("कार मोड") || lower.contains("गाड़ी मोड") || lower.contains("режим машины") || lower.contains("режим авто") ->
                AutomationRequest.OpenCarMode

            lower.contains("skip ad") || lower.contains("skip ads") ||
                lower.contains("ad skip") || lower.contains("add skip") ||
                lower.contains("विज्ञापन छोड़ो") || lower.contains("пропусти рекламу") || lower.contains("пропустить рекламу") ->
                AutomationRequest.SkipAd

            lower.contains("offline mode") || lower == "go offline" ||
                lower.contains("offline ho jao") || lower.contains("offline karo") ||
                lower.contains("ऑफलाइन करो") || lower.contains("ऑफलाइन हो जाओ") || lower.contains("офлайн") ->
                AutomationRequest.SetConnectionMode(EvaConnectionMode.OFFLINE_ONLY)

            lower.contains("online mode") || lower == "go online" ||
                lower.contains("online ho jao") || lower.contains("online karo") ||
                lower.contains("ऑनलाइन करो") || lower.contains("ऑनलाइन हो जाओ") || lower.contains("онлайн") ->
                AutomationRequest.SetConnectionMode(EvaConnectionMode.AUTO)

            // Guard against "paytm" being misheard or confused with "time"
            lower == "paytm" || lower == "pay tm" ->
                AutomationRequest.OpenApp("Paytm")

            lower.contains("what time") || lower.contains("time is it") ||
                lower.contains("time batao") || lower.contains("kitne baje") || lower.contains("samay") ||
                lower.contains("कितने बजे") || lower.contains("समय") ||
                lower.contains("टाइम") || lower.contains("который час") || lower.contains("сколько времени") ->
                AutomationRequest.TellTime

            lower.contains("what date") || lower.contains("today's date") ||
                lower.contains("aaj ki tareekh") || lower.contains("tareekh") ||
                lower.contains("tarikh") || lower.contains("तारीख") ||
                lower.contains("aaj ki date") || lower.contains("date kya") ||
                lower.contains("date kaun") || lower.contains("kaun sa day") ||
                lower.contains("kaun sa din") || lower.contains("aaj kya din") ||
                lower.contains("कौन सा दिन") || lower.contains("आज क्या दिन") || lower.contains("какое сегодня число") ||
                lower.contains("какая сегодня дата") || lower.contains("какой сегодня день") ||
                lower == "date" ->
                AutomationRequest.TellDate

            // Targeted app close (never "Clear all")
            lower.contains("background se") && (lower.contains("nikalo") || lower.contains("hatao") || lower.contains("band")) ||
                lower.endsWith(" band karo") || lower.endsWith(" बंद करो") ||
                lower.startsWith("close ") || lower.startsWith("закрой ") -> {
                val appName = cleaned
                    .replace(Regex("(?i)(background\\s+se|nikalo|hatao|band\\s+karo|बंद\\s+करो|close|закрой)"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (appName.isNotEmpty()) AutomationRequest.CloseApp(appName) else null
            }

            // Accessibility navigation commands
            lower == "go back" || lower == "back" || lower.contains("peeche jao") || lower.contains("wapas jao") || lower == "назад" ->
                AutomationRequest.AccessibilityAction(AccessibilityCommand.GO_BACK)

            lower == "go home" || lower == "home screen" || lower.contains("home jao") || lower.contains("होम स्क्रीन") ||
                lower.contains("minimize") || lower.contains("मिनिमाइज़") || lower.contains("मिनिमाइज") ||
                lower.contains("बाहर निकलो") || lower == "домой" || lower == "сверни" ->
                AutomationRequest.AccessibilityAction(AccessibilityCommand.GO_HOME)

            lower.contains("recent apps") || lower.contains("recents") ->
                AutomationRequest.AccessibilityAction(AccessibilityCommand.OPEN_RECENTS)

            lower.contains("scroll down") || lower.contains("neeche scroll") ->
                AutomationRequest.AccessibilityAction(AccessibilityCommand.SCROLL_DOWN)

            lower.contains("scroll up") || lower.contains("upar scroll") ->
                AutomationRequest.AccessibilityAction(AccessibilityCommand.SCROLL_UP)

            // Navigation / Car Maps (English, Hinglish, Hindi Devanagari, Russian)
            lower.startsWith("navigate to ") || lower.startsWith("directions to ") ||
                lower.contains("ka rasta") || lower.contains("rasta batao") || lower.contains("rasta dikhao") ||
                lower.contains("रास्ता बताओ") || lower.contains("रास्ता दिखाओ") || lower.contains("ले चलो") ||
                lower.contains("maps me ") || lower.contains("map lagao") || lower.contains("maps lagao") ||
                lower.contains("मैप लगाओ") || lower.contains("मैप्स लगाओ") ||
                lower.contains("मैप खोलो") || lower.contains("मैप्स खोलो") ||
                lower.contains("जाना है") || lower.contains("jana hai") ||
                lower.startsWith("построй маршрут ") || lower.startsWith("маршрут до ") -> {
                val dest = cleaned
                    .replace(Regex("(?i)(navigate\\s+to|directions\\s+to|ka\\s+rasta\\s+batao|ka\\s+rasta|rasta\\s+batao|rasta\\s+dikhao|रास्ता\\s+बताओ|रास्ता\\s+दिखाओ|ले\\s+चलो|maps\\s+me|maps\\s+lagao|map\\s+lagao|मैप्स\\s+लगाओ|मैप\\s+लगाओ|मैप\\s+खोलो|मैप्स\\s+खोलो|जाना\\s+है|jana\\s+hai|mujhe|मुझे|lagao|dikhao|построй\\s+маршрут\\s+до|построй\\s+маршрут|маршрут\\s+до)"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (dest.isNotEmpty()) AutomationRequest.NavigateTo(dest) else AutomationRequest.OpenApp("Google Maps")
            }

            // Smart YouTube Play (auto-search + tap first video) or "ab ye chhodo <song> lagao"
            ((lower.contains("youtube") || lower.contains("यूट्यूब") || lower.contains("ютуб")) &&
                (lower.contains("search") || lower.contains("chalao") || lower.contains("play") ||
                    lower.contains("dikhao") || lower.contains("kholo") || lower.contains("open") ||
                    lower.contains("lagao") || lower.contains("bajao") || lower.contains("sunao") ||
                    lower.contains("खोलो") || lower.contains("चलाओ") || lower.contains("दिखाओ") ||
                    lower.contains("बजाओ") || lower.contains("открой") || lower.contains("включи") || lower.contains("найди"))) ||
                ((lower.contains("chhodo") || lower.contains("chodo")) && (lower.contains("lagao") || lower.contains("bajao") || lower.contains("chalao"))) ||
                ((lower.contains("gaana") || lower.contains("gana") || lower.contains("song") || lower.contains("गाना") || lower.contains("सॉन्ग")) &&
                    (lower.contains("bajao") || lower.contains("chalao") || lower.contains("lagao") || lower.contains("sunao") || lower.contains("बजाओ") || lower.contains("चलाओ") || lower.contains("लगाओ") || lower.contains("सुनाओ"))) -> {
                val query = cleaned
                    .replace(
                        Regex(
                            "(?i)(ab\\s+ye\\s+chhodo|ye\\s+chhodo|chhodo|chodo|ek\\s+kaam\\s+karo|एक\\s+काम\\s+करो|please|search\\s+youtube\\s+for|youtube\\s+par|youtube\\s+pe|search\\s+on\\s+youtube|यूट्यूब\\s+पर|youtube|यूट्यूब|search\\s+karo|search|chalao|dikhao|kholo|open|lagao|bajao|sunao|play|खोलो|चलाओ|दिखाओ|बजाओ|wala\\s+song|wala\\s+gana|wala|for)"
                        ),
                        ""
                    )
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (query.isNotEmpty()) {
                    AutomationRequest.PlayYouTube(query)
                } else {
                    AutomationRequest.OpenApp("YouTube")
                }
            }

            lower.contains("open my settings") || lower.contains("open settings") ||
                lower.contains("settings kholo") || lower.contains("सेटिंग्स खोलो") -> {
                val section = when {
                    lower.contains("wifi") || lower.contains("wi-fi") -> "wifi"
                    lower.contains("bluetooth") -> "bluetooth"
                    lower.contains("battery") -> "battery"
                    lower.contains("accessibility") -> "accessibility"
                    else -> null
                }
                AutomationRequest.OpenSettings(section)
            }

            lower.startsWith("open ") || lower.startsWith("wapas ") ||
                lower.endsWith(" kholo") || lower.endsWith(" खोलो") || lower.startsWith("открой ") -> {
                val appName = cleaned
                    .replace(Regex("(?i)^(ek\\s+kaam\\s+karo\\s+|एक\\s+काम\\s+करो\\s+)?(open|wapas|открой)\\s+"), "")
                    .replace(Regex("(?i)^(ek\\s+kaam\\s+karo\\s+|एक\\s+काम\\s+करो\\s+)?"), "")
                    .replace(Regex("(?i)\\s+(kholo|खोलो|karo)$"), "")
                    .trim()
                if (appName.isNotEmpty()) AutomationRequest.OpenApp(appName) else null
            }

            lower.startsWith("tap ") || lower.startsWith("click ") || lower.endsWith(" dabao") -> {
                val target = cleaned
                    .replace(Regex("(?i)(^tap\\s+|^click\\s+|\\s+dabao$)"), "")
                    .trim()
                if (target.isNotEmpty()) AutomationRequest.TapOnScreen(target) else null
            }

            lower.contains("increase") && lower.contains("volume") ||
                lower.contains("volume badhao") || lower.contains("volume up") || lower.contains("увеличь громкость") || lower.contains("громче") ->
                AutomationRequest.AdjustVolume(VolumeDirection.UP)

            lower.contains("decrease") && lower.contains("volume") ||
                lower.contains("volume kam") || lower.contains("volume down") || lower.contains("уменьши громкость") || lower.contains("тише") ->
                AutomationRequest.AdjustVolume(VolumeDirection.DOWN)

            lower.contains("mute") && lower.contains("volume") ->
                AutomationRequest.AdjustVolume(VolumeDirection.MUTE)

            lower.contains("save a note") || lower.startsWith("save note") ||
                lower.startsWith("note ") || lower.contains("note save") -> {
                val content = cleaned
                    .replace(Regex("(?i)(save a note|save note|note save karo|note)[:\\s]*"), "")
                    .trim()
                    .ifBlank { "Quick note from Boss" }
                val title = content.split(" ").take(5).joinToString(" ")
                AutomationRequest.SaveNote(title = title, content = content)
            }

            lower.contains("reminder") || lower.contains("remind me") ||
                lower.contains("yaad dilana") -> {
                val title = cleaned
                    .replace(Regex("(?i)(create a reminder for tomorrow|create reminder|set reminder|remind me to|reminder)[:\\s]*"), "")
                    .trim()
                    .ifBlank { "Follow-up task" }
                AutomationRequest.CreateReminder(title = title)
            }

            lower.contains("whatsapp") && (lower.contains("draft") || lower.contains("message") || lower.contains("send")) -> {
                val msg = cleaned
                    .replace(Regex("(?i)(draft a whatsapp message|whatsapp message|send whatsapp)[:\\s]*"), "")
                    .trim()
                    .ifBlank { "Hello from EVA" }
                AutomationRequest.DraftWhatsApp(recipient = null, message = msg)
            }

            lower.startsWith("search for ") || lower.startsWith("search ") ||
                lower.contains("google search") || lower.endsWith(" search karo") -> {
                val query = cleaned
                    .replace(Regex("(?i)(^search for|^search|^google search|search karo$)"), "")
                    .trim()
                if (query.isNotEmpty()) AutomationRequest.WebSearch(query) else null
            }

            lower.startsWith("find file ") || lower.contains("search file") -> {
                val query = cleaned
                    .replace(Regex("(?i)(find file|search file|local file)[:\\s]*"), "")
                    .trim()
                if (query.isNotEmpty()) AutomationRequest.SearchLocalFiles(query) else null
            }

            else -> null
        }
    }

    override suspend fun processCommandOrQuery(
        input: String,
        language: EvaLanguage
    ): OfflineResponse {
        val action = parseAutomationCommand(input)
        if (action != null) {
            val result = actionExecutor.execute(action, userConfirmed = false)
            return OfflineResponse(
                replyText = result.message,
                handledAsAction = result.success,
                actionPendingConfirmation = if (result.requiresConfirmation) result.pendingRequest else null
            )
        }

        val lower = input.lowercase(Locale.ROOT)
        val reply = when {
            lower.contains("hello") || lower.contains("hi") || lower.contains("namaste") || lower.contains("hey eva") || lower.contains("привет") || lower.contains("здравствуй") ->
                when (language) {
                    EvaLanguage.HINDI -> "Ji Boss, main taiyaar hoon! Abhi offline mode chal raha hai — aap apps open, YouTube play, notes save, reminder ya time check kar sakte hain."
                    EvaLanguage.HINGLISH -> "Yes Boss, I'm ready! Abhi offline mode active hai. Aap local commands jaise YouTube play, open app, close app, save note, ya navigation bol sakte hain."
                    EvaLanguage.ENGLISH -> "Yes Boss, I'm ready! I'm currently in offline mode, so I can help with device commands, YouTube playback, notes, reminders, volume, and navigation."
                    EvaLanguage.RUSSIAN -> "Да, Босс, я готова! Сейчас включён офлайн-режим, но я могу открыть приложения, включить YouTube, сохранить заметку или подсказать время и дату."
                }
            lower.contains("who are you") || lower.contains("tum kaun ho") ->
                "I'm EVA — your Enhanced Virtual Assistant, Boss. Currently running offline on-device."
            else ->
                when (language) {
                    EvaLanguage.HINDI -> "Boss, abhi internet uplabdh nahi hai isliye Gemini cloud AI offline hai. Lekin main local commands (time, date, YouTube play, notes, reminders, app launch, volume) turant kar sakti hoon."
                    EvaLanguage.HINGLISH -> "बॉस, अभी इंटरनेट नहीं है इसलिए Gemini cloud AI बंद है। पर मैं offline commands जैसे YouTube play, open app, note, reminder, time या navigation कर सकती हूँ।"
                    EvaLanguage.ENGLISH -> "Boss, I'm currently offline, so Gemini cloud intelligence isn't available without internet. I can still run local commands like YouTube play, opening apps, saving notes, setting reminders, adjusting volume, or navigation."
                    EvaLanguage.RUSSIAN -> "Босс, сейчас нет подключения к интернету, поэтому облачный ИИ Gemini недоступен. Но я могу выполнить локальные команды: время, дата, YouTube, заметки и запуск приложений."
                }
        }
        return OfflineResponse(replyText = reply, handledAsAction = false)
    }

    // ---------------------------------------------------------------------
    // Alarm ("8:30 ka alarm set karo", "alarm 8:30 baje ka lagao")
    // ---------------------------------------------------------------------

    private fun parseAlarmCommand(cleaned: String, lower: String): AutomationRequest.SetAlarm? {
        val mentionsAlarm = listOf(
            "alarm", "अलार्म", "будильник"
        ).any { lower.contains(it) }
        if (!mentionsAlarm) return null

        // "alarm clock app kholo" means launch the app, not create an alarm.
        val opensClockOnly = (lower.contains("clock") || lower.contains("घड़ी") || lower.contains("часы")) &&
            listOf("open", "kholo", "खोलो", "открой", "launch").any { lower.contains(it) }
        if (opensClockOnly) return null

        val timeText = extractTimeFragment(cleaned) ?: return null
        val parsed = EvaActionTagParser.parseClockTime(timeText) ?: return null
        val label = extractAlarmLabel(cleaned)
        return AutomationRequest.SetAlarm(parsed.first, parsed.second, label)
    }

    private fun extractTimeFragment(text: String): String? {
        val match = Regex(
            "(?i)(\\d{1,2}\\s*[:.\\s]\\s*\\d{1,2}\\s*(?:am|pm|a\\.m|p\\.m)?|\\d{1,2}\\s*(?:am|pm|baje|बजे|часов|утра|вечера|subah|shaam|raat))"
        ).find(text)
        return match?.value?.trim()
    }

    private fun extractAlarmLabel(text: String): String {
        val label = text
            .replace(Regex("(?i)(set|lagao|lagado|laga\\s*do|create|make|ka|ki|ke|for|at|please|karo|kar\\s*do)"), " ")
            .replace(Regex("(?i)(alarm|अलार्म|будильник|clock|baje|बजे|am|pm|subah|shaam|raat|утра|вечера)"), " ")
            .replace(Regex("\\d{1,2}\\s*[:.]?\\s*\\d{0,2}"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val meaningful = label
            .split(" ")
            .filter { it.length > 2 && it.lowercase(Locale.ROOT) !in ALARM_LABEL_FILLERS }
            .joinToString(" ")
        return meaningful.ifBlank { "EVA Alarm" }.take(48)
    }

    // ---------------------------------------------------------------------
    // Websites ("Google Chrome mein BookMyShow kholo", "open amazon.in in chrome")
    // ---------------------------------------------------------------------

    private fun parseOpenUrlCommand(cleaned: String, lower: String): AutomationRequest.OpenUrl? {
        val hasOpenVerb = listOf(
            "open", "kholo", "khol do", "khol", "dikhao", "launch", "browse",
            "खोलो", "दिखाओ", "открой", "покажи"
        ).any { lower.contains(it) }
        if (!hasOpenVerb) return null

        val browserSpoken = listOf(
            "google chrome", "chrome", "क्रोम", "गूगल क्रोम", "хром", "browser", "браузер", "ब्राउज़र"
        ).firstOrNull { lower.contains(it) }

        val explicitUrl = Regex(
            "(?i)(https?://[^\\s]+|www\\.[^\\s]+|\\b[a-z0-9-]+\\.(?:com|in|org|net|io|co|me|app)(?:/[^\\s]*)?)"
        ).find(lower)?.value

        // Without a browser word or a real URL this is an app launch ("open Chrome").
        if (browserSpoken == null && explicitUrl == null) return null

        val withoutBrowser = lower
            .replace("google chrome", " ")
            .replace("chrome", " ")
            .replace("क्रोम", " ")
            .replace("गूगल क्रोम", " ")
            .replace("хром", " ")
            .replace("browser", " ")
            .replace("браузер", " ")
            .replace("ब्राउज़र", " ")

        val siteKey = EvaUrlResolver.knownSites()
            .filter { it.length >= 3 }
            .filter { withoutBrowser.contains(it) || withoutBrowser.replace(" ", "").contains(it.replace(" ", "")) }
            .maxByOrNull { it.length }

        val rawUrl = explicitUrl ?: siteKey ?: return null
        val url = EvaUrlResolver.resolve(rawUrl) ?: return null
        val browserPackage = when {
            lower.contains("chrome") || lower.contains("क्रोम") || lower.contains("хром") ->
                EvaUrlResolver.CHROME_PACKAGE
            else -> null
        }
        return AutomationRequest.OpenUrl(url, browserPackage)
    }

    // ---------------------------------------------------------------------
    // Multi-step ("Chrome mein BookMyShow kholo aur Pushpa search karo")
    // ---------------------------------------------------------------------

    private fun parseScreenPlanCommand(cleaned: String, lower: String): AutomationRequest.RunScreenPlan? {
        val hasChain = listOf(
            " and ", " aur ", " phir ", " uske baad ", " ke baad ", " then ", " और ", " потом ", " затем "
        ).any { lower.contains(it) }
        if (!hasChain) return null

        val searchMatch = Regex(
            "(?i)(?:search(?:\\s+for)?|dhundo|dhoondo|khojo|find|ढूंढो|खोजो|найди)\\s+(.+)$"
        ).find(cleaned) ?: return null
        val query = searchMatch.groupValues[1]
            .replace(Regex("(?i)\\b(on|par|pe|me|mein|in|chrome|youtube|amazon|flipkart|bookmyshow)\\b"), " ")
            .replace(Regex("[.।!?]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (query.isBlank()) return null

        val before = cleaned.substring(0, searchMatch.range.first).trim()
        if (before.isBlank()) return null

        val openUrl = parseOpenUrlCommand(before, before.lowercase(Locale.ROOT))
        val steps = mutableListOf<ScreenStep>()
        if (openUrl != null) {
            // A direct results URL is far more reliable than typing into an unfocused
            // omnibox, so a web search collapses into one deterministic navigation.
            steps += ScreenStep.OpenUrl(
                EvaUrlResolver.searchUrlFor(openUrl.url, query),
                openUrl.browserPackage
            )
            steps += ScreenStep.Wait(1_500L)
            return AutomationRequest.RunScreenPlan(goal = cleaned, steps = steps)
        } else {
            val appName = before
                .replace(Regex("(?i)(open|kholo|khol do|launch|открой|खोलो)"), " ")
                .replace(Regex("(?i)\\b(and|aur|phir|then|ke baad|uske baad|और)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (appName.isBlank()) return null
            steps += ScreenStep.OpenApp(appName)
            steps += ScreenStep.Wait(1_400L)
            steps += ScreenStep.TapText("Search", exact = false, timeoutMs = 4_000L)
            steps += ScreenStep.Wait(600L)
            steps += ScreenStep.TypeText(query)
            steps += ScreenStep.PressKey(ScreenKey.ENTER)
            steps += ScreenStep.Wait(1_500L)
        }
        return AutomationRequest.RunScreenPlan(goal = cleaned, steps = steps)
    }

    private companion object {
        val ALARM_LABEL_FILLERS = setOf("ka", "ki", "ke", "ko", "mein", "me", "par", "baje", "bajay", "the", "for", "please")
    }

    private fun parseNotificationCommand(lower: String): AutomationRequest.ReadNotifications? {
        val mentions = lower.contains("notification") || lower.contains("नोटिफिकेशन") ||
            lower.contains("уведомлен")
        if (!mentions) return null
        val readVerb = listOf(
            "read", "padho", "sunao", "summary", "summarize", "check", "kya", "batao",
            "पढ़ो", "सुनाओ", "прочитай", "покажи"
        ).any { lower.contains(it) }
        return if (readVerb) AutomationRequest.ReadNotifications() else null
    }
}
