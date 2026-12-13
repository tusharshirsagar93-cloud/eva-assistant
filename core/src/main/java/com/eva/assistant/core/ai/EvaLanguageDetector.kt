package com.eva.assistant.core.ai

import com.eva.assistant.core.model.EvaLanguage
import java.util.Locale

data class DetectedLanguage(
    val code: String,
    val displayName: String,
    val ttsLocale: Locale,
    val llmDirective: String
)

/**
 * Automatic script and lexical language detector shared across Voice, Chat, TTS,
 * and AI routing so EVA always understands and replies in the exact language
 * and script the user used.
 */
object EvaLanguageDetector {

    private val hinglishWords = setOf(
        "kya", "hai", "hain", "karo", "karna", "kardo", "batao", "bata", "kaise", "kaisi",
        "mujhe", "mera", "mere", "meri", "tum", "aap", "nahi", "nahin", "haan", "han",
        "ji", "baje", "lagao", "lagado", "kholo", "khol", "bajao", "chalao", "yaar", "bhai",
        "abhi", "kaun", "kyu", "kyun", "kab", "kahan", "accha", "acha", "theek", "thik",
        "shukriya", "dhanyawad", "namaste", "subah", "shaam", "sham", "raat", "liye",
        "samay", "gaana", "gana", "rasta", "paani", "khana", "bolo", "suno", "dekho",
        "band", "chalu", "peeche", "wapas", "upar", "neeche", "padho", "sunao", "dhundo",
        "khojo", "nikalo", "hatao", "badhao", "kam", "ho", "jao", "kar", "do", "mein", "me",
        "par", "pe", "se", "ko", "ki", "ka", "ke", "aur", "phir", "tareekh", "tarikh", "din",
        "aaj", "kal", "kitne", "kuch", "sab", "yahan", "wahan", "madad", "bataiye", "set"
    )

    private val marathiMarkers = listOf(
        "आहे", "नाही", "तुम्ही", "माझं", "माझा", "माझी", "मला", "कसं", "कसा", "कशी",
        "काय", "होतं", "बरं", "लवकर", "करतो", "करते", "सांग", "ठेव", "वाजता"
    )

