import express from 'express';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { GoogleGenAI, ThinkingLevel } from '@google/genai';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.PORT) || 3000;
const IS_PROD = process.env.NODE_ENV === 'production';

function getGeminiClient(): GoogleGenAI | null {
  const apiKey = process.env.GEMINI_API_KEY?.trim();
  if (!apiKey) return null;
  return new GoogleGenAI({
    apiKey,
    httpOptions: {
      headers: {
        'User-Agent': 'aistudio-build',
      },
    },
  });
}

const ALLOWED_MODELS = new Set([
  'gemini-2.5-flash',
  'gemini-2.5-flash-lite',
  'gemini-2.5-pro',
]);

function detectPromptLanguageInstruction(prompt: string, fallbackLang?: string): string {
  const cyrillic = (prompt.match(/[\u0400-\u04FF]/g) ?? []).length;
  const devanagari = (prompt.match(/[\u0900-\u097F]/g) ?? []).length;
  const gujarati = (prompt.match(/[\u0A80-\u0AFF]/g) ?? []).length;
  const tamil = (prompt.match(/[\u0B80-\u0BFF]/g) ?? []).length;
  const telugu = (prompt.match(/[\u0C00-\u0C7F]/g) ?? []).length;
  const kannada = (prompt.match(/[\u0C80-\u0CFF]/g) ?? []).length;
  const malayalam = (prompt.match(/[\u0D00-\u0D7F]/g) ?? []).length;
  const bengali = (prompt.match(/[\u0980-\u09FF]/g) ?? []).length;
  const gurmukhi = (prompt.match(/[\u0A00-\u0A7F]/g) ?? []).length;
  const tokens = prompt.toLowerCase().split(/[^a-z]+/).filter(Boolean);
  const latinChars = tokens.reduce((acc, t) => acc + t.length, 0);
  const maxIndic = Math.max(
    devanagari,
    gujarati,
    tamil,
    telugu,
    kannada,
    malayalam,
    bengali,
    gurmukhi
  );

  if (cyrillic > 0 && cyrillic >= maxIndic && (cyrillic >= 3 || cyrillic >= Math.floor(latinChars / 2))) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in fluent Russian using Cyrillic script.';
  }
  if (gujarati > 0 && gujarati >= maxIndic) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Gujarati using Gujarati script.';
  }
  if (tamil > 0 && tamil >= maxIndic) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Tamil using Tamil script.';
  }
  if (telugu > 0 && telugu >= maxIndic) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Telugu using Telugu script.';
  }
  if (kannada > 0 && kannada >= maxIndic) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Kannada using Kannada script.';
  }
  if (malayalam > 0 && malayalam >= maxIndic) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Malayalam using Malayalam script.';
  }
  if (bengali > 0 && bengali >= maxIndic) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Bengali using Bengali script.';
  }
  if (gurmukhi > 0 && gurmukhi >= maxIndic) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Punjabi using Gurmukhi script.';
  }
  if (devanagari > 0) {
    const marathiMarkers = ['आहे', 'नाही', 'तुम्ही', 'माझ', 'मला', 'कसं', 'काय', 'ळ'];
    if (marathiMarkers.some((m) => prompt.includes(m))) {
      return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Marathi using Devanagari script.';
    }
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in natural Hindi using Devanagari script.';
  }
  const hinglishWords = new Set([
    'kya', 'hai', 'hain', 'karo', 'batao', 'kaise', 'kaisi', 'mujhe', 'mera', 'mere',
    'nahi', 'haan', 'baje', 'lagao', 'kholo', 'bajao', 'abhi', 'aaj', 'kal', 'mein',
  ]);
  const hits = tokens.filter((t) => hinglishWords.has(t)).length;
  if (hits >= 2 || (hits === 1 && tokens.length <= 5)) {
    return '\nCRITICAL LANGUAGE RULE: Reply naturally in Hinglish using Latin/Roman script only.';
  }
  if (tokens.length > 0) {
    return '\nCRITICAL LANGUAGE RULE: Reply strictly in clear, natural English.';
  }
  switch (fallbackLang) {
    case 'en':
      return '\nRespond in clear, natural English.';
    case 'hi':
      return '\nRespond primarily in natural Hindi (Devanagari script).';
    case 'ru':
      return '\nRespond naturally in fluent, conversational Russian (Cyrillic script).';
    default:
      return '\nMatch the exact language and script of the user.';
  }
}

