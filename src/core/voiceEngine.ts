import { EvaLanguage } from '../types/eva';
import { LANGUAGE_META } from './evaConfig';
import { detectTtsLocale } from './languageDetector';

interface SpeechRecognitionAlternative {
  transcript: string;
}

interface SpeechRecognitionResult {
  isFinal: boolean;
  0: SpeechRecognitionAlternative;
}

interface SpeechRecognitionResultList {
  length: number;
  [index: number]: SpeechRecognitionResult;
}

interface SpeechRecognitionEventLike {
  resultIndex: number;
  results: SpeechRecognitionResultList;
}

interface SpeechRecognitionErrorEventLike {
  error: string;
}

interface SpeechRecognitionInstance {
  continuous: boolean;
  interimResults: boolean;
  lang: string;
  onresult: ((ev: SpeechRecognitionEventLike) => void) | null;
  onerror: ((ev: SpeechRecognitionErrorEventLike) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
}

type SpeechRecognitionCtor = new () => SpeechRecognitionInstance;

function getSpeechRecognitionCtor(): SpeechRecognitionCtor | null {
  const win = window as unknown as {
    SpeechRecognition?: SpeechRecognitionCtor;
    webkitSpeechRecognition?: SpeechRecognitionCtor;
  };
  return win.SpeechRecognition || win.webkitSpeechRecognition || null;
}

export function isSpeechRecognitionSupported(): boolean {
  return getSpeechRecognitionCtor() !== null;
}

export function getFemaleVoices(): SpeechSynthesisVoice[] {
  if (typeof window === 'undefined' || !('speechSynthesis' in window)) return [];
  const voices = window.speechSynthesis.getVoices();
  const femaleHints = ['female', 'woman', 'zira', 'samantha', 'karen', 'moira', 'tessa', 'veena', 'lekha', 'milena', 'irina', 'heera', 'swara', 'neerja', 'aoede', 'kore', 'aria', 'jenny', 'natasha'];
  const filtered = voices.filter((v) => {
    const lower = v.name.toLowerCase();
    return femaleHints.some((h) => lower.includes(h)) || /en|hi|ru|gu|mr|ta|te/i.test(v.lang);
  });
  return filtered.length > 0 ? filtered : voices;
}

export function speakEvaText(params: {
  text: string;
  language: EvaLanguage;
  voiceName: string;
  speechRate: number;
  speechPitch: number;
  onDone?: () => void;
}): void {
  if (typeof window === 'undefined' || !('speechSynthesis' in window)) {
    params.onDone?.();
    return;
  }

  window.speechSynthesis.cancel();
  const cleanText = params.text.replace(/[*#_`]/g, '').trim();
  if (!cleanText) {
    params.onDone?.();
    return;
  }

  const utterance = new SpeechSynthesisUtterance(cleanText);
  const locale = detectTtsLocale(cleanText, params.language);
  const langPrefix = locale.split('-')[0].toLowerCase();
  utterance.lang = locale;
  utterance.rate = Math.min(1.8, Math.max(0.5, params.speechRate));
  utterance.pitch = Math.min(1.6, Math.max(0.6, params.speechPitch));

  const voices = window.speechSynthesis.getVoices();
  const savedVoice = params.voiceName
    ? voices.find(
        (v) => v.name === params.voiceName && v.lang.toLowerCase().startsWith(langPrefix)
      )
    : undefined;

  if (savedVoice) {
    utterance.voice = savedVoice;
  } else {
    const femaleHints = ['female', 'zira', 'samantha', 'heera', 'swara', 'neerja', 'milena', 'irina', 'aria', 'jenny', 'google'];
    const matched =
      voices.find(
        (v) =>
          v.lang.toLowerCase().startsWith(langPrefix) &&
          femaleHints.some((h) => v.name.toLowerCase().includes(h))
      ) || voices.find((v) => v.lang.toLowerCase().startsWith(langPrefix));
    if (matched) utterance.voice = matched;
  }

  utterance.onend = () => params.onDone?.();
  utterance.onerror = () => params.onDone?.();
  window.speechSynthesis.speak(utterance);
}

export function stopEvaSpeech(): void {
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    window.speechSynthesis.cancel();
  }
}

export class EvaMicController {
  private recognition: SpeechRecognitionInstance | null = null;
  private mediaStream: MediaStream | null = null;
  private audioCtx: AudioContext | null = null;
  private rafId: number | null = null;

  async start(opts: {
    language: EvaLanguage;
    onPartial: (text: string) => void;
    onFinal: (text: string) => void;
    onAmplitude: (rms: number) => void;
    onError: (msg: string) => void;
  }): Promise<void> {
    this.stop();

    // Start Web Audio RMS meter for real orb + waveform animation
    try {
      if (navigator.mediaDevices?.getUserMedia) {
        this.mediaStream = await navigator.mediaDevices.getUserMedia({ audio: true });
        const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
        if (AudioCtx) {
          this.audioCtx = new AudioCtx();
          const source = this.audioCtx.createMediaStreamSource(this.mediaStream);
          const analyser = this.audioCtx.createAnalyser();
          analyser.fftSize = 256;
          source.connect(analyser);
          const data = new Uint8Array(analyser.frequencyBinCount);
          const tick = () => {
            if (!this.audioCtx) return;
            analyser.getByteTimeDomainData(data);
            let sum = 0;
            for (let i = 0; i < data.length; i++) {
              const v = (data[i] - 128) / 128;
              sum += v * v;
            }
            const rms = Math.min(1, Math.sqrt(sum / data.length) * 3.2);
            opts.onAmplitude(rms);
            this.rafId = requestAnimationFrame(tick);
          };
          this.rafId = requestAnimationFrame(tick);
        }
      }
    } catch {
      // Mic visualizer optional if blocked; recognition handles permission feedback
    }

    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      opts.onError('Browser speech recognition is unavailable here. Use the quick prompt chips or type in Chat.');
      return;
    }

    const rec = new Ctor();
    rec.continuous = false;
    rec.interimResults = true;
    rec.lang = LANGUAGE_META[opts.language]?.localeTag ?? 'en-IN';

    let finalSent = false;

    rec.onresult = (event) => {
      let interim = '';
      let finalStr = '';
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const transcript = event.results[i][0]?.transcript ?? '';
        if (event.results[i].isFinal) {
          finalStr += transcript;
        } else {
          interim += transcript;
        }
      }
      if (interim.trim()) {
        opts.onPartial(interim.trim());
      }
      if (finalStr.trim() && !finalSent) {
        finalSent = true;
        this.stop();
        opts.onFinal(finalStr.trim());
      }
    };

    rec.onerror = (event) => {
      this.stop();
      if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
        opts.onError('Microphone permission denied. Please allow mic access in your browser.');
      } else if (event.error === 'no-speech') {
        opts.onError("Didn't catch that, Boss. Tap the orb to speak.");
      } else if (event.error !== 'aborted') {
        opts.onError(`Voice recognition issue (${event.error}).`);
      }
    };

    rec.onend = () => {
      if (!finalSent) {
        this.cleanupAudio();
      }
    };

    this.recognition = rec;
    try {
      rec.start();
    } catch {
      this.stop();
      opts.onError('Could not start microphone listening.');
    }
  }

  private cleanupAudio(): void {
    if (this.rafId !== null) {
      cancelAnimationFrame(this.rafId);
      this.rafId = null;
    }
    if (this.mediaStream) {
      this.mediaStream.getTracks().forEach((t) => t.stop());
      this.mediaStream = null;
    }
    if (this.audioCtx) {
      this.audioCtx.close().catch(() => {});
      this.audioCtx = null;
    }
  }

  stop(): void {
    if (this.recognition) {
      try {
        this.recognition.abort();
      } catch {
        // ignore
      }
      this.recognition = null;
    }
    this.cleanupAudio();
  }
}
