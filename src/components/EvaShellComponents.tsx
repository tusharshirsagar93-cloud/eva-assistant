import React, { useState } from 'react';
import {
  ArrowLeft,
  Bell,
  Bot,
  Car,
  ChevronDown,
  History,
  Home,
  Menu,
  Sparkles,
  User,
} from 'lucide-react';
import { EvaBottomTab, EvaConnectionMode, EvaModelOption } from '../types/eva';
import { MODEL_OPTIONS } from '../core/evaConfig';

export const EvaMiniRobotAvatar: React.FC<{ size?: number; className?: string }> = ({
  size = 32,
  className = '',
}) => (
  <div
    className={`flex shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-[#7B4DFF] to-[#26E6FF] text-white ${className}`}
    style={{ width: size, height: size }}
    aria-hidden="true"
  >
    <Bot size={Math.round(size * 0.56)} />
  </div>
);

interface EvaTopBarProps {
  selectedModel: EvaModelOption;
  connectionMode: EvaConnectionMode;
  isOnline: boolean;
  showBackButton: boolean;
  onLeadingClick: () => void;
  onSelectModel: (model: EvaModelOption) => void;
  onNotificationsClick: () => void;
}

export const EvaTopBar: React.FC<EvaTopBarProps> = ({
  selectedModel,
  connectionMode,
  isOnline,
  showBackButton,
  onLeadingClick,
  onSelectModel,
  onNotificationsClick,
}) => {
  const [menuOpen, setMenuOpen] = useState(false);
  const effectiveOnline = isOnline && connectionMode !== EvaConnectionMode.OFFLINE_ONLY;
  const modelMeta = MODEL_OPTIONS[selectedModel];

  return (
    <header className="sticky top-0 z-30 border-b border-white/10 bg-[#05072E]/80 backdrop-blur-md">
      <div className="mx-auto flex max-w-6xl items-center justify-between gap-4 px-5 py-3">
        <button
          type="button"
          onClick={onLeadingClick}
          aria-label={showBackButton ? 'Go back' : 'Open menu'}
          className="eva-glass flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-white transition-colors hover:border-[#26E6FF]/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
        >
          {showBackButton ? <ArrowLeft size={20} /> : <Menu size={20} />}
        </button>

        <div className="relative">
          <button
            type="button"
            onClick={() => setMenuOpen((o) => !o)}
            className="eva-glass-elevated flex items-center gap-2 rounded-full px-4 py-2 text-xs font-medium text-white whitespace-nowrap shrink-0 transition-colors hover:border-[#26E6FF]/70 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
          >
            <span
              className={`h-2 w-2 rounded-full ${effectiveOnline ? 'bg-[#3EF2A4]' : 'bg-[#FFB74D]'}`}
              aria-hidden="true"
            />
            <span>{effectiveOnline ? modelMeta.badge : 'Offline Mode'}</span>
            <ChevronDown size={15} className="text-[#B7BEE8]" />
          </button>

          {menuOpen && (
            <>
              <div
                className="fixed inset-0 z-40"
                onClick={() => setMenuOpen(false)}
                aria-hidden="true"
              />
              <div className="eva-glass-elevated absolute left-1/2 z-50 mt-2 w-64 -translate-x-1/2 rounded-2xl p-1.5 shadow-2xl">
                {(Object.keys(MODEL_OPTIONS) as EvaModelOption[]).map((optionKey) => {
                  const opt = MODEL_OPTIONS[optionKey];
                  const active = optionKey === selectedModel;
                  return (
                    <button
                      key={optionKey}
                      type="button"
                      onClick={() => {
                        onSelectModel(optionKey);
                        setMenuOpen(false);
                      }}
                      className={`flex w-full items-center justify-between rounded-xl px-3 py-2.5 text-left text-sm transition-colors ${
                        active
                          ? 'bg-[#7B4DFF]/40 text-white'
                          : 'text-[#B7BEE8] hover:bg-white/10 hover:text-white'
                      }`}
                    >
                      <span>{opt.displayName}</span>
                      <span className="text-xs text-[#26E6FF]">{opt.badge}</span>
                    </button>
                  );
                })}
              </div>
            </>
          )}
        </div>

        <button
          type="button"
          onClick={onNotificationsClick}
          aria-label="Reminders and notifications"
          className="eva-glass flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-white transition-colors hover:border-[#26E6FF]/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
        >
          <Bell size={20} />
        </button>
      </div>
    </header>
  );
};

interface EvaBottomNavBarProps {
  selectedTab: EvaBottomTab;
  onTabSelected: (tab: EvaBottomTab) => void;
  onCenterOrbClick: () => void;
}

export const EvaBottomNavBar: React.FC<EvaBottomNavBarProps> = ({
  selectedTab,
  onTabSelected,
  onCenterOrbClick,
}) => {
  const navItem = (
    tab: EvaBottomTab,
    label: string,
    IconComponent: React.ComponentType<{ size?: number }>
  ) => {
    const active = selectedTab === tab;
    return (
      <button
        type="button"
        onClick={() => onTabSelected(tab)}
        className={`flex min-h-[44px] min-w-[56px] flex-col items-center justify-center gap-0.5 rounded-xl px-2 py-1 text-[11px] font-medium transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF] ${
          active ? 'text-[#26E6FF]' : 'text-[#7D86B8] hover:text-[#B7BEE8]'
        }`}
      >
        <IconComponent size={20} />
        <span>{label}</span>
      </button>
    );
  };

  return (
    <nav
      aria-label="Primary navigation"
      className="fixed bottom-0 left-0 right-0 z-30 border-t border-white/15 bg-[#070B3A]/90 backdrop-blur-md"
    >
      <div className="relative mx-auto flex h-16 max-w-2xl items-center justify-around px-3">
        {navItem(EvaBottomTab.HOME, 'Home', Home)}
        {navItem(EvaBottomTab.HISTORY, 'History', History)}

        <div className="w-16 shrink-0" />

        {navItem(EvaBottomTab.CAR, 'Car', Car)}
        {navItem(EvaBottomTab.PROFILE, 'Profile', User)}

        <button
          type="button"
          onClick={onCenterOrbClick}
          aria-label="Open EVA Voice Assistant"
          className="absolute -top-4 left-1/2 flex h-14 w-14 -translate-x-1/2 items-center justify-center rounded-full bg-gradient-to-br from-[#26E6FF] via-[#7B4DFF] to-[#E040FB] text-white shadow-[0_8px_28px_rgba(123,77,255,0.55)] transition-transform hover:scale-105 active:scale-95 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#26E6FF]"
        >
          <Sparkles size={24} />
        </button>
      </div>
    </nav>
  );
};
