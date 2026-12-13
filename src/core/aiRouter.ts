import {
  ChatMessage,
  EvaConnectionMode,
  EvaLanguage,
  EvaModelOption,
  MemoryFact,
} from '../types/eva';
import { EVA_CONSTANTS, MODEL_OPTIONS } from './evaConfig';
import { getOfflineFallbackReply } from './localCommandProcessor';

export interface AiStreamCallbacks {
  onPartial: (accumulated: string) => void;
  onReset: () => void;
  onCompleted: (result: {
    text: string;
    isOffline: boolean;
    modelUsed: string;
  }) => void;
  onError: (message: string) => void;
}

export async function streamEvaResponse(
  params: {
    prompt: string;
    history: ChatMessage[];
    memories: MemoryFact[];
    language: EvaLanguage;
    modelOption: EvaModelOption;
    connectionMode: EvaConnectionMode;
    isOnline: boolean;
  },
  callbacks: AiStreamCallbacks,
  signal?: AbortSignal
): Promise<void> {
  const {
    prompt,
    history,
    memories,
    language,
    modelOption,
    connectionMode,
    isOnline,
  } = params;

  const allowCloud =
    isOnline && connectionMode !== EvaConnectionMode.OFFLINE_ONLY;

  if (!allowCloud) {
    const reply = getOfflineFallbackReply(prompt, language);
    callbacks.onCompleted({
      text: reply,
      isOffline: true,
      modelUsed: 'Offline Engine',
    });
    return;
  }

  const modelMeta = MODEL_OPTIONS[modelOption];

  try {
    const response = await fetch('/api/chat/stream', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        prompt,
        history: history.map((m) => ({ role: m.role, content: m.content })),
        memories: memories.map((m) => ({
          category: m.category,
          key: m.key,
          value: m.value,
        })),
        language,
        modelId: modelMeta.modelId,
        systemInstruction: EVA_CONSTANTS.SYSTEM_INSTRUCTION,
      }),
      signal,
    });

    if (!response.ok) {
      let errMsg = `Server returned HTTP ${response.status}`;
      try {
        const errJson = (await response.json()) as { error?: string };
        if (errJson.error) errMsg = errJson.error;
      } catch {
        // ignore JSON parse error
      }
      if (connectionMode === EvaConnectionMode.AUTO) {
        callbacks.onReset();
        callbacks.onCompleted({
          text: `${getOfflineFallbackReply(prompt, language)} (${errMsg})`,
          isOffline: true,
          modelUsed: 'Offline Fallback',
        });
        return;
      }
      callbacks.onError(errMsg);
      return;
    }

    const reader = response.body?.getReader();
    if (!reader) {
      throw new Error('Streaming response body unavailable.');
    }

    const decoder = new TextDecoder();
    let buffer = '';
    let completed = false;
    let latestAccumulated = '';

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });

      const events = buffer.split('\n\n');
      buffer = events.pop() ?? '';

      for (const block of events) {
        const lines = block.split('\n');
        let eventName = 'message';
        let dataStr = '';
        for (const line of lines) {
          if (line.startsWith('event:')) {
            eventName = line.slice(6).trim();
          } else if (line.startsWith('data:')) {
            dataStr += line.slice(5).trim();
          }
        }
        if (!dataStr) continue;
        const data = JSON.parse(dataStr) as {
          accumulated?: string;
          fullText?: string;
          message?: string;
        };

        if (eventName === 'chunk' && typeof data.accumulated === 'string') {
          latestAccumulated = data.accumulated;
          callbacks.onPartial(data.accumulated);
        } else if (eventName === 'done') {
          completed = true;
          callbacks.onCompleted({
            text: data.fullText ?? latestAccumulated,
            isOffline: false,
            modelUsed: modelMeta.displayName,
          });
        } else if (eventName === 'error') {
          throw new Error(data.message || 'Gemini stream error');
        }
      }
    }

    if (!completed) {
      callbacks.onCompleted({
        text: latestAccumulated || "Yes Boss, I'm here.",
        isOffline: false,
        modelUsed: modelMeta.displayName,
      });
    }
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      return;
    }
    const msg = err instanceof Error ? err.message : 'Unable to connect to EVA cloud.';
    if (connectionMode === EvaConnectionMode.AUTO) {
      callbacks.onReset();
      callbacks.onCompleted({
        text: getOfflineFallbackReply(prompt, language),
        isOffline: true,
        modelUsed: 'Offline Fallback',
      });
      return;
    }
    callbacks.onError(msg);
  }
}
