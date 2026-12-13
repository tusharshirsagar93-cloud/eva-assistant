import { AutomationRequest, EvaConnectionMode, EvaLanguage } from '../types/eva';
import { parseClockTime } from './actionTagParser';
import { detectEvaLanguage } from './languageDetector';
import { EvaUrlResolver } from './urlResolver';

const ALARM_LABEL_FILLERS = new Set([
  'ka',
  'ki',
  'ke',
  'ko',
  'mein',
  'me',
  'par',
  'baje',
  'bajay',
  'the',
  'for',
  'please',
  'на',
  'в',
]);

function extractTimeFragment(text: string): string | null {
  const match = text.match(
    /(\d{1,2}\s*[:.\s]\s*\d{1,2}\s*(?:am|pm|a\.m|p\.m)?|\d{1,2}\s*(?:am|pm|baje|बजे|часов|часа|час|утра|дня|вечера|ночи|subah|shaam|raat))/i
  );
  return match ? match[0].trim() : null;
}

function extractAlarmLabel(text: string): string {
  const label = text
    .replace(/\b(set|lagao|lagado|laga\s*do|create|make|ka|ki|ke|for|at|please|karo|kar\s*do)\b/gi, ' ')
    .replace(/(alarm|अलार्म|будильник|поставь|установи|включи|clock|baje|बजे|am|pm|subah|shaam|raat|утра|вечера|часов|часа)/gi, ' ')
    .replace(/\d{1,2}\s*[:.]?\s*\d{0,2}/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();

  const meaningful = label
    .split(' ')
    .filter((w) => w.length > 2 && !ALARM_LABEL_FILLERS.has(w.toLowerCase()))
    .join(' ');
  return (meaningful || 'EVA Alarm').slice(0, 48);
}

function parseAlarmCommand(cleaned: string, lower: string): AutomationRequest | null {
  const mentionsAlarm = ['alarm', 'अलार्म', 'будильник'].some((k) => lower.includes(k));
  if (!mentionsAlarm) return null;

  const opensClockOnly =
    (lower.includes('clock') || lower.includes('घड़ी') || lower.includes('часы')) &&
    ['open', 'kholo', 'खोलो', 'открой', 'launch'].some((k) => lower.includes(k));
  if (opensClockOnly) return null;

  const timeText = extractTimeFragment(cleaned);
  if (!timeText) return null;
  const parsed = parseClockTime(timeText);
  if (!parsed) return null;

  return {
    type: 'SET_ALARM',
    hour: parsed.hour,
    minute: parsed.minute,
    label: extractAlarmLabel(cleaned),
  };
}

function parseOpenUrlCommand(lower: string): AutomationRequest | null {
  const hasOpenVerb = [
    'open',
    'kholo',
    'khol do',
    'khol',
    'dikhao',
    'launch',
    'browse',
    'खोलो',
    'दिखाओ',
    'открой',
    'покажи',
  ].some((v) => lower.includes(v));
  if (!hasOpenVerb) return null;

  const browserSpoken = [
    'google chrome',
    'chrome',
    'क्रोम',
    'गूगल क्रोम',
    'хром',
    'browser',
    'браузер',
    'ब्राउज़र',
  ].find((b) => lower.includes(b));

  const explicitUrl = lower.match(
    /(https?:\/\/[^\s]+|www\.[^\s]+|\b[a-z0-9-]+\.(?:com|in|org|net|io|co|me|app)(?:\/[^\s]*)?)/i
  )?.[0];

  if (!browserSpoken && !explicitUrl) return null;

  const withoutBrowser = lower
    .replace(/google chrome|chrome|क्रोम|गूगल क्रोम|хром|browser|браузер|ब्राउज़र/g, ' ');

  const matchedSite = EvaUrlResolver.knownSites()
    .filter((k) => k.length >= 3)
    .filter(
      (k) =>
        withoutBrowser.includes(k) ||
        withoutBrowser.replace(/\s+/g, '').includes(k.replace(/\s+/g, ''))
    )
    .sort((a, b) => b.length - a.length)[0];

  const rawUrl = explicitUrl ?? matchedSite;
  if (!rawUrl) return null;
  const url = EvaUrlResolver.resolve(rawUrl);
  if (!url) return null;
  return { type: 'OPEN_URL', url };
}

export function parseAutomationCommand(rawInput: string): AutomationRequest | null {
  const cleaned = rawInput
    .replace(/^((hello|hi|hey|ok)\s+)?(eva|ईवा|इवा)[,\s]*/i, '')
    .trim();
  const lower = cleaned.toLowerCase();

  const alarm = parseAlarmCommand(cleaned, lower);
  if (alarm) return alarm;

  const openUrl = parseOpenUrlCommand(lower);
  if (openUrl) return openUrl;

  if (
    lower.includes('car mode') ||
    lower.includes('driving mode') ||
    lower.includes('कार मोड') ||
    lower.includes('गाड़ी मोड') ||
    lower.includes('режим машины') ||
    lower.includes('режим авто')
  ) {
    return { type: 'OPEN_CAR_MODE' };
  }

  if (
    lower.includes('skip ad') ||
    lower.includes('skip ads') ||
    lower.includes('ad skip') ||
    lower.includes('विज्ञापन छोड़ो') ||
    lower.includes('пропусти рекламу') ||
    lower.includes('пропустить рекламу')
  ) {
    return { type: 'SKIP_AD' };
  }

  if (
    lower.includes('offline mode') ||
    lower === 'go offline' ||
    lower.includes('offline ho jao') ||
    lower.includes('offline karo') ||
    lower.includes('ऑफलाइन करो') ||
    lower.includes('ऑफलाइन हो जाओ') ||
    lower.includes('офлайн')
  ) {
    return { type: 'SET_CONNECTION_MODE', mode: EvaConnectionMode.OFFLINE_ONLY };
  }

  if (
    lower.includes('online mode') ||
    lower === 'go online' ||
    lower.includes('online ho jao') ||
    lower.includes('online karo') ||
    lower.includes('ऑनलाइन करो') ||
    lower.includes('ऑनलाइन हो जाओ') ||
    lower.includes('онлайн')
  ) {
    return { type: 'SET_CONNECTION_MODE', mode: EvaConnectionMode.AUTO };
  }

  if (
    lower.includes('what time') ||
    lower.includes('time is it') ||
    lower.includes('time batao') ||
    lower.includes('kitne baje') ||
    lower.includes('samay') ||
    lower.includes('कितने बजे') ||
    lower.includes('समय') ||
    lower.includes('टाइम') ||
    lower.includes('который час') ||
    lower.includes('сколько времени')
  ) {
    return { type: 'TELL_TIME' };
  }

  if (
    lower.includes('what date') ||
    lower.includes("today's date") ||
    lower.includes('aaj ki tareekh') ||
    lower.includes('tareekh') ||
    lower.includes('tarikh') ||
    lower.includes('तारीख') ||
    lower.includes('aaj ki date') ||
    lower.includes('date kya') ||
    lower.includes('kaun sa din') ||
    lower.includes('aaj kya din') ||
    lower.includes('कौन सा दिन') ||
    lower.includes('आज क्या दिन') ||
    lower.includes('какое сегодня число') ||
    lower.includes('какая сегодня дата') ||
    lower.includes('какой сегодня день') ||
    lower === 'date'
  ) {
    return { type: 'TELL_DATE' };
  }

  if (
    lower.includes('notification') ||
    lower.includes('नोटिफिकेशन') ||
    lower.includes('уведомлен')
  ) {
    if (
      ['read', 'padho', 'sunao', 'summary', 'summarize', 'check', 'kya', 'batao', 'पढ़ो', 'सुनाओ', 'прочитай', 'покажи'].some(
        (v) => lower.includes(v)
      )
    ) {
      return { type: 'READ_NOTIFICATIONS', limit: 8 };
    }
  }

  if (
    lower.startsWith('navigate to ') ||
    lower.startsWith('directions to ') ||
    lower.includes('ka rasta') ||
    lower.includes('rasta batao') ||
    lower.includes('rasta dikhao') ||
    lower.includes('रास्ता बताओ') ||
    lower.includes('रास्ता दिखाओ') ||
    lower.includes('ले चलो') ||
    lower.includes('maps me ') ||
    lower.includes('map lagao') ||
    lower.includes('maps lagao') ||
    lower.includes('मैप लगाओ') ||
    lower.includes('मैप्स लगाओ') ||
    lower.includes('मैप खोलो') ||
    lower.includes('मैप्स खोलो') ||
    lower.includes('जाना है') ||
    lower.includes('jana hai') ||
    lower.startsWith('построй маршрут ') ||
    lower.startsWith('маршрут до ')
  ) {
    const dest = cleaned
      .replace(
        /(navigate\s+to|directions\s+to|ka\s+rasta\s+batao|ka\s+rasta|rasta\s+batao|rasta\s+dikhao|रास्ता\s+बताओ|रास्ता\s+दिखाओ|ले\s+चलो|maps\s+me|maps\s+lagao|map\s+lagao|मैप्स\s+लगाओ|मैप\s+लगाओ|मैप\s+खोलो|मैप्स\s+खोलो|जाना\s+है|jana\s+hai|mujhe|मुझे|lagao|dikhao|построй\s+маршрут\s+до|построй\s+маршрут|маршрут\s+до)/gi,
        ''
      )
      .replace(/\s+/g, ' ')
      .trim();
    return dest ? { type: 'NAVIGATE_TO', destination: dest } : { type: 'OPEN_APP', appName: 'Google Maps' };
  }

  if (
    ((lower.includes('youtube') || lower.includes('यूट्यूब') || lower.includes('ютуб')) &&
      ['search', 'chalao', 'play', 'dikhao', 'kholo', 'open', 'lagao', 'bajao', 'sunao', 'खोलो', 'चलाओ', 'दिखाओ', 'बजाओ', 'открой', 'включи', 'найди'].some(
        (v) => lower.includes(v)
      )) ||
    ((lower.includes('gaana') || lower.includes('gana') || lower.includes('song') || lower.includes('गाना') || lower.includes('सॉन्ग')) &&
      ['bajao', 'chalao', 'lagao', 'sunao', 'बजाओ', 'चलाओ', 'लगाओ', 'सुनाओ'].some((v) => lower.includes(v)))
  ) {
    const query = cleaned
      .replace(
        /(ab\s+ye\s+chhodo|ye\s+chhodo|chhodo|chodo|ek\s+kaam\s+karo|एक\s+काम\s+करो|please|search\s+youtube\s+for|youtube\s+par|youtube\s+pe|search\s+on\s+youtube|यूट्यूब\s+पर|на\s+ютубе|в\s+ютубе|на\s+youtube|youtube|यूट्यूब|ютубе|ютуб|search\s+karo|search|chalao|dikhao|kholo|open|lagao|bajao|sunao|play|खोलो|चलाओ|दिखाओ|बजाओ|открой|включи|поставь|найди|wala\s+song|wala\s+gana|wala|for)/gi,
        ''
      )
      .replace(/\s+/g, ' ')
      .trim();
    return query ? { type: 'PLAY_YOUTUBE', query } : { type: 'OPEN_APP', appName: 'YouTube' };
  }

  if (
    lower.includes('open my settings') ||
    lower.includes('open settings') ||
    lower.includes('settings kholo') ||
    lower.includes('सेटिंग्स खोलो') ||
    lower.includes('открой настройки') ||
    lower === 'настройки'
  ) {
    return { type: 'OPEN_SETTINGS' };
  }

  if (
    lower.startsWith('open ') ||
    lower.startsWith('wapas ') ||
    lower.endsWith(' kholo') ||
    lower.endsWith(' खोलो') ||
    lower.startsWith('открой ')
  ) {
    const appName = cleaned
      .replace(/^(ek\s+kaam\s+karo\s+|एक\s+काम\s+करो\s+)?(open|wapas|открой)\s+/i, '')
      .replace(/\s+(kholo|खोलो|karo)$/i, '')
      .trim();
    return appName ? { type: 'OPEN_APP', appName } : null;
  }

  if (
    (lower.includes('increase') && lower.includes('volume')) ||
    lower.includes('volume badhao') ||
    lower.includes('volume up') ||
    lower.includes('увеличь громкость') ||
    lower.includes('громче')
  ) {
    return { type: 'ADJUST_VOLUME', direction: 'UP' };
  }

  if (
    (lower.includes('decrease') && lower.includes('volume')) ||
    lower.includes('volume kam') ||
    lower.includes('volume down') ||
    lower.includes('уменьши громкость') ||
    lower.includes('тише')
  ) {
    return { type: 'ADJUST_VOLUME', direction: 'DOWN' };
  }

  if (lower.includes('mute') && lower.includes('volume')) {
    return { type: 'ADJUST_VOLUME', direction: 'MUTE' };
  }

  if (
    lower.includes('save a note') ||
    lower.startsWith('save note') ||
    lower.startsWith('note ') ||
    lower.includes('note save') ||
    lower.includes('сохрани заметку') ||
    lower.includes('запиши заметку') ||
    lower.startsWith('заметка ')
  ) {
    const content =
      cleaned
        .replace(/(save a note|save note|note save karo|note|сохрани заметку|запиши заметку|заметка)[:\s]*/gi, '')
        .trim() || 'Quick note from Boss';
    const title = content.split(' ').slice(0, 5).join(' ');
    return { type: 'SAVE_NOTE', title, content };
  }

  if (
    lower.includes('reminder') ||
    lower.includes('remind me') ||
    lower.includes('yaad dilana') ||
    lower.includes('напомни') ||
    lower.includes('напоминание')
  ) {
    const title =
      cleaned
        .replace(/(create a reminder for tomorrow|create reminder|set reminder|remind me to|reminder|создай напоминание|поставь напоминание|напомни мне|напомни|напоминание)[:\s]*/gi, '')
        .trim() || 'Follow-up task';
    return { type: 'CREATE_REMINDER', title };
  }

  if (
    (lower.includes('whatsapp') || lower.includes('ватсап')) &&
    (lower.includes('draft') || lower.includes('message') || lower.includes('send') || lower.includes('напиши') || lower.includes('сообщение') || lower.includes('отправь'))
  ) {
    const msg =
      cleaned
        .replace(/(draft a whatsapp message|whatsapp message|send whatsapp|напиши в ватсап|отправь в ватсап|сообщение в ватсап|ватсап)[:\s]*/gi, '')
        .trim() || 'Hello from EVA';
    return { type: 'DRAFT_WHATSAPP', message: msg };
  }

  if (
    lower.startsWith('search for ') ||
    lower.startsWith('search ') ||
    lower.includes('google search') ||
    lower.endsWith(' search karo') ||
    lower.startsWith('найди ') ||
    lower.startsWith('поищи ')
  ) {
    const query = cleaned
      .replace(/(^search for|^search|^google search|search karo$|^найди|^поищи)/gi, '')
      .trim();
    return query ? { type: 'WEB_SEARCH', query } : null;
  }

  return null;
}

export function getOfflineFallbackReply(input: string, language: EvaLanguage): string {
  const lower = input.toLowerCase();
  const detected = detectEvaLanguage(input, language);
  if (
    lower.includes('hello') ||
    lower.includes('hi') ||
    lower.includes('namaste') ||
    lower.includes('hey eva') ||
    lower.includes('привет') ||
    lower.includes('здравствуй') ||
    lower.includes('добрый')
  ) {
    switch (detected.code) {
      case 'ru':
        return 'Да, Босс, я готова! Сейчас включён офлайн-режим, но я могу открыть сервисы, включить YouTube, сохранить заметку или подсказать время и дату.';
      case 'hi':
        return 'जी बॉस, मैं तैयार हूँ! अभी लोकल ऑफलाइन मोड चालू है — आप ऐप्स खोलने, YouTube चलाने, नोट्स, रिमाइंडर या समय पूछ सकते हैं।';
      case 'mr':
        return 'हो बॉस, मी तयार आहे! सध्या ऑफलाइन मोड चालू आहे — तुम्ही अ‍ॅप्स, YouTube, नोट्स, अलार्म किंवा वेळ विचारू शकता.';
      case 'gu':
        return 'હા બોસ, હું તૈયાર છું! અત્યારે ઓફલાઇન મોડ ચાલુ છે — તમે એપ્સ, YouTube, નોટ્સ કે સમય પૂછી શકો છો.';
      case 'hinglish':
        return "Ji Boss, I'm ready! Abhi offline mode active hai. Aap local commands jaise YouTube play, open app, save note, reminder ya navigation bol sakte hain.";
      default:
        return "Yes Boss, I'm ready! I'm currently in offline mode, so I can help with local commands, YouTube search, notes, reminders, alarms, and navigation.";
    }
  }
  if (lower.includes('who are you') || lower.includes('tum kaun ho') || lower.includes('кто ты')) {
    switch (detected.code) {
      case 'ru':
        return 'Я EVA — ваш персональный голосовой ассистент, Босс. Сейчас работаю в локальном офлайн-режиме.';
      case 'hi':
        return 'मैं EVA हूँ — आपकी पर्सनल AI असिस्टेंट, बॉस। अभी लोकल ऑफलाइन मोड चालू है।';
      case 'hinglish':
        return 'Main EVA hoon — aapki personal AI assistant, Boss. Abhi local offline mode chal raha hai.';
      default:
        return "I'm EVA — your Enhanced Virtual Assistant, Boss. Currently running in local offline mode.";
    }
  }
  switch (detected.code) {
    case 'ru':
      return 'Босс, сейчас включён офлайн-режим, поэтому облачный ИИ Gemini недоступен. Но я могу выполнить локальные команды: время, дата, YouTube, заметки, напоминания и запуск сервисов.';
    case 'hi':
      return 'बॉस, अभी ऑफलाइन मोड है इसलिए Gemini क्लाउड AI बंद है। लेकिन मैं लोकल कमांड्स जैसे समय, तारीख, YouTube, नोट्स, रिमाइंडर और अलार्म तुरंत कर सकती हूँ।';
    case 'mr':
      return 'बॉस, सध्या ऑफलाइन मोड चालू आहे, पण मी वेळ, तारीख, YouTube, नोट्स, रिमाइंडर आणि अलार्म लगेच करू शकते.';
    case 'gu':
      return 'બોસ, અત્યારે ઓફલાઇન મોડ છે, પણ હું સમય, તારીખ, YouTube, નોટ્સ, રિમાઇન્ડર અને અલાર્મ તરત કરી શકું છું.';
    case 'ta':
      return 'பாஸ், இப்போது ஆஃப்லைன் பயன்முறை உள்ளது, ஆனால் நேரம், தேதி, YouTube, குறிப்புகள் மற்றும் அலாரம் உடனே செய்ய முடியும்.';
    case 'te':
      return 'బాస్, ప్రస్తుతం ఆఫ్‌లైన్ మోడ్‌లో ఉన్నాము, కానీ సమయం, తేదీ, YouTube, నోట్స్ మరియు అలారం వెంటనే చేయగలను.';
    case 'hinglish':
      return 'Boss, abhi offline mode hai isliye Gemini cloud AI band hai. Lekin main local commands jaise YouTube play, open app, note, reminder, alarm, time ya navigation kar sakti hoon.';
    default:
      return "Boss, I'm currently in offline mode, so Gemini cloud intelligence isn't active. I can still run local commands like YouTube search, opening web apps, saving notes, setting reminders, alarms, or navigation.";
  }
}
