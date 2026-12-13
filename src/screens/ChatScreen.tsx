import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  CheckCheck,
  Copy,
  ExternalLink,
  Mic,
  MoreHorizontal,
  Send,
  Sparkles,
} from 'lucide-react';
import {
  AutomationRequest,
  ChatMessage,
  EvaLanguage,
  EvaRoute,
  MessageRole,
  PromptMode,
} from '../types/eva';
import { EVA_CONSTANTS, MODEL_OPTIONS } from '../core/evaConfig';
import { parseActionTags, sanitizeActionTags } from '../core/actionTagParser';
import { detectEvaLanguage } from '../core/languageDetector';
import { parseAutomationCommand } from '../core/localCommandProcessor';
import { executeAutomationRequest } from '../core/actionExecutor';
import { streamEvaResponse } from '../core/aiRouter';
import { useEvaStore } from '../store/EvaStoreProvider';
import { EvaMiniRobotAvatar } from '../components/EvaShellComponents';

interface ChatScreenProps {
  initialConversationId?: number;
  initialPrompt?: string;
  initialMode?: PromptMode;
  onBack: () => void;
  onNavigate: (route: EvaRoute) => void;
}

export const ChatScreen: React.FC<ChatScreenProps> = ({
  initialConversationId,
  initialPrompt,
  initialMode = PromptMode.CHAT,
  onBack,
  onNavigate,
}) => {
  const store = useEvaStore();
  const {
    preferences,
    isOnline,
    messages: allMessages,
    memories,
    createConversation,
    addMessage,
  } = store;

  const [conversationId, setConversationId] = useState<number | null>(
    initialConversationId ?? null
  );
  const [inputText, setInputText] = useState('');
  const [streamingText, setStreamingText] = useState('');
  const [isGenerating, setIsGenerating] = useState(false);
  const [pendingConfirmation, setPendingConfirmation] = useState<AutomationRequest | null>(null);
  const [pendingPrompt, setPendingPrompt] = useState('');
  const [actionLinks, setActionLinks] = useState<Record<number, string>>({});
  const [copiedId, setCopiedId] = useState<number | null>(null);

  const listEndRef = useRef<HTMLDivElement | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const initialHandledRef = useRef(false);

  const isRussian = preferences.preferredLanguage === EvaLanguage.RUSSIAN;

  const messages = useMemo(
    () =>
      conversationId === null
        ? []
        : allMessages.filter((m) => m.conversationId === conversationId),
    [allMessages, conversationId]
  );

  useEffect(() => {
    listEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages.length, streamingText, isGenerating]);

  useEffect(() => {
    return () => {
      abortRef.current?.abort();
    };
  }, []);

  const sendMessage = useCallback(
    async (rawPrompt: string, mode: PromptMode = initialMode) => {
      const prompt = rawPrompt.trim();
      if (!prompt || isGenerating) return;

      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;

      setIsGenerating(true);
      setStreamingText('');

      const convId =
        conversationId ??
        (() => {
          const id = createConversation(prompt.slice(0, 42), mode);
          setConversationId(id);
          return id;
        })();

      addMessage({
        conversationId: convId,
        role: MessageRole.USER,
        content: prompt,
        isOffline: false,
        modelUsed: '',
      });

      // 1. Deterministic local automation commands first
      const detectedLangCode = detectEvaLanguage(prompt, preferences.preferredLanguage).code;
      const automation = parseAutomationCommand(prompt);
      if (automation) {
        const result = executeAutomationRequest(automation, store, false, detectedLangCode);
        if (result.requiresConfirmation && result.pendingRequest) {
          setPendingConfirmation(result.pendingRequest);
          setPendingPrompt(result.message);
        }
        const savedMsg = addMessage({
          conversationId: convId,
          role: MessageRole.ASSISTANT,
          content: result.message,
          isOffline: true,
          modelUsed: 'Local Automation',
        });
        if (result.externalUrl) {
          setActionLinks((prev) => ({ ...prev, [savedMsg.id]: result.externalUrl! }));
        }
        if (result.navigateTo) {
          onNavigate(result.navigateTo);
        }
        setIsGenerating(false);
        return;
      }

      const modePrefix =
        mode === PromptMode.WRITE
          ? '[Write Mode] '
          : mode === PromptMode.SEARCH
            ? '[Search & Summarize Mode] '
            : mode === PromptMode.RESEARCH
              ? '[Deep Research Mode] '
              : mode === PromptMode.VISUALISE
                ? '[Visualise / Design Concept Mode] '
                : mode === PromptMode.ANALYSE
                  ? '[Analytical Breakdown Mode] '
                  : '';

      const historySnapshot = allMessages.filter((m) => m.conversationId === convId);
      const activeMemories = preferences.memoryEnabled ? memories : [];

      await streamEvaResponse(
        {
          prompt: modePrefix + prompt,
          history: historySnapshot,
          memories: activeMemories,
          language: preferences.preferredLanguage,
          modelOption: preferences.selectedModel,
          connectionMode: preferences.connectionMode,
          isOnline,
        },
        {
          onPartial: (accumulated) => {
            setStreamingText(sanitizeActionTags(accumulated));
          },
          onReset: () => {
            setStreamingText('');
          },
          onCompleted: ({ text, isOffline, modelUsed }) => {
            setStreamingText('');
            const parsed = parseActionTags(text);
            let externalUrl: string | undefined;
            let navigateTarget: EvaRoute | undefined;

            for (const act of parsed.actions) {
              const execRes = executeAutomationRequest(act, store, false);
              if (execRes.requiresConfirmation && execRes.pendingRequest) {
                setPendingConfirmation(execRes.pendingRequest);
                setPendingPrompt(execRes.message);
              }
              if (execRes.externalUrl) externalUrl = execRes.externalUrl;
              if (execRes.navigateTo) navigateTarget = execRes.navigateTo;
            }

            const finalReply =
              parsed.text || (parsed.actions.length > 0 ? 'Done, Boss.' : text);

            const savedMsg = addMessage({
              conversationId: convId,
              role: MessageRole.ASSISTANT,
              content: finalReply,
              isOffline,
              modelUsed,
            });
            if (externalUrl) {
              setActionLinks((prev) => ({ ...prev, [savedMsg.id]: externalUrl! }));
            }
            if (navigateTarget) {
              onNavigate(navigateTarget);
            }
            setIsGenerating(false);
          },
          onError: (errMsg) => {
            setStreamingText('');
            addMessage({
              conversationId: convId,
              role: MessageRole.ASSISTANT,
              content: errMsg,
              isOffline: true,
              modelUsed: 'Fallback',
            });
            setIsGenerating(false);
          },
        },
        controller.signal
      );
    },
    [
      addMessage,
      allMessages,
      conversationId,
      createConversation,
      initialMode,
      isGenerating,
      isOnline,
      memories,
      onNavigate,
      preferences.connectionMode,
      preferences.memoryEnabled,
      preferences.preferredLanguage,
      preferences.selectedModel,
      store,
    ]
  );

  useEffect(() => {
    if (initialHandledRef.current) return;
    if (!initialConversationId && initialPrompt && initialPrompt.trim()) {
      initialHandledRef.current = true;
      void sendMessage(initialPrompt, initialMode);
    }
  }, [initialConversationId, initialMode, initialPrompt, sendMessage]);

  const handleConfirmAction = (approved: boolean) => {
    const req = pendingConfirmation;
    setPendingConfirmation(null);
    setPendingPrompt('');
    if (!req || conversationId === null) return;

    if (approved) {
      const res = executeAutomationRequest(req, store, true);
      const saved = addMessage({
        conversationId,
        role: MessageRole.ASSISTANT,
        content: res.message,
        isOffline: true,
        modelUsed: 'Local Automation',
      });
      if (res.externalUrl) {
        setActionLinks((prev) => ({ ...prev, [saved.id]: res.externalUrl! }));
      }
    } else {
      addMessage({
        conversationId,
        role: MessageRole.ASSISTANT,
        content: 'Action cancelled, Boss.',
        isOffline: true,
        modelUsed: 'Local Automation',
      });
    }
  };

  const handleCopy = (msg: ChatMessage) => {
    navigator.clipboard?.writeText(msg.content).catch(() => {});
    setCopiedId(msg.id);
    setTimeout(() => setCopiedId((curr) => (curr === msg.id ? null : curr)), 1500);
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = inputText.trim();
    if (!trimmed) return;
    setInputText('');
    void sendMessage(trimmed, initialMode);
  };

  const modelName = MODEL_OPTIONS[preferences.selectedModel].displayName;

  return (
    <div className="eva-bg flex h-screen flex-col">
      {/* Header */}
      <header className="border-b border-white/10 bg-[#05072E]/85 backdrop-blur-md">
        <div className="mx-auto flex max-w-4xl items-center justify-between px-5 py-3">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back"
            className="eva-glass flex h-11 w-11 items-center justify-center rounded-full text-white transition-colors hover:border-[#26E6FF]/60"
          >
            <ArrowLeft size={20} />
          </button>

          <div className="flex items-center gap-2">
            <Sparkles size={18} className="text-[#26E6FF]" />
            <h1 className="font-display text-base font-semibold text-white">
              {isRussian ? 'EVA Чат' : 'EVA Chat'}
            </h1>
          </div>

          <button
            type="button"
            onClick={() => onNavigate(EvaRoute.SETTINGS)}
            aria-label="Settings"
            className="eva-glass flex h-11 w-11 items-center justify-center rounded-full text-white transition-colors hover:border-[#26E6FF]/60"
          >
            <MoreHorizontal size={20} />
          </button>
        </div>
      </header>

      {/* Messages */}
      <main className="mx-auto w-full max-w-4xl flex-1 overflow-y-auto px-4 py-4">
        <div className="flex flex-col gap-3">
          {messages.length === 0 && (
            <ChatBubble
              message={{
                id: 0,
                conversationId: 0,
                role: MessageRole.ASSISTANT,
                content: isRussian
                  ? 'Привет, Босс! Я EVA — чем могу помочь сегодня?'
                  : EVA_CONSTANTS.DEFAULT_GREETING,
                timestampMillis: Date.now(),
                isOffline: !isOnline,
                modelUsed: isOnline ? modelName : 'Offline Engine',
              }}
              onCopy={() => {}}
              copied={false}
            />
          )}

          {messages.map((msg) => (
            <ChatBubble
              key={msg.id}
              message={msg}
              externalUrl={actionLinks[msg.id]}
              onCopy={() => handleCopy(msg)}
              copied={copiedId === msg.id}
            />
          ))}

          {streamingText ? (
            <ChatBubble
              message={{
                id: -1,
                conversationId: conversationId ?? 0,
                role: MessageRole.ASSISTANT,
                content: streamingText,
                timestampMillis: Date.now(),
                isOffline: false,
                modelUsed: modelName,
              }}
              onCopy={() => {}}
              copied={false}
            />
          ) : isGenerating ? (
            <p className="px-2 py-1 text-xs text-[#26E6FF]">
              {isRussian ? 'EVA думает...' : 'EVA is thinking...'}
            </p>
          ) : null}

          <div ref={listEndRef} />
        </div>
      </main>

      {/* Bottom Input */}
      <footer className="mx-auto w-full max-w-4xl px-4 pb-4 pt-2">
        <form
          onSubmit={handleSubmit}
          className="eva-glass-elevated flex items-center gap-2.5 rounded-full px-4 py-2"
        >
          <input
            type="text"
            value={inputText}
            onChange={(e) => setInputText(e.target.value)}
            placeholder={isRussian ? 'Введите сообщение...' : 'Type your message...'}
            className="flex-1 bg-transparent text-[15px] text-white placeholder-[#7D86B8] focus:outline-none"
          />
          <button
            type="button"
            onClick={() => onNavigate(EvaRoute.VOICE)}
            aria-label="Switch to Voice Mode"
            className="flex h-10 w-10 items-center justify-center rounded-full text-[#26E6FF] transition-colors hover:bg-white/10"
          >
            <Mic size={20} />
          </button>
          <button
            type="submit"
            disabled={isGenerating}
            aria-label="Send message"
            className="eva-btn-gradient flex h-10 w-10 items-center justify-center rounded-full text-white transition-transform active:scale-95 disabled:opacity-50"
          >
            <Send size={17} />
          </button>
        </form>
      </footer>

      {/* Confirmation Dialog */}
      {pendingConfirmation && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4 backdrop-blur-sm">
          <div className="w-full max-w-sm rounded-3xl border border-white/20 bg-[#0C1252] p-5 shadow-2xl">
            <h3 className="font-display text-base font-semibold text-white">Confirm Action</h3>
            <p className="mt-2 text-sm text-[#B7BEE8]">{pendingPrompt}</p>
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => handleConfirmAction(false)}
                className="rounded-xl px-4 py-2 text-sm font-medium text-[#7D86B8] hover:bg-white/10 hover:text-white"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => handleConfirmAction(true)}
                className="rounded-xl bg-[#7B4DFF] px-4 py-2 text-sm font-semibold text-white hover:bg-[#6a3cf0]"
              >
                Confirm
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

const ChatBubble: React.FC<{
  message: ChatMessage;
  externalUrl?: string;
  onCopy: () => void;
  copied: boolean;
}> = ({ message, externalUrl, onCopy, copied }) => {
  const isUser = message.role === MessageRole.USER;
  const timeStr = new Date(message.timestampMillis).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
  });

  return (
    <div className={`flex items-start gap-2.5 ${isUser ? 'justify-end' : 'justify-start'}`}>
      {!isUser && <EvaMiniRobotAvatar size={32} className="mt-1" />}

      <div
        className={`max-w-[82%] rounded-2xl border px-4 py-2.5 sm:max-w-lg ${
          isUser
            ? 'rounded-br-md border-[#A27BFF]/70 bg-[#7B4DFF]/70 text-white'
            : 'eva-glass-elevated rounded-bl-md text-white'
        }`}
      >
        <p className="whitespace-pre-wrap text-sm leading-relaxed">{message.content}</p>

        {externalUrl && (
          <a
            href={externalUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="mt-2.5 inline-flex items-center gap-1.5 rounded-xl border border-[#26E6FF]/50 bg-[#26E6FF]/15 px-3 py-1.5 text-xs font-medium text-[#26E6FF] transition-colors hover:bg-[#26E6FF]/25"
          >
            <span>Open Link</span>
            <ExternalLink size={13} />
          </a>
        )}

        <div className="mt-1.5 flex items-center justify-between gap-4 text-[10px] text-[#B7BEE8]">
          <span className="font-mono-tabular">
            {timeStr}
            {!isUser && message.modelUsed ? ` · ${message.modelUsed}` : ''}
          </span>
          {isUser ? (
            <CheckCheck size={13} className="text-[#26E6FF]" />
          ) : (
            <button
              type="button"
              onClick={onCopy}
              aria-label="Copy message"
              className="flex items-center gap-1 text-[#B7BEE8] hover:text-white"
            >
              <Copy size={13} />
              {copied && <span className="text-[#3EF2A4]">Copied</span>}
            </button>
          )}
        </div>
      </div>
    </div>
  );
};
