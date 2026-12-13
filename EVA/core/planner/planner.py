"""Natural-language multilingual task planner (EN / HI / Hinglish / RU) without requiring cloud APIs."""

from __future__ import annotations

import re
from dataclasses import asdict, dataclass
from typing import Any
from urllib.parse import quote_plus


@dataclass(frozen=True)
class PlanStep:
    command: str
    args: dict[str, Any]
    requires_confirmation: bool


class TaskPlanner:
    """
    Produces concrete, verifiable accessibility steps for the Android screen agent.

    Only deterministic templates are emitted; anything ambiguous returns [] so the
    normal AI + native intent path handles it instead of blindly tapping the screen.
    """

    # Keep in sync with EvaUrlResolver.kt so voice and backend resolve the same sites.
    SITES: dict[str, str] = {
        "bookmyshow": "https://in.bookmyshow.com",
        "book my show": "https://in.bookmyshow.com",
        "amazon": "https://www.amazon.in",
        "flipkart": "https://www.flipkart.com",
        "myntra": "https://www.myntra.com",
        "google": "https://www.google.com",
        "youtube": "https://www.youtube.com",
        "gmail": "https://mail.google.com",
        "maps": "https://maps.google.com",
        "instagram": "https://www.instagram.com",
        "netflix": "https://www.netflix.com",
        "hotstar": "https://www.hotstar.com",
        "spotify": "https://open.spotify.com",
        "paytm": "https://paytm.com",
        "zomato": "https://www.zomato.com",
        "swiggy": "https://www.swiggy.com",
        "irctc": "https://www.irctc.co.in",
        "makemytrip": "https://www.makemytrip.com",
        "github": "https://github.com",
        "chatgpt": "https://chatgpt.com",
    }

    def screen_plan(self, goal: str) -> list[dict[str, Any]]:
        raw = (goal or "").strip()
        low = raw.lower()
        if not raw:
            return []

        # 1) "<app/site> ... search <query>" -> open, type, enter
        search = re.search(
            r"(?:search(?:\s+for)?|dhundo|dhoondo|khojo|find|ढूंढो|खोजो|найди)\s+(.+)$",
            raw,
            flags=re.IGNORECASE,
        )
        if search:
            query = self._clean_query(search.group(1))
            before = raw[: search.start()].strip()
            opener = self._opener_from(before)
            if opener and query:
                if opener["type"] == "OPEN_URL":
                    # Direct results URL beats typing into an unfocused omnibox.
                    return [
                        {
                            "type": "OPEN_URL",
                            "url": self._search_url(opener["url"], query),
                            **(
                                {"browser_package": opener["browser_package"]}
                                if "browser_package" in opener
                                else {}
                            ),
                        },
                        {"type": "WAIT", "millis": 1500},
                    ]
                return [
                    opener,
                    {"type": "WAIT", "millis": 1400},
                    {"type": "TAP_TEXT", "text": "Search", "timeout_ms": 4000},
                    {"type": "WAIT", "millis": 600},
                    {"type": "TYPE_TEXT", "text": query},
                    {"type": "PRESS_KEY", "key": "ENTER"},
                    {"type": "WAIT", "millis": 1500},
                ]

        # 2) "open X and tap Y"
        tap = re.search(r"(?:tap|click|dabao|दबाओ|нажми)\s+(.+)$", raw, flags=re.IGNORECASE)
        chained = any(k in low for k in (" and ", " aur ", " then ", " phir ", " и ", " потом "))
        if tap and chained:
            target = self._clean_query(tap.group(1))
            opener = self._opener_from(raw[: tap.start()])
            if opener and target:
                return [
                    opener,
                    {"type": "WAIT", "millis": 1500},
                    {"type": "WAIT_FOR_TEXT", "text": target, "timeout_ms": 6000},
                    {"type": "TAP_TEXT", "text": target, "timeout_ms": 5000},
                ]

        # 3) settings sub-section
        if "settings" in low or "सेटिंग" in low or "настрой" in low:
            label = None
            if any(k in low for k in ("wifi", "wi-fi", "वाई")):
                label = "Wi-Fi"
            elif "bluetooth" in low or "ब्लूटूथ" in low or "блютуз" in low:
                label = "Bluetooth"
            elif "battery" in low or "बैटरी" in low or "батаре" in low:
                label = "Battery"
            if label:
                return [
                    {"type": "OPEN_APP", "app_name": "Settings", "package": "com.android.settings"},
                    {"type": "WAIT", "millis": 1400},
                    {"type": "TAP_TEXT", "text": label, "timeout_ms": 6000},
                ]
        return []

    @staticmethod
    def _search_url(site_url: str, query: str) -> str:
        encoded = quote_plus(query)
        host = site_url.lower()
        if "youtube." in host:
            return f"https://www.youtube.com/results?search_query={encoded}"
        if "amazon." in host:
            return f"https://www.amazon.in/s?k={encoded}"
        if "flipkart." in host:
            return f"https://www.flipkart.com/search?q={encoded}"
        if "google." in host:
            return f"https://www.google.com/search?q={encoded}"
        if "myntra." in host:
            return f"https://www.myntra.com/{encoded}"
        if "zomato." in host:
            return f"https://www.zomato.com/search?q={encoded}"
        if "swiggy." in host:
            return f"https://www.swiggy.com/search?query={encoded}"
        from urllib.parse import urlparse

        domain = urlparse(site_url).netloc.replace("www.", "")
        return f"https://www.google.com/search?q={encoded}+site%3A{domain}"

    def _opener_from(self, fragment: str) -> dict[str, Any] | None:
        low = fragment.lower().strip()
        if not low:
            return None

        site_key = self._find_site(low)
        wants_browser = any(k in low for k in ("chrome", "browser", "क्रोम", "браузер", "хром"))
        explicit_url = re.search(
            r"(https?://\S+|www\.\S+|\b[a-z0-9-]+\.(?:com|in|org|net|io|co|me|app)\b)",
            low,
        )
        if site_key or explicit_url or (wants_browser and ("open" in low or "kholo" in low)):
            url = explicit_url.group(1) if explicit_url else self.SITES.get(site_key or "", None)
            if url:
                if not url.startswith("http"):
                    url = "https://" + url
                step: dict[str, Any] = {"type": "OPEN_URL", "url": url}
                if wants_browser:
                    step["browser_package"] = "com.android.chrome"
                return step

        app = self._extract_app_name(fragment)
        app = re.sub(
            r"\b(mein|me|pe|par|on|in|and|aur|then|phir|ke\s+baad|uske\s+baad|please|zara)\b",
            " ",
            app,
            flags=re.IGNORECASE,
        )
        app = re.sub(r"\s+", " ", app).strip(" .,")
        if app and app.lower() not in ("it", "that", "this", "the"):
            return {"type": "OPEN_APP", "app_name": app}
        return None

    def _find_site(self, low: str) -> str | None:
        compact = low.replace(" ", "")
        matches = [
            key
            for key in self.SITES
            if len(key) >= 3 and (key in low or key.replace(" ", "") in compact)
        ]
        return max(matches, key=len) if matches else None

    @staticmethod
    def _clean_query(value: str) -> str:
        cleaned = re.sub(
            r"\b(on|par|pe|me|mein|in|chrome|youtube|amazon|flipkart|bookmyshow|please)\b",
            " ",
            value,
            flags=re.IGNORECASE,
        )
        cleaned = re.sub(r"[.।!?]+$", "", cleaned.strip())
        return re.sub(r"\s+", " ", cleaned).strip()

    def plan(self, query: str) -> list[dict[str, Any]]:
        raw = query.strip()
        low = raw.lower()
        steps: list[PlanStep] = []

        if any(k in low for k in ("time", "samay", "kitne baje", "время")):
            steps.append(PlanStep("time_now", {}, False))

        if any(k in low for k in ("weather", "mausam", "temperature", "मौसम", "погода")):
            city = self._extract_city(raw)
            steps.append(PlanStep("weather_lookup", {"city": city}, False))

        if any(k in low for k in ("alarm", "अलार्म", "будильник")):
            hour, minute = self._extract_time(low)
            steps.append(PlanStep("set_alarm", {"hour": hour, "minute": minute, "label": "EVA Alarm"}, False))

        if any(k in low for k in ("whatsapp", "message bhejo", "send message", "сообщение")):
            steps.append(
                PlanStep(
                    "send_message",
                    {"channel": "whatsapp", "recipient": "Contact", "text": raw},
                    True,
                )
            )

        if any(k in low for k in ("open ", "kholo", "открой", "खोलो")) and not steps:
            app_name = self._extract_app_name(raw)
            if app_name:
                steps.append(PlanStep("open_app", {"app_name": app_name}, False))

        return [asdict(s) for s in steps]

    @staticmethod
    def _extract_city(text: str) -> str:
        m = re.search(r"(?:^|\s)(?:in|at|of|ka|ki|में|в)\s+([A-Za-zА-Яа-я]+)", text, flags=re.IGNORECASE)
        if m:
            candidate = m.group(1).strip()
            if candidate.lower() not in ("weather", "mausam", "today", "aaj", "kya"):
                return candidate
        m2 = re.search(r"\b([A-Za-z]+)\s+(?:ka\s+)?(?:weather|mausam)\b", text, flags=re.IGNORECASE)
        if m2 and m2.group(1).lower() not in ("aaj", "today", "what", "kya"):
            return m2.group(1).strip()
        return "Vadodara"

    @staticmethod
    def _extract_time(low: str) -> tuple[int, int]:
        m = re.search(r"(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje)?", low)
        if not m:
            return 7, 0
        hour = int(m.group(1))
        minute = int(m.group(2) or 0)
        ampm = (m.group(3) or "").lower()
        if (ampm == "pm" or any(w in low for w in ("raat", "shaam", "evening", "night"))) and 1 <= hour <= 11:
            hour += 12
        return max(0, min(hour, 23)), max(0, min(minute, 59))

    @staticmethod
    def _extract_app_name(text: str) -> str:
        cleaned = re.sub(
            r"\b(open|launch|please|zara|mere liye|kholo|khol do|открой|खोलो)\b",
            " ",
            text,
            flags=re.IGNORECASE,
        )
        return re.sub(r"\s+", " ", cleaned).strip()
