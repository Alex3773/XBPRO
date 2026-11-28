import React, { useMemo, useState } from 'react';
import { ArrowLeft, Search } from 'lucide-react';
import { AvatarRenderer } from '../components/AvatarRenderer';
import { GlowingAdminNickname } from '../components/RoleVisuals';
import { resolveEffectiveRole } from '../data/models';
import { useHbk } from '../services/hbkStore';

interface UsersScreenProps {
  onBack: () => void;
  onOpenPublicProfile: (uid: string) => void;
}

export const UsersScreen: React.FC<UsersScreenProps> = ({
  onBack,
  onOpenPublicProfile,
}) => {
  const { allUsers, haptic } = useHbk();
  const [search, setSearch] = useState('');

  // NOTE: Intentionally omit total user count per spec
  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return allUsers
      .filter((u) => !u.isDeleted)
      .filter((u) => {
        if (!q) return true;
        const name = `${u.name} ${u.firstName} ${u.lastName} ${u.username} ${u.group}`.toLowerCase();
        return name.includes(q);
      })
      .sort((a, b) => Number(b.isOnline) - Number(a.isOnline));
  }, [allUsers, search]);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
        <button
          type="button"
          className="hbk-btn-secondary"
          aria-label="Назад"
          onClick={onBack}
          style={{ minHeight: 40, width: 40, padding: 0 }}
        >
          <ArrowLeft size={18} />
        </button>
        <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Пользователи</h1>
      </div>

      <div style={{ position: 'relative' }}>
        <Search
          size={17}
          color="var(--text-secondary)"
          style={{ position: 'absolute', left: 14, top: 14 }}
        />
        <input
          className="hbk-input"
          style={{ paddingLeft: 40 }}
          placeholder="Поиск по имени, нику или группе..."
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
      </div>

      <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
        {filtered.map((user) => {
          const displayName =
            user.name ||
            [user.firstName, user.lastName].filter(Boolean).join(' ') ||
            user.username ||
            'Студент';
          const role = resolveEffectiveRole(user);

          return (
            <button
              key={user.uid}
              type="button"
              className="hbk-card-compact"
              onClick={() => {
                haptic('selection');
                onOpenPublicProfile(user.uid);
              }}
              style={{
                textAlign: 'left',
                display: 'flex',
                alignItems: 'center',
                gap: 12,
              }}
            >
              <div style={{ position: 'relative' }}>
                <AvatarRenderer
                  src={user.avatarId}
                  name={displayName}
                  size={48}
                  shape={user.avatarShape}
                  frameId={user.avatarFrame}
                  effectEnabled={user.isAvatarEffectEnabled}
                />
                {user.isOnline && (
                  <span
                    style={{
                      position: 'absolute',
                      bottom: 2,
                      right: 2,
                      width: 10,
                      height: 10,
                      borderRadius: '50%',
                      background: '#22C55E',
                      border: '2px solid var(--bg-card)',
                      zIndex: 2,
                    }}
                  />
                )}
              </div>

              <div style={{ flex: 1, minWidth: 0 }}>
                <GlowingAdminNickname name={displayName} role={role} fontSize={15} />
                <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 2 }}>
                  @{user.username}
                  {user.group ? ` • ${user.group}` : ''}
                </div>
              </div>
            </button>
          );
        })}
      </div>
    </div>
  );
};
