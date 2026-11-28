import React, { useMemo, useState } from 'react';
import { ArrowLeft, Check, UserMinus, X } from 'lucide-react';
import { AvatarRenderer } from '../components/AvatarRenderer';
import { GlowingAdminNickname } from '../components/RoleVisuals';
import { resolveEffectiveRole } from '../data/models';
import { useHbk } from '../services/hbkStore';

interface FriendsScreenProps {
  onBack: () => void;
  onOpenPublicProfile: (uid: string) => void;
}

export const FriendsScreen: React.FC<FriendsScreenProps> = ({
  onBack,
  onOpenPublicProfile,
}) => {
  const {
    firebaseUser,
    allUsers,
    friendRequests,
    respondFriendRequest,
    removeFriendship,
  } = useHbk();

  const [tab, setTab] = useState<'friends' | 'incoming' | 'outgoing'>('friends');
  const myUid = firebaseUser?.uid || '';

  const usersById = useMemo(() => {
    const m = new Map<string, (typeof allUsers)[number]>();
    for (const u of allUsers) m.set(u.uid, u);
    return m;
  }, [allUsers]);

  const friendsList = useMemo(
    () =>
      friendRequests
        .filter((fr) => fr.status === 'accepted')
        .map((fr) => {
          const otherUid = fr.fromUid === myUid ? fr.toUid : fr.fromUid;
          return { req: fr, user: usersById.get(otherUid) };
        })
        .filter((x) => Boolean(x.user)),
    [friendRequests, myUid, usersById]
  );

  const incomingList = useMemo(
    () =>
      friendRequests
        .filter((fr) => fr.status === 'pending' && fr.toUid === myUid)
        .map((fr) => ({ req: fr, user: usersById.get(fr.fromUid) }))
        .filter((x) => Boolean(x.user)),
    [friendRequests, myUid, usersById]
  );

  const outgoingList = useMemo(
    () =>
      friendRequests
        .filter((fr) => fr.status === 'pending' && fr.fromUid === myUid)
        .map((fr) => ({ req: fr, user: usersById.get(fr.toUid) }))
        .filter((x) => Boolean(x.user)),
    [friendRequests, myUid, usersById]
  );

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
        <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Друзья</h1>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 6 }}>
        {[
          { id: 'friends' as const, label: `Друзья (${friendsList.length})` },
          { id: 'incoming' as const, label: `Входящие (${incomingList.length})` },
          { id: 'outgoing' as const, label: `Исходящие (${outgoingList.length})` },
        ].map((t) => {
          const active = tab === t.id;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => setTab(t.id)}
              style={{
                minHeight: 38,
                borderRadius: 12,
                border: `1px solid ${active ? 'var(--accent)' : 'var(--border-color)'}`,
                background: active ? 'var(--accent)' : 'var(--bg-card)',
                color: active ? 'var(--accent-contrast)' : 'var(--text-primary)',
                fontSize: 12,
                fontWeight: 700,
              }}
            >
              {t.label}
            </button>
          );
        })}
      </div>

      {tab === 'friends' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {friendsList.length === 0 ? (
            <div className="hbk-card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-secondary)' }}>
              Пока нет друзей. Добавляйте студентов из раздела «Пользователи».
            </div>
          ) : (
            friendsList.map(({ user }) => {
              if (!user) return null;
              const name = user.name || user.username;
              return (
                <div
                  key={user.uid}
                  className="hbk-card-compact"
                  style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}
                >
                  <div
                    style={{ display: 'flex', alignItems: 'center', gap: 10, cursor: 'pointer', flex: 1 }}
                    onClick={() => onOpenPublicProfile(user.uid)}
                  >
                    <AvatarRenderer
                      src={user.avatarId}
                      name={name}
                      size={44}
                      shape={user.avatarShape}
                      frameId={user.avatarFrame}
                    />
                    <div>
                      <GlowingAdminNickname
                        name={name}
                        role={resolveEffectiveRole(user)}
                        fontSize={14.5}
                      />
                      <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                        {user.group || 'Без группы'}
                      </div>
                    </div>
                  </div>
                  <button
                    type="button"
                    className="hbk-btn-secondary"
                    aria-label="Удалить из друзей"
                    onClick={() => void removeFriendship(user.uid)}
                    style={{ minHeight: 36, width: 36, padding: 0, color: '#EF4444' }}
                  >
                    <UserMinus size={15} />
                  </button>
                </div>
              );
            })
          )}
        </div>
      )}

      {tab === 'incoming' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {incomingList.length === 0 ? (
            <div className="hbk-card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-secondary)' }}>
              Нет входящих заявок.
            </div>
          ) : (
            incomingList.map(({ req, user }) => {
              if (!user) return null;
              return (
                <div
                  key={req.id}
                  className="hbk-card-compact"
                  style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}
                >
                  <div
                    style={{ display: 'flex', alignItems: 'center', gap: 10, cursor: 'pointer' }}
                    onClick={() => onOpenPublicProfile(user.uid)}
                  >
                    <AvatarRenderer src={user.avatarId} name={user.name} size={42} />
                    <div>
                      <div style={{ fontSize: 14, fontWeight: 700 }}>{user.name || user.username}</div>
                      <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>{user.group}</div>
                    </div>
                  </div>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <button
                      type="button"
                      className="hbk-btn-primary"
                      aria-label="Принять"
                      onClick={() => void respondFriendRequest(req.id, 'accepted')}
                      style={{ minHeight: 36, width: 36, padding: 0 }}
                    >
                      <Check size={16} />
                    </button>
                    <button
                      type="button"
                      className="hbk-btn-secondary"
                      aria-label="Отклонить"
                      onClick={() => void respondFriendRequest(req.id, 'declined')}
                      style={{ minHeight: 36, width: 36, padding: 0 }}
                    >
                      <X size={16} />
                    </button>
                  </div>
                </div>
              );
            })
          )}
        </div>
      )}

      {tab === 'outgoing' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {outgoingList.length === 0 ? (
            <div className="hbk-card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-secondary)' }}>
              Нет исходящих заявок.
            </div>
          ) : (
            outgoingList.map(({ req, user }) => {
              if (!user) return null;
              return (
                <div
                  key={req.id}
                  className="hbk-card-compact"
                  style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                    <AvatarRenderer src={user.avatarId} name={user.name} size={42} />
                    <div>
                      <div style={{ fontSize: 14, fontWeight: 700 }}>{user.name || user.username}</div>
                      <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>Ожидает ответа</div>
                    </div>
                  </div>
                  <button
                    type="button"
                    className="hbk-btn-secondary"
                    onClick={() => void respondFriendRequest(req.id, 'declined')}
                    style={{ minHeight: 34, padding: '4px 10px', fontSize: 12 }}
                  >
                    Отменить
                  </button>
                </div>
              );
            })
          )}
        </div>
      )}
    </div>
  );
};
