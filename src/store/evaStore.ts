import { createContext, useContext } from 'react';
import {
  AlarmItem,
  ChatMessage,
  ConversationSummary,
  EvaConnectionMode,
  EvaLanguage,
  EvaModelOption,
  MemoryFact,
  MessageRole,
  NoteItem,
  PromptMode,
  ReminderItem,
  UserPreferences,
} from '../types/eva';
import { DEFAULT_PREFERENCES } from '../core/evaConfig';

const KEYS = {
  PREFS: 'eva_preferences_v1',
  ONBOARDED: 'eva_onboarded_v1',
  CONVERSATIONS: 'eva_conversations_v1',
  MESSAGES: 'eva_messages_v1',
  MEMORIES: 'eva_memories_v1',
  NOTES: 'eva_notes_v1',
  REMINDERS: 'eva_reminders_v1',
  ALARMS: 'eva_alarms_v1',
  NEXT_ID: 'eva_next_id_v1',
};

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function writeJson<T>(key: string, value: T): void {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // ignore storage quota issues
  }
}

export function nextNumericId(): number {
  const current = readJson<number>(KEYS.NEXT_ID, 100);
  const next = current + 1;
  writeJson(KEYS.NEXT_ID, next);
  return next;
}

export function loadPreferences(): UserPreferences {
  return { ...DEFAULT_PREFERENCES, ...readJson<Partial<UserPreferences>>(KEYS.PREFS, {}) };
}

export function savePreferences(prefs: UserPreferences): void {
  writeJson(KEYS.PREFS, prefs);
}

export function loadOnboarded(): boolean {
  return readJson<boolean>(KEYS.ONBOARDED, false);
}

export function saveOnboarded(value: boolean): void {
  writeJson(KEYS.ONBOARDED, value);
}

export function loadConversations(): ConversationSummary[] {
  return readJson<ConversationSummary[]>(KEYS.CONVERSATIONS, []);
}

export function saveConversations(items: ConversationSummary[]): void {
  writeJson(KEYS.CONVERSATIONS, items);
}

export function loadMessages(): ChatMessage[] {
  return readJson<ChatMessage[]>(KEYS.MESSAGES, []);
}

export function saveMessages(items: ChatMessage[]): void {
  writeJson(KEYS.MESSAGES, items);
}

export function loadMemories(): MemoryFact[] {
  return readJson<MemoryFact[]>(KEYS.MEMORIES, []);
}

export function saveMemories(items: MemoryFact[]): void {
  writeJson(KEYS.MEMORIES, items);
}

export function loadNotes(): NoteItem[] {
  return readJson<NoteItem[]>(KEYS.NOTES, []);
}

export function saveNotes(items: NoteItem[]): void {
  writeJson(KEYS.NOTES, items);
}

export function loadReminders(): ReminderItem[] {
  return readJson<ReminderItem[]>(KEYS.REMINDERS, []);
}

export function saveReminders(items: ReminderItem[]): void {
  writeJson(KEYS.REMINDERS, items);
}

export function loadAlarms(): AlarmItem[] {
  return readJson<AlarmItem[]>(KEYS.ALARMS, []);
}

export function saveAlarms(items: AlarmItem[]): void {
  writeJson(KEYS.ALARMS, items);
}

export interface EvaStoreContextValue {
  isOnboarded: boolean;
  isOnline: boolean;
  preferences: UserPreferences;
  conversations: ConversationSummary[];
  messages: ChatMessage[];
  memories: MemoryFact[];
  notes: NoteItem[];
  reminders: ReminderItem[];
  alarms: AlarmItem[];
  continueAsGuest: () => void;
  completeGoogleSignIn: (displayName: string) => void;
  updatePreferences: (patch: Partial<UserPreferences>) => void;
  toggleConnectionMode: () => void;
  selectModel: (model: EvaModelOption) => void;
  selectLanguage: (lang: EvaLanguage) => void;
  setConnectionMode: (mode: EvaConnectionMode) => void;
  createConversation: (title: string, mode?: PromptMode) => number;
  addMessage: (msg: Omit<ChatMessage, 'id' | 'timestampMillis'>) => ChatMessage;
  deleteConversation: (id: number) => void;
  clearAllConversations: () => void;
  saveMemory: (category: string, key: string, value: string) => void;
  updateMemory: (fact: MemoryFact) => void;
  deleteMemory: (id: number) => void;
  saveNote: (title: string, content: string) => void;
  deleteNote: (id: number) => void;
  saveReminder: (title: string, triggerTimeMillis?: number) => void;
  toggleReminder: (id: number, isCompleted: boolean) => void;
  deleteReminder: (id: number) => void;
  saveAlarm: (hour: number, minute: number, label?: string) => AlarmItem;
  deleteAlarm: (id: number) => void;
  clearAllPrivacyData: () => void;
  resetOnboarding: () => void;
}

export const EvaStoreContext = createContext<EvaStoreContextValue | null>(null);

export function useEvaStore(): EvaStoreContextValue {
  const ctx = useContext(EvaStoreContext);
  if (!ctx) throw new Error('useEvaStore must be used inside EvaStoreProvider');
  return ctx;
}

export function buildMessagePreview(role: MessageRole, content: string): string {
  const prefix = role === MessageRole.USER ? 'You: ' : '';
  return (prefix + content).slice(0, 80);
}
