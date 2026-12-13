import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowLeft,
  BookmarkPlus,
  Car,
  ExternalLink,
  Keyboard,
  Languages,
  Mic,
  Pause,
  SlidersHorizontal,
  X,
} from 'lucide-react';
import { EvaLanguage, EvaRoute, MessageRole, VoiceUiState } from '../types/eva';
import { LANGUAGE_META } from '../core/evaConfig';
import { parseActionTags, sanitizeActionTags } from '../core/actionTagParser';
import { detectEvaLanguage } from '../core/languageDetector';
import { parseAutomationCommand } from '../core/localCommandProcessor';
import { executeAutomationRequest } from '../core/actionExecutor';
import { streamEvaResponse } from '../core/aiRouter';
import { EvaMicController, speakEvaText, stopEvaSpeech } from '../core/voiceEngine';
import { useEvaStore } from '../store/EvaStoreProvider';
import { EvaAudioWaveformBar, EvaAuroraWave, EvaGlowingOrb } from '../components/EvaVisuals';

interface VoiceAssistantScreenProps {
  onBack: () => void;
  onNavigate: (route: EvaRoute) => void;
}

export const VoiceAssistantScreen: React.FC<VoiceAssistantScreenProps> = ({
  onBack,
  onNavigate,
}) => {
  const store = useEvaStore();
  const {
    preferences,
    isOnline,
    messages: allMessages,
    memories,
    selectLanguage,
    createConversation,
    addMessage,
    saveNote,
  } = store;

  const [voiceState, setVoiceState] = useState<VoiceUiState>(VoiceUiState.IDLE);
  const [amplitude, setAmplitude] = useState(0);
  const [transcript, setTranscript] = useState('');
  const [assistantReply, setAssistantReply] = useState('');
  const [externalUrl, setExternalUrl] = useState<string | null>(null);
  const [continuousMode, setContinuousMode] = useState(true);

  const micRef = useRef(new EvaMicController());
  const convIdRef = useRef<number | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const continuousRef = useRef(continuousMode);
  continuousRef.current = continuousMode;

  const isRussian = preferences.preferredLanguage === EvaLanguage.RUSSIAN;

  const stopAllVoice = useCallback(() => {
    abortRef.current?.abort();
    micRef.current.stop();
    stopEvaSpeech();
    setAmplitude(0);
    setVoiceState(VoiceUiState.IDLE);
  }, []);

  useEffect(() => {
    return () => {
      stopAllVoice();
    };
  }, [stopAllVoice]);

  const speakAndRecord = useCallback(
    (convId: number, reply: string, offline: boolean, modelUsed: string, startListeningAfter: () => void) => {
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
          if (continuousRef.current) {
            setTimeout(() => {
              if (continuousRef.current) startListeningAfter();
            }, 600);
          } else {
            setVoiceState(VoiceUiState.IDLE);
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
          const id = createConversation(`Voice: ${cleaned.slice(0, 32)}`);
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
        if (res.navigateTo) onNavigate(res.navigateTo);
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
          onPartial: (acc) => {
            setAssistantReply(sanitizeActionTags(acc));
          },
          onReset: () => {
            setAssistantReply('');
          },
          onCompleted: ({ text, isOffline, modelUsed }) => {
            const parsed = parseActionTags(text);
            for (const act of parsed.actions) {
              const res = executeAutomationRequest(act, store, false);
              if (res.externalUrl) setExternalUrl(res.externalUrl);
              if (res.navigateTo) onNavigate(res.navigateTo);
            }
            const finalReply =
              parsed.text || (parsed.actions.length > 0 ? 'Done, Boss.' : text);
            speakAndRecord(convId, finalReply, isOffline, modelUsed, restartFn);
          },
          onError: (errMsg) => {
            speakAndRecord(convId, errMsg, true, 'Fallback', restartFn);
          },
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
      onNavigate,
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
    setVoiceState(VoiceUiState.LISTENING);
    void micRef.current.start({
      language: preferences.preferredLanguage,
      onPartial: (partial) => setTranscript(partial),
      onFinal: (finalText) => {
        setTranscript(finalText);
        setAmplitude(0);
        void handleSpokenQuery(finalText, startListening);
      },
      onAmplitude: (rms) => setAmplitude(rms),
      onError: (errMsg) => {
        setAmplitude(0);
        setAssistantReply(errMsg);
        setVoiceState(VoiceUiState.IDLE);
      },
    });
  }, [handleSpokenQuery, preferences.preferredLanguage]);

  const handleMicClick = () => {
    if (voiceState === VoiceUiState.SPEAKING) {
      stopEvaSpeech();
      setContinuousMode(true);
      startListening();
    } else if (voiceState === VoiceUiState.LISTENING) {
      setContinuousMode(false);
      micRef.current.stop();
      setAmplitude(0);
      setVoiceState(VoiceUiState.PAUSED);
    } else if (voiceState === VoiceUiState.THINKING) {
      abortRef.current?.abort();
      setContinuousMode(false);
      setVoiceState(VoiceUiState.PAUSED);
    } else {
      setContinuousMode(true);
      startListening();
    }
  };

  const handleCycleLanguage = () => {
    const order = [
      EvaLanguage.ENGLISH,
      EvaLanguage.HINDI,
      EvaLanguage.HINGLISH,
      EvaLanguage.RUSSIAN,
    ];
    const idx = order.indexOf(preferences.preferredLanguage);
    selectLanguage(order[(idx + 1) % order.length]);
  };

  const handleSaveTranscriptNote = () => {
    const text = transcript.trim();
    if (!text) return;
    saveNote(`Voice Note (${text.slice(0, 28)})`, text);
    setAssistantReply('Saved your voice transcript to Notes, Boss.');
  };

  const statusText =
    voiceState === VoiceUiState.LISTENING
      ? isRussian
        ? 'Слушаю...'
        : "I'm listening..."
      : voiceState === VoiceUiState.THINKING
        ? isRussian
          ? 'Думаю...'
          : 'Thinking...'
        : voiceState === VoiceUiState.SPEAKING
          ? isRussian
            ? 'Отвечаю...'
            : 'Speaking...'
          : voiceState === VoiceUiState.PAUSED
            ? isRussian
              ? 'Пауза'
              : 'Paused'
            : isRussian
              ? 'Нажмите на микрофон'
              : 'Tap mic to speak...';

  const suggestions = isRussian
    ? ['Объясни квантовую физику', 'Идеи полезного ужина', 'Напиши короткий рассказ']
    : ['Explain quantum computing', 'Healthy meal ideas', 'Write a short story'];

  return (
    <div className="eva-bg relative flex min-h-screen flex-col justify-between overflow-hidden pb-6">
      {/* Top Bar */}
      <header className="relative z-10 mx-auto flex w-full max-w-4xl items-center justify-between px-5 py-3.5">
        <button
          type="button"
          onClick={() => {
            stopAllVoice();
            onBack();
          }}
          aria-label="Back"
          className="eva-glass flex h-11 w-11 items-center justify-center rounded-full text-white hover:border-[#26E6FF]/60"
        >
          <ArrowLeft size={20} />
        </button>

        <div className="flex flex-col items-center">
          <h1 className="font-display text-base font-semibold text-white">EVA Assistant</h1>
          <div className="mt-0.5 flex items-center gap-1.5 text-xs text-[#B7BEE8]">
            <span
              className={`h-2 w-2 rounded-full ${isOnline ? 'bg-[#3EF2A4]' : 'bg-[#FFB74D]'}`}
              aria-hidden="true"
            />
            <span>
              {isOnline ? (isRussian ? 'Онлайн' : 'Online') : isRussian ? 'Офлайн' : 'Offline'} ·{' '}
              {LANGUAGE_META[preferences.preferredLanguage].displayName}
            </span>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => {
              stopAllVoice();
              onNavigate(EvaRoute.CAR_MODE);
            }}
            aria-label="Car Mode"
            className="eva-glass flex h-11 w-11 items-center justify-center rounded-full text-white hover:border-[#26E6FF]/60"
          >
            <Car size={19} />
          </button>
          <button
            type="button"
            onClick={() => {
              stopAllVoice();
              onNavigate(EvaRoute.SETTINGS);
            }}
            aria-label="Settings"
            className="eva-glass flex h-11 w-11 items-center justify-center rounded-full text-white hover:border-[#26E6FF]/60"
          >
            <SlidersHorizontal size={19} />
          </button>
        </div>
      </header>

      {/* Center Orb + Aurora Wave */}
      <section className="relative flex flex-col items-center px-4">
        <div className="pointer-events-none absolute inset-x-0 top-1/2 -translate-y-1/2">
          <EvaAuroraWave alpha={0.72} height={150} />
        </div>
        <div className="relative z-10">
          <EvaGlowingOrb
            size={200}
            voiceState={voiceState}
            amplitude={amplitude}
            onClick={handleMicClick}
          />
        </div>

        <div className="relative z-10 mt-3 flex max-w-xl flex-col items-center text-center">
          <h2 className="font-display text-2xl font-bold text-white">{statusText}</h2>
          <p className="mt-1.5 line-clamp-2 text-sm text-[#B7BEE8]">
            {transcript || (isRussian ? 'Спросите что угодно' : 'Ask me anything')}
          </p>

          <div className="mt-2.5 flex items-center gap-2">
            <button
              type="button"
              onClick={handleCycleLanguage}
              className="eva-glass inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-medium text-[#B7BEE8] hover:text-white"
            >
              <Languages size={13} />
              <span>{LANGUAGE_META[preferences.preferredLanguage].displayName}</span>
            </button>
            {transcript && (
              <button
                type="button"
                onClick={handleSaveTranscriptNote}
                className="eva-glass inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-medium text-[#26E6FF] hover:border-[#26E6FF]/60"
              >
                <BookmarkPlus size={13} />
                <span>Save Note</span>
              </button>
            )}
          </div>

          {assistantReply && (
            <div className="eva-glass-elevated mt-4 w-full rounded-2xl p-3.5 text-left">
              <p className="text-sm text-[#26E6FF]">{assistantReply}</p>
              {externalUrl && (
                <a
                  href={externalUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="mt-2 inline-flex items-center gap-1.5 rounded-xl border border-[#26E6FF]/50 bg-[#26E6FF]/15 px-3 py-1 text-xs font-medium text-[#26E6FF] hover:bg-[#26E6FF]/25"
                >
                  <span>Open Link</span>
                  <ExternalLink size={12} />
                </a>
              )}
            </div>
          )}
        </div>
      </section>

      {/* Suggestion Chips + Bottom Controls */}
      <section className="relative z-10 mx-auto flex w-full max-w-xl flex-col gap-5 px-4">
        <div className="grid grid-cols-3 gap-2.5">
          {suggestions.map((chip) => (
            <button
              key={chip}
              type="button"
              onClick={() => {
                setTranscript(chip);
                void handleSpokenQuery(chip, startListening);
              }}
              className="eva-glass flex h-18 items-center justify-center rounded-2xl px-2.5 py-2 text-center text-xs font-medium text-white transition-colors hover:border-[#26E6FF]/60"
            >
              <span className="line-clamp-3">{chip}</span>
            </button>
          ))}
        </div>

        <div className="relative flex items-center justify-between px-2">
          <div className="pointer-events-none absolute inset-x-14 top-1/2 -translate-y-1/2">
            <EvaAudioWaveformBar voiceState={voiceState} amplitude={amplitude} />
          </div>

          <button
            type="button"
            onClick={() => {
              stopAllVoice();
              onNavigate(EvaRoute.CHAT);
            }}
            aria-label="Switch to Chat"
            className="eva-glass relative z-10 flex h-12 w-12 items-center justify-center rounded-full text-white hover:border-[#26E6FF]/60"
          >
            <Keyboard size={20} />
          </button>

          <button
            type="button"
            onClick={handleMicClick}
            aria-label={voiceState === VoiceUiState.LISTENING ? 'Pause Mic' : 'Start Mic'}
            className="relative z-10 flex h-18 w-18 items-center justify-center rounded-full bg-gradient-to-br from-[#7B4DFF] to-[#E040FB] text-white shadow-[0_10px_32px_rgba(123,77,255,0.55)] transition-transform hover:scale-105 active:scale-95"
          >
            {voiceState === VoiceUiState.LISTENING ? <Pause size={28} /> : <Mic size={28} />}
          </button>

          <button
            type="button"
            onClick={() => {
              stopAllVoice();
              onBack();
            }}
            aria-label="Close Voice"
            className="eva-glass relative z-10 flex h-12 w-12 items-center justify-center rounded-full text-white hover:border-[#26E6FF]/60"
          >
            <X size={20} />
          </button>
        </div>
      </section>
    </div>
  );
};
