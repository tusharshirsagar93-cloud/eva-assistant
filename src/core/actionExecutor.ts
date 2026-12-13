import {
  AutomationExecutionResult,
  AutomationRequest,
  EvaConnectionMode,
  EvaRoute,
} from '../types/eva';
import { EvaStoreContextValue } from '../store/evaStore';

const WEB_APP_URLS: Record<string, string> = {
  youtube: 'https://www.youtube.com',
  'google maps': 'https://maps.google.com',
  maps: 'https://maps.google.com',
  whatsapp: 'https://web.whatsapp.com',
  gmail: 'https://mail.google.com',
  chrome: 'https://www.google.com',
  calendar: 'https://calendar.google.com',
  spotify: 'https://open.spotify.com',
  instagram: 'https://www.instagram.com',
  telegram: 'https://web.telegram.org',
  bookmyshow: 'https://in.bookmyshow.com',
  amazon: 'https://www.amazon.in',
  flipkart: 'https://www.flipkart.com',
  paytm: 'https://paytm.com',
  zomato: 'https://www.zomato.com',
  swiggy: 'https://www.swiggy.com',
  github: 'https://github.com',
};

function formatClock(hour: number, minute: number): string {
  const h12 = hour % 12 === 0 ? 12 : hour % 12;
  const ampm = hour >= 12 ? 'PM' : 'AM';
  const mm = String(minute).padStart(2, '0');
  return `${String(h12).padStart(2, '0')}:${mm} ${ampm}`;
}

