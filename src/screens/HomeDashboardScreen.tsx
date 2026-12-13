import React, { useState } from 'react';
import {
  ArrowUp,
  Car,
  CheckCircle2,
  Code2,
  Languages,
  Mail,
  Mic,
  Pencil,
  Plus,
  Search,
  Sparkles,
  Trash2,
  X,
  Globe,
} from 'lucide-react';
import {
  EvaBottomTab,
  EvaConnectionMode,
  EvaLanguage,
  EvaRoute,
  PromptMode,
} from '../types/eva';
import { MODEL_OPTIONS } from '../core/evaConfig';
import { useEvaStore } from '../store/EvaStoreProvider';
import { EvaAuroraWave } from '../components/EvaVisuals';
import { EvaBottomNavBar, EvaTopBar } from '../components/EvaShellComponents';

interface HomeDashboardScreenProps {
  onNavigate: (route: EvaRoute, opts?: { conversationId?: number; prompt?: string; mode?: PromptMode }) => void;
}

export const HomeDashboardScreen: React.FC<HomeDashboardScreenProps> = ({ onNavigate }) => {
  const {
    preferences,
    isOnline,
    conversations,
    reminders,
    alarms,
    selectModel,
    toggleConnectionMode,
    deleteConversation,
    toggleReminder,
    deleteAlarm,
  } = useEvaStore();

  const [queryText, setQueryText] = useState('');
  const [activeMode, setActiveMode] = useState<PromptMode>(PromptMode.CHAT);
  const [showDrawerSheet, setShowDrawerSheet] = useState(false);
  const [showRemindersSheet, setShowRemindersSheet] = useState(false);
  const [showQuickCommandsSheet, setShowQuickCommandsSheet] = useState(false);

  const isRussian = preferences.preferredLanguage === EvaLanguage.RUSSIAN;
  const isForcedOffline = preferences.connectionMode === EvaConnectionMode.OFFLINE_ONLY;
  const effectiveOnline = isOnline && !isForcedOffline;
  const modelMeta = MODEL_OPTIONS[preferences.selectedModel];

  const handleSubmit = (e?: React.FormEvent) => {
    e?.preventDefault();
    const trimmed = queryText.trim();
    if (!trimmed) return;
    setQueryText('');
    onNavigate(EvaRoute.CHAT, { prompt: trimmed, mode: activeMode });
  };

  const handleTabSelected = (tab: EvaBottomTab) => {
    switch (tab) {
      case EvaBottomTab.HOME:
        break;
      case EvaBottomTab.HISTORY:
        onNavigate(EvaRoute.MEMORY);
        break;
      case EvaBottomTab.CAR:
        onNavigate(EvaRoute.CAR_MODE);
        break;
      case EvaBottomTab.PROFILE:
        onNavigate(EvaRoute.SETTINGS);
        break;
    }
  };

  const quickActions = [
    {
      title: isRussian ? 'AI Чат' : 'AI Chat',
      icon: Sparkles,
      color: 'text-[#A27BFF]',
      bg: 'bg-[#A27BFF]/20',
      onClick: () =>
        onNavigate(EvaRoute.CHAT, {
          prompt: isRussian ? 'Привет EVA, давай пообщаемся' : "Hi EVA, let's chat",
          mode: PromptMode.CHAT,
        }),
    },
    {
      title: isRussian ? 'Авто режим' : 'Car Mode',
      icon: Car,
      color: 'text-[#26E6FF]',
      bg: 'bg-[#26E6FF]/20',
      onClick: () => onNavigate(EvaRoute.CAR_MODE),
    },
    {
      title: isRussian ? 'Кратко' : 'Summarize',
      icon: Pencil,
      color: 'text-[#3EF2A4]',
      bg: 'bg-[#3EF2A4]/20',
      onClick: () =>
        onNavigate(EvaRoute.CHAT, {
          prompt: isRussian ? 'Сделай краткое резюме' : 'Summarize my key points clearly',
          mode: PromptMode.ANALYSE,
        }),
    },
    {
      title: isRussian ? 'Перевод' : 'Translate',
      icon: Languages,
      color: 'text-[#5CE1E6]',
      bg: 'bg-[#5CE1E6]/20',
      onClick: () =>
        onNavigate(EvaRoute.CHAT, {
          prompt: isRussian ? 'Переведи текст на русский и хинди' : 'Translate this text cleanly',
          mode: PromptMode.WRITE,
        }),
    },
    {
      title: isRussian ? 'Письмо' : 'Write Email',
      icon: Mail,
      color: 'text-[#7B4DFF]',
      bg: 'bg-[#7B4DFF]/20',
      onClick: () =>
        onNavigate(EvaRoute.CHAT, {
          prompt: isRussian ? 'Напиши деловое письмо' : 'Write a professional email',
          mode: PromptMode.WRITE,
        }),
    },
    {
      title: isRussian ? 'Код' : 'Code Helper',
      icon: Code2,
      color: 'text-[#E040FB]',
      bg: 'bg-[#E040FB]/20',
      onClick: () =>
        onNavigate(EvaRoute.CHAT, {
          prompt: isRussian ? 'Помоги с кодом' : 'Help me write clean code',
          mode: PromptMode.ANALYSE,
        }),
    },
  ];

  const quickCommands = [
    'Open YouTube',
    'What time is it?',
    'Create a reminder for tomorrow',
    'Save a note: Project EVA review',
    'Set alarm for 8:30 AM',
  ];

  return (
    <div className="eva-bg relative min-h-screen pb-28">
      <EvaTopBar
        selectedModel={preferences.selectedModel}
        connectionMode={preferences.connectionMode}
        isOnline={isOnline}
        showBackButton={false}
        onLeadingClick={() => setShowDrawerSheet(true)}
        onSelectModel={selectModel}
        onNotificationsClick={() => setShowRemindersSheet(true)}
      />

      <div className="pointer-events-none absolute inset-x-0 top-16 opacity-65">
        <EvaAuroraWave alpha={0.55} height={140} />
      </div>

      <main className="relative z-10 mx-auto max-w-4xl px-5 pt-4">
        {/* Greeting + Connection Mode Pill */}
        <section className="mb-5">
          <h1 className="font-display text-2xl font-semibold tracking-tight text-white sm:text-3xl">
            {isRussian ? `Привет, ${preferences.userName}` : `Hello ${preferences.userName}`}
          </h1>
          <p className="mt-0.5 text-sm text-[#B7BEE8]">
            {isRussian ? 'Чем я могу помочь сегодня?' : 'How can I help you today?'}
          </p>

          <button
            type="button"
            onClick={toggleConnectionMode}
            className={`eva-glass mt-3 inline-flex items-center gap-2 rounded-full px-3.5 py-1.5 text-xs font-medium text-white transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF] ${
              effectiveOnline ? 'border-[#3EF2A4]/50' : 'border-[#FFB74D]/60'
            }`}
          >
            <span
              className={`h-2 w-2 rounded-full ${effectiveOnline ? 'bg-[#3EF2A4]' : 'bg-[#FFB74D]'}`}
              aria-hidden="true"
            />
            <span>
              {isForcedOffline
                ? 'Offline Mode (Tap to switch Online)'
                : isOnline
                  ? `Online · ${modelMeta.displayName}`
                  : 'Offline · No Internet'}
            </span>
          </button>
        </section>

        {/* Glassmorphic AI Chat Input Card */}
        <section className="mb-6">
          <form onSubmit={handleSubmit} className="eva-glass-elevated rounded-3xl p-4">
            <div className="flex items-center gap-3">
              <Search size={20} className="shrink-0 text-[#B7BEE8]" />
              <input
                type="text"
                value={queryText}
                onChange={(e) => setQueryText(e.target.value)}
                placeholder={
                  activeMode === PromptMode.WRITE
                    ? 'What should I write for you, Boss?'
                    : activeMode === PromptMode.SEARCH
                      ? 'Search web or ask anything...'
                      : 'Ask anything...'
                }
                className="w-full bg-transparent text-[15px] text-white placeholder-[#7D86B8] focus:outline-none"
              />
              <button
                type="submit"
                aria-label="Send prompt"
                className="eva-btn-gradient flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-white transition-transform active:scale-95 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
              >
                <ArrowUp size={18} />
              </button>
            </div>

            <div className="mt-4 flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setShowQuickCommandsSheet(true)}
                  aria-label="Quick commands"
                  className="eva-glass flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-white transition-colors hover:border-[#26E6FF]/60"
                >
                  <Plus size={17} />
                </button>

                <button
                  type="button"
                  onClick={() =>
                    setActiveMode((m) => (m === PromptMode.WRITE ? PromptMode.CHAT : PromptMode.WRITE))
                  }
                  className={`flex items-center gap-1.5 rounded-full border px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 transition-colors ${
                    activeMode === PromptMode.WRITE
                      ? 'border-[#26E6FF] bg-[#7B4DFF]/45 text-white'
                      : 'border-white/20 bg-[#171C5E]/50 text-[#B7BEE8] hover:text-white'
                  }`}
                >
                  <Pencil size={14} />
                  <span>Write</span>
                </button>

                <button
                  type="button"
                  onClick={() =>
                    setActiveMode((m) =>
                      m === PromptMode.SEARCH ? PromptMode.CHAT : PromptMode.SEARCH
                    )
                  }
                  className={`flex items-center gap-1.5 rounded-full border px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 transition-colors ${
                    activeMode === PromptMode.SEARCH
                      ? 'border-[#26E6FF] bg-[#7B4DFF]/45 text-white'
                      : 'border-white/20 bg-[#171C5E]/50 text-[#B7BEE8] hover:text-white'
                  }`}
                >
                  <Globe size={14} />
                  <span>Search</span>
                </button>
              </div>

              <button
                type="button"
                onClick={() => onNavigate(EvaRoute.VOICE)}
                aria-label="Open Voice Assistant"
                className="eva-glass flex h-10 w-10 shrink-0 items-center justify-center rounded-full border-[#26E6FF]/45 text-white transition-colors hover:border-[#26E6FF]"
              >
                <Mic size={18} />
              </button>
            </div>
          </form>
        </section>

        {/* 3x2 Quick Actions Grid */}
        <section className="mb-7">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="font-display text-base font-semibold text-white">
              {isRussian ? 'Быстрые действия' : 'Quick Actions'}
            </h2>
            <button
              type="button"
              onClick={() => onNavigate(EvaRoute.CAR_MODE)}
              className="text-xs font-medium text-[#26E6FF] hover:underline"
            >
              {isRussian ? 'Авто режим' : 'Car Mode'}
            </button>
          </div>

          <div className="grid grid-cols-3 gap-2.5 sm:gap-3">
            {quickActions.map((tile) => {
              const IconComp = tile.icon;
              return (
                <button
                  key={tile.title}
                  type="button"
                  onClick={tile.onClick}
                  className="eva-glass flex h-24 flex-col items-center justify-center gap-2 rounded-2xl p-2.5 transition-colors hover:border-[#26E6FF]/50 active:scale-[0.98] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
                >
                  <div className={`flex h-9 w-9 items-center justify-center rounded-xl ${tile.bg} ${tile.color}`}>
                    <IconComp size={19} />
                  </div>
                  <span className="truncate text-xs font-medium text-white">{tile.title}</span>
                </button>
              );
            })}
          </div>
        </section>

        {/* History Section */}
        <section>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="font-display text-base font-semibold text-white">History</h2>
            <button
              type="button"
              onClick={() => onNavigate(EvaRoute.MEMORY)}
              className="text-xs font-medium text-[#B7BEE8] hover:text-white"
            >
              Memory & Vault
            </button>
          </div>

          {conversations.length === 0 ? (
            <button
              type="button"
              onClick={() =>
                onNavigate(EvaRoute.CHAT, {
                  prompt: "Yes Boss, I'm ready! Introduce yourself.",
                  mode: PromptMode.CHAT,
                })
              }
              className="eva-glass flex w-full items-center gap-3.5 rounded-2xl p-4 text-left transition-colors hover:border-[#26E6FF]/50"
            >
              <Sparkles size={20} className="shrink-0 text-[#A27BFF]" />
              <div>
                <p className="text-sm font-medium text-white">
                  Start your first conversation with EVA
                </p>
                <p className="mt-0.5 text-xs text-[#B7BEE8]">
                  Tap here or press the glowing orb to talk
                </p>
              </div>
            </button>
          ) : (
            <div className="flex flex-col gap-2.5">
              {conversations.slice(0, 6).map((convo) => {
                const timeText = new Date(convo.updatedAtMillis).toLocaleTimeString([], {
                  hour: '2-digit',
                  minute: '2-digit',
                });
                return (
                  <div
                    key={convo.id}
                    className="eva-glass flex items-center justify-between gap-3 rounded-2xl px-4 py-3 transition-colors hover:border-white/30"
                  >
                    <button
                      type="button"
                      onClick={() => onNavigate(EvaRoute.CHAT, { conversationId: convo.id })}
                      className="flex min-w-0 flex-1 items-center gap-3 text-left"
                    >
                      <Pencil size={17} className="shrink-0 text-[#B7BEE8]" />
                      <div className="min-w-0 flex-1">
                        <p className="truncate text-sm font-medium text-white">{convo.title}</p>
                        <p className="font-mono-tabular mt-0.5 text-xs text-[#7D86B8]">{timeText}</p>
                      </div>
                    </button>
                    <button
                      type="button"
                      onClick={() => deleteConversation(convo.id)}
                      aria-label={`Delete ${convo.title}`}
                      className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-[#7D86B8] transition-colors hover:bg-white/10 hover:text-[#FF5C7A]"
                    >
                      <Trash2 size={16} />
                    </button>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      </main>

      <EvaBottomNavBar
        selectedTab={EvaBottomTab.HOME}
        onTabSelected={handleTabSelected}
        onCenterOrbClick={() => onNavigate(EvaRoute.VOICE)}
      />

      {/* Drawer Modal Sheet */}
      {showDrawerSheet && (
        <ModalSheet title="EVA Menu" onClose={() => setShowDrawerSheet(false)}>
          <div className="flex flex-col gap-2.5">
            <SheetRow
              label="Voice Assistant (Hey EVA)"
              onClick={() => {
                setShowDrawerSheet(false);
                onNavigate(EvaRoute.VOICE);
              }}
            />
            <SheetRow
              label="Car Driving Mode (Hands-Free)"
              onClick={() => {
                setShowDrawerSheet(false);
                onNavigate(EvaRoute.CAR_MODE);
              }}
            />
            <SheetRow
              label="Memory, Notes & Reminders"
              onClick={() => {
                setShowDrawerSheet(false);
                onNavigate(EvaRoute.MEMORY);
              }}
            />
            <SheetRow
              label="Settings & Voice Controls"
              onClick={() => {
                setShowDrawerSheet(false);
                onNavigate(EvaRoute.SETTINGS);
              }}
            />
          </div>
        </ModalSheet>
      )}

      {/* Reminders & Alarms Modal Sheet */}
      {showRemindersSheet && (
        <ModalSheet title="Reminders & Alarms" onClose={() => setShowRemindersSheet(false)}>
          <div className="flex flex-col gap-3">
            {reminders.length === 0 && alarms.length === 0 ? (
              <p className="text-xs text-[#B7BEE8]">
                No active reminders or alarms yet, Boss. Try saying &quot;Create a reminder for tomorrow&quot; or &quot;Set alarm for 8:30 AM&quot;.
              </p>
            ) : (
              <>
                {alarms.map((alarm) => (
                  <div
                    key={alarm.id}
                    className="eva-glass flex items-center justify-between rounded-2xl px-4 py-3"
                  >
                    <div>
                      <p className="font-mono-tabular text-sm font-semibold text-[#26E6FF]">
                        {String(alarm.hour).padStart(2, '0')}:{String(alarm.minute).padStart(2, '0')}
                      </p>
                      <p className="text-xs text-[#B7BEE8]">{alarm.label}</p>
                    </div>
                    <button
                      type="button"
                      onClick={() => deleteAlarm(alarm.id)}
                      aria-label="Delete alarm"
                      className="text-[#FF5C7A] hover:opacity-80"
                    >
                      <Trash2 size={16} />
                    </button>
                  </div>
                ))}
                {reminders.map((reminder) => (
                  <button
                    key={reminder.id}
                    type="button"
                    onClick={() => toggleReminder(reminder.id, !reminder.isCompleted)}
                    className="eva-glass flex w-full items-center gap-3 rounded-2xl px-4 py-3 text-left"
                  >
                    <CheckCircle2
                      size={18}
                      className={reminder.isCompleted ? 'text-[#3EF2A4]' : 'text-[#7D86B8]'}
                    />
                    <span
                      className={`text-sm ${
                        reminder.isCompleted ? 'text-[#7D86B8] line-through' : 'text-white'
                      }`}
                    >
                      {reminder.title}
                    </span>
                  </button>
                ))}
              </>
            )}
          </div>
        </ModalSheet>
      )}

      {/* Quick Commands Sheet */}
      {showQuickCommandsSheet && (
        <ModalSheet title="Quick Commands for Boss" onClose={() => setShowQuickCommandsSheet(false)}>
          <div className="flex flex-col gap-2.5">
            {quickCommands.map((cmd) => (
              <SheetRow
                key={cmd}
                label={cmd}
                onClick={() => {
                  setShowQuickCommandsSheet(false);
                  onNavigate(EvaRoute.CHAT, { prompt: cmd, mode: PromptMode.CHAT });
                }}
              />
            ))}
          </div>
        </ModalSheet>
      )}
    </div>
  );
};

const ModalSheet: React.FC<{
  title: string;
  onClose: () => void;
  children: React.ReactNode;
}> = ({ title, onClose, children }) => (
  <div className="fixed inset-0 z-50 flex items-end justify-center bg-black/60 backdrop-blur-sm sm:items-center">
    <div className="w-full max-w-lg rounded-t-3xl border border-white/15 bg-[#0A0F45] p-5 shadow-2xl sm:rounded-3xl">
      <div className="mb-4 flex items-center justify-between">
        <h3 className="font-display text-base font-semibold text-white">{title}</h3>
        <button
          type="button"
          onClick={onClose}
          aria-label="Close modal"
          className="flex h-9 w-9 items-center justify-center rounded-full bg-white/10 text-white hover:bg-white/20"
        >
          <X size={18} />
        </button>
      </div>
      {children}
    </div>
  </div>
);

const SheetRow: React.FC<{ label: string; onClick: () => void }> = ({ label, onClick }) => (
  <button
    type="button"
    onClick={onClick}
    className="eva-glass w-full rounded-2xl px-4 py-3.5 text-left text-sm font-medium text-white transition-colors hover:border-[#26E6FF]/60"
  >
    {label}
  </button>
);
