import React, { useState } from 'react';
import {
  Bell,
  CalendarCheck,
  CreditCard,
  Gift,
  GraduationCap,
  HeartHandshake,
  HelpCircle,
  Music,
  Palette,
  Pencil,
  RefreshCw,
  Settings,
  Shield,
  Sparkles,
  Users,
} from 'lucide-react';
import { AboutGlowCard } from '../components/AboutGlowCard';
import { AvatarRenderer } from '../components/AvatarRenderer';
import { GlowingAdminNickname } from '../components/RoleVisuals';
import { BANNER_PRESETS } from '../data/customizationCatalog';
import { useHbk } from '../services/hbkStore';

export type ProfileSubScreen =
  | 'customization'
  | 'student_pass'
  | 'teachers'
  | 'substitutions'
  | 'users'
  | 'friends'
  | 'notifications'
  | 'support'
  | 'settings'
  | 'admin';

interface ProfileScreenProps {
  onNavigateSubScreen: (sub: ProfileSubScreen) => void;
}

export const ProfileScreen: React.FC<ProfileScreenProps> = ({
  onNavigateSubScreen,
}) => {
  const {
    userProfile,
    effectiveRole,
    permissions,
    unreadNotificationsCount,
    friendRequests,
    firebaseUser,
    updateMyProfile,
    claimDailyBonus,
    redeemGiftCertificate,
    haptic,
  } = useHbk();

  const [editingAbout, setEditingAbout] = useState(false);
  const [aboutText, setAboutText] = useState(userProfile?.description || '');
  const [statusText, setStatusText] = useState(userProfile?.statusText || '');
  const [giftCode, setGiftCode] = useState('');
  const [giftOpen, setGiftOpen] = useState(false);

  if (!userProfile) return null;

  const displayName =
    userProfile.name ||
    [userProfile.firstName, userProfile.lastName].filter(Boolean).join(' ') ||
    userProfile.username ||
    'Студент';

  const bannerPreset =
    BANNER_PRESETS.find((b) => b.id === userProfile.bannerPreset) ||
    BANNER_PRESETS[0];

  const friendsCount = friendRequests.filter(
    (fr) =>
      fr.status === 'accepted' &&
      (fr.fromUid === firebaseUser?.uid || fr.toUid === firebaseUser?.uid)
  ).length;

  const canClaimBonus =
    Date.now() - (userProfile.lastDailyBonusEpochMs || 0) >= 20 * 3600 * 1000;

  const tiles: Array<{
    id: ProfileSubScreen;
    title: string;
    subtitle: string;
    Icon: React.FC<{ size?: number }>;
    badge?: number;
    highlight?: boolean;
  }> = [
    {
      id: 'customization',
      title: 'Студия профиля',
      subtitle: 'Рамки, эффекты и фон',
      Icon: Palette,
    },
    {
      id: 'student_pass',
      title: 'Пропуск',
      subtitle: 'Электронная карта',
      Icon: CreditCard,
    },
    {
      id: 'teachers',
      title: 'Преподаватели',
      subtitle: 'Рейтинги и отзывы',
      Icon: GraduationCap,
    },
    {
      id: 'substitutions',
      title: 'Замены',
      subtitle: 'Изменения в парах',
      Icon: RefreshCw,
    },
    {
      id: 'users',
      title: 'Пользователи',
      subtitle: 'Профили студентов',
      Icon: Users,
    },
    {
      id: 'friends',
      title: 'Друзья',
      subtitle: `Друзей: ${friendsCount}`,
      Icon: HeartHandshake,
    },
    {
      id: 'notifications',
      title: 'Уведомления',
      subtitle: unreadNotificationsCount
        ? `Новых: ${unreadNotificationsCount}`
        : 'Все прочитаны',
      Icon: Bell,
      badge: unreadNotificationsCount,
    },
    {
      id: 'support',
      title: 'Поддержка',
      subtitle: 'Обращения и помощь',
      Icon: HelpCircle,
    },
    {
      id: 'settings',
      title: 'Настройки',
      subtitle: 'Темы, аккаунт и инфо',
      Icon: Settings,
    },
  ];

  if (permissions.canOpenAdminPanel) {
    tiles.push({
      id: 'admin',
      title: 'Центр управления',
      subtitle: 'Панель персонала',
      Icon: Shield,
      highlight: true,
    });
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      {/* Hero Banner & Avatar Header (NO pencil icon on banner & NO role/group subtitle under nickname) */}
      <div className="hbk-card" style={{ padding: 0, overflow: 'hidden' }}>
        <div
          style={{
            height: 136,
            width: '100%',
            background: userProfile.bannerUri
              ? `url(${userProfile.bannerUri}) center/cover no-repeat`
              : bannerPreset.gradient,
            position: 'relative',
          }}
        />

        <div style={{ padding: '0 16px 16px', marginTop: -38 }}>
          <div
            style={{
              display: 'flex',
              alignItems: 'flex-end',
              justifyContent: 'space-between',
              gap: 12,
            }}
          >
            <AvatarRenderer
              src={userProfile.avatarId}
              name={displayName}
              size={78}
              shape={userProfile.avatarShape}
              frameId={userProfile.avatarFrame}
              effectEnabled={userProfile.isAvatarEffectEnabled}
            />

            <div style={{ display: 'flex', gap: 8, paddingBottom: 4 }}>
              <span className="hbk-pill">
                <Sparkles size={13} color="var(--accent)" />
                <span>{userProfile.pointsBalance} баллов</span>
              </span>
            </div>
          </div>

          <div style={{ marginTop: 10 }}>
            <GlowingAdminNickname
              name={displayName}
              role={effectiveRole}
              fontSize={20}
            />
            {userProfile.statusText && (
              <div
                style={{
                  fontSize: 13,
                  color: 'var(--text-secondary)',
                  marginTop: 4,
                }}
              >
                {userProfile.statusText}
              </div>
            )}
          </div>

          {/* Profile Music Badge */}
          {userProfile.profileMusicTitle && (
            <div
              style={{
                marginTop: 10,
                padding: '8px 12px',
                borderRadius: 12,
                background: 'var(--bg-surface-variant)',
                display: 'flex',
                alignItems: 'center',
                gap: 8,
                fontSize: 12.5,
              }}
            >
              <Music size={15} color="var(--accent)" />
              <span style={{ fontWeight: 700 }}>{userProfile.profileMusicTitle}</span>
              {userProfile.profileMusicArtist && (
                <span style={{ color: 'var(--text-secondary)' }}>
                  — {userProfile.profileMusicArtist}
                </span>
              )}
            </div>
          )}

          {/* Social Links */}
          {(userProfile.telegram ||
            userProfile.vk ||
            userProfile.tiktok ||
            userProfile.steam) && (
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, marginTop: 10 }}>
              {userProfile.telegram && (
                <span className="hbk-pill" style={{ fontSize: 11.5 }}>
                  TG: {userProfile.telegram}
                </span>
              )}
              {userProfile.vk && (
                <span className="hbk-pill" style={{ fontSize: 11.5 }}>
                  VK: {userProfile.vk}
                </span>
              )}
              {userProfile.tiktok && (
                <span className="hbk-pill" style={{ fontSize: 11.5 }}>
                  TikTok: {userProfile.tiktok}
                </span>
              )}
              {userProfile.steam && (
                <span className="hbk-pill" style={{ fontSize: 11.5 }}>
                  Steam: {userProfile.steam}
                </span>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Daily Bonus & Gift Certificate Row */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
          gap: 10,
        }}
      >
        <button
          type="button"
          className="hbk-card-compact"
          disabled={!canClaimBonus}
          onClick={() => void claimDailyBonus()}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 10,
            textAlign: 'left',
            opacity: canClaimBonus ? 1 : 0.65,
          }}
        >
          <CalendarCheck size={18} color="var(--accent)" />
          <div>
            <div style={{ fontSize: 13, fontWeight: 700 }}>
              {canClaimBonus ? 'Бонус +25' : 'Получено'}
            </div>
            <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
              Ежедневный вход
            </div>
          </div>
        </button>

        <button
          type="button"
          className="hbk-card-compact"
          onClick={() => setGiftOpen(true)}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 10,
            textAlign: 'left',
          }}
        >
          <Gift size={18} color="#FACC15" />
          <div>
            <div style={{ fontSize: 13, fontWeight: 700 }}>Сертификат</div>
            <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
              Активировать код
            </div>
          </div>
        </button>
      </div>

      {/* About Card with Inline Edit Inside Card */}
      <AboutGlowCard effectId={userProfile.aboutGlowEffect}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: 8,
          }}
        >
          <span style={{ fontSize: 14, fontWeight: 800 }}>О себе</span>
          <button
            type="button"
            className="hbk-btn-secondary"
            onClick={() => {
              if (!editingAbout) {
                setAboutText(userProfile.description || '');
                setStatusText(userProfile.statusText || '');
              }
              setEditingAbout((v) => !v);
            }}
            style={{ minHeight: 32, padding: '4px 10px', fontSize: 12 }}
          >
            <Pencil size={13} />
            <span>{editingAbout ? 'Отмена' : 'Изменить'}</span>
          </button>
        </div>

        {editingAbout ? (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
            <input
              className="hbk-input"
              placeholder="Статус (коротко)"
              value={statusText}
              onChange={(e) => setStatusText(e.target.value)}
            />
            <textarea
              className="hbk-input"
              rows={3}
              placeholder="Расскажите о себе..."
              value={aboutText}
              onChange={(e) => setAboutText(e.target.value)}
              style={{ minHeight: 80, resize: 'vertical' }}
            />
            <button
              type="button"
              className="hbk-btn-primary"
              onClick={async () => {
                const ok = await updateMyProfile({
                  description: aboutText.trim(),
                  statusText: statusText.trim(),
                });
                if (ok) setEditingAbout(false);
              }}
            >
              Сохранить
            </button>
          </div>
        ) : (
          <p
            style={{
              margin: 0,
              fontSize: 13.5,
              lineHeight: 1.5,
              color: userProfile.description
                ? 'var(--text-primary)'
                : 'var(--text-secondary)',
            }}
          >
            {userProfile.description ||
              'Описание пока не добавлено. Нажмите «Изменить», чтобы заполнить блок о себе.'}
          </p>
        )}
      </AboutGlowCard>

      {/* Management Action Grid */}
      <div>
        <div
          style={{
            fontSize: 13,
            fontWeight: 700,
            color: 'var(--text-secondary)',
            marginBottom: 8,
          }}
        >
          Управление
        </div>
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
            gap: 10,
          }}
        >
          {tiles.map((tile) => (
            <button
              key={tile.id}
              type="button"
              className="hbk-card-compact"
              onClick={() => {
                haptic('selection');
                onNavigateSubScreen(tile.id);
              }}
              style={{
                textAlign: 'left',
                display: 'flex',
                alignItems: 'center',
                gap: 10,
                minHeight: 68,
                borderColor: tile.highlight ? 'var(--accent)' : 'var(--border-color)',
                position: 'relative',
              }}
            >
              <div
                style={{
                  width: 38,
                  height: 38,
                  borderRadius: 12,
                  background: tile.highlight
                    ? 'var(--accent)'
                    : 'var(--accent-soft)',
                  color: tile.highlight
                    ? 'var(--accent-contrast)'
                    : 'var(--accent)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  flexShrink: 0,
                }}
              >
                <tile.Icon size={18} />
              </div>
              <div style={{ minWidth: 0 }}>
                <div style={{ fontSize: 13.5, fontWeight: 700 }}>
                  {tile.title}
                </div>
                <div
                  style={{
                    fontSize: 11,
                    color: 'var(--text-secondary)',
                    overflow: 'hidden',
                    textOverflow: 'ellipsis',
                    whiteSpace: 'nowrap',
                  }}
                >
                  {tile.subtitle}
                </div>
              </div>
              {Boolean(tile.badge && tile.badge > 0) && (
                <span
                  style={{
                    position: 'absolute',
                    top: 8,
                    right: 8,
                    padding: '2px 6px',
                    borderRadius: 999,
                    background: '#EF4444',
                    color: '#FFFFFF',
                    fontSize: 10,
                    fontWeight: 800,
                  }}
                >
                  {tile.badge}
                </span>
              )}
            </button>
          ))}
        </div>
      </div>

      {giftOpen && (
        <div className="hbk-modal-backdrop" onClick={() => setGiftOpen(false)}>
          <div className="hbk-modal-sheet" onClick={(e) => e.stopPropagation()} style={{ maxWidth: 400 }}>
            <h3 style={{ margin: '0 0 10px', fontSize: 18, fontWeight: 800 }}>
              Подарочный сертификат
            </h3>
            <input
              className="hbk-input"
              placeholder="Введите код сертификата"
              value={giftCode}
              onChange={(e) => setGiftCode(e.target.value)}
            />
            <div style={{ display: 'flex', gap: 8, marginTop: 12 }}>
              <button
                type="button"
                className="hbk-btn-primary"
                style={{ flex: 1 }}
                onClick={async () => {
                  const ok = await redeemGiftCertificate(giftCode);
                  if (ok) {
                    setGiftCode('');
                    setGiftOpen(false);
                  }
                }}
              >
                Активировать
              </button>
              <button
                type="button"
                className="hbk-btn-secondary"
                onClick={() => setGiftOpen(false)}
              >
                Закрыть
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
