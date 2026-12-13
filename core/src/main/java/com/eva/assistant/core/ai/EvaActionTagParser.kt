package com.eva.assistant.core.ai

import java.util.Locale

/**
 * Parses and removes the machine-readable action tags EVA appends to AI replies.
 *
 * The same parser is used by the voice and chat pipelines so the screen can never
 * flash a raw "[ACTION:...]" tag, and so every model (Gemini Live, Firebase Gemini,
 * local llama.cpp through the Termux backend) gets identical automation behaviour.
 */
object EvaActionTagParser {

    private val tagRegex = Regex("\\[ACTION\\s*:([A-Z_]+)(?:\\|([^\\]]*))?\\]", RegexOption.IGNORE_CASE)

    data class ParsedReply(
        val text: String,
        val actions: List<AutomationRequest>
    ) {
        val primaryAction: AutomationRequest? get() = actions.firstOrNull()
    }

    fun parse(rawReply: String): ParsedReply {
        val actions = mutableListOf<AutomationRequest>()
        tagRegex.findAll(rawReply).forEach { match ->
            val type = match.groupValues[1].trim().uppercase(Locale.ROOT)
            val arg = match.groupValues.getOrNull(2)?.trim().orEmpty()
            toRequest(type, arg)?.let { actions.add(it) }
        }
        val clean = sanitize(rawReply).ifBlank {
            if (actions.isEmpty()) "" else defaultReplyFor(actions.first())
        }
        return ParsedReply(clean, actions)
    }

