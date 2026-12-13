import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowLeft,
  Bluetooth,
  Car,
  Clock,
  ExternalLink,
  MapPin,
  Mic,
  Pause,
  PlayCircle,
} from 'lucide-react';
import { AutomationRequest, MessageRole, VoiceUiState } from '../types/eva';
import { parseActionTags, sanitizeActionTags } from '../core/actionTagParser';
import { detectEvaLanguage } from '../core/languageDetector';
import { parseAutomationCommand } from '../core/localCommandProcessor';
import { executeAutomationRequest } from '../core/actionExecutor';
import { streamEvaResponse } from '../core/aiRouter';
import { EvaMicController, speakEvaText, stopEvaSpeech } from '../core/voiceEngine';
import { useEvaStore } from '../store/EvaStoreProvider';
import { EvaGlowingOrb } from '../components/EvaVisuals';

interface CarModeScreenProps {
  onExit: () => void;
}

export const CarModeScreen: React.FC<CarModeScreenProps> = ({ onExit }) => {
  const store = useEvaStore();
  const {
    preferences,
    isOnline,
    messages: allMessages,
    memories,
    createConversation,
    addMessage,
  } = store;

  const [voiceState, setVoiceState] = useState<VoiceUiState>(VoiceUiState.IDLE);
  const [amplitude, setAmplitude] = useState(0);
  const [transcript, setTranscript] = useState('');
  const [assistantReply, setAssistantReply] = useState('');
  const [externalUrl, setExternalUrl] = useState<string | null>(null);
  const [isPaused, setIsPaused] = useState(false);

  const micRef = useRef(new EvaMicController());
  const convIdRef = useRef<number | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const pausedRef = useRef(isPaused);
  pausedRef.current = isPaused;

  const stopAll = useCallback(() => {
    abortRef.current?.abort();
    micRef.current.stop();
    stopEvaSpeech();
    setAmplitude(0);
    setVoiceState(VoiceUiState.IDLE);
  }, []);

  useEffect(() => {
    return () => {
      stopAll();
    };
  }, [stopAll]);

  const speakAndRecord = useCallback(
    (convId: number, reply: string, offline: boolean, modelUsed: string, restartFn: () => void) => {
      micRef.current.stop();
      setAssistantReply(reply);
      addMessage({
        conversationId: convId,
        role: MessageRole.ASSISTANT,
        content: reply,
        isOffline: offline,
        modelUsed,
      });
      setVoiceState(VoiceUiState.SPEAKING);
      speakEvaText({
        text: reply,
        language: preferences.preferredLanguage,
        voiceName: preferences.selectedVoiceName,
        speechRate: preferences.speechRate,
        speechPitch: preferences.speechPitch,
        onDone: () => {
          if (!pausedRef.current) {
            setTimeout(() => {
              if (!pausedRef.current) restartFn();
            }, 700);
          } else {
            setVoiceState(VoiceUiState.PAUSED);
          }
        },
      });
    },
    [
      addMessage,
      preferences.preferredLanguage,
      preferences.selectedVoiceName,
      preferences.speechPitch,
      preferences.speechRate,
    ]
  );

  const handleSpokenQuery = useCallback(
    async (spoken: string, restartFn: () => void) => {
      const cleaned = spoken.trim();
      if (!cleaned) return;
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;

      setVoiceState(VoiceUiState.THINKING);
      setExternalUrl(null);

      const convId =
        convIdRef.current ??
        (() => {
          const id = createConversation('Car / Quick Action');
          convIdRef.current = id;
          return id;
        })();

      addMessage({
        conversationId: convId,
        role: MessageRole.USER,
        content: cleaned,
        isOffline: false,
        modelUsed: '',
      });

      const detectedLangCode = detectEvaLanguage(cleaned, preferences.preferredLanguage).code;
      const cmd = parseAutomationCommand(cleaned);
      if (cmd) {
        const res = executeAutomationRequest(cmd, store, false, detectedLangCode);
        if (res.externalUrl) setExternalUrl(res.externalUrl);
        speakAndRecord(convId, res.message, true, 'Local Automation', restartFn);
        return;
      }

      const historySnapshot = allMessages.filter((m) => m.conversationId === convId);
      const activeMemories = preferences.memoryEnabled ? memories : [];

      await streamEvaResponse(
        {
          prompt: cleaned,
          history: historySnapshot,
          memories: activeMemories,
          language: preferences.preferredLanguage,
          modelOption: preferences.selectedModel,
          connectionMode: preferences.connectionMode,
          isOnline,
        },
        {
          onPartial: (acc) => setAssistantReply(sanitizeActionTags(acc)),
          onReset: () => setAssistantReply(''),
          onCompleted: ({ text, isOffline, modelUsed }) => {
            const parsed = parseActionTags(text);
            for (const act of parsed.actions) {
              const res = executeAutomationRequest(act, store, false);
              if (res.externalUrl) setExternalUrl(res.externalUrl);
            }
            const finalReply =
              parsed.text || (parsed.actions.length > 0 ? 'Done, Boss.' : text);
            speakAndRecord(convId, finalReply, isOffline, modelUsed, restartFn);
          },
          onError: (errMsg) => speakAndRecord(convId, errMsg, true, 'Fallback', restartFn),
        },
        controller.signal
      );
    },
    [
      addMessage,
      allMessages,
      createConversation,
      isOnline,
      memories,
      preferences.connectionMode,
      preferences.memoryEnabled,
      preferences.preferredLanguage,
      preferences.selectedModel,
      speakAndRecord,
      store,
    ]
  );

  const startListening = useCallback(() => {
    stopEvaSpeech();
    setIsPaused(false);
    setVoiceState(VoiceUiState.LISTENING);
    void micRef.current.start({
      language: preferences.preferredLanguage,
      onPartial: (p) => setTranscript(p),
      onFinal: (f) => {
        setTranscript(f);
        setAmplitude(0);
        void handleSpokenQuery(f, startListening);
      },
      onAmplitude: (r) => setAmplitude(r),
      onError: (err) => {
        setAmplitude(0);
        setAssistantReply(err);
        setVoiceState(VoiceUiState.IDLE);
      },
    });
  }, [handleSpokenQuery, preferences.preferredLanguage]);

  const handleTogglePause = () => {
    if (isPaused || voiceState === VoiceUiState.IDLE || voiceState === VoiceUiState.PAUSED) {
      startListening();
    } else {
      setIsPaused(true);
      stopAll();
      setVoiceState(VoiceUiState.PAUSED);
    }
  };

  const runQuickAction = (req: AutomationRequest) => {
    micRef.current.stop();
    const res = executeAutomationRequest(req, store, false);
    if (res.externalUrl) setExternalUrl(res.externalUrl);
    const convId =
      convIdRef.current ??
      (() => {
        const id = createConversation('Car / Quick Action');
        convIdRef.current = id;
        return id;
      })();
    speakAndRecord(convId, res.message, true, 'Local Automation', startListening);
  };

  const statusText =
    voiceState === VoiceUiState.LISTENING
      ? 'Listening (Hands-Free)...'
      : voiceState === VoiceUiState.THINKING
        ? 'Thinking...'
        : voiceState === VoiceUiState.SPEAKING
          ? 'EVA Speaking...'
          : voiceState === VoiceUiState.PAUSED
            ? 'Mic Paused — Tap Orb'
            : 'Tap Orb to Speak';

  return (
    <div className="flex min-h-screen flex-col justify-between bg-[#04051D] px-5 py-4">
      {/* Top Driving Header */}
      <header className="mx-auto flex w-full max-w-5xl items-center justify-between gap-4">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={() => {
              stopAll();
              onExit();
            }}
            className="eva-glass flex items-center gap-2 rounded-2xl px-4 py-2.5 text-sm font-semibold text-white hover:border-[#26E6FF]/60"
          >
            <ArrowLeft size={18} />
            <span>Exit</span>
          </button>
          <div className="flex items-center gap-2">
            <Car size={24} className="text-[#26E6FF]" />
            <h1 className="font-display text-lg font-bold text-white sm:text-xl">EVA Car Mode</h1>
          </div>
        </div>

        <div className="eva-glass flex items-center gap-2 rounded-2xl px-3.5 py-2 text-xs font-medium text-[#B7BEE8]">
          <Bluetooth size={16} className="text-[#26E6FF]" />
          <span className="whitespace-nowrap">Hands-Free Audio</span>
        </div>
      </header>

      {/* Main Car Split Layout */}
      <main className="mx-auto my-4 grid w-full max-w-5xl flex-1 items-center gap-6 lg:grid-cols-12">
        <div className="flex flex-col items-center justify-center lg:col-span-5">
          <EvaGlowingOrb
            size={190}
            voiceState={voiceState}
            amplitude={amplitude}
            onClick={startListening}
          />
          <p className="mt-3 text-base font-semibold text-[#26E6FF]">{statusText}</p>
        </div>

        <div className="flex h-full flex-col justify-between gap-4 lg:col-span-7">
          <div className="eva-glass flex flex-1 flex-col justify-center rounded-3xl p-5">
            <p className="text-base font-medium text-white">
              {transcript
                ? `You: ${transcript}`
                : 'Say: "YouTube par gaana bajao" or "Navigate to Airport"'}
            </p>
            {assistantReply && (
              <p className="mt-3 text-base text-[#26E6FF]">EVA: {assistantReply}</p>
            )}
            {externalUrl && (
              <a
                href={externalUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="mt-3 inline-flex w-fit items-center gap-1.5 rounded-xl border border-[#26E6FF]/50 bg-[#26E6FF]/15 px-3.5 py-2 text-xs font-semibold text-[#26E6FF] hover:bg-[#26E6FF]/25"
              >
                <span>Open Destination / Media</span>
                <ExternalLink size={14} />
              </a>
            )}
          </div>

          <div className="grid grid-cols-2 gap-3">
            <CarActionButton
              label="Maps"
              icon={MapPin}
              accentClass="border-[#26E6FF]/45 text-[#26E6FF]"
              onClick={() => runQuickAction({ type: 'OPEN_APP', appName: 'Google Maps' })}
            />
            <CarActionButton
              label="YouTube"
              icon={PlayCircle}
              accentClass="border-[#7B4DFF]/55 text-[#A27BFF]"
              onClick={() => runQuickAction({ type: 'OPEN_APP', appName: 'YouTube' })}
            />
            <CarActionButton
              label="Tell Time"
              icon={Clock}
              accentClass="border-[#26E6FF]/45 text-[#26E6FF]"
              onClick={() => runQuickAction({ type: 'TELL_TIME' })}
            />
            <CarActionButton
              label={isPaused || voiceState === VoiceUiState.IDLE ? 'Resume Mic' : 'Pause Mic'}
              icon={isPaused || voiceState === VoiceUiState.IDLE ? Mic : Pause}
              accentClass="border-white/30 text-white"
              onClick={handleTogglePause}
            />
          </div>
        </div>
      </main>
    </div>
  );
};

const CarActionButton: React.FC<{
  label: string;
  icon: React.ComponentType<{ size?: number }>;
  accentClass: string;
  onClick: () => void;
}> = ({ label, icon: IconComp, accentClass, onClick }) => (
  <button
    type="button"
    onClick={onClick}
    className={`eva-glass flex h-16 items-center justify-center gap-2.5 rounded-2xl border px-4 text-base font-semibold text-white transition-transform active:scale-[0.98] ${accentClass}`}
  >
    <IconComp size={22} />
    <span className="text-white">{label}</span>
  </button>
);
