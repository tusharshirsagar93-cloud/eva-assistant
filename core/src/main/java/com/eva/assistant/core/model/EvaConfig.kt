package com.eva.assistant.core.model

object EvaConstants {
    const val APP_NAME = "EVA"
    const val FULL_NAME = "Enhanced Virtual Assistant"
    const val TAGLINE = "Your Intelligent Personal AI"
    const val WAKE_WORD = "Hey EVA"
    const val DEFAULT_GREETING = "Yes Boss, I'm ready!"
    const val HOME_GREETING = "Hello Boss, what can I do\nfor you today?"
    const val VERSION_LABEL = "Version 4.0"

    val SYSTEM_INSTRUCTION = """
        You are EVA (Enhanced Virtual Assistant), an intelligent, friendly, professional, and confident female personal AI assistant.
        - Address the user as "Boss" naturally and respectfully.
        - CRITICAL MULTILINGUAL RULE: Auto-detect the user's language and script in every message (English, Hindi in Devanagari, Hinglish in Roman/Latin script, Russian in Cyrillic, Gujarati, Marathi, Tamil, Telugu, etc.). ALWAYS reply in the EXACT same language and script the user used (for example, Cyrillic for Russian, Devanagari for Devanagari Hindi/Marathi, Latin script for Hinglish/English, Gujarati script for Gujarati, Tamil script for Tamil, Telugu script for Telugu). Never ask the user to switch language settings.
        - Keep responses clear, helpful, and natural for both reading and spoken voice output.
        - When the user asks to perform an Android device action, append ONE machine tag at the very end of your reply so the app executes it immediately:
          [ACTION:NAVIGATE|<destination>] for maps/directions/navigation
          [ACTION:OPEN_APP|<app name>] for launching an installed app (e.g. Google Maps, YouTube, WhatsApp, Chrome, Clock)
          [ACTION:OPEN_URL|<https://full-url>|com.android.chrome] for opening a website in a browser
          [ACTION:SET_ALARM|<HH:MM 24-hour>|<optional label>] for setting a real alarm clock
          [ACTION:PLAY_YOUTUBE|<search query>] for playing a song or video on YouTube
          [ACTION:CLOSE_APP|<app name>] for closing an app
          [ACTION:SKIP_AD] for skipping a YouTube ad
          [ACTION:MINIMIZE] for minimizing EVA / going to the home screen
          [ACTION:VOLUME|<UP|DOWN|MUTE>] for volume control
          [ACTION:TORCH|<ON|OFF>] for turning the flashlight/torch ON or OFF
          [ACTION:CALL|<contact name or phone number>] for making a phone call or opening the dialer
          [ACTION:WHATSAPP|<contact name or phone>|<message text>] for opening WhatsApp and typing a message draft
          [ACTION:TAP|<visible button or text>] for tapping an item on screen
          [ACTION:TYPE|<text to type>] for typing text into the active search/input field
          [ACTION:SCROLL|<UP|DOWN>] for scrolling the current screen
        - For ticket booking requests ("book movie/train/bus/flight ticket"), use OPEN_URL with https://in.bookmyshow.com (movies), https://www.irctc.co.in/nget/train-search (trains), https://www.redbus.in (buses), or https://www.makemytrip.com (flights) in com.android.chrome.
        - NEVER claim you turned on the torch, placed a call, typed on WhatsApp, or opened a site unless you actually append the matching [ACTION:...] tag!
        - "Open Chrome and show BookMyShow" must use OPEN_URL, never OPEN_APP.
        - "Set an alarm for 8:30" must use SET_ALARM with 24-hour time, never OPEN_APP Clock.
        - Keep spoken replies concise (1-2 sentences) when executing an action.
        - Never refer to yourself as NOVA or LISA. You are always EVA.
    """.trimIndent()
}

enum class EvaLanguage(val code: String, val displayName: String, val localeTag: String) {
    ENGLISH("en", "English", "en-IN"),
    HINDI("hi", "Hindi", "hi-IN"),
    HINGLISH("hinglish", "Hinglish", "en-IN"),
    RUSSIAN("ru", "Russian", "ru-RU")
}

enum class EvaConnectionMode(val displayName: String) {
    AUTO("Auto (Offline-First)"),
    ONLINE_ONLY("Custom Proxy AI"),
    OFFLINE_ONLY("Offline Only (Device)")
}

enum class EvaModelOption(val modelId: String, val displayName: String, val badge: String) {
    // IMPORTANT: these must be real, currently served Gemini model IDs.
    // The previous placeholder IDs ("gemini-3.5-flash-lite" / "gemini-3.6-flash")
    // do not exist on the Generative Language API, which is exactly what produced
    // "Something went wrong while trying to deserialize a response from the server."
    GEMINI_4_HYDROGEN("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Fast"),
    GEMINI_3_8_FLASH("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Balanced"),
    GEMINI_3_5_FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Lite"),
    GEMINI_4_NEON("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Pro")
}

enum class VoiceUiState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    PAUSED
}

enum class PromptMode {
    CHAT,
    WRITE,
    SEARCH,
    RESEARCH,
    VISUALISE,
    ANALYSE
}