    /** Safe for both final text and partial streaming text (hides half-written tags). */
    fun sanitize(text: String): String {
        var cleaned = tagRegex.replace(text, " ")
        cleaned = stripDanglingTag(cleaned)
        return cleaned.replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun toRequest(type: String, arg: String): AutomationRequest? {
        return when (type) {
            "NAVIGATE", "DIRECTIONS" ->
                if (arg.isNotBlank()) AutomationRequest.NavigateTo(arg) else AutomationRequest.OpenApp("Google Maps")

            "OPEN_APP" ->
                if (arg.isNotBlank()) AutomationRequest.OpenApp(arg) else null

            "PLAY_YOUTUBE", "PLAY" ->
                if (arg.isNotBlank()) AutomationRequest.PlayYouTube(arg) else AutomationRequest.OpenApp("YouTube")

            "SEARCH_YOUTUBE" ->
                if (arg.isNotBlank()) AutomationRequest.SearchYouTube(arg) else null

            "CLOSE_APP" ->
                if (arg.isNotBlank()) AutomationRequest.CloseApp(arg) else null

            "SKIP_AD" -> AutomationRequest.SkipAd

            "MINIMIZE", "GO_HOME" -> AutomationRequest.AccessibilityAction(AccessibilityCommand.GO_HOME)

            "GO_BACK" -> AutomationRequest.AccessibilityAction(AccessibilityCommand.GO_BACK)

            "VOLUME" -> when (arg.uppercase(Locale.ROOT)) {
                "UP" -> AutomationRequest.AdjustVolume(VolumeDirection.UP)
                "DOWN" -> AutomationRequest.AdjustVolume(VolumeDirection.DOWN)
                "MUTE" -> AutomationRequest.AdjustVolume(VolumeDirection.MUTE)
                else -> null
            }

            "WEB_SEARCH", "SEARCH" ->
                if (arg.isNotBlank()) AutomationRequest.WebSearch(arg) else null

            "SAVE_NOTE" -> {
                val parts = arg.split("|", limit = 2)
                val title = parts.getOrNull(0)?.ifBlank { "Note from Boss" } ?: "Note from Boss"
                val content = parts.getOrNull(1)?.ifBlank { title } ?: title
                AutomationRequest.SaveNote(title = title, content = content)
            }

            "SET_ALARM", "ALARM" -> parseAlarmArg(arg)

            "OPEN_URL", "OPEN_WEBSITE", "BROWSE" -> parseUrlArg(arg)

            else -> null
        }
    }

    /**
     * Accepts "[ACTION:SET_ALARM|08:30]", "|8:30|Doctor", "8:30 PM", or untimed "|label".
     */
    fun parseAlarmArg(arg: String): AutomationRequest.SetAlarm {
        if (arg.isBlank()) return AutomationRequest.SetAlarm(null, null, null)
        val parts = arg.split("|")
        val timePart = parts.firstOrNull().orEmpty().trim()
        val label = parts.drop(1).joinToString(" ").trim().ifBlank { null }
        val parsed = parseClockTime(timePart)
        return if (parsed != null) {
            AutomationRequest.SetAlarm(parsed.first, parsed.second, label)
        } else {
            val fallbackLabel = listOfNotNull(timePart.ifBlank { null }, label).joinToString(" ").ifBlank { null }
            AutomationRequest.SetAlarm(null, null, fallbackLabel)
        }
    }

    /**
     * Accepts "[ACTION:OPEN_URL|https://in.bookmyshow.com]",
     * "[ACTION:OPEN_URL|bookmyshow|com.android.chrome]".
     */
    fun parseUrlArg(arg: String): AutomationRequest.OpenUrl? {
        if (arg.isBlank()) return null
        val parts = arg.split("|")
        val rawUrl = parts.firstOrNull().orEmpty().trim()
        val rawPackage = parts.getOrNull(1)?.trim()?.ifBlank { null }
        val url = EvaUrlResolver.resolve(rawUrl, allowBareDomainFallback = false) ?: return null
        return AutomationRequest.OpenUrl(url, rawPackage)
    }

    /** Parses "8:30 pm", "20:15", "8 baje" into a 24-hour hour/minute pair. */
    fun parseClockTime(raw: String): Pair<Int, Int>? {
        val normalized = raw.lowercase(Locale.ROOT)
            .replace("।", " ")
            .replace(".", ":")
            .replace("बजे", " baje ")
            .replace(Regex("часов|часа|час"), " ")
            .trim()
        val match = Regex("(\\d{1,2})(?:\\s*[:.\\s]\\s*(\\d{1,2}))?").find(normalized) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
        val isPm = normalized.contains("pm") || normalized.contains("p.m") ||
            normalized.contains("shaam") || normalized.contains("sham") ||
            normalized.contains("raat") || normalized.contains("night") ||
            normalized.contains("evening") || normalized.contains("вечер") ||
            normalized.contains("ноч") || normalized.contains("дня") ||
            normalized.contains("днем") || normalized.contains("днём") ||
            normalized.contains("शाम") || normalized.contains("रात")
        val isAm = normalized.contains("am") || normalized.contains("subah") ||
            normalized.contains("savere") || normalized.contains("morning") ||
            normalized.contains("утр") || normalized.contains("सुबह")
        if (hour > 23) return null
        if (isPm && hour in 1..11) hour += 12
        if (isAm && hour == 12) hour = 0
        // Without an explicit AM/PM marker keep the literal clock value ("8:30 baje" -> 08:30)
        // so the alarm matches exactly what the user said, instead of guessing morning/evening.
        return hour.coerceIn(0, 23) to minute
    }

    private fun stripDanglingTag(text: String): String {
        val start = text.lastIndexOf('[')
        if (start < 0) return text
        val tail = text.substring(start)
        if (tail.contains(']')) return text
        val upper = tail.uppercase(Locale.ROOT)
        val looksLikeTag = upper.startsWith("[A") || upper.startsWith("[ACTION")
        return if (looksLikeTag) text.substring(0, start) else text
    }

    private fun defaultReplyFor(action: AutomationRequest): String = when (action) {
        is AutomationRequest.SetAlarm -> "Alarm set, Boss."
        is AutomationRequest.OpenUrl -> "Opening that website, Boss."
        is AutomationRequest.OpenApp -> "Opening ${action.appName}, Boss."
        is AutomationRequest.NavigateTo -> "Starting navigation, Boss."
        is AutomationRequest.PlayYouTube -> "Playing on YouTube, Boss."
        else -> "Done, Boss."
    }
}