interface ChatHistoryItem {
  role: 'USER' | 'ASSISTANT' | 'SYSTEM';
  content: string;
}

interface MemoryItem {
  category: string;
  key: string;
  value: string;
}

interface StreamChatBody {
  prompt?: string;
  history?: ChatHistoryItem[];
  memories?: MemoryItem[];
  language?: string;
  modelId?: string;
  systemInstruction?: string;
}

async function startServer() {
  const app = express();
  app.use(express.json({ limit: '1mb' }));

  app.get('/api/health', (_req, res) => {
    const hasGeminiKey = Boolean(process.env.GEMINI_API_KEY?.trim());
    res.json({
      status: 'ok',
      geminiConfigured: hasGeminiKey,
      timestamp: Date.now(),
    });
  });

  app.post('/api/chat/stream', async (req, res) => {
    const body = (req.body ?? {}) as StreamChatBody;
    const prompt = typeof body.prompt === 'string' ? body.prompt.trim() : '';

    if (!prompt) {
      res.status(400).json({ error: 'Prompt is required.' });
      return;
    }

    const ai = getGeminiClient();
    if (!ai) {
      res.status(503).json({
        error: 'Gemini API key is not configured on the server. Check Settings > Secrets.',
        code: 'MISSING_API_KEY',
      });
      return;
    }

    const requestedModel = typeof body.modelId === 'string' ? body.modelId : 'gemini-2.5-flash';
    const model = ALLOWED_MODELS.has(requestedModel) ? requestedModel : 'gemini-2.5-flash';

    const memories = Array.isArray(body.memories) ? body.memories.slice(0, 12) : [];
    const memoryBlock =
      memories.length > 0
        ? '\n\nUser-approved memories:\n' +
          memories.map((m) => `- [${m.category}] ${m.key}: ${m.value}`).join('\n')
        : '';

    const languageInstruction = detectPromptLanguageInstruction(prompt, body.language);

    const baseInstruction =
      typeof body.systemInstruction === 'string' && body.systemInstruction.trim()
        ? body.systemInstruction
        : 'You are EVA (Enhanced Virtual Assistant), an intelligent, warm, confident female personal AI assistant. Address the user as "Boss".';

    const fullSystemInstruction = baseInstruction + languageInstruction + memoryBlock;

    const history = Array.isArray(body.history)
      ? body.history
          .filter((h) => (h.role === 'USER' || h.role === 'ASSISTANT') && typeof h.content === 'string' && h.content.trim())
          .slice(-16)
      : [];

    const contents = [
      ...history.map((h) => ({
        role: h.role === 'USER' ? 'user' : 'model',
        parts: [{ text: h.content }],
      })),
      {
        role: 'user',
        parts: [{ text: prompt }],
      },
    ];

    res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
    res.setHeader('Cache-Control', 'no-cache, no-transform');
    res.setHeader('Connection', 'keep-alive');
    res.flushHeaders?.();

    const sendEvent = (eventName: string, payload: Record<string, unknown>) => {
      res.write(`event: ${eventName}\ndata: ${JSON.stringify(payload)}\n\n`);
    };

    try {
      const config: {
        systemInstruction: string;
        thinkingConfig?: { thinkingLevel: ThinkingLevel };
      } = {
        systemInstruction: fullSystemInstruction,
      };

      if (model === 'gemini-4-hydrogen') {
        config.thinkingConfig = { thinkingLevel: ThinkingLevel.LOW };
      }

      const stream = await ai.models.generateContentStream({
        model,
        contents,
        config,
      });

      let accumulated = '';
      for await (const chunk of stream) {
        const piece = chunk.text ?? '';
        if (piece) {
          accumulated += piece;
          sendEvent('chunk', { delta: piece, accumulated });
        }
      }

      const finalText = accumulated.trim() || "Yes Boss, I'm here. Could you rephrase that?";
      sendEvent('done', { fullText: finalText, modelUsed: model });
      res.end();
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unable to reach Gemini right now.';
      sendEvent('error', { message });
      res.end();
    }
  });

  if (!IS_PROD) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`EVA server listening on http://0.0.0.0:${PORT}`);
  });
}

startServer();