export function executeAutomationRequest(
  request: AutomationRequest,
  store: EvaStoreContextValue,
  userConfirmed = false,
  languageCode?: string
): AutomationExecutionResult {
  const isRu = languageCode === 'ru';
  switch (request.type) {
    case 'TELL_TIME': {
      const now = new Date();
      const timeStr = now.toLocaleTimeString(isRu ? 'ru-RU' : [], {
        hour: '2-digit',
        minute: '2-digit',
      });
      return {
        success: true,
        message: isRu ? `Сейчас ${timeStr}, Босс.` : `It's ${timeStr}, Boss.`,
      };
    }

    case 'TELL_DATE': {
      const now = new Date();
      const dateStr = now.toLocaleDateString(isRu ? 'ru-RU' : [], {
        weekday: 'long',
        day: '2-digit',
        month: 'long',
        year: 'numeric',
      });
      return {
        success: true,
        message: isRu ? `Сегодня ${dateStr}, Босс.` : `Today is ${dateStr}, Boss.`,
      };
    }

    case 'SAVE_NOTE': {
      store.saveNote(request.title, request.content);
      return {
        success: true,
        message: isRu
          ? `Заметка сохранена, Босс: "${request.title}".`
          : `Note saved, Boss: "${request.title}".`,
      };
    }

    case 'CREATE_REMINDER': {
      const tomorrow = new Date();
      tomorrow.setDate(tomorrow.getDate() + 1);
      tomorrow.setHours(request.hour ?? 9, request.minute ?? 0, 0, 0);
      store.saveReminder(request.title, tomorrow.getTime());
      const formatted = tomorrow.toLocaleString(isRu ? 'ru-RU' : [], {
        weekday: 'short',
        day: '2-digit',
        month: 'short',
        hour: '2-digit',
        minute: '2-digit',
      });
      return {
        success: true,
        message: isRu
          ? `Напоминание создано на ${formatted}, Босс: "${request.title}".`
          : `Reminder created for ${formatted}, Boss: "${request.title}".`,
      };
    }

    case 'SET_ALARM': {
      const alarm = store.saveAlarm(request.hour, request.minute, request.label);
      const timeLabel = isRu
        ? `${String(alarm.hour).padStart(2, '0')}:${String(alarm.minute).padStart(2, '0')}`
        : formatClock(alarm.hour, alarm.minute);
      const labelSuffix =
        !alarm.label || alarm.label === 'EVA Alarm' ? '.' : ` (${alarm.label}).`;
      return {
        success: true,
        message: isRu
          ? `Будильник поставлен на ${timeLabel}, Босс${labelSuffix}`
          : `Alarm set for ${timeLabel}, Boss${labelSuffix}`,
      };
    }

    case 'OPEN_URL': {
      const pretty = request.url
        .replace(/^https?:\/\//i, '')
        .replace(/^www\./i, '')
        .replace(/\/$/, '');
      return {
        success: true,
        message: isRu
          ? `Готово открыть ${pretty} в браузере, Босс.`
          : `Ready to open ${pretty} in your browser, Boss.`,
        externalUrl: request.url,
      };
    }

    case 'WEB_SEARCH': {
      const url = `https://www.google.com/search?q=${encodeURIComponent(request.query)}`;
      return {
        success: true,
        message: isRu
          ? `Подготовила поиск в Google: "${request.query}", Босс.`
          : `Prepared Google search for "${request.query}", Boss.`,
        externalUrl: url,
      };
    }

    case 'SEARCH_YOUTUBE':
    case 'PLAY_YOUTUBE': {
      const url = `https://www.youtube.com/results?search_query=${encodeURIComponent(request.query)}`;
      return {
        success: true,
        message: isRu
          ? `Подготовила YouTube: "${request.query}", Босс.`
          : `Prepared YouTube for "${request.query}", Boss.`,
        externalUrl: url,
      };
    }

    case 'NAVIGATE_TO': {
      const url = `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(request.destination)}`;
      return {
        success: true,
        message: isRu
          ? `Маршрут до ${request.destination} готов в Google Maps, Босс.`
          : `Directions to ${request.destination} ready in Google Maps, Boss.`,
        externalUrl: url,
      };
    }

    case 'OPEN_APP': {
      const key = request.appName.toLowerCase().trim();
      const url = WEB_APP_URLS[key];
      if (url) {
        return {
          success: true,
          message: isRu
            ? `Готово открыть ${request.appName}, Босс.`
            : `Ready to open ${request.appName}, Boss.`,
          externalUrl: url,
        };
      }
      return {
        success: false,
        message: isRu
          ? `${request.appName} — нативное мобильное приложение, не доступное напрямую в веб-режиме, Босс.`
          : `${request.appName} is a native mobile app and isn't linked directly in this web workspace, Boss. Try opening a website by name or URL.`,
      };
    }

    case 'OPEN_CAR_MODE': {
      return {
        success: true,
        message: isRu
          ? 'Режим автомобиля включён, Босс. Удачной поездки!'
          : 'Car Mode ON, Boss. Safe driving!',
        navigateTo: EvaRoute.CAR_MODE,
      };
    }

    case 'OPEN_SETTINGS': {
      return {
        success: true,
        message: isRu ? 'Открываю настройки EVA, Босс.' : 'Opening EVA Settings, Boss.',
        navigateTo: EvaRoute.SETTINGS,
      };
    }

    case 'DRAFT_WHATSAPP': {
      if (!userConfirmed) {
        const target = request.recipient || 'a WhatsApp contact';
        return {
          success: false,
          message: isRu
            ? `Подтвердите, Босс: открыть WhatsApp Web с текстом "${request.message}"?`
            : `Please confirm, Boss: open WhatsApp Web to draft "${request.message}" for ${target}?`,
          requiresConfirmation: true,
          pendingRequest: request,
        };
      }
      const url = `https://wa.me/?text=${encodeURIComponent(request.message)}`;
      return {
        success: true,
        message: isRu ? 'Ссылка WhatsApp готова, Босс.' : 'WhatsApp draft link ready, Boss.',
        externalUrl: url,
      };
    }

    case 'READ_NOTIFICATIONS': {
      const activeReminders = store.reminders.filter((r) => !r.isCompleted);
      const alarms = store.alarms;
      if (activeReminders.length === 0 && alarms.length === 0) {
        return {
          success: true,
          message: 'No active reminders or alarms right now, Boss.',
        };
      }
      const parts: string[] = [];
      if (activeReminders.length > 0) {
        parts.push(
          `Active reminders: ${activeReminders
            .slice(0, 4)
            .map((r) => r.title)
            .join(', ')}`
        );
      }
      if (alarms.length > 0) {
        parts.push(
          `Alarms: ${alarms
            .slice(0, 3)
            .map((a) => `${formatClock(a.hour, a.minute)} (${a.label})`)
            .join(', ')}`
        );
      }
      return {
        success: true,
        message: parts.join(' · '),
      };
    }

    case 'SET_CONNECTION_MODE': {
      store.setConnectionMode(request.mode);
      if (request.mode === EvaConnectionMode.OFFLINE_ONLY) {
        return {
          success: true,
          message: 'Offline mode is now ON, Boss. Using local commands only.',
        };
      }
      return {
        success: true,
        message: store.isOnline
          ? 'Online mode is now ON, Boss. Gemini AI is ready!'
          : 'Online mode is ON, Boss, waiting for network connectivity.',
      };
    }

    case 'ADJUST_VOLUME': {
      return {
        success: true,
        message:
          request.direction === 'UP'
            ? 'Speech output volume boosted where supported, Boss.'
            : request.direction === 'DOWN'
              ? 'Speech output volume lowered where supported, Boss.'
              : 'EVA speech muted, Boss.',
      };
    }

    case 'SKIP_AD':
    case 'CLOSE_APP':
    case 'ACCESSIBILITY': {
      return {
        success: false,
        message:
          'System-level accessibility actions require Android native permissions and are not available in browser mode, Boss.',
      };
    }
  }
}
