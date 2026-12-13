import { AutomationRequest, VolumeDirection } from '../types/eva';
import { EvaUrlResolver } from './urlResolver';

const TAG_REGEX = /\[ACTION\s*:([A-Z_]+)(?:\|([^\]]*))?\]/gi;

export interface ParsedReply {
  text: string;
  actions: AutomationRequest[];
}

export function parseClockTime(raw: string): { hour: number; minute: number } | null {
  const normalized = raw
    .toLowerCase()
    .replace(/।/g, ' ')
    .replace(/\./g, ':')
    .replace(/बजे/g, ' baje ')
    .replace(/часов|часа|час/g, ' ')
    .trim();

  const match = normalized.match(/(\d{1,2})(?:\s*[:.\s]\s*(\d{1,2}))?/);
  if (!match) return null;
  let hour = parseInt(match[1], 10);
  const minute = match[2] ? Math.min(59, Math.max(0, parseInt(match[2], 10))) : 0;

  const isPm =
    normalized.includes('pm') ||
    normalized.includes('p.m') ||
    normalized.includes('shaam') ||
    normalized.includes('sham') ||
    normalized.includes('raat') ||
    normalized.includes('night') ||
    normalized.includes('evening') ||
    normalized.includes('вечер') ||
    normalized.includes('ноч') ||
    normalized.includes('дня') ||
    normalized.includes('днем') ||
    normalized.includes('днём') ||
    normalized.includes('शाम') ||
    normalized.includes('रात');

  const isAm =
    normalized.includes('am') ||
    normalized.includes('subah') ||
    normalized.includes('savere') ||
    normalized.includes('morning') ||
    normalized.includes('утр') ||
    normalized.includes('सुबह');

  if (Number.isNaN(hour) || hour > 23) return null;
  if (isPm && hour >= 1 && hour <= 11) hour += 12;
  if (isAm && hour === 12) hour = 0;

  return { hour: Math.min(23, Math.max(0, hour)), minute };
}

function stripDanglingTag(text: string): string {
  const start = text.lastIndexOf('[');
  if (start < 0) return text;
  const tail = text.slice(start);
  if (tail.includes(']')) return text;
  const upper = tail.toUpperCase();
  if (upper.startsWith('[A') || upper.startsWith('[ACTION')) {
    return text.slice(0, start);
  }
  return text;
}

export function sanitizeActionTags(text: string): string {
  let cleaned = text.replace(TAG_REGEX, ' ');
  cleaned = stripDanglingTag(cleaned);
  return cleaned
    .replace(/[ \t]{2,}/g, ' ')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

function toRequest(type: string, arg: string): AutomationRequest | null {
  switch (type) {
    case 'NAVIGATE':
    case 'DIRECTIONS':
      return arg
        ? { type: 'NAVIGATE_TO', destination: arg }
        : { type: 'OPEN_APP', appName: 'Google Maps' };
    case 'OPEN_APP':
      return arg ? { type: 'OPEN_APP', appName: arg } : null;
    case 'PLAY_YOUTUBE':
    case 'PLAY':
      return arg
        ? { type: 'PLAY_YOUTUBE', query: arg }
        : { type: 'OPEN_APP', appName: 'YouTube' };
    case 'SEARCH_YOUTUBE':
      return arg ? { type: 'SEARCH_YOUTUBE', query: arg } : null;
    case 'CLOSE_APP':
      return arg ? { type: 'CLOSE_APP', appName: arg } : null;
    case 'SKIP_AD':
      return { type: 'SKIP_AD' };
    case 'MINIMIZE':
    case 'GO_HOME':
      return { type: 'ACCESSIBILITY', command: 'GO_HOME' };
    case 'GO_BACK':
      return { type: 'ACCESSIBILITY', command: 'GO_BACK' };
    case 'OPEN_CAR_MODE':
      return { type: 'OPEN_CAR_MODE' };
    case 'VOLUME': {
      const upper = arg.toUpperCase() as VolumeDirection;
      if (upper === 'UP' || upper === 'DOWN' || upper === 'MUTE') {
        return { type: 'ADJUST_VOLUME', direction: upper };
      }
      return null;
    }
    case 'WEB_SEARCH':
    case 'SEARCH':
      return arg ? { type: 'WEB_SEARCH', query: arg } : null;
    case 'SAVE_NOTE': {
      const parts = arg.split('|');
      const title = parts[0]?.trim() || 'Note from Boss';
      const content = parts.slice(1).join('|').trim() || title;
      return { type: 'SAVE_NOTE', title, content };
    }
    case 'CREATE_REMINDER': {
      return { type: 'CREATE_REMINDER', title: arg || 'Reminder from Boss' };
    }
    case 'SET_ALARM':
    case 'ALARM': {
      if (!arg) return null;
      const parts = arg.split('|');
      const parsed = parseClockTime(parts[0] ?? '');
      if (!parsed) return null;
      const label = parts.slice(1).join(' ').trim() || undefined;
      return { type: 'SET_ALARM', hour: parsed.hour, minute: parsed.minute, label };
    }
    case 'OPEN_URL':
    case 'OPEN_WEBSITE':
    case 'BROWSE': {
      if (!arg) return null;
      const rawUrl = arg.split('|')[0]?.trim() ?? '';
      const resolved = EvaUrlResolver.resolve(rawUrl, false);
      return resolved ? { type: 'OPEN_URL', url: resolved } : null;
    }
    default:
      return null;
  }
}

function defaultReplyFor(action: AutomationRequest): string {
  switch (action.type) {
    case 'SET_ALARM':
      return 'Alarm set, Boss.';
    case 'OPEN_URL':
      return 'Opening that website, Boss.';
    case 'OPEN_APP':
      return `Opening ${action.appName}, Boss.`;
    case 'NAVIGATE_TO':
      return 'Starting navigation, Boss.';
    case 'PLAY_YOUTUBE':
      return 'Playing on YouTube, Boss.';
    case 'OPEN_CAR_MODE':
      return 'Switching to Car Mode, Boss.';
    default:
      return 'Done, Boss.';
  }
}

export function parseActionTags(rawReply: string): ParsedReply {
  const actions: AutomationRequest[] = [];
  const regex = new RegExp(TAG_REGEX.source, 'gi');
  let match: RegExpExecArray | null;
  while ((match = regex.exec(rawReply)) !== null) {
    const type = match[1].trim().toUpperCase();
    const arg = (match[2] ?? '').trim();
    const req = toRequest(type, arg);
    if (req) actions.push(req);
  }
  let clean = sanitizeActionTags(rawReply);
  if (!clean && actions.length > 0) {
    clean = defaultReplyFor(actions[0]);
  }
  return { text: clean, actions };
}
