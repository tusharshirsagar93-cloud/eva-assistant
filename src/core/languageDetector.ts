import { EvaLanguage } from '../types/eva';

export interface DetectedLanguageInfo {
  code: string;
  displayName: string;
  ttsLocale: string;
  llmDirective: string;
}

const HINGLISH_WORDS = new Set([
  'kya', 'hai', 'hain', 'karo', 'karna', 'kardo', 'batao', 'bata', 'kaise', 'kaisi',
  'mujhe', 'mera', 'mere', 'meri', 'tum', 'aap', 'nahi', 'nahin', 'haan', 'han',
  'ji', 'baje', 'lagao', 'lagado', 'kholo', 'khol', 'bajao', 'chalao', 'yaar', 'bhai',
  'abhi', 'kaun', 'kyu', 'kyun', 'kab', 'kahan', 'accha', 'acha', 'theek', 'thik',
  'shukriya', 'dhanyawad', 'namaste', 'subah', 'shaam', 'sham', 'raat', 'liye',
  'samay', 'gaana', 'gana', 'rasta', 'paani', 'khana', 'bolo', 'suno', 'dekho',
  'band', 'chalu', 'peeche', 'wapas', 'upar', 'neeche', 'padho', 'sunao', 'dhundo',
  'khojo', 'nikalo', 'hatao', 'badhao', 'kam', 'ho', 'jao', 'kar', 'do', 'mein', 'me',
  'par', 'pe', 'se', 'ko', 'ki', 'ka', 'ke', 'aur', 'phir', 'tareekh', 'tarikh', 'din',
  'aaj', 'kal', 'kitne', 'kuch', 'sab', 'yahan', 'wahan', 'madad', 'bataiye', 'set',
]);

const MARATHI_MARKERS = [
  'आहे', 'नाही', 'तुम्ही', 'माझं', 'माझा', 'माझी', 'मला', 'कसं', 'कसा', 'कशी',
  'काय', 'होतं', 'बरं', 'लवकर', 'करतो', 'करते', 'सांग', 'ठेव', 'वाजता',
];

