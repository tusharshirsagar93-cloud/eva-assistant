import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  AlarmItem,
  ChatMessage,
  ConversationSummary,
  EvaConnectionMode,
  EvaLanguage,
  EvaModelOption,
  MemoryFact,
  NoteItem,
  PromptMode,
  ReminderItem,
  UserPreferences,
} from '../types/eva';
import {
  buildMessagePreview,
  EvaStoreContext,
  EvaStoreContextValue,
  loadAlarms,
  loadConversations,
  loadMemories,
  loadMessages,
  loadNotes,
  loadOnboarded,
  loadPreferences,
  loadReminders,
  nextNumericId,
  saveAlarms,
  saveConversations,
  saveMemories,
  saveMessages,
  saveNotes,
  saveOnboarded,
  savePreferences,
  saveReminders,
} from './evaStore';

export const EvaStoreProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [isOnboarded, setIsOnboarded] = useState<boolean>(() => loadOnboarded());
  const [isOnline, setIsOnline] = useState<boolean>(() =>
    typeof navigator !== 'undefined' ? navigator.onLine : true
  );
  const [preferences, setPreferences] = useState<UserPreferences>(() => loadPreferences());
  const [conversations, setConversations] = useState<ConversationSummary[]>(() =>
    loadConversations()
  );
  const [messages, setMessages] = useState<ChatMessage[]>(() => loadMessages());
  const [memories, setMemories] = useState<MemoryFact[]>(() => loadMemories());
  const [notes, setNotes] = useState<NoteItem[]>(() => loadNotes());
  const [reminders, setReminders] = useState<ReminderItem[]>(() => loadReminders());
  const [alarms, setAlarms] = useState<AlarmItem[]>(() => loadAlarms());

  useEffect(() => {
    const onOnline = () => setIsOnline(true);
    const onOffline = () => setIsOnline(false);
    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    return () => {
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
    };
  }, []);

  const updatePreferences = useCallback((patch: Partial<UserPreferences>) => {
    setPreferences((prev) => {
      const next = { ...prev, ...patch };
      savePreferences(next);
      return next;
    });
  }, []);

  const continueAsGuest = useCallback(() => {
    updatePreferences({ userName: 'Boss', isGuest: true });
    setIsOnboarded(true);
    saveOnboarded(true);
  }, [updatePreferences]);

  const completeGoogleSignIn = useCallback(
    (displayName: string) => {
      updatePreferences({ userName: displayName.trim() || 'Boss', isGuest: false });
      setIsOnboarded(true);
      saveOnboarded(true);
    },
    [updatePreferences]
  );

  const toggleConnectionMode = useCallback(() => {
    setPreferences((prev) => {
      const nextMode =
        prev.connectionMode === EvaConnectionMode.OFFLINE_ONLY
          ? EvaConnectionMode.AUTO
          : EvaConnectionMode.OFFLINE_ONLY;
      const next = { ...prev, connectionMode: nextMode };
      savePreferences(next);
      return next;
    });
  }, []);

  const selectModel = useCallback(
    (selectedModel: EvaModelOption) => updatePreferences({ selectedModel }),
    [updatePreferences]
  );

  const selectLanguage = useCallback(
    (preferredLanguage: EvaLanguage) => updatePreferences({ preferredLanguage }),
    [updatePreferences]
  );

  const setConnectionMode = useCallback(
    (connectionMode: EvaConnectionMode) => updatePreferences({ connectionMode }),
    [updatePreferences]
  );

  const createConversation = useCallback((title: string, mode: PromptMode = PromptMode.CHAT) => {
    const id = nextNumericId();
    const now = Date.now();
    const entry: ConversationSummary = {
      id,
      title: title.trim() || 'New Chat',
      lastMessagePreview: '',
      updatedAtMillis: now,
      mode,
    };
    setConversations((prev) => {
      const next = [entry, ...prev];
      saveConversations(next);
      return next;
    });
    return id;
  }, []);

  const addMessage = useCallback(
    (msg: Omit<ChatMessage, 'id' | 'timestampMillis'>): ChatMessage => {
      const created: ChatMessage = {
        ...msg,
        id: nextNumericId(),
        timestampMillis: Date.now(),
      };
      setMessages((prev) => {
        const next = [...prev, created];
        saveMessages(next);
        return next;
      });
      setConversations((prev) => {
        const next = prev
          .map((c) =>
            c.id === msg.conversationId
              ? {
                  ...c,
                  lastMessagePreview: buildMessagePreview(msg.role, msg.content),
                  updatedAtMillis: created.timestampMillis,
                }
              : c
          )
          .sort((a, b) => b.updatedAtMillis - a.updatedAtMillis);
        saveConversations(next);
        return next;
      });
      return created;
    },
    []
  );

  const deleteConversation = useCallback((id: number) => {
    setConversations((prev) => {
      const next = prev.filter((c) => c.id !== id);
      saveConversations(next);
      return next;
    });
    setMessages((prev) => {
      const next = prev.filter((m) => m.conversationId !== id);
      saveMessages(next);
      return next;
    });
  }, []);

  const clearAllConversations = useCallback(() => {
    setConversations([]);
    setMessages([]);
    saveConversations([]);
    saveMessages([]);
  }, []);

  const saveMemory = useCallback((category: string, key: string, value: string) => {
    const fact: MemoryFact = {
      id: nextNumericId(),
      category: category.trim() || 'Preference',
      key: key.trim(),
      value: value.trim(),
      updatedAtMillis: Date.now(),
    };
    setMemories((prev) => {
      const next = [fact, ...prev];
      saveMemories(next);
      return next;
    });
  }, []);

  const updateMemory = useCallback((fact: MemoryFact) => {
    setMemories((prev) => {
      const next = prev.map((m) =>
        m.id === fact.id ? { ...fact, updatedAtMillis: Date.now() } : m
      );
      saveMemories(next);
      return next;
    });
  }, []);

  const deleteMemory = useCallback((id: number) => {
    setMemories((prev) => {
      const next = prev.filter((m) => m.id !== id);
      saveMemories(next);
      return next;
    });
  }, []);

  const saveNote = useCallback((title: string, content: string) => {
    const note: NoteItem = {
      id: nextNumericId(),
      title: title.trim() || 'Quick Note',
      content: content.trim(),
      createdAtMillis: Date.now(),
    };
    setNotes((prev) => {
      const next = [note, ...prev];
      saveNotes(next);
      return next;
    });
  }, []);

  const deleteNote = useCallback((id: number) => {
    setNotes((prev) => {
      const next = prev.filter((n) => n.id !== id);
      saveNotes(next);
      return next;
    });
  }, []);

  const saveReminder = useCallback((title: string, triggerTimeMillis?: number) => {
    const tomorrow = Date.now() + 24 * 60 * 60 * 1000;
    const item: ReminderItem = {
      id: nextNumericId(),
      title: title.trim(),
      triggerTimeMillis: triggerTimeMillis ?? tomorrow,
      isCompleted: false,
    };
    setReminders((prev) => {
      const next = [item, ...prev];
      saveReminders(next);
      return next;
    });
  }, []);

  const toggleReminder = useCallback((id: number, isCompleted: boolean) => {
    setReminders((prev) => {
      const next = prev.map((r) => (r.id === id ? { ...r, isCompleted } : r));
      saveReminders(next);
      return next;
    });
  }, []);

  const deleteReminder = useCallback((id: number) => {
    setReminders((prev) => {
      const next = prev.filter((r) => r.id !== id);
      saveReminders(next);
      return next;
    });
  }, []);

  const saveAlarm = useCallback((hour: number, minute: number, label?: string): AlarmItem => {
    const alarm: AlarmItem = {
      id: nextNumericId(),
      hour: Math.min(23, Math.max(0, hour)),
      minute: Math.min(59, Math.max(0, minute)),
      label: label?.trim() || 'EVA Alarm',
      createdAtMillis: Date.now(),
    };
    setAlarms((prev) => {
      const next = [alarm, ...prev];
      saveAlarms(next);
      return next;
    });
    return alarm;
  }, []);

  const deleteAlarm = useCallback((id: number) => {
    setAlarms((prev) => {
      const next = prev.filter((a) => a.id !== id);
      saveAlarms(next);
      return next;
    });
  }, []);

  const clearAllPrivacyData = useCallback(() => {
    setConversations([]);
    setMessages([]);
    setMemories([]);
    setNotes([]);
    setReminders([]);
    setAlarms([]);
    saveConversations([]);
    saveMessages([]);
    saveMemories([]);
    saveNotes([]);
    saveReminders([]);
    saveAlarms([]);
  }, []);

  const resetOnboarding = useCallback(() => {
    setIsOnboarded(false);
    saveOnboarded(false);
  }, []);

  const value = useMemo<EvaStoreContextValue>(
    () => ({
      isOnboarded,
      isOnline,
      preferences,
      conversations,
      messages,
      memories,
      notes,
      reminders,
      alarms,
      continueAsGuest,
      completeGoogleSignIn,
      updatePreferences,
      toggleConnectionMode,
      selectModel,
      selectLanguage,
      setConnectionMode,
      createConversation,
      addMessage,
      deleteConversation,
      clearAllConversations,
      saveMemory,
      updateMemory,
      deleteMemory,
      saveNote,
      deleteNote,
      saveReminder,
      toggleReminder,
      deleteReminder,
      saveAlarm,
      deleteAlarm,
      clearAllPrivacyData,
      resetOnboarding,
    }),
    [
      isOnboarded,
      isOnline,
      preferences,
      conversations,
      messages,
      memories,
      notes,
      reminders,
      alarms,
      continueAsGuest,
      completeGoogleSignIn,
      updatePreferences,
      toggleConnectionMode,
      selectModel,
      selectLanguage,
      setConnectionMode,
      createConversation,
      addMessage,
      deleteConversation,
      clearAllConversations,
      saveMemory,
      updateMemory,
      deleteMemory,
      saveNote,
      deleteNote,
      saveReminder,
      toggleReminder,
      deleteReminder,
      saveAlarm,
      deleteAlarm,
      clearAllPrivacyData,
      resetOnboarding,
    ]
  );

  return <EvaStoreContext.Provider value={value}>{children}</EvaStoreContext.Provider>;
};

export { useEvaStore } from './evaStore';
