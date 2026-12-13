import React, { useEffect, useRef } from 'react';
import { VoiceUiState } from '../types/eva';

interface EvaGlowingOrbProps {
  size?: number;
  voiceState?: VoiceUiState;
  amplitude?: number;
  onClick?: () => void;
  className?: string;
}

export const EvaGlowingOrb: React.FC<EvaGlowingOrbProps> = ({
  size = 190,
  voiceState = VoiceUiState.IDLE,
  amplitude = 0,
  onClick,
  className = '',
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const ampRef = useRef(amplitude);
  const stateRef = useRef(voiceState);

  useEffect(() => {
    ampRef.current = amplitude;
  }, [amplitude]);

  useEffect(() => {
    stateRef.current = voiceState;
  }, [voiceState]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let rafId = 0;
    const start = performance.now();
    const dpr = window.devicePixelRatio || 1;
    canvas.width = size * dpr;
    canvas.height = size * dpr;
    ctx.scale(dpr, dpr);

    const render = (now: number) => {
      const elapsed = now - start;
      const st = stateRef.current;
      const amp = Math.min(1, Math.max(0, ampRef.current));

      const pulsePeriod =
        st === VoiceUiState.THINKING
          ? 700
          : st === VoiceUiState.SPEAKING
            ? 850
            : st === VoiceUiState.LISTENING
              ? 1100
              : st === VoiceUiState.PAUSED
                ? 2800
                : 2200;

      const pulse = 0.94 + 0.12 * (0.5 + 0.5 * Math.sin((elapsed / pulsePeriod) * Math.PI * 2));
      const ampBoost = amp * 0.14;
      const scale = pulse + ampBoost;

      const ringPeriod = st === VoiceUiState.THINKING ? 3200 : 8000;
      const ringDeg = ((elapsed / ringPeriod) * 360) % 360;

      ctx.clearRect(0, 0, size, size);

      const cx = size / 2;
      const cy = size / 2;
      const baseRadius = (size / 2) * 0.62 * scale;

      // Outer ambient halo
      const halo = ctx.createRadialGradient(cx, cy, 0, cx, cy, baseRadius * 1.68);
      halo.addColorStop(0, 'rgba(224, 64, 251, 0.36)');
      halo.addColorStop(0.45, 'rgba(38, 230, 255, 0.22)');
      halo.addColorStop(0.75, 'rgba(123, 77, 255, 0.08)');
      halo.addColorStop(1, 'rgba(0, 0, 0, 0)');
      ctx.fillStyle = halo;
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius * 1.68, 0, Math.PI * 2);
      ctx.fill();

      // Core cosmic sphere
      const core = ctx.createRadialGradient(
        cx - baseRadius * 0.22,
        cy - baseRadius * 0.22,
        0,
        cx,
        cy,
        baseRadius * 1.15
      );
      core.addColorStop(0, '#FF88E8');
      core.addColorStop(0.35, 'rgba(224, 64, 251, 0.85)');
      core.addColorStop(0.72, 'rgba(123, 77, 255, 0.92)');
      core.addColorStop(1, '#13227A');
      ctx.fillStyle = core;
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius, 0, Math.PI * 2);
      ctx.fill();

      // Cyan inner rim highlight
      ctx.save();
      ctx.globalCompositeOperation = 'lighter';
      const rim = ctx.createRadialGradient(
        cx + baseRadius * 0.2,
        cy + baseRadius * 0.2,
        baseRadius * 0.1,
        cx + baseRadius * 0.2,
        cy + baseRadius * 0.2,
        baseRadius
      );
      rim.addColorStop(0, 'rgba(0,0,0,0)');
      rim.addColorStop(1, 'rgba(38, 230, 255, 0.45)');
      ctx.fillStyle = rim;
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();

      // Orbital Ring 1 (Cyan)
      ctx.save();
      ctx.translate(cx, cy);
      ctx.rotate((ringDeg * Math.PI) / 180);
      ctx.beginPath();
      ctx.ellipse(0, 0, baseRadius * 1.24, baseRadius * 0.92, 0, 0, Math.PI * 2);
      const grad1 = ctx.createLinearGradient(-baseRadius, -baseRadius, baseRadius, baseRadius);
      grad1.addColorStop(0, 'rgba(38, 230, 255, 0.9)');
      grad1.addColorStop(0.45, 'rgba(123, 77, 255, 0.25)');
      grad1.addColorStop(0.8, 'rgba(224, 64, 251, 0.72)');
      grad1.addColorStop(1, 'rgba(38, 230, 255, 0.9)');
      ctx.strokeStyle = grad1;
      ctx.lineWidth = 2.6;
      ctx.stroke();
      ctx.restore();

      // Orbital Ring 2 (Pink/Purple counter-tilt)
      ctx.save();
      ctx.translate(cx, cy);
      ctx.rotate(((-ringDeg * 0.7 + 42) * Math.PI) / 180);
      ctx.beginPath();
      ctx.ellipse(0, 0, baseRadius * 1.18, baseRadius * 1.04, 0, 0, Math.PI * 2);
      const grad2 = ctx.createLinearGradient(-baseRadius, 0, baseRadius, 0);
      grad2.addColorStop(0, 'rgba(224, 64, 251, 0.75)');
      grad2.addColorStop(0.5, 'rgba(38, 230, 255, 0.35)');
      grad2.addColorStop(1, 'rgba(224, 64, 251, 0.75)');
      ctx.strokeStyle = grad2;
      ctx.lineWidth = 1.8;
      ctx.stroke();
      ctx.restore();

      rafId = requestAnimationFrame(render);
    };

    rafId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(rafId);
  }, [size]);

  const Wrapper = onClick ? 'button' : 'div';
  return (
    <Wrapper
      type={onClick ? 'button' : undefined}
      onClick={onClick}
      aria-label={onClick ? 'Activate EVA Voice' : undefined}
      className={`relative flex items-center justify-center rounded-full focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF] ${onClick ? 'cursor-pointer transition-transform active:scale-95' : ''} ${className}`}
      style={{ width: size, height: size }}
    >
      <canvas ref={canvasRef} style={{ width: size, height: size }} />
    </Wrapper>
  );
};

