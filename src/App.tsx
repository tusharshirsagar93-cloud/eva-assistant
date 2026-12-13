import React, { useEffect, useRef, useState } from 'react';
import { EvaRoute, PromptMode } from './types/eva';
import { EvaStoreProvider, useEvaStore } from './store/EvaStoreProvider';
import { WelcomeScreen } from './screens/WelcomeScreen';
import { HomeDashboardScreen } from './screens/HomeDashboardScreen';
import { ChatScreen } from './screens/ChatScreen';
import { VoiceAssistantScreen } from './screens/VoiceAssistantScreen';
import { CarModeScreen } from './screens/CarModeScreen';
import { MemoryScreen } from './screens/MemoryScreen';
import { SettingsScreen } from './screens/SettingsScreen';

interface NavState {
  route: EvaRoute;
  conversationId?: number;
  prompt?: string;
  mode?: PromptMode;
}

const EvaNavigator: React.FC = () => {
  const { isOnboarded, preferences, continueAsGuest, completeGoogleSignIn } = useEvaStore();
  const [navStack, setNavStack] = useState<NavState[]>(() => [
    { route: isOnboarded ? EvaRoute.HOME : EvaRoute.WELCOME },
  ]);
  const autoStartHandledRef = useRef(false);

  const current = navStack[navStack.length - 1];

  useEffect(() => {
    if (!isOnboarded && current.route !== EvaRoute.WELCOME) {
      setNavStack([{ route: EvaRoute.WELCOME }]);
    } else if (isOnboarded && current.route === EvaRoute.WELCOME) {
      setNavStack([{ route: EvaRoute.HOME }]);
    }
  }, [current.route, isOnboarded]);

  useEffect(() => {
    if (
      !autoStartHandledRef.current &&
      isOnboarded &&
      preferences.autoStartVoiceOnLaunch
    ) {
      autoStartHandledRef.current = true;
      setNavStack([{ route: EvaRoute.HOME }, { route: EvaRoute.VOICE }]);
    }
  }, [isOnboarded, preferences.autoStartVoiceOnLaunch]);

  const navigate = (
    route: EvaRoute,
    opts?: { conversationId?: number; prompt?: string; mode?: PromptMode }
  ) => {
    setNavStack((prev) => [...prev, { route, ...opts }]);
  };

  const goBack = () => {
    setNavStack((prev) => (prev.length > 1 ? prev.slice(0, -1) : [{ route: EvaRoute.HOME }]));
  };

  switch (current.route) {
    case EvaRoute.WELCOME:
      return (
        <WelcomeScreen
          onContinueWithName={(name) => {
            completeGoogleSignIn(name);
            setNavStack([{ route: EvaRoute.HOME }]);
          }}
          onContinueAsGuest={() => {
            continueAsGuest();
            setNavStack([{ route: EvaRoute.HOME }]);
          }}
        />
      );
    case EvaRoute.HOME:
      return <HomeDashboardScreen onNavigate={navigate} />;
    case EvaRoute.CHAT:
      return (
        <ChatScreen
          initialConversationId={current.conversationId}
          initialPrompt={current.prompt}
          initialMode={current.mode}
          onBack={goBack}
          onNavigate={(r) => navigate(r)}
        />
      );
    case EvaRoute.VOICE:
      return <VoiceAssistantScreen onBack={goBack} onNavigate={(r) => navigate(r)} />;
    case EvaRoute.CAR_MODE:
      return <CarModeScreen onExit={goBack} />;
    case EvaRoute.MEMORY:
      return <MemoryScreen onBack={goBack} onNavigate={(r) => navigate(r)} />;
    case EvaRoute.SETTINGS:
      return <SettingsScreen onBack={goBack} onNavigate={(r) => navigate(r)} />;
  }
};

export const App: React.FC = () => (
  <EvaStoreProvider>
    <EvaNavigator />
  </EvaStoreProvider>
);

export default App;
