export enum MessageRole {
  USER = 'USER',
  ASSISTANT = 'ASSISTANT',
  SYSTEM = 'SYSTEM',
}

export enum EvaLanguage {
  ENGLISH = 'en',
  HINDI = 'hi',
  HINGLISH = 'hinglish',
  RUSSIAN = 'ru',
}

export enum EvaConnectionMode {
  AUTO = 'AUTO',
  ONLINE_ONLY = 'ONLINE_ONLY',
  OFFLINE_ONLY = 'OFFLINE_ONLY',
}

export enum EvaModelOption {
  GEMINI_4_HYDROGEN = 'GEMINI_4_HYDROGEN',
  GEMINI_3_8_FLASH = 'GEMINI_3_8_FLASH',
  GEMINI_3_5_FLASH_LITE = 'GEMINI_3_5_FLASH_LITE',
}

export enum VoiceUiState {
  IDLE = 'IDLE',
  LISTENING = 'LISTENING',
  THINKING = 'THINKING',
  SPEAKING = 'SPEAKING',
  PAUSED = 'PAUSED',
}

export enum PromptMode {
  CHAT = 'CHAT',
  WRITE = 'WRITE',
  SEARCH = 'SEARCH',
  RESEARCH = 'RESEARCH',
  VISUALISE = 'VISUALISE',
  ANALYSE = 'ANALYSE',
}

export enum EvaRoute {
  WELCOME = 'welcome',
  HOME = 'home',
  VOICE = 'voice',
  CAR_MODE = 'car_mode',
  CHAT = 'chat',
  MEMORY = 'memory',
  SETTINGS = 'settings',
}

export enum EvaBottomTab {
  HOME = 'HOME',
  HISTORY = 'HISTORY',
  CAR = 'CAR',
  PROFILE = 'PROFILE',
}

export interface ChatMessage {
  id: number;
  conversationId: number;
  role: MessageRole;
  content: string;
  timestampMillis: number;
  isOffline: boolean;
  modelUsed: string;
}

export interface ConversationSummary {
  id: number;
  title: string;
  lastMessagePreview: string;
  updatedAtMillis: number;
  mode: PromptMode;
}

export interface MemoryFact {
  id: number;
  category: string;
  key: string;
  value: string;
  updatedAtMillis: number;
}

export interface NoteItem {
  id: number;
  title: string;
  content: string;
  createdAtMillis: number;
}

export interface ReminderItem {
  id: number;
  title: string;
  triggerTimeMillis: number;
  isCompleted: boolean;
}

export interface AlarmItem {
  id: number;
  hour: number;
  minute: number;
  label: string;
  createdAtMillis: number;
}

export interface UserPreferences {
  wakeWordEnabled: boolean;
  backgroundListeningEnabled: boolean;
  preferredLanguage: EvaLanguage;
  connectionMode: EvaConnectionMode;
  selectedModel: EvaModelOption;
  selectedVoiceName: string;
  speechRate: number;
  speechPitch: number;
  notificationsEnabled: boolean;
  memoryEnabled: boolean;
  userName: string;
  isGuest: boolean;
  liveVoiceName: string;
  autoStartVoiceOnLaunch: boolean;
}

export type VolumeDirection = 'UP' | 'DOWN' | 'MUTE';
export type AccessibilityCommand = 'GO_BACK' | 'GO_HOME' | 'OPEN_RECENTS' | 'SCROLL_DOWN' | 'SCROLL_UP';

export type AutomationRequest =
  | { type: 'OPEN_APP'; appName: string }
  | { type: 'CLOSE_APP'; appName: string }
  | { type: 'OPEN_SETTINGS'; section?: string }
  | { type: 'CREATE_REMINDER'; title: string; hour?: number; minute?: number }
  | { type: 'SAVE_NOTE'; title: string; content: string }
  | { type: 'SET_ALARM'; hour: number; minute: number; label?: string }
  | { type: 'OPEN_URL'; url: string }
  | { type: 'ADJUST_VOLUME'; direction: VolumeDirection }
  | { type: 'WEB_SEARCH'; query: string }
  | { type: 'SEARCH_YOUTUBE'; query: string }
  | { type: 'PLAY_YOUTUBE'; query: string }
  | { type: 'NAVIGATE_TO'; destination: string }
  | { type: 'SKIP_AD' }
  | { type: 'OPEN_CAR_MODE' }
  | { type: 'ACCESSIBILITY'; command: AccessibilityCommand }
  | { type: 'DRAFT_WHATSAPP'; recipient?: string; message: string }
  | { type: 'TELL_TIME' }
  | { type: 'TELL_DATE' }
  | { type: 'READ_NOTIFICATIONS'; limit?: number }
  | { type: 'SET_CONNECTION_MODE'; mode: EvaConnectionMode };

export interface AutomationExecutionResult {
  success: boolean;
  message: string;
  requiresConfirmation?: boolean;
  pendingRequest?: AutomationRequest;
  navigateTo?: EvaRoute;
  externalUrl?: string;
}
