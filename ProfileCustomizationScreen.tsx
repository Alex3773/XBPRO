import React, { useState } from 'react';
import { ArrowLeft, Check, Image as ImageIcon, Sparkles } from 'lucide-react';
import { AboutGlowCard } from '../components/AboutGlowCard';
import { AvatarRenderer } from '../components/AvatarRenderer';
import {
  AVATAR_SHAPES,
  BANNER_PRESETS,
  getVisibleAboutGlows,
  getVisibleAvatarFrames,
  PROFILE_EFFECTS,
  normalizeFrameId,
} from '../data/customizationCatalog';
import { useHbk } from '../services/hbkStore';

interface ProfileCustomizationScreenProps {
  onBack: () => void;
}

type StudioTab = 'shape' | 'frames' | 'glow' | 'banner';

export const ProfileCustomizationScreen: React.FC<
  ProfileCustomizationScreenProps
> = ({ onBack }) => {
  const {
    userProfile,
    newYearState,
    updateMyProfile,
    uploadMediaFile,
    haptic,
    showToast,
  } = useHbk();

  const [tab, setTab] = useState<StudioTab>('frames');
  const [uploadingBanner, setUploadingBanner] = useState(false);
  const [uploadingAvatar, setUploadingAvatar] = useState(false);

  if (!userProfile) return null;

  const visibleFrames = getVisibleAvatarFrames(newYearState.isSeasonActive);
  const visibleGlows = getVisibleAboutGlows(newYearState.isSeasonActive);
  const currentFrame = normalizeFrameId(userProfile.avatarFrame);
  const bannerPreset =
    BANNER_PRESETS.find((b) => b.id === userProfile.bannerPreset) ||
    BANNER_PRESETS[0];

  const displayName =
    userProfile.name || userProfile.username || 'Студент';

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
        <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>
          Студия профиля
        </h1>
      </div>

      {/* Live Preview Card */}
      <div className="hbk-card" style={{ padding: 0, overflow: 'hidden' }}>
        <div
          style={{
            height: 112,
            background: userProfile.bannerUri
              ? `url(${userProfile.bannerUri}) center/cover no-repeat`
              : bannerPreset.gradient,
          }}
        />
        <div style={{ padding: '0 16px 16px', marginTop: -34 }}>
          <AvatarRenderer
            src={userProfile.avatarId}
            name={displayName}
            size={72}
            shape={userProfile.avatarShape}
            frameId={currentFrame}
            effectEnabled={userProfile.isAvatarEffectEnabled}
          />
          <div style={{ fontSize: 17, fontWeight: 800, marginTop: 8 }}>
            {displayName}
          </div>
          <div style={{ marginTop: 10 }}>
            <AboutGlowCard effectId={userProfile.aboutGlowEffect}>
              <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                Предпросмотр карточки «О себе»
              </div>
            </AboutGlowCard>
          </div>
        </div>
      </div>

      {/* Studio Tabs */}
      <div style={{ display: 'flex', gap: 6, overflowX: 'auto', paddingBottom: 2 }}>
        {[
          { id: 'frames' as const, label: `Рамки (${visibleFrames.length})` },
          { id: 'shape' as const, label: 'Форма' },
          { id: 'glow' as const, label: `Свечение (${visibleGlows.length})` },
          { id: 'banner' as const, label: 'Баннер и фон' },
        ].map((t) => {
          const active = tab === t.id;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => {
                haptic('selection');
                setTab(t.id);
              }}
              style={{
                minHeight: 38,
                padding: '6px 13px',
                borderRadius: 999,
                border: `1px solid ${active ? 'var(--accent)' : 'var(--border-color)'}`,
                background: active ? 'var(--accent)' : 'var(--bg-card)',
                color: active ? 'var(--accent-contrast)' : 'var(--text-primary)',
                fontSize: 12.5,
                fontWeight: 700,
                whiteSpace: 'nowrap',
              }}
            >
              {t.label}
            </button>
          );
        })}
      </div>

      {/* Tab Contents */}
      {tab === 'shape' && (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
            gap: 10,
          }}
        >
          {AVATAR_SHAPES.map((shape) => {
            const active = userProfile.avatarShape === shape.id;
            return (
              <button
                key={shape.id}
                type="button"
                className="hbk-card-compact"
                onClick={() => {
                  haptic('selection');
                  void updateMyProfile({ avatarShape: shape.id });
                }}
                style={{
                  borderColor: active ? 'var(--accent)' : 'var(--border-color)',
                  display: 'flex',
                  flexDirection: 'column',
                  alignItems: 'center',
                  gap: 10,
                  padding: 16,
                }}
              >
                <AvatarRenderer
                  src={userProfile.avatarId}
                  name={displayName}
                  size={52}
                  shape={shape.id}
                  frameId={currentFrame}
                />
                <span style={{ fontSize: 13, fontWeight: 700 }}>{shape.title}</span>
              </button>
            );
          })}
        </div>
      )}

      {tab === 'frames' && (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fill, minmax(112px, 1fr))',
            gap: 10,
          }}
        >
          {visibleFrames.map((frame) => {
            const active = currentFrame === frame.id;
            return (
              <button
                key={frame.id}
                type="button"
                className="hbk-card-compact"
                onClick={() => {
                  haptic('selection');
                  void updateMyProfile({
                    avatarFrame: frame.id,
                    equippedFrameId: frame.id,
                  });
                }}
                style={{
                  borderColor: active ? 'var(--accent)' : 'var(--border-color)',
                  display: 'flex',
                  flexDirection: 'column',
                  alignItems: 'center',
                  gap: 8,
                  padding: 12,
                  position: 'relative',
                }}
              >
                {active && (
                  <Check
                    size={14}
                    color="var(--accent)"
                    style={{ position: 'absolute', top: 8, right: 8 }}
                  />
                )}
                <AvatarRenderer
                  src={userProfile.avatarId}
                  name={displayName}
                  size={44}
                  shape={userProfile.avatarShape}
                  frameId={frame.id}
                />
                <span
                  style={{
                    fontSize: 11.5,
                    fontWeight: 700,
                    textAlign: 'center',
                    lineHeight: 1.2,
                  }}
                >
                  {frame.title}
                </span>
              </button>
            );
          })}
        </div>
      )}

      {tab === 'glow' && (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fill, minmax(150px, 1fr))',
            gap: 10,
          }}
        >
          {visibleGlows.map((glow) => {
            const active = userProfile.aboutGlowEffect === glow.id;
            return (
              <button
                key={glow.id}
                type="button"
                className="hbk-card-compact"
                onClick={() => {
                  haptic('selection');
                  void updateMyProfile({ aboutGlowEffect: glow.id });
                }}
                style={{
                  borderColor: active ? 'var(--accent)' : 'var(--border-color)',
                  textAlign: 'left',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  gap: 8,
                }}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <span
                    style={{
                      width: 18,
                      height: 18,
                      borderRadius: '50%',
                      background:
                        glow.colors.length > 0
                          ? `linear-gradient(135deg, ${glow.colors.join(', ')})`
                          : 'var(--bg-surface-variant)',
                      border: '1px solid var(--border-color)',
                      flexShrink: 0,
                    }}
                  />
                  <span style={{ fontSize: 12.5, fontWeight: 700 }}>
                    {glow.title}
                  </span>
                </div>
                {active && <Check size={15} color="var(--accent)" />}
              </button>
            );
          })}
        </div>
      )}

      {tab === 'banner' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <div style={{ fontSize: 14, fontWeight: 700 }}>Свои изображения</div>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <label className="hbk-btn-secondary" style={{ cursor: 'pointer' }}>
                <ImageIcon size={16} />
                <span>{uploadingAvatar ? 'Загрузка...' : 'Загрузить аватар'}</span>
                <input
                  type="file"
                  accept="image/*"
                  hidden
                  disabled={uploadingAvatar}
                  onChange={async (e) => {
                    const file = e.target.files?.[0];
                    if (!file) return;
                    setUploadingAvatar(true);
                    try {
                      const url = await uploadMediaFile(file, 'avatars');
                      await updateMyProfile({ avatarId: url });
                      showToast('Аватар обновлён!', 'success');
                    } finally {
                      setUploadingAvatar(false);
                      e.target.value = '';
                    }
                  }}
                />
              </label>

              <label className="hbk-btn-secondary" style={{ cursor: 'pointer' }}>
                <ImageIcon size={16} />
                <span>{uploadingBanner ? 'Загрузка...' : 'Загрузить баннер'}</span>
                <input
                  type="file"
                  accept="image/*"
                  hidden
                  disabled={uploadingBanner}
                  onChange={async (e) => {
                    const file = e.target.files?.[0];
                    if (!file) return;
                    setUploadingBanner(true);
                    try {
                      const url = await uploadMediaFile(file, 'banners');
                      await updateMyProfile({ bannerUri: url });
                      showToast('Баннер обновлён!', 'success');
                    } finally {
                      setUploadingBanner(false);
                      e.target.value = '';
                    }
                  }}
                />
              </label>

              {userProfile.bannerUri && (
                <button
                  type="button"
                  className="hbk-btn-secondary"
                  onClick={() => void updateMyProfile({ bannerUri: '' })}
                >
                  Сбросить баннер
                </button>
              )}
            </div>
          </div>

          <div className="hbk-card">
            <div style={{ fontSize: 14, fontWeight: 700, marginBottom: 10 }}>
              Пресеты баннера
            </div>
            <div
              style={{
                display: 'grid',
                gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
                gap: 8,
              }}
            >
              {BANNER_PRESETS.filter(
                (b) => !b.seasonalNewYear || newYearState.isSeasonActive
              ).map((preset) => {
                const active =
                  !userProfile.bannerUri && userProfile.bannerPreset === preset.id;
                return (
                  <button
                    key={preset.id}
                    type="button"
                    onClick={() => {
                      haptic('selection');
                      void updateMyProfile({
                        bannerPreset: preset.id,
                        bannerUri: '',
                      });
                    }}
                    style={{
                      height: 64,
                      borderRadius: 14,
                      border: `1.5px solid ${active ? 'var(--accent)' : 'var(--border-color)'}`,
                      background: preset.gradient,
                      color: '#FFFFFF',
                      fontSize: 12.5,
                      fontWeight: 700,
                      display: 'flex',
                      alignItems: 'flex-end',
                      padding: 10,
                    }}
                  >
                    {preset.title}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 14, fontWeight: 700 }}>
              <Sparkles size={16} color="var(--accent)" />
              <span>Эффекты профиля и производительность</span>
            </div>

            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
              {PROFILE_EFFECTS.map((ef) => {
                const active = userProfile.profileEffect === ef.id;
                return (
                  <button
                    key={ef.id}
                    type="button"
                    className={active ? 'hbk-btn-primary' : 'hbk-btn-secondary'}
                    style={{ minHeight: 36, padding: '6px 12px', fontSize: 12 }}
                    onClick={() => void updateMyProfile({ profileEffect: ef.id })}
                  >
                    {ef.title}
                  </button>
                );
              })}
            </div>

            <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
              <span>Анимация рамок</span>
              <input
                type="checkbox"
                checked={userProfile.isAvatarEffectEnabled}
                onChange={(e) =>
                  void updateMyProfile({ isAvatarEffectEnabled: e.target.checked })
                }
              />
            </label>

            <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
              <span>Энергосбережение (отключить лишние эффекты)</span>
              <input
                type="checkbox"
                checked={userProfile.isPowerSaveMode}
                onChange={(e) =>
                  void updateMyProfile({ isPowerSaveMode: e.target.checked })
                }
              />
            </label>
          </div>
        </div>
      )}
    </div>
  );
};
