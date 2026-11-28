import React from 'react';
import { ArrowLeft, Flag, UserCheck, UserMinus, UserPlus } from 'lucide-react';
import { AboutGlowCard } from '../components/AboutGlowCard';
import { AvatarRenderer } from '../components/AvatarRenderer';
import { GlowingAdminNickname, RoleLevelTagBadge } from '../components/RoleVisuals';
import { BANNER_PRESETS } from '../data/customizationCatalog';
import { resolveEffectiveRole } from '../data/models';
import { useHbk } from '../services/hbkStore';

interface PublicProfileScreenProps {
  targetUid: string;
  onBack: () => void;
}

export const PublicProfileScreen: React.FC<PublicProfileScreenProps> = ({
  targetUid,
  onBack,
}) => {
  const {
    allUsers,
    firebaseUser,
    friendRequests,
    sendFriendRequest,
    removeFriendship,
    submitUserReport,
  } = useHbk();

  const user = allUsers.find((u) => u.uid === targetUid);
  const myUid = firebaseUser?.uid || '';

  if (!user) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
        <button
          type="button"
          className="hbk-btn-secondary"
          onClick={onBack}
          style={{ width: 'fit-content' }}
        >
          <ArrowLeft size={16} />
          <span>Назад</span>
        </button>
        <div className="hbk-card" style={{ textAlign: 'center', padding: 32 }}>
          Профиль пользователя не найден.
        </div>
      </div>
    );
  }

  const displayName =
    user.name ||
    [user.firstName, user.lastName].filter(Boolean).join(' ') ||
    user.username ||
    'Студент';
  const role = resolveEffectiveRole(user);
  const bannerPreset =
    BANNER_PRESETS.find((b) => b.id === user.bannerPreset) || BANNER_PRESETS[0];

  const existingFriendship = friendRequests.find(
    (fr) =>
      (fr.fromUid === myUid && fr.toUid === user.uid) ||
      (fr.fromUid === user.uid && fr.toUid === myUid)
  );

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
        <button
          type="button"
          className="hbk-btn-secondary"
          onClick={onBack}
          style={{ minHeight: 40, padding: '6px 14px' }}
        >
          <ArrowLeft size={16} />
          <span>Назад</span>
        </button>

        {user.uid !== myUid && (
          <button
            type="button"
            className="hbk-btn-secondary"
            aria-label="Пожаловаться на профиль"
            onClick={() =>
              void submitUserReport({
                targetType: 'user',
                targetId: user.uid,
                targetLabel: displayName,
                reason: 'Жалоба на профиль пользователя',
              })
            }
            style={{ minHeight: 40, width: 40, padding: 0 }}
          >
            <Flag size={16} />
          </button>
        )}
      </div>

      <div className="hbk-card" style={{ padding: 0, overflow: 'hidden' }}>
        <div
          style={{
            height: 126,
            background: user.bannerUri
              ? `url(${user.bannerUri}) center/cover no-repeat`
              : bannerPreset.gradient,
          }}
        />
        <div style={{ padding: '0 16px 16px', marginTop: -36 }}>
          <div style={{ display: 'flex', alignItems: 'flex-end', justifyContent: 'space-between', gap: 10 }}>
            <AvatarRenderer
              src={user.avatarId}
              name={displayName}
              size={76}
              shape={user.avatarShape}
              frameId={user.avatarFrame}
              effectEnabled={user.isAvatarEffectEnabled}
            />
            {user.group && <span className="hbk-pill">{user.group}</span>}
          </div>

          <div style={{ marginTop: 10 }}>
            <GlowingAdminNickname name={displayName} role={role} fontSize={20} />
            {role !== 'user' && (
              <div style={{ marginTop: 6 }}>
                <RoleLevelTagBadge role={role} />
              </div>
            )}
            {user.statusText && (
              <div style={{ fontSize: 13, color: 'var(--text-secondary)', marginTop: 6 }}>
                {user.statusText}
              </div>
            )}
          </div>

          {user.uid !== myUid && (
            <div style={{ marginTop: 12 }}>
              {existingFriendship?.status === 'accepted' ? (
                <button
                  type="button"
                  className="hbk-btn-secondary"
                  onClick={() => void removeFriendship(user.uid)}
                >
                  <UserMinus size={16} />
                  <span>Убрать из друзей</span>
                </button>
              ) : existingFriendship?.status === 'pending' ? (
                <span className="hbk-pill">
                  <UserCheck size={14} />
                  <span>Заявка отправлена</span>
                </span>
              ) : (
                <button
                  type="button"
                  className="hbk-btn-primary"
                  onClick={() => void sendFriendRequest(user.uid)}
                >
                  <UserPlus size={16} />
                  <span>Добавить в друзья</span>
                </button>
              )}
            </div>
          )}
        </div>
      </div>

      <AboutGlowCard effectId={user.aboutGlowEffect}>
        <div style={{ fontSize: 14, fontWeight: 800, marginBottom: 6 }}>О себе</div>
        <p style={{ margin: 0, fontSize: 13.5, lineHeight: 1.5, color: 'var(--text-secondary)' }}>
          {user.description || 'Пользователь не добавил описание.'}
        </p>
      </AboutGlowCard>
    </div>
  );
};
