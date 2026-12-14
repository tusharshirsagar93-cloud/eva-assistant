package com.eva.assistant.core.ai

import java.util.Locale

/**
 * Resolves spoken site names into real https URLs and knows which package a
 * "browser" means. Pure Kotlin, no Android dependency, so it is unit-testable.
 */
object EvaUrlResolver {

    const val CHROME_PACKAGE = "com.android.chrome"

    private val knownSites: Map<String, String> = mapOf(
        "bookmyshow" to "https://in.bookmyshow.com",
        "book my show" to "https://in.bookmyshow.com",
        "बुकमायशो" to "https://in.bookmyshow.com",
        "amazon" to "https://www.amazon.in",
        "अमेज़न" to "https://www.amazon.in",
        "flipkart" to "https://www.flipkart.com",
        "फ्लिपकार्ट" to "https://www.flipkart.com",
        "myntra" to "https://www.myntra.com",
        "ajio" to "https://www.ajio.com",
        "meesho" to "https://www.meesho.com",
        "nykaa" to "https://www.nykaa.com",
        "google" to "https://www.google.com",
        "गूगल" to "https://www.google.com",
        "youtube" to "https://www.youtube.com",
        "gmail" to "https://mail.google.com",
        "maps" to "https://maps.google.com",
        "google maps" to "https://maps.google.com",
        "whatsapp" to "https://web.whatsapp.com",
        "whatsapp web" to "https://web.whatsapp.com",
        "instagram" to "https://www.instagram.com",
        "facebook" to "https://www.facebook.com",
        "twitter" to "https://x.com",
        "linkedin" to "https://www.linkedin.com",
        "reddit" to "https://www.reddit.com",
        "github" to "https://github.com",
        "stackoverflow" to "https://stackoverflow.com",
        "wikipedia" to "https://www.wikipedia.org",
        "netflix" to "https://www.netflix.com",
        "hotstar" to "https://www.hotstar.com",
        "prime video" to "https://www.primevideo.com",
        "jiocinema" to "https://www.jiocinema.com",
        "spotify" to "https://open.spotify.com",
        "paytm" to "https://paytm.com",
        "phonepe" to "https://www.phonepe.com",
        "zomato" to "https://www.zomato.com",
        "swiggy" to "https://www.swiggy.com",
        "irctc" to "https://www.irctc.co.in/nget/train-search",
        "redbus" to "https://www.redbus.in",
        "abhibus" to "https://www.abhibus.com",
        "ixigo" to "https://www.ixigo.com",
        "goibibo" to "https://www.goibibo.com",
        "easemytrip" to "https://www.easemytrip.com",
        "confirmtkt" to "https://www.confirmtkt.com",
        "pvr" to "https://www.pvrcinemas.com",
        "inox" to "https://www.inoxmovies.com",
        "district" to "https://www.district.in",
        "makemytrip" to "https://www.makemytrip.com",
        "oyo" to "https://www.oyorooms.com",
        "chatgpt" to "https://chatgpt.com",
        "gemini" to "https://gemini.google.com",
        "speedtest" to "https://www.speedtest.net",
        "weather" to "https://www.google.com/search?q=weather"
    )

    /**
     * Returns [CHROME_PACKAGE] when the user explicitly asked for Chrome.
     * Returns null for a generic "browser" request or when no browser was named.
     */
    fun browserPackageFor(spoken: String?): String? {
        val normalized = normalizeWords(spoken ?: return null)
        return when (normalized) {
            "chrome", "google chrome", "क्रोम", "गूगल क्रोम", "хром" -> CHROME_PACKAGE
            else -> null
        }
    }

    fun isBrowserWord(spoken: String?): Boolean {
        val normalized = normalizeWords(spoken ?: return false)
        return normalized in setOf(
            "chrome", "google chrome", "क्रोम", "गूगल क्रोम", "хром",
            "browser", "браузер", "ब्राउज़र", "web browser"
        )
    }

    fun knownSites(): Set<String> = knownSites.keys

    fun resolve(raw: String, allowBareDomainFallback: Boolean = true): String? {
        var candidate = raw.trim()
            .trim('"', '\'', ',', '.', '!', '?', '।')
            .replace(Regex("\\s+"), " ")
        if (candidate.isBlank()) return null

        val lower = normalizeWords(candidate)
        knownSites[lower]?.let { return it }

        // "book my show" vs "bookmyshow" and "www.bookmyshow.com"
        val compact = lower.replace(" ", "").removePrefix("www.")
        knownSites.entries
            .firstOrNull { (key, _) -> key.replace(" ", "") == compact }
            ?.let { return it.value }

        candidate = candidate.replace(Regex("(?i)^(open|kholo|khol do|открой)\\s+"), "").trim()
        if (candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("https://", ignoreCase = true)
        ) {
            return candidate
        }
        if (Regex("^[a-z0-9.-]+\\.[a-z]{2,}(/.*)?$", RegexOption.IGNORE_CASE).matches(candidate)) {
            return "https://$candidate"
        }
        if (!allowBareDomainFallback) return null
        if (Regex("^[a-z0-9-]{2,}$", RegexOption.IGNORE_CASE).matches(candidate)) {
            return "https://www.$candidate.com"
        }
        return null
    }

    /**
     * Builds a direct, deterministic search URL so EVA never has to fight the browser
     * omnibox or an app's search field to complete "open X and search Y".
     */
    fun searchUrlFor(siteUrl: String, query: String): String {
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val host = siteUrl.lowercase(Locale.ROOT)
        return when {
            "youtube." in host -> "https://www.youtube.com/results?search_query=$encoded"
            "amazon." in host -> "https://www.amazon.in/s?k=$encoded"
            "flipkart." in host -> "https://www.flipkart.com/search?q=$encoded"
            "google." in host -> "https://www.google.com/search?q=$encoded"
            "myntra." in host -> "https://www.myntra.com/$encoded"
            "zomato." in host -> "https://www.zomato.com/search?q=$encoded"
            "swiggy." in host -> "https://www.swiggy.com/search?query=$encoded"
            else -> {
                val domain = siteUrl.substringAfter("://").substringBefore("/").removePrefix("www.")
                "https://www.google.com/search?q=$encoded+site%3A$domain"
            }
        }
    }

    /** True when the phrase clearly refers to a web site rather than an installed app. */
    fun looksLikeWebsite(spoken: String): Boolean {
        val lower = normalizeWords(spoken)
        if (lower.contains("http://") || lower.contains("https://") || lower.contains("www.")) return true
        if (Regex("\\.(com|in|org|net|io|co|me|app)\\b").containsMatchIn(lower)) return true
        val compact = lower.replace(" ", "")
        return knownSites.keys.any { key ->
            key.length >= 3 && key.replace(" ", "").let { compact == it || compact.contains(it) }
        }
    }

    private fun normalizeWords(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}.:/ -]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