export function detectEvaLanguage(
  text: string,
  fallback: EvaLanguage = EvaLanguage.HINGLISH
): DetectedLanguageInfo {
  const trimmed = text.trim();
  if (!trimmed) return fromFallbackLanguage(fallback);

  let cyrillic = 0;
  let devanagari = 0;
  let gujarati = 0;
  let tamil = 0;
  let telugu = 0;
  let kannada = 0;
  let malayalam = 0;
  let bengali = 0;
  let gurmukhi = 0;
  let latin = 0;

  for (const ch of trimmed) {
    const code = ch.charCodeAt(0);
    if (code >= 0x0400 && code <= 0x04ff) cyrillic++;
    else if (code >= 0x0900 && code <= 0x097f) devanagari++;
    else if (code >= 0x0a80 && code <= 0x0aff) gujarati++;
    else if (code >= 0x0b80 && code <= 0x0bff) tamil++;
    else if (code >= 0x0c00 && code <= 0x0c7f) telugu++;
    else if (code >= 0x0c80 && code <= 0x0cff) kannada++;
    else if (code >= 0x0d00 && code <= 0x0d7f) malayalam++;
    else if (code >= 0x0980 && code <= 0x09ff) bengali++;
    else if (code >= 0x0a00 && code <= 0x0a7f) gurmukhi++;
    else if ((code >= 65 && code <= 90) || (code >= 97 && code <= 122)) latin++;
  }

  const maxIndic = Math.max(
    devanagari,
    gujarati,
    tamil,
    telugu,
    kannada,
    malayalam,
    bengali,
    gurmukhi
  );

  if (cyrillic > 0 && cyrillic >= maxIndic && (cyrillic >= 3 || cyrillic >= Math.floor(latin / 2))) {
    return {
      code: 'ru',
      displayName: 'Russian (Cyrillic)',
      ttsLocale: 'ru-RU',
      llmDirective: 'Russian using Cyrillic script',
    };
  }
  if (gujarati > 0 && gujarati >= maxIndic) {
    return {
      code: 'gu',
      displayName: 'Gujarati',
      ttsLocale: 'gu-IN',
      llmDirective: 'Gujarati using Gujarati script',
    };
  }
  if (tamil > 0 && tamil >= maxIndic) {
    return {
      code: 'ta',
      displayName: 'Tamil',
      ttsLocale: 'ta-IN',
      llmDirective: 'Tamil using Tamil script',
    };
  }
  if (telugu > 0 && telugu >= maxIndic) {
    return {
      code: 'te',
      displayName: 'Telugu',
      ttsLocale: 'te-IN',
      llmDirective: 'Telugu using Telugu script',
    };
  }
  if (kannada > 0 && kannada >= maxIndic) {
    return {
      code: 'kn',
      displayName: 'Kannada',
      ttsLocale: 'kn-IN',
      llmDirective: 'Kannada using Kannada script',
    };
  }
  if (malayalam > 0 && malayalam >= maxIndic) {
    return {
      code: 'ml',
      displayName: 'Malayalam',
      ttsLocale: 'ml-IN',
      llmDirective: 'Malayalam using Malayalam script',
    };
  }
  if (bengali > 0 && bengali >= maxIndic) {
    return {
      code: 'bn',
      displayName: 'Bengali',
      ttsLocale: 'bn-IN',
      llmDirective: 'Bengali using Bengali script',
    };
  }
  if (gurmukhi > 0 && gurmukhi >= maxIndic) {
    return {
      code: 'pa',
      displayName: 'Punjabi',
      ttsLocale: 'pa-IN',
      llmDirective: 'Punjabi using Gurmukhi script',
    };
  }
  if (devanagari > 0) {
    const isMarathi = trimmed.includes('ळ') || MARATHI_MARKERS.some((m) => trimmed.includes(m));
    return isMarathi
      ? {
          code: 'mr',
          displayName: 'Marathi (Devanagari)',
          ttsLocale: 'mr-IN',
          llmDirective: 'Marathi using Devanagari script',
        }
      : {
          code: 'hi',
          displayName: 'Hindi (Devanagari)',
          ttsLocale: 'hi-IN',
          llmDirective: 'Hindi using Devanagari script',
        };
  }

  if (latin > 0) {
    const tokens = trimmed
      .toLowerCase()
      .split(/[^a-z]+/)
      .filter(Boolean);
    const hits = tokens.filter((t) => HINGLISH_WORDS.has(t)).length;
    if (hits >= 2 || (hits === 1 && tokens.length <= 5)) {
      return {
        code: 'hinglish',
        displayName: 'Hinglish (Latin)',
        ttsLocale: 'en-IN',
        llmDirective: 'Hinglish using Latin/Roman script (never Devanagari)',
      };
    }
    return {
      code: 'en',
      displayName: 'English',
      ttsLocale: 'en-IN',
      llmDirective: 'English using Latin script',
    };
  }

  return fromFallbackLanguage(fallback);
}

export function detectTtsLocale(
  text: string,
  fallback: EvaLanguage = EvaLanguage.HINGLISH
): string {
  const detected = detectEvaLanguage(text, fallback);
  if (detected.code === 'hinglish' || detected.code === 'en') {
    return 'en-IN';
  }
  return detected.ttsLocale;
}

export function fromFallbackLanguage(language: EvaLanguage): DetectedLanguageInfo {
  switch (language) {
    case EvaLanguage.ENGLISH:
      return {
        code: 'en',
        displayName: 'English',
        ttsLocale: 'en-IN',
        llmDirective: 'English',
      };
    case EvaLanguage.HINDI:
      return {
        code: 'hi',
        displayName: 'Hindi',
        ttsLocale: 'hi-IN',
        llmDirective: 'Hindi using Devanagari script',
      };
    case EvaLanguage.HINGLISH:
      return {
        code: 'hinglish',
        displayName: 'Hinglish',
        ttsLocale: 'en-IN',
        llmDirective: 'Hinglish using Latin/Roman script',
      };
    case EvaLanguage.RUSSIAN:
      return {
        code: 'ru',
        displayName: 'Russian',
        ttsLocale: 'ru-RU',
        llmDirective: 'Russian using Cyrillic script',
      };
  }
}
