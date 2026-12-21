import { FormEvent, useState } from 'react';
import { CollectorProfile } from '../api';

interface ProfileSwitcherModalProps {
  open: boolean;
  profiles: CollectorProfile[];
  activeProfileName: string;
  onClose: () => void;
  onSelectProfile: (displayName: string) => void;
  onCreateProfile: (displayName: string) => Promise<void>;
}

function initialsFor(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return 'MC';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

export function ProfileSwitcherModal({
  open,
  profiles,
  activeProfileName,
  onClose,
  onSelectProfile,
  onCreateProfile,
}: ProfileSwitcherModalProps) {
  const [newName, setNewName] = useState('');
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (!open) return null;

  async function handleCreate(e: FormEvent) {
    e.preventDefault();
    const trimmed = newName.trim();
    if (!trimmed) {
      setError('Enter a profile name.');
      return;
    }
    setCreating(true);
    setError(null);
    try {
      await onCreateProfile(trimmed);
      setNewName('');
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not create profile.');
    } finally {
      setCreating(false);
    }
  }

  return (
    <div
      className="profile-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label="Switch Collector Profile"
      onClick={onClose}
    >
      <section className="profile-modal" onClick={(e) => e.stopPropagation()}>
        <header className="profile-modal-header">
          <div>
            <h2 className="profile-modal-title">Collector Profiles</h2>
            <p className="profile-modal-sub">Choose an existing collector or create a new profile.</p>
          </div>
          <button
            type="button"
            className="notif-close-btn profile-close-btn"
            onClick={onClose}
            aria-label="Close profile switcher"
          >
            ×
          </button>
        </header>

        <ul className="profile-list" aria-label="Saved profiles">
          {profiles.map((profile) => {
            const isActive = profile.displayName.toLowerCase() === activeProfileName.toLowerCase();
            return (
              <li key={profile.id}>
                <button
                  type="button"
                  className={`profile-option ${isActive ? 'profile-option--active' : ''}`}
                  onClick={() => {
                    onSelectProfile(profile.displayName);
                    onClose();
                  }}
                >
                  <span className="collector-avatar" aria-hidden="true">
                    {initialsFor(profile.displayName)}
                  </span>
                  <span className="profile-option-name">{profile.displayName}</span>
                  {isActive && <span className="profile-active-tag">Active</span>}
                </button>
              </li>
            );
          })}
        </ul>

        <form className="profile-create-form" onSubmit={handleCreate}>
          <label className="profile-create-label" htmlFor="new-profile-input">
            New Collector Profile
          </label>
          <div className="profile-create-row">
            <input
              id="new-profile-input"
              type="text"
              className="profile-create-input"
              placeholder="e.g. Noa Levi"
              maxLength={60}
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
            />
            <button type="submit" className="btn-sage profile-create-btn" disabled={creating}>
              {creating ? 'Saving…' : 'Create'}
            </button>
          </div>
          {error && (
            <div className="feedback feedback--error" role="alert">
              {error}
            </div>
          )}
        </form>
      </section>
    </div>
  );
}
