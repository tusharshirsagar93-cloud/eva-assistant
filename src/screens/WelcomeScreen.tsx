import React, { useState } from 'react';
import { User } from 'lucide-react';
import { EVA_CONSTANTS } from '../core/evaConfig';
import { VoiceUiState } from '../types/eva';
import { EvaAuroraWave, EvaGlowingOrb } from '../components/EvaVisuals';

interface WelcomeScreenProps {
  onContinueWithName: (name: string) => void;
  onContinueAsGuest: () => void;
}

export const WelcomeScreen: React.FC<WelcomeScreenProps> = ({
  onContinueWithName,
  onContinueAsGuest,
}) => {
  const [showProfilePrompt, setShowProfilePrompt] = useState(false);
  const [displayName, setDisplayName] = useState('');

  const handleProfileSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    onContinueWithName(displayName.trim() || 'Boss');
  };

  return (
    <div className="eva-bg relative flex min-h-screen flex-col items-center justify-between overflow-hidden px-6 py-10">
      <div className="pointer-events-none absolute inset-x-0 top-1/2 -translate-y-1/2 opacity-80">
        <EvaAuroraWave alpha={0.72} height={170} />
      </div>

      <div className="h-4" />

      <div className="relative z-10 flex flex-col items-center text-center">
        <EvaGlowingOrb size={190} voiceState={VoiceUiState.IDLE} />
        <h1 className="font-display eva-wordmark-gradient mt-6 text-5xl font-bold tracking-[0.2em]">
          {EVA_CONSTANTS.APP_NAME}
        </h1>
        <p className="mt-2 text-sm text-[#B7BEE8]">{EVA_CONSTANTS.TAGLINE}</p>
      </div>

      <div className="relative z-10 flex w-full max-w-sm flex-col gap-3.5">
        {showProfilePrompt ? (
          <form
            onSubmit={handleProfileSubmit}
            className="eva-glass-elevated flex flex-col gap-3 rounded-3xl p-4"
          >
            <label htmlFor="eva-profile-name" className="text-xs font-medium text-[#B7BEE8]">
              How should EVA address you?
            </label>
            <input
              id="eva-profile-name"
              type="text"
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
              placeholder="Enter your name (e.g. Tushar)"
              autoFocus
              className="rounded-xl border border-white/20 bg-[#05072E]/60 px-3.5 py-2.5 text-sm text-white placeholder-[#7D86B8] focus:border-[#26E6FF] focus:outline-none"
            />
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => setShowProfilePrompt(false)}
                className="flex-1 rounded-full border border-white/20 px-4 py-2.5 text-sm font-medium text-[#B7BEE8] transition-colors hover:bg-white/10"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="eva-btn-gradient flex-1 rounded-full px-4 py-2.5 text-sm font-semibold text-white transition-transform active:scale-[0.98]"
              >
                Start EVA
              </button>
            </div>
          </form>
        ) : (
          <>
            <button
              type="button"
              onClick={() => setShowProfilePrompt(true)}
              className="eva-glass-elevated flex h-13 w-full items-center justify-center gap-3 rounded-full text-sm font-semibold text-white transition-colors hover:border-[#26E6FF]/70 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
            >
              <span className="flex h-6 w-6 items-center justify-center rounded-full bg-white text-xs font-bold text-[#4285F4]">
                E
              </span>
              <span>Personalize Profile</span>
            </button>

            <button
              type="button"
              onClick={onContinueAsGuest}
              className="eva-glass flex h-13 w-full items-center justify-center gap-2.5 rounded-full text-sm font-semibold text-white transition-colors hover:border-white/40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
            >
              <User size={18} />
              <span>Continue as Guest</span>
            </button>
          </>
        )}
      </div>
    </div>
  );
};
