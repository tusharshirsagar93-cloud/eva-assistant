import { EvaConnectionMode, EvaLanguage, EvaModelOption, UserPreferences } from '../types/eva';

export const EVA_CONSTANTS = {
  APP_NAME: 'EVA',
  FULL_NAME: 'Enhanced Virtual Assistant',
  TAGLINE: 'Your Intelligent Personal AI',
  WAKE_WORD: 'Hey EVA',
  DEFAULT_GREETING: "Yes Boss, I'm ready!",
  HOME_GREETING: 'Hello Boss, what can I do for you today?',
  VERSION_LABEL: 'Version 5.0',
  SYSTEM_INSTRUCTION: `You are EVA (Enhanced Virtual Assistant), an intelligent, friendly, professional, and confident female personal AI assistant.
- Address the user as "Boss" naturally and respectfully.
- CRITICAL MULTILINGUAL RULE: Auto-detect the user's language and script in every message (English, Hindi in Devanagari, Hinglish in Roman/Latin script, Russian in Cyrillic, Gujarati, Marathi, Tamil, Telugu, etc.). ALWAYS reply in the EXACT same language and script the user used (Cyrillic for Russian, Devanagari for Devanagari Hindi/Marathi, Latin script for Hinglish/English, Gujarati/Tamil/Telugu script when used). Never ask the user to switch language settings.
- Keep responses clear, helpful, and natural for both reading and spoken voice output.
- When the user asks to perform an action, append ONE machine tag at the very end of your reply so the app executes it immediately:
  [ACTION:NAVIGATE|<destination>] for maps/directions/navigation
  [ACTION:OPEN_APP|<app name>] for launching a web app or service (e.g. Google Maps, YouTube, WhatsApp, Spotify)
  [ACTION:OPEN_URL|<https://full-url>] for opening a website
  [ACTION:SET_ALARM|<HH:MM 24-hour>|<optional label>] for setting an alarm
  [ACTION:PLAY_YOUTUBE|<search query>] for playing a song or video on YouTube
  [ACTION:SAVE_NOTE|<title>|<content>] for saving a note
  [ACTION:CREATE_REMINDER|<title>] for creating a reminder
  [ACTION:OPEN_CAR_MODE] for switching into Car Mode
  [ACTION:VOLUME|<UP|DOWN|MUTE>] for volume control
- "Open Chrome and show BookMyShow" must use OPEN_URL, never OPEN_APP.
- "Set an alarm for 8:30" must use SET_ALARM with 24-hour time, never OPEN_APP Clock.
- Keep spoken replies concise (1-2 sentences) when executing an action.
- Never refer to yourself as NOVA or LISA. You are always EVA.`,
};

export const LANGUAGE_META: Record<
  EvaLanguage,
  { code: string; displayName: string; localeTag: string }
> = {
  [EvaLanguage.ENGLISH]: { code: 'en', displayName: 'English', localeTag: 'en-IN' },
  [EvaLanguage.HINDI]: { code: 'hi', displayName: 'Hindi', localeTag: 'hi-IN' },
  [EvaLanguage.HINGLISH]: { code: 'hinglish', displayName: 'Hinglish', localeTag: 'en-IN' },
  [EvaLanguage.RUSSIAN]: { code: 'ru', displayName: 'Russian', localeTag: 'ru-RU' },
};

export const CONNECTION_MODE_LABELS: Record<EvaConnectionMode, string> = {
  [EvaConnectionMode.AUTO]: 'Auto (Hybrid)',
  [EvaConnectionMode.ONLINE_ONLY]: 'Online (Gemini)',
  [EvaConnectionMode.OFFLINE_ONLY]: 'Offline (Local)',
};

export const MODEL_OPTIONS: Record<
  EvaModelOption,
  { modelId: string; displayName: string; badge: string }
> = {
  [EvaModelOption.GEMINI_4_HYDROGEN]: {
    modelId: 'gemini-2.5-flash',
    displayName: 'Gemini 2.5 Flash',
    badge: 'Fast',
  },
  [EvaModelOption.GEMINI_3_8_FLASH]: {
    modelId: 'gemini-2.5-flash',
    displayName: 'Gemini 2.5 Balanced',
    badge: 'Balanced',
  },
  [EvaModelOption.GEMINI_3_5_FLASH_LITE]: {
    modelId: 'gemini-2.5-flash-lite',
    displayName: 'Gemini 2.5 Flash-Lite',
    badge: 'Lite',
  },
};

export const DEFAULT_PREFERENCES: UserPreferences = {
  wakeWordEnabled: true,
  backgroundListeningEnabled: false,
  preferredLanguage: EvaLanguage.HINGLISH,
  connectionMode: EvaConnectionMode.AUTO,
  selectedModel: EvaModelOption.GEMINI_4_HYDROGEN,
  selectedVoiceName: '',
  speechRate: 1.04,
  speechPitch: 1.15,
  notificationsEnabled: true,
  memoryEnabled: true,
  userName: 'Boss',
  isGuest: true,
  liveVoiceName: 'Aoede',
  autoStartVoiceOnLaunch: false,
};

export const LIVE_VOICE_PRESETS = [
  { id: 'Aoede', label: 'Aoede (Warm Female)' },
  { id: 'Kore', label: 'Kore (Clear Female)' },
  { id: 'Leda', label: 'Leda (Soft Female)' },
  { id: 'Zephyr', label: 'Zephyr (Bright Female)' },
];
