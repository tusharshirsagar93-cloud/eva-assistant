package com.eva.assistant.offline

import com.eva.assistant.core.ai.AccessibilityCommand
import com.eva.assistant.core.ai.AutomationRequest
import com.eva.assistant.core.ai.EvaActionTagParser
import com.eva.assistant.core.ai.EvaLanguageDetector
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
                            "(?i)(ab\\s+ye\\s+chhodo|ye\\s+chhodo|chhodo|chodo|ek\\s+kaam\\s+karo|एक\\s+काम\\s+करो|please|search\\s+youtube\\s+for|youtube\\s+par|youtube\\s+pe|search\\s+on\\s+youtube|यूट्यूब\\s+पर|на\\s+ютубе|в\\s+ютубе|на\\s+youtube|youtube|यूट्यूब|ютубе|ютуб|search\\s+karo|search|chalao|dikhao|kholo|open|lagao|bajao|sunao|play|खोलो|चलाओ|दिखाओ|बजाओ|открой|включи|поставь|найди|wala\\s+song|wala\\s+gana|wala|for)"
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

            else -> null
        }?.let { return it }

        parseTorchCommand(lower)?.let { return it }
        parseCallCommand(cleaned, lower)?.let { return it }
        parseWhatsAppCommand(cleaned, lower)?.let { return it }
        parseScreenPlanCommand(cleaned, lower)?.let { return it }
        parseTicketBookingCommand(lower)?.let { return it }
        parseOpenUrlCommand(cleaned, lower)?.let { return it }

        return when {
            lower.contains("open my settings") || lower.contains("open settings") ||
                lower.contains("settings kholo") || lower.contains("सेटिंग्स खोलो") ||
                lower.contains("открой настройки") || lower == "настройки" -> {
                val section = when {
                    lower.contains("wifi") || lower.contains("wi-fi") || lower.contains("вайфай") -> "wifi"
                    lower.contains("bluetooth") || lower.contains("блютуз") -> "bluetooth"
                    lower.contains("battery") || lower.contains("батаре") -> "battery"
                    lower.contains("accessibility") || lower.contains("доступност") -> "accessibility"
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

            (lower.startsWith("type ") || lower.endsWith(" type karo") || lower.endsWith(" likho")) &&
                !lower.contains("whatsapp") && !lower.contains("note") -> {
                val text = cleaned
                    .replace(Regex("(?i)(^type\\s+|\\s+type\\s+karo$|\\s+likho$)"), "")
                    .trim()
                if (text.isNotEmpty()) AutomationRequest.TypeOnScreen(text) else null
            }

            lower.contains("increase") && lower.contains("volume") ||
                lower.contains("volume badhao") || lower.contains("volume up") || lower.contains("увеличь громкость") || lower.contains("громче") ->
                AutomationRequest.AdjustVolume(VolumeDirection.UP)

            lower.contains("decrease") && lower.contains("volume") ||
                lower.contains("volume kam") || lower.contains("volume down") || lower.contains("уменьши громкость") || lower.contains("тише") ->
                AutomationRequest.AdjustVolume(VolumeDirection.DOWN)

            lower.contains("mute") && lower.contains("volume") ||
                lower.contains("выключи звук") || lower.contains("без звука") ->
                AutomationRequest.AdjustVolume(VolumeDirection.MUTE)

            lower.contains("save a note") || lower.startsWith("save note") ||
                lower.startsWith("note ") || lower.contains("note save") ||
                lower.contains("сохрани заметку") || lower.contains("запиши заметку") || lower.startsWith("заметка ") -> {
                val content = cleaned
                    .replace(Regex("(?i)(save a note|save note|note save karo|note|сохрани заметку|запиши заметку|заметка)[:\\s]*"), "")
                    .trim()
                    .ifBlank { "Quick note from Boss" }
                val title = content.split(" ").take(5).joinToString(" ")
                AutomationRequest.SaveNote(title = title, content = content)
            }

            lower.contains("reminder") || lower.contains("remind me") ||
                lower.contains("yaad dilana") || lower.contains("напомни") || lower.contains("напоминание") -> {
                val title = cleaned
                    .replace(Regex("(?i)(create a reminder for tomorrow|create reminder|set reminder|remind me to|reminder|создай напоминание|поставь напоминание|напомни мне|напомни|напоминание)[:\\s]*"), "")
                    .trim()
                    .ifBlank { "Follow-up task" }
                AutomationRequest.CreateReminder(title = title)
            }

            // WhatsApp drafting handled by parseWhatsAppCommand above

            lower.startsWith("search for ") || lower.startsWith("search ") ||
                lower.contains("google search") || lower.endsWith(" search karo") ||
                lower.startsWith("найди ") || lower.startsWith("поищи ") -> {
                val query = cleaned
                    .replace(Regex("(?i)(^search for|^search|^google search|search karo$|^найди|^поищи)"), "")
                    .trim()
                if (query.isNotEmpty()) AutomationRequest.WebSearch(query) else null
            }

            lower.startsWith("find file ") || lower.contains("search file") || lower.startsWith("найди файл ") -> {
                val query = cleaned
                    .replace(Regex("(?i)(find file|search file|local file|найди файл)[:\\s]*"), "")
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
        val detected = EvaLanguageDetector.detect(input, language)
        val action = parseAutomationCommand(input)
        if (action != null) {
            val result = actionExecutor.execute(action, userConfirmed = false, languageCode = detected.code)
            return OfflineResponse(
                replyText = result.message,
                handledAsAction = result.success,
                actionPendingConfirmation = if (result.requiresConfirmation) result.pendingRequest else null
            )
        }

        val lower = input.lowercase(Locale.ROOT)
        val reply = when {
            lower.contains("hello") || lower.contains("hi") || lower.contains("namaste") || lower.contains("hey eva") ||
                lower.contains("привет") || lower.contains("здравствуй") || lower.contains("добрый") || lower.contains("доброе") ->
                when (detected.code) {
                    "ru" -> "Да, Босс, я готова! Сейчас включён локальный режим: я могу открыть приложения, включить YouTube, сохранить заметку или подсказать время."
                    "hi" -> "जी बॉस, मैं तैयार हूँ! अभी लोकल मोड चालू है — आप ऐप्स खोलने, YouTube चलाने, नोट्स, अलार्म या समय पूछ सकते हैं।"
                    "mr" -> "हो बॉस, मी तयार आहे! सध्या लोकल मोड चालू आहे — तुम्ही अ‍ॅप्स उघडणे, YouTube, नोट्स, अलार्म किंवा वेळ विचारू शकता."
                    "gu" -> "હા બોસ, હું તૈયાર છું! અત્યારે લોકલ મોડ ચાલુ છે — તમે એપ્સ ખોલવા, YouTube, નોટ્સ કે સમય પૂછી શકો છો."
                    "hinglish" -> "Ji Boss, main taiyaar hoon! Abhi local mode active hai — aap apps open, YouTube play, alarm, notes ya navigation bol sakte hain."
                    else -> "Yes Boss, I'm ready! Local device mode is active — I can open apps, play YouTube, set alarms, save notes, adjust volume, or navigate."
                }
            lower.contains("who are you") || lower.contains("tum kaun ho") || lower.contains("кто ты") ->
                when (detected.code) {
                    "ru" -> "Я EVA — ваш персональный голосовой ассистент, Босс. Сейчас работаю локально на устройстве."
                    "hi" -> "मैं EVA हूँ — आपकी पर्सनल असिस्टेंट, बॉस। अभी मैं आपके डिवाइस पर लोकल मोड में काम कर रही हूँ।"
                    "hinglish" -> "Main EVA hoon — aapki personal AI assistant, Boss. Abhi device par local mode active hai."
                    else -> "I'm EVA — your Enhanced Virtual Assistant, Boss. Currently running locally on your device."
                }
            else ->
                when (detected.code) {
                    "ru" -> "Босс, локальный ИИ-сервер сейчас не отвечает. Я всё равно могу выполнить команды устройства: время, дата, будильник, YouTube, заметки и навигация."
                    "hi" -> "बॉस, लोकल AI सर्वर अभी जवाब नहीं दे रहा है, लेकिन मैं डिवाइस कमांड्स जैसे समय, तारीख, अलार्म, YouTube, नोट्स और नेविगेशन तुरंत कर सकती हूँ।"
                    "mr" -> "बॉस, लोकल AI सर्व्हर सध्या उपलब्ध नाही, पण मी वेळ, तारीख, अलार्म, YouTube, नोट्स आणि नेव्हिगेशन लगेच करू शकते."
                    "gu" -> "બોસ, લોકલ AI સર્વર અત્યારે ઉપલબ્ધ નથી, પણ હું સમય, તારીખ, અલાર્મ, YouTube, નોટ્સ અને નેવિગેશન તરત કરી શકું છું."
                    "ta" -> "பாஸ், லோக்கல் AI சர்வர் இப்போது பதிலளிக்கவில்லை, ஆனால் நேரம், தேதி, அலாரம், YouTube மற்றும் ஆப்ஸ் திறக்க முடியும்."
                    "te" -> "బాస్, లోకల్ AI సర్వర్ ఇప్పుడు అందుబాటులో లేదు, కానీ నేను సమయం, తేదీ, అలారం, YouTube మరియు యాప్స్ ఓపెన్ చేయగలను."
                    "hinglish" -> "Boss, local AI server (port 8765) abhi respond nahi kar raha hai. Lekin main local commands jaise alarm, time, date, YouTube play, notes aur navigation turant kar sakti hoon."
                    else -> "Boss, the local AI engine isn't responding right now, but I can still handle device commands like alarms, YouTube playback, opening apps, notes, reminders, volume, and navigation."
                }
        }
        return OfflineResponse(replyText = reply, handledAsAction = false)
    }

    // ---------------------------------------------------------------------
    // Alarm ("8:30 ka alarm set karo", "mere liye alarm set karo")
    // ---------------------------------------------------------------------

    private fun parseAlarmCommand(cleaned: String, lower: String): AutomationRequest.SetAlarm? {
        val mentionsAlarm = listOf(
            "alarm", "अलार्म", "बुдильник"
        ).any { lower.contains(it) }
        if (!mentionsAlarm) return null

        // "alarm clock app kholo" means launch the app, not create an alarm.
        val opensClockOnly = (lower.contains("clock") || lower.contains("घड़ी") || lower.contains("часы")) &&
            listOf("open", "kholo", "खोलो", "открой", "launch").any { lower.contains(it) }
        if (opensClockOnly) return null

        val label = extractAlarmLabel(cleaned).takeIf { it != "EVA Alarm" }
        val timeText = extractTimeFragment(cleaned) ?: return AutomationRequest.SetAlarm(
            hour = null,
            minute = null,
            label = label
        )
        val parsed = EvaActionTagParser.parseClockTime(timeText) ?: return AutomationRequest.SetAlarm(
            hour = null,
            minute = null,
            label = label
        )
        return AutomationRequest.SetAlarm(parsed.first, parsed.second, label)
    }

    private fun extractTimeFragment(text: String): String? {
        val match = Regex(
            "(?i)(\\d{1,2}\\s*[:.\\s]\\s*\\d{1,2}\\s*(?:am|pm|a\\.m|p\\.m)?|\\d{1,2}\\s*(?:am|pm|baje|बजे|часов|часа|час|утра|дня|вечера|ночи|subah|shaam|raat))"
        ).find(text)
        return match?.value?.trim()
    }

    private fun extractAlarmLabel(text: String): String {
        val label = text
            .replace(Regex("(?i)(set|lagao|lagado|laga\\s*do|rakho|rakh\\s*do|banao|create|make|ka|ki|ke|for|at|please|karo|kar\\s*do|mere|mera|meri|liye|mujhe|करो|रखो|लगाओ|बनाओ|मेरे|लिए|मुझे|поставь|установи|включи|мне|будильник)"), " ")
            .replace(Regex("(?i)(alarm|अलार्म|будильник|clock|baje|बजे|am|pm|subah|shaam|raat|утра|дня|вечера|ночи|часов|часа|an|the|my)"), " ")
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
            " and ", " aur ", " phir ", " uske baad ", " ke baad ", " then ", " और ", " и ", " потом ", " затем "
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
                .replace(Regex("(?i)\\b(and|aur|phir|then|ke baad|uske baad|और|потом|затем)\\b"), " ")
                .replace(Regex("(?i)(^|\\s)и(\\s|$)"), " ")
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
        val ALARM_LABEL_FILLERS = setOf(
            "ka", "ki", "ke", "ko", "mein", "me", "par", "baje", "bajay",
            "the", "for", "please", "mere", "mera", "meri", "liye", "mujhe", "set", "на", "в"
        )
    }

    private fun parseTorchCommand(lower: String): AutomationRequest.SetTorch? {
        val mentionsTorch = lower.contains("torch") || lower.contains("trouch") ||
            lower.contains("toruch") || lower.contains("flashlight") ||
            lower.contains("flash light") || lower.contains("टॉर्च") ||
            lower.contains("फ्लैशलाइट") || lower.contains("фонарик")
        if (!mentionsTorch) return null

        val wantsOff = Regex(
            "(?i)(^|\\s)(off|band|bujhao|disable|stop|close|vykluch|выключи|выкл|बंद|बुझाओ)(\\s|$)"
        ).containsMatchIn(lower)
        val wantsOn = Regex(
            "(?i)(^|\\s)(on|chalu|jalao|jalo|enable|start|open|karo|kar|kardo|vkluch|включи|вкл|चालू|जलाओ|ऑन)(\\s|$)"
        ).containsMatchIn(lower)
        if (!wantsOff && !wantsOn) return null
        return AutomationRequest.SetTorch(enabled = !wantsOff)
    }

    private fun parseCallCommand(cleaned: String, lower: String): AutomationRequest.MakeCall? {
        if (lower.contains("whatsapp") || lower.contains("ватсап") ||
            lower.contains("alarm") || lower.contains("torch")
        ) return null

        val hasCallIntent = lower.startsWith("call ") || lower.startsWith("dial ") ||
            lower.contains("ko call") || lower.contains("ko phone") ||
            lower.contains("call karo") || lower.contains("call kar") ||
            lower.contains("call lagao") || lower.contains("phone lagao") ||
            lower.contains("कॉल करो") || lower.contains("फोन लगाओ") ||
            lower.startsWith("позвони ") || lower.startsWith("набери ")
        if (!hasCallIntent) return null

        val target = cleaned
            .replace(
                Regex(
                    "(?i)(\\bplease\\b|\\bek\\s+kaam\\s+karo\\b|\\babhi\\b|\\bmujhe\\b|\\bmere\\b|\\bcall\\s+karo\\b|\\bcall\\s+kar\\s+do\\b|\\bcall\\s+kar\\b|\\bcall\\s+lagao\\b|\\bphone\\s+lagao\\b|\\bphone\\s+karo\\b|\\bphone\\s+call\\b|\\bcall\\b|\\bdial\\b|\\bko\\b|\\bpar\\b|\\bpe\\b|\\bto\\b|\\bmake\\s+a\\b|कॉल\\s+करो|फोन\\s+लगाओ|को|позвони|набери)"
                ),
                " "
            )
            .replace(Regex("\\s+"), " ")
            .trim()

        return if (target.isNotBlank()) AutomationRequest.MakeCall(target) else AutomationRequest.MakeCall("")
    }

    private fun parseWhatsAppCommand(cleaned: String, lower: String): AutomationRequest.DraftWhatsApp? {
        if (!lower.contains("whatsapp") && !lower.contains("whatsap") && !lower.contains("ватсап")) {
            return null
        }
        val hasMsgIntent = lower.contains("message") || lower.contains("msg") ||
            lower.contains("type") || lower.contains("likho") || lower.contains("likh") ||
            lower.contains("bhejo") || lower.contains("send") || lower.contains("draft") ||
            lower.contains("напиши") || lower.contains("сообщение") || lower.contains("отправь")
        if (!hasMsgIntent) return null

        var recipient: String? = null
        var msg = cleaned

        val koMatch = Regex("(?i)^(.*?)\\s+ko\\s+(.+)$").find(cleaned)
        if (koMatch != null) {
            val candRecipient = koMatch.groupValues[1]
                .replace(Regex("(?i)\\b(whatsapp|whatsap|pe|par|mein|me|open\\s+karke|khol\\s+ke|ek|please|send|draft|message|msg|to)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (candRecipient.isNotBlank()) {
                recipient = candRecipient
                msg = koMatch.groupValues[2]
            }
        } else {
            val toMatch = Regex("(?i)\\bto\\s+([A-Za-z0-9+._\\- ]{2,28}?)\\s+(?:saying|that|ki|message|msg|likho|type|bhejo)\\s+(.+)$").find(cleaned)
            if (toMatch != null) {
                recipient = toMatch.groupValues[1].trim()
                msg = toMatch.groupValues[2].trim()
            }
        }

        msg = msg
            .replace(Regex("(?i)(\\b(?:whatsapp|whatsap|par|pe|mein|me|message|msg|draft|send|type|likho|likh|bhejo|karo|kar\\s+do|kar|ki|that|saying|khol\\s+ke|open\\s+karke|please)\\b|ватсап|напиши\\s+в|отправь\\s+в|сообщение\\s+в)"), " ")
            .replace(Regex("^[:\\s,\\-]+|[:\\s,\\-]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Hello" }

        return AutomationRequest.DraftWhatsApp(recipient = recipient?.takeIf { it.isNotBlank() }, message = msg)
    }

    private fun parseTicketBookingCommand(lower: String): AutomationRequest.OpenUrl? {
        val mentionsTicket = lower.contains("ticket") || lower.contains("टिकट") || lower.contains("билет") ||
            ((lower.contains("book") || lower.contains("बुक")) &&
                (lower.contains("movie") || lower.contains("train") || lower.contains("bus") ||
                    lower.contains("flight") || lower.contains("show") || lower.contains("browser") ||
                    lower.contains("chrome")))
        if (!mentionsTicket) return null

        val targetUrl = when {
            lower.contains("train") || lower.contains("irctc") || lower.contains("rail") || lower.contains("confirmtkt") ->
                "https://www.irctc.co.in/nget/train-search"
            lower.contains("bus") || lower.contains("redbus") || lower.contains("abhibus") ->
                "https://www.redbus.in"
            lower.contains("flight") || lower.contains("plane") || lower.contains("makemytrip") ||
                lower.contains("goibibo") || lower.contains("ixigo") || lower.contains("easemytrip") ->
                "https://www.makemytrip.com"
            else -> "https://in.bookmyshow.com"
        }
        return AutomationRequest.OpenUrl(targetUrl, EvaUrlResolver.CHROME_PACKAGE)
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