export const EvaAuroraWave: React.FC<{
  alpha?: number;
  height?: number;
  className?: string;
}> = ({ alpha = 0.55, height = 140, className = '' }) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let rafId = 0;
    const start = performance.now();

    const render = (now: number) => {
      const parentWidth = canvas.parentElement?.clientWidth || 720;
      const dpr = window.devicePixelRatio || 1;
      if (canvas.width !== parentWidth * dpr || canvas.height !== height * dpr) {
        canvas.width = parentWidth * dpr;
        canvas.height = height * dpr;
      }
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.clearRect(0, 0, parentWidth, height);

      const phase = ((now - start) / 5200) * Math.PI * 2;
      const midY = height * 0.5;
      const colors = [
        `rgba(123, 77, 255, ${alpha * 0.85})`,
        `rgba(224, 64, 251, ${alpha * 0.65})`,
        `rgba(38, 230, 255, ${alpha * 0.5})`,
        `rgba(162, 123, 255, ${alpha * 0.4})`,
      ];

      for (let layer = 0; layer < 4; layer++) {
        const layerOffset = layer * 0.85;
        const amp = height * (0.22 + layer * 0.05);
        const freq = 2.0 + layer * 0.35;
        ctx.beginPath();
        const step = Math.max(8, parentWidth / 48);
        for (let x = 0; x <= parentWidth + step; x += step) {
          const normX = x / parentWidth;
          const y =
            midY +
            Math.sin(normX * freq * Math.PI + phase + layerOffset) *
              amp *
              Math.sin(normX * Math.PI);
          if (x === 0) ctx.moveTo(x, y);
          else ctx.lineTo(x, y);
        }
        ctx.strokeStyle = colors[layer];
        ctx.lineWidth = 3.5 - layer * 0.5;
        ctx.stroke();
      }

      rafId = requestAnimationFrame(render);
    };

    rafId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(rafId);
  }, [alpha, height]);

  return (
    <div className={`pointer-events-none w-full overflow-hidden ${className}`} style={{ height }}>
      <canvas ref={canvasRef} className="w-full" style={{ height }} />
    </div>
  );
};

export const EvaAudioWaveformBar: React.FC<{
  voiceState: VoiceUiState;
  amplitude: number;
  className?: string;
}> = ({ voiceState, amplitude, className = '' }) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const ampRef = useRef(amplitude);
  const stateRef = useRef(voiceState);

  useEffect(() => {
    ampRef.current = amplitude;
  }, [amplitude]);

  useEffect(() => {
    stateRef.current = voiceState;
  }, [voiceState]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let rafId = 0;
    const start = performance.now();

    const render = (now: number) => {
      const w = canvas.parentElement?.clientWidth || 280;
      const h = 44;
      const dpr = window.devicePixelRatio || 1;
      if (canvas.width !== w * dpr || canvas.height !== h * dpr) {
        canvas.width = w * dpr;
        canvas.height = h * dpr;
      }
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.clearRect(0, 0, w, h);

      const phase = ((now - start) / 1300) * Math.PI * 2;
      const st = stateRef.current;
      const activeAmp =
        st === VoiceUiState.LISTENING
          ? 0.28 + ampRef.current * 0.72
          : st === VoiceUiState.SPEAKING
            ? 0.55
            : 0.12;

      const bars = 36;
      const step = w / bars;
      const midY = h / 2;

      for (let i = 0; i < bars; i++) {
        const x = i * step + step / 2;
        const barH = (Math.sin(phase + i * 0.45) * 0.5 + 0.5) * (h * 0.8 * activeAmp) + 4;
        ctx.strokeStyle = i % 2 === 0 ? 'rgba(38, 230, 255, 0.8)' : 'rgba(162, 123, 255, 0.8)';
        ctx.lineWidth = 3;
        ctx.lineCap = 'round';
        ctx.beginPath();
        ctx.moveTo(x, midY - barH / 2);
        ctx.lineTo(x, midY + barH / 2);
        ctx.stroke();
      }

      rafId = requestAnimationFrame(render);
    };

    rafId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(rafId);
  }, []);

  return (
    <div className={`pointer-events-none w-full ${className}`} style={{ height: 44 }}>
      <canvas ref={canvasRef} className="w-full" style={{ height: 44 }} />
    </div>
  );
};
