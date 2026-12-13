import React, { useEffect, useState } from 'react';
import {
  EvaConnectionMode,
  EvaLanguage,
  EvaModelOption,
  EvaRoute,
} from '../types/eva';
import {
  CONNECTION_MODE_LABELS,
  LANGUAGE_META,
  LIVE_VOICE_PRESETS,
  MODEL_OPTIONS,
} from '../core/evaConfig';
import { getFemaleVoices, speakEvaText } from '../core/voiceEngine';
import { useEvaStore } from '../store/EvaStoreProvider';
import { EvaTopBar } from '../components/EvaShellComponents';

interface SettingsScreenProps {
  onBack: () => void;
  onNavigate: (route: EvaRoute) => void;
}

export const SettingsScreen: React.FC<SettingsScreenProps> = ({ onBack, onNavigate }) => {
  const {
    preferences,
    isOnline,
    updatePreferences,
    selectModel,
    selectLanguage,
    setConnectionMode,
    clearAllPrivacyData,
    resetOnboarding,
  } = useEvaStore();

  const [voices, setVoices] = useState<SpeechSynthesisVoice[]>([]);
  const [serverGeminiReady, setServerGeminiReady] = useState<boolean | null>(null);
  const [clearedBanner, setClearedBanner] = useState(false);

  useEffect(() => {
    const refreshVoices = () => setVoices(getFemaleVoices());
    refreshVoices();
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.onvoiceschanged = refreshVoices;
    }
    fetch('/api/health')
      .then((r) => r.json())
      .then((d: { geminiConfigured?: boolean }) => setServerGeminiReady(Boolean(d.geminiConfigured)))
      .catch(() => setServerGeminiReady(false));
  }, []);

  const handleTestVoice = () => {
    const sample =
      preferences.preferredLanguage === EvaLanguage.HINDI
        ? 'जी बॉस, मैं तैयार हूँ! मेरी आवाज़ अब ऐसी सुनाई देती है।'
        : preferences.preferredLanguage === EvaLanguage.HINGLISH
          ? 'जी बॉस, मैं रेडी हूँ! मेरी आवाज़ अब ऐसी सुनाई देती है।'
          : preferences.preferredLanguage === EvaLanguage.RUSSIAN
            ? 'Да, Босс, я готова! Вот так звучит мой голос на русском языке.'
            : "Yes Boss, I'm ready! This is how I sound.";

    speakEvaText({
      text: sample,
      language: preferences.preferredLanguage,
      voiceName: preferences.selectedVoiceName,
      speechRate: preferences.speechRate,
      speechPitch: preferences.speechPitch,
    });
  };

  return (
    <div className="eva-bg min-h-screen pb-16">
      <EvaTopBar
        selectedModel={preferences.selectedModel}
        connectionMode={preferences.connectionMode}
        isOnline={isOnline}
        showBackButton={true}
        onLeadingClick={onBack}
        onSelectModel={selectModel}
        onNotificationsClick={() => {}}
      />

      <main className="mx-auto flex max-w-4xl flex-col gap-4 px-5 pt-4">
        <h1 className="font-display text-2xl font-semibold text-white">EVA Settings</h1>

        {/* Voice & Wake Word */}
        <SectionCard title="Voice & Wake Word (Hey EVA)">
          <ToggleRow
            title='Wake Word ("Hey EVA")'
            subtitle="Uses browser voice capture when Voice mode is active."
            checked={preferences.wakeWordEnabled}
            onChange={(v) => updatePreferences({ wakeWordEnabled: v })}
          />
          <ToggleRow
            title="Auto-Start Voice on Launch"
            subtitle="Opens the Voice screen when EVA launches."
            checked={preferences.autoStartVoiceOnLaunch}
            onChange={(v) => updatePreferences({ autoStartVoiceOnLaunch: v })}
          />
        </SectionCard>

        {/* Female Voice & Language */}
        <SectionCard title="Female Voice & Language">
          <div className="flex flex-col gap-3">
            <label className="flex items-center justify-between gap-4 text-sm">
              <span className="text-white">Preferred Language</span>
              <select
                value={preferences.preferredLanguage}
                onChange={(e) => selectLanguage(e.target.value as EvaLanguage)}
                className="rounded-xl border border-white/20 bg-[#0A0F45] px-3 py-1.5 text-xs text-[#5CE1E6] focus:border-[#26E6FF] focus:outline-none"
              >
                {(Object.keys(LANGUAGE_META) as EvaLanguage[]).map((lang) => (
                  <option key={lang} value={lang}>
                    {LANGUAGE_META[lang].displayName}
                  </option>
                ))}
              </select>
            </label>

            <label className="flex items-center justify-between gap-4 text-sm">
              <span className="text-white">Female Voice</span>
              <select
                value={preferences.selectedVoiceName}
                onChange={(e) => updatePreferences({ selectedVoiceName: e.target.value })}
                className="max-w-[220px] rounded-xl border border-white/20 bg-[#0A0F45] px-3 py-1.5 text-xs text-[#5CE1E6] focus:border-[#26E6FF] focus:outline-none"
              >
                <option value="">Auto Female (en / hi / ru)</option>
                {voices.map((v) => (
                  <option key={v.name} value={v.name}>
                    {v.name}
                  </option>
                ))}
              </select>
            </label>

            <label className="flex items-center justify-between gap-4 text-sm">
              <span className="text-white">Voice Persona Preset</span>
              <select
                value={preferences.liveVoiceName}
                onChange={(e) => updatePreferences({ liveVoiceName: e.target.value })}
                className="rounded-xl border border-white/20 bg-[#0A0F45] px-3 py-1.5 text-xs text-[#5CE1E6] focus:border-[#26E6FF] focus:outline-none"
              >
                {LIVE_VOICE_PRESETS.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.label}
                  </option>
                ))}
              </select>
            </label>

            <div>
              <div className="flex justify-between text-xs text-[#B7BEE8]">
                <span>Speaking Speed</span>
                <span className="font-mono-tabular">{preferences.speechRate.toFixed(2)}x</span>
              </div>
              <input
                type="range"
                min={0.6}
                max={1.6}
                step={0.02}
                value={preferences.speechRate}
                onChange={(e) => updatePreferences({ speechRate: parseFloat(e.target.value) })}
                className="mt-1 w-full accent-[#26E6FF]"
              />
            </div>

            <div>
              <div className="flex justify-between text-xs text-[#B7BEE8]">
                <span>Voice Pitch</span>
                <span className="font-mono-tabular">{preferences.speechPitch.toFixed(2)}</span>
              </div>
              <input
                type="range"
                min={0.8}
                max={1.4}
                step={0.02}
                value={preferences.speechPitch}
                onChange={(e) => updatePreferences({ speechPitch: parseFloat(e.target.value) })}
                className="mt-1 w-full accent-[#E040FB]"
              />
            </div>

            <button
              type="button"
              onClick={handleTestVoice}
              className="self-start text-xs font-semibold text-[#26E6FF] hover:underline"
            >
              Test EVA Voice
            </button>
          </div>
        </SectionCard>

        {/* Gemini AI & Offline Mode */}
        <SectionCard title="Gemini AI & Offline Mode">
          <div className="flex flex-col gap-3">
            <label className="flex items-center justify-between gap-4 text-sm">
              <span className="text-white">Connection Mode</span>
              <select
                value={preferences.connectionMode}
                onChange={(e) => setConnectionMode(e.target.value as EvaConnectionMode)}
                className="rounded-xl border border-white/20 bg-[#0A0F45] px-3 py-1.5 text-xs text-[#5CE1E6] focus:border-[#26E6FF] focus:outline-none"
              >
                {(Object.keys(CONNECTION_MODE_LABELS) as EvaConnectionMode[]).map((mode) => (
                  <option key={mode} value={mode}>
                    {CONNECTION_MODE_LABELS[mode]}
                  </option>
                ))}
              </select>
            </label>

            <label className="flex items-center justify-between gap-4 text-sm">
              <span className="text-white">Gemini Model</span>
              <select
                value={preferences.selectedModel}
                onChange={(e) => selectModel(e.target.value as EvaModelOption)}
                className="rounded-xl border border-white/20 bg-[#0A0F45] px-3 py-1.5 text-xs text-[#5CE1E6] focus:border-[#26E6FF] focus:outline-none"
              >
                {(Object.keys(MODEL_OPTIONS) as EvaModelOption[]).map((opt) => (
                  <option key={opt} value={opt}>
                    {MODEL_OPTIONS[opt].displayName} ({MODEL_OPTIONS[opt].badge})
                  </option>
                ))}
              </select>
            </label>

            <p
              className={`text-xs ${
                serverGeminiReady ? 'text-[#3EF2A4]' : 'text-[#FFB74D]'
              }`}
            >
              {serverGeminiReady === null
                ? 'Checking server Gemini connection...'
                : serverGeminiReady
                  ? 'Gemini Cloud Proxy: Ready'
                  : 'Gemini Cloud Proxy: Awaiting server GEMINI_API_KEY in Secrets (offline commands remain active)'}
            </p>
          </div>
        </SectionCard>

        {/* Memory & Notifications */}
        <SectionCard title="Memory & Notifications">
          <ToggleRow
            title="Remember User-Approved Context"
            subtitle="Stores preferences, routines, and notes locally in browser storage."
            checked={preferences.memoryEnabled}
            onChange={(v) => updatePreferences({ memoryEnabled: v })}
          />
          <button
            type="button"
            onClick={() => onNavigate(EvaRoute.MEMORY)}
            className="mt-1 self-start text-xs font-semibold text-[#26E6FF] hover:underline"
          >
            Manage Memories, Notes & Reminders
          </button>
          <div className="mt-2">
            <ToggleRow
              title="Notifications & Alerts"
              subtitle="Show reminder and alarm badges in EVA."
              checked={preferences.notificationsEnabled}
              onChange={(v) => updatePreferences({ notificationsEnabled: v })}
            />
          </div>
        </SectionCard>

        {/* Privacy & Profile */}
        <SectionCard title="Profile & Privacy">
          <div className="flex flex-col gap-3">
            <label className="flex items-center justify-between gap-4 text-sm">
              <span className="text-white">Preferred Name</span>
              <input
                type="text"
                value={preferences.userName}
                onChange={(e) => updatePreferences({ userName: e.target.value || 'Boss' })}
                className="w-40 rounded-xl border border-white/20 bg-[#0A0F45] px-3 py-1.5 text-right text-xs text-white focus:border-[#26E6FF] focus:outline-none"
              />
            </label>

            <button
              type="button"
              onClick={resetOnboarding}
              className="eva-glass rounded-xl px-4 py-2.5 text-xs font-medium text-[#B7BEE8] hover:text-white"
            >
              Show Welcome Screen Again
            </button>

            <button
              type="button"
              onClick={() => {
                clearAllPrivacyData();
                setClearedBanner(true);
              }}
              className="rounded-xl bg-[#FF5C7A]/85 px-4 py-2.5 text-xs font-semibold text-white hover:bg-[#FF5C7A]"
            >
              Clear All Conversations & Memories
            </button>
            {clearedBanner && (
              <p className="text-xs text-[#3EF2A4]">
                All conversations, memories, notes, reminders, and alarms cleared.
              </p>
            )}
          </div>
        </SectionCard>
      </main>
    </div>
  );
};

const SectionCard: React.FC<{ title: string; children: React.ReactNode }> = ({
  title,
  children,
}) => (
  <section className="eva-glass rounded-2xl p-4 sm:p-5">
    <h2 className="font-display mb-3 text-base font-semibold text-[#26E6FF]">{title}</h2>
    <div className="flex flex-col gap-2">{children}</div>
  </section>
);

const ToggleRow: React.FC<{
  title: string;
  subtitle: string;
  checked: boolean;
  onChange: (checked: boolean) => void;
}> = ({ title, subtitle, checked, onChange }) => (
  <div className="flex items-center justify-between gap-4 py-1">
    <div>
      <p className="text-sm font-medium text-white">{title}</p>
      <p className="text-xs text-[#B7BEE8]">{subtitle}</p>
    </div>
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      onClick={() => onChange(!checked)}
      className={`relative h-6 w-11 shrink-0 rounded-full transition-colors ${
        checked ? 'bg-[#7B4DFF]' : 'bg-white/20'
      }`}
    >
      <span
        className={`absolute top-0.5 left-0.5 h-5 w-5 rounded-full bg-white transition-transform ${
          checked ? 'translate-x-5' : 'translate-x-0'
        }`}
      />
    </button>
  </div>
);
