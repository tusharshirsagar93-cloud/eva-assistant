import React, { useState } from 'react';
import { CheckCircle2, Pencil, Plus, Trash2 } from 'lucide-react';
import { EvaRoute, MemoryFact } from '../types/eva';
import { useEvaStore } from '../store/EvaStoreProvider';
import { EvaTopBar } from '../components/EvaShellComponents';

interface MemoryScreenProps {
  onBack: () => void;
  onNavigate: (route: EvaRoute) => void;
}

export const MemoryScreen: React.FC<MemoryScreenProps> = ({ onBack, onNavigate }) => {
  const {
    preferences,
    isOnline,
    memories,
    notes,
    reminders,
    alarms,
    selectModel,
    saveMemory,
    updateMemory,
    deleteMemory,
    deleteNote,
    toggleReminder,
    deleteReminder,
    deleteAlarm,
    clearAllConversations,
  } = useEvaStore();

  const [selectedTab, setSelectedTab] = useState<'memories' | 'notes' | 'reminders'>('memories');
  const [showAddModal, setShowAddModal] = useState(false);
  const [editingFact, setEditingFact] = useState<MemoryFact | null>(null);

  return (
    <div className="eva-bg relative min-h-screen pb-20">
      <EvaTopBar
        selectedModel={preferences.selectedModel}
        connectionMode={preferences.connectionMode}
        isOnline={isOnline}
        showBackButton={true}
        onLeadingClick={onBack}
        onSelectModel={selectModel}
        onNotificationsClick={() => onNavigate(EvaRoute.SETTINGS)}
      />

      <main className="mx-auto max-w-4xl px-5 pt-4">
        <div className="mb-4 flex items-center justify-between gap-4">
          <h1 className="font-display text-lg font-semibold text-white">EVA Memory & Vault</h1>
          <button
            type="button"
            onClick={clearAllConversations}
            className="text-xs font-medium text-[#FF5C7A] hover:underline"
          >
            Clear History
          </button>
        </div>

        {/* Tabs */}
        <div className="mb-5 grid grid-cols-3 gap-1 rounded-2xl border border-white/15 bg-[#070B3A]/70 p-1">
          {(
            [
              { id: 'memories', label: 'Memories' },
              { id: 'notes', label: 'Notes' },
              { id: 'reminders', label: 'Reminders' },
            ] as const
          ).map((tab) => {
            const active = selectedTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setSelectedTab(tab.id)}
                className={`rounded-xl py-2 text-xs font-semibold transition-colors ${
                  active ? 'bg-[#7B4DFF] text-white' : 'text-[#B7BEE8] hover:text-white'
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* Tab Content */}
        {selectedTab === 'memories' && (
          <div className="flex flex-col gap-3">
            {memories.length === 0 ? (
              <EmptyStateCard message="No saved memories yet, Boss. Tap + to add your preferences, routines, or language rules." />
            ) : (
              memories.map((fact) => (
                <div
                  key={fact.id}
                  className="eva-glass flex items-center justify-between gap-3 rounded-2xl p-4"
                >
                  <div className="min-w-0 flex-1">
                    <p className="text-xs font-medium text-[#5CE1E6]">
                      {fact.category} · {fact.key}
                    </p>
                    <p className="mt-1 text-sm text-white">{fact.value}</p>
                  </div>
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => setEditingFact(fact)}
                      aria-label="Edit memory"
                      className="flex h-9 w-9 items-center justify-center rounded-full text-[#B7BEE8] hover:bg-white/10 hover:text-white"
                    >
                      <Pencil size={16} />
                    </button>
                    <button
                      type="button"
                      onClick={() => deleteMemory(fact.id)}
                      aria-label="Delete memory"
                      className="flex h-9 w-9 items-center justify-center rounded-full text-[#FF5C7A] hover:bg-white/10"
                    >
                      <Trash2 size={16} />
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>
        )}

        {selectedTab === 'notes' && (
          <div className="flex flex-col gap-3">
            {notes.length === 0 ? (
              <EmptyStateCard message='No local notes yet, Boss. Say "Hey EVA, save a note" anytime.' />
            ) : (
              notes.map((note) => (
                <div
                  key={note.id}
                  className="eva-glass flex items-center justify-between gap-3 rounded-2xl p-4"
                >
                  <div className="min-w-0 flex-1">
                    <p className="text-sm font-semibold text-white">{note.title}</p>
                    <p className="mt-1 text-xs text-[#B7BEE8]">{note.content}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => deleteNote(note.id)}
                    aria-label="Delete note"
                    className="flex h-9 w-9 items-center justify-center rounded-full text-[#FF5C7A] hover:bg-white/10"
                  >
                    <Trash2 size={16} />
                  </button>
                </div>
              ))
            )}
          </div>
        )}

        {selectedTab === 'reminders' && (
          <div className="flex flex-col gap-3">
            {alarms.map((alarm) => (
              <div
                key={alarm.id}
                className="eva-glass flex items-center justify-between gap-3 rounded-2xl p-4"
              >
                <div>
                  <p className="font-mono-tabular text-sm font-semibold text-[#26E6FF]">
                    Alarm · {String(alarm.hour).padStart(2, '0')}:{String(alarm.minute).padStart(2, '0')}
                  </p>
                  <p className="text-xs text-[#B7BEE8]">{alarm.label}</p>
                </div>
                <button
                  type="button"
                  onClick={() => deleteAlarm(alarm.id)}
                  aria-label="Delete alarm"
                  className="flex h-9 w-9 items-center justify-center rounded-full text-[#FF5C7A] hover:bg-white/10"
                >
                  <Trash2 size={16} />
                </button>
              </div>
            ))}

            {reminders.length === 0 && alarms.length === 0 ? (
              <EmptyStateCard message='No reminders yet, Boss. Say "Hey EVA, create a reminder for tomorrow".' />
            ) : (
              reminders.map((rem) => (
                <div
                  key={rem.id}
                  className="eva-glass flex items-center justify-between gap-3 rounded-2xl p-4"
                >
                  <button
                    type="button"
                    onClick={() => toggleReminder(rem.id, !rem.isCompleted)}
                    className="flex min-w-0 flex-1 items-center gap-3 text-left"
                  >
                    <CheckCircle2
                      size={20}
                      className={rem.isCompleted ? 'text-[#3EF2A4]' : 'text-[#7D86B8]'}
                    />
                    <span
                      className={`text-sm ${
                        rem.isCompleted ? 'text-[#7D86B8] line-through' : 'text-white'
                      }`}
                    >
                      {rem.title}
                    </span>
                  </button>
                  <button
                    type="button"
                    onClick={() => deleteReminder(rem.id)}
                    aria-label="Delete reminder"
                    className="flex h-9 w-9 items-center justify-center rounded-full text-[#FF5C7A] hover:bg-white/10"
                  >
                    <Trash2 size={16} />
                  </button>
                </div>
              ))
            )}
          </div>
        )}
      </main>

      {selectedTab === 'memories' && (
        <button
          type="button"
          onClick={() => setShowAddModal(true)}
          aria-label="Add Memory"
          className="fixed bottom-6 right-6 flex h-14 w-14 items-center justify-center rounded-2xl bg-[#7B4DFF] text-white shadow-xl transition-transform hover:scale-105 active:scale-95"
        >
          <Plus size={24} />
        </button>
      )}

      {showAddModal && (
        <MemoryEditorModal
          initialFact={null}
          onClose={() => setShowAddModal(false)}
          onSave={(cat, k, v) => {
            saveMemory(cat, k, v);
            setShowAddModal(false);
          }}
        />
      )}

      {editingFact && (
        <MemoryEditorModal
          initialFact={editingFact}
          onClose={() => setEditingFact(null)}
          onSave={(cat, k, v) => {
            updateMemory({ ...editingFact, category: cat, key: k, value: v });
            setEditingFact(null);
          }}
        />
      )}
    </div>
  );
};

const EmptyStateCard: React.FC<{ message: string }> = ({ message }) => (
  <div className="eva-glass rounded-2xl p-5">
    <p className="text-sm text-[#B7BEE8]">{message}</p>
  </div>
);

const MemoryEditorModal: React.FC<{
  initialFact: MemoryFact | null;
  onClose: () => void;
  onSave: (category: string, key: string, value: string) => void;
}> = ({ initialFact, onClose, onSave }) => {
  const [category, setCategory] = useState(initialFact?.category ?? 'Preference');
  const [keyText, setKeyText] = useState(initialFact?.key ?? '');
  const [valueText, setValueText] = useState(initialFact?.value ?? '');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!keyText.trim() || !valueText.trim()) return;
    onSave(category.trim() || 'Preference', keyText.trim(), valueText.trim());
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4 backdrop-blur-sm">
      <form
        onSubmit={handleSubmit}
        className="w-full max-w-md rounded-3xl border border-white/20 bg-[#0C1252] p-5 shadow-2xl"
      >
        <h3 className="font-display text-base font-semibold text-white">
          {initialFact ? 'Edit Memory' : 'Add Memory'}
        </h3>
        <div className="mt-4 flex flex-col gap-3">
          <div>
            <label className="text-xs text-[#B7BEE8]">Category</label>
            <input
              type="text"
              value={category}
              onChange={(e) => setCategory(e.target.value)}
              className="mt-1 w-full rounded-xl border border-white/20 bg-[#05072E]/70 px-3 py-2 text-sm text-white focus:border-[#26E6FF] focus:outline-none"
            />
          </div>
          <div>
            <label className="text-xs text-[#B7BEE8]">Topic / Key</label>
            <input
              type="text"
              value={keyText}
              onChange={(e) => setKeyText(e.target.value)}
              placeholder="e.g. Coffee order"
              required
              className="mt-1 w-full rounded-xl border border-white/20 bg-[#05072E]/70 px-3 py-2 text-sm text-white focus:border-[#26E6FF] focus:outline-none"
            />
          </div>
          <div>
            <label className="text-xs text-[#B7BEE8]">Detail</label>
            <textarea
              rows={3}
              value={valueText}
              onChange={(e) => setValueText(e.target.value)}
              placeholder="e.g. Iced Americano without sugar"
              required
              className="mt-1 w-full rounded-xl border border-white/20 bg-[#05072E]/70 px-3 py-2 text-sm text-white focus:border-[#26E6FF] focus:outline-none"
            />
          </div>
        </div>

        <div className="mt-5 flex justify-end gap-2">
          <button
            type="button"
            onClick={onClose}
            className="rounded-xl px-4 py-2 text-sm font-medium text-[#7D86B8] hover:bg-white/10 hover:text-white"
          >
            Cancel
          </button>
          <button
            type="submit"
            className="rounded-xl bg-[#7B4DFF] px-4 py-2 text-sm font-semibold text-white hover:bg-[#6a3cf0]"
          >
            Save
          </button>
        </div>
      </form>
    </div>
  );
};