    fun detect(text: String, fallback: EvaLanguage = EvaLanguage.HINGLISH): DetectedLanguage {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return fromFallback(fallback)

        var cyrillic = 0
        var devanagari = 0
        var gujarati = 0
        var tamil = 0
        var telugu = 0
        var kannada = 0
        var malayalam = 0
        var bengali = 0
        var gurmukhi = 0
        var latin = 0

        for (ch in trimmed) {
            when (ch.code) {
                in 0x0400..0x04FF -> cyrillic++
                in 0x0900..0x097F -> devanagari++
                in 0x0A80..0x0AFF -> gujarati++
                in 0x0B80..0x0BFF -> tamil++
                in 0x0C00..0x0C7F -> telugu++
                in 0x0C80..0x0CFF -> kannada++
                in 0x0D00..0x0D7F -> malayalam++
                in 0x0980..0x09FF -> bengali++
                in 0x0A00..0x0A7F -> gurmukhi++
                in 'a'.code..'z'.code, in 'A'.code..'Z'.code -> latin++
            }
        }

        val maxIndic = maxOf(devanagari, gujarati, tamil, telugu, kannada, malayalam, bengali, gurmukhi)
        if (cyrillic > 0 && cyrillic >= maxIndic && (cyrillic >= 3 || cyrillic >= latin / 2)) {
            return DetectedLanguage(
                code = "ru",
                displayName = "Russian (Cyrillic)",
                ttsLocale = Locale("ru", "RU"),
                llmDirective = "Russian using Cyrillic script"
            )
        }
        if (gujarati > 0 && gujarati >= maxIndic) {
            return DetectedLanguage(
                code = "gu",
                displayName = "Gujarati",
                ttsLocale = Locale("gu", "IN"),
                llmDirective = "Gujarati using Gujarati script"
            )
        }
        if (tamil > 0 && tamil >= maxIndic) {
            return DetectedLanguage(
                code = "ta",
                displayName = "Tamil",
                ttsLocale = Locale("ta", "IN"),
                llmDirective = "Tamil using Tamil script"
            )
        }
        if (telugu > 0 && telugu >= maxIndic) {
            return DetectedLanguage(
                code = "te",
                displayName = "Telugu",
                ttsLocale = Locale("te", "IN"),
                llmDirective = "Telugu using Telugu script"
            )
        }
        if (kannada > 0 && kannada >= maxIndic) {
            return DetectedLanguage(
                code = "kn",
                displayName = "Kannada",
                ttsLocale = Locale("kn", "IN"),
                llmDirective = "Kannada using Kannada script"
            )
        }
        if (malayalam > 0 && malayalam >= maxIndic) {
            return DetectedLanguage(
                code = "ml",
                displayName = "Malayalam",
                ttsLocale = Locale("ml", "IN"),
                llmDirective = "Malayalam using Malayalam script"
            )
        }
        if (bengali > 0 && bengali >= maxIndic) {
            return DetectedLanguage(
                code = "bn",
                displayName = "Bengali",
                ttsLocale = Locale("bn", "IN"),
                llmDirective = "Bengali using Bengali script"
            )
        }
        if (gurmukhi > 0 && gurmukhi >= maxIndic) {
            return DetectedLanguage(
                code = "pa",
                displayName = "Punjabi",
                ttsLocale = Locale("pa", "IN"),
                llmDirective = "Punjabi using Gurmukhi script"
            )
        }
        if (devanagari > 0) {
            val isMarathi = trimmed.contains('ळ') || marathiMarkers.any { trimmed.contains(it) }
            return if (isMarathi) {
                DetectedLanguage(
                    code = "mr",
                    displayName = "Marathi (Devanagari)",
                    ttsLocale = Locale("mr", "IN"),
                    llmDirective = "Marathi using Devanagari script"
                )
            } else {
                DetectedLanguage(
                    code = "hi",
                    displayName = "Hindi (Devanagari)",
                    ttsLocale = Locale("hi", "IN"),
                    llmDirective = "Hindi using Devanagari script"
                )
            }
        }

        if (latin > 0) {
            val tokens = trimmed.lowercase(Locale.ROOT)
                .split(Regex("[^a-z]+"))
                .filter { it.isNotEmpty() }
            val hinglishHits = tokens.count { it in hinglishWords }
            val hasStrongHinglish = hinglishHits >= 2 || (hinglishHits == 1 && tokens.size <= 5)
            return if (hasStrongHinglish) {
                DetectedLanguage(
                    code = "hinglish",
                    displayName = "Hinglish (Latin)",
                    ttsLocale = Locale("en", "IN"),
                    llmDirective = "Hinglish using Latin/Roman script (never Devanagari)"
                )
            } else {
                DetectedLanguage(
                    code = "en",
                    displayName = "English",
                    ttsLocale = Locale("en", "IN"),
                    llmDirective = "English using Latin script"
                )
            }
        }

        return fromFallback(fallback)
    }

    /**
     * Picks the most natural Android TTS Locale strictly from the actual script of EVA's
     * reply text so Cyrillic speaks in ru-RU, Devanagari in hi-IN / mr-IN, Gujarati in gu-IN,
     * Tamil in ta-IN, Telugu in te-IN, and Hinglish/English in en-IN.
     */
    fun detectTtsLocale(text: String, fallback: EvaLanguage = EvaLanguage.HINGLISH): Locale {
        val detected = detect(text, fallback)
        if (detected.code == "hinglish" || detected.code == "en") {
            return Locale("en", "IN")
        }
        return detected.ttsLocale
    }

    fun fromFallback(language: EvaLanguage): DetectedLanguage = when (language) {
        EvaLanguage.ENGLISH -> DetectedLanguage("en", "English", Locale("en", "IN"), "English")
        EvaLanguage.HINDI -> DetectedLanguage("hi", "Hindi", Locale("hi", "IN"), "Hindi (Devanagari or conversational Hindi)")
        EvaLanguage.HINGLISH -> DetectedLanguage("hinglish", "Hinglish", Locale("en", "IN"), "Hinglish (Latin/Roman script)")
        EvaLanguage.RUSSIAN -> DetectedLanguage("ru", "Russian", Locale("ru", "RU"), "Russian (Cyrillic script)")
    }
}
