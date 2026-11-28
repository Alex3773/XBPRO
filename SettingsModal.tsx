import React from 'react';
import {
  ArrowLeft,
  Check,
  Moon,
  Palette,
  Shield,
  Smartphone,
  Volume2,
  VolumeX,
} from 'lucide-react';
import { COLLEGE_FULL_NAME, COLLEGE_SHORT_NAME, APP_VERSION_NAME } from '../data/models';
import { ACCENT_OVERRIDES, THEME_LIST } from '../data/themes';
import { useHbk } from '../services/hbkStore';

interface SettingsModalProps {
  onBack: () => void;
}

export const SettingsModal: React.FC<SettingsModalProps> = ({ onBack }) => {
  const {
    uiPrefs,
    updateUiPrefs,
    setThemeId,
    newYearState,
    haptic,
  } = useHbk();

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
        <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Настройки</h1>
      </div>

      {/* Themes */}
      <div className="hbk-card">
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 10 }}>
          <Palette size={18} color="var(--accent)" />
          <span style={{ fontSize: 14, fontWeight: 800 }}>Тема оформления</span>
        </div>
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fill, minmax(132px, 1fr))',
            gap: 8,
          }}
        >
          {THEME_LIST.filter(
            (th) => !th.isSeasonalNewYear || newYearState.isSeasonActive
          ).map((th) => {
            const active = uiPrefs.themeId === th.id;
            return (
              <button
                key={th.id}
                type="button"
                onClick={() => {
                  haptic('selection');
                  setThemeId(th.id);
                }}
                style={{
                  minHeight: 52,
                  borderRadius: 14,
                  padding: 10,
                  border: `2px solid ${active ? th.primary : 'var(--border-color)'}`,
                  background: th.background,
                  color: th.textPrimary,
                  fontSize: 12,
                  fontWeight: 700,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  textAlign: 'left',
                }}
              >
                <span>{th.name}</span>
                {active && <Check size={14} color={th.primary} />}
              </button>
            );
          })}
        </div>
      </div>

      {/* Accents */}
      <div className="hbk-card">
        <div style={{ fontSize: 14, fontWeight: 800, marginBottom: 10 }}>
          Цветовой акцент
        </div>
        <div style={{ display: 'flex', gap: 6, overflowX: 'auto', paddingBottom: 2 }}>
          {ACCENT_OVERRIDES.map((acc) => {
            const active = uiPrefs.accentId === acc.id;
            return (
              <button
                key={acc.id}
                type="button"
                onClick={() => {
                  haptic('selection');
                  updateUiPrefs({ accentId: acc.id });
                }}
                style={{
                  minHeight: 38,
                  padding: '6px 14px',
                  borderRadius: 999,
                  border: `1px solid ${active ? 'var(--accent)' : 'var(--border-color)'}`,
                  background: active ? 'var(--accent)' : 'var(--bg-surface-variant)',
                  color: active ? 'var(--accent-contrast)' : 'var(--text-primary)',
                  fontSize: 12.5,
                  fontWeight: 700,
                  whiteSpace: 'nowrap',
                }}
              >
                {acc.label}
              </button>
            );
          })}
        </div>
      </div>

      {/* UI Customization styles (Corners, Borders, Nav, Font, Density) */}
      <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ fontSize: 14, fontWeight: 800 }}>Интерфейс и шрифты</div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <span style={{ fontSize: 12, color: 'var(--text-secondary)' }}>Скругления углов</span>
          <div style={{ display: 'flex', gap: 6 }}>
            {[
              { id: 'sharp' as const, label: 'Острые' },
              { id: 'classic' as const, label: 'Классика' },
              { id: 'soft' as const, label: 'Мягкие' },
            ].map((c) => (
              <button
                key={c.id}
                type="button"
                className={uiPrefs.cornerStyle === c.id ? 'hbk-btn-primary' : 'hbk-btn-secondary'}
                style={{ flex: 1, minHeight: 36, fontSize: 12 }}
                onClick={() => updateUiPrefs({ cornerStyle: c.id })}
              >
                {c.label}
              </button>
            ))}
          </div>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <span style={{ fontSize: 12, color: 'var(--text-secondary)' }}>Стиль навигации</span>
          <div style={{ display: 'flex', gap: 6 }}>
            {[
              { id: 'capsule' as const, label: 'Капсула' },
              { id: 'solid' as const, label: 'Панель' },
              { id: 'minimal' as const, label: 'Минимал' },
            ].map((n) => (
              <button
                key={n.id}
                type="button"
                className={uiPrefs.navBarStyle === n.id ? 'hbk-btn-primary' : 'hbk-btn-secondary'}
                style={{ flex: 1, minHeight: 36, fontSize: 12 }}
                onClick={() => updateUiPrefs({ navBarStyle: n.id })}
              >
                {n.label}
              </button>
            ))}
          </div>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <span style={{ fontSize: 12, color: 'var(--text-secondary)' }}>Шрифт приложения</span>
          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
            {[
              { id: 'system' as const, label: 'Системный' },
              { id: 'inter' as const, label: 'Inter' },
              { id: 'jakarta' as const, label: 'Jakarta' },
              { id: 'rubik' as const, label: 'Rubik' },
            ].map((f) => (
              <button
                key={f.id}
                type="button"
                className={uiPrefs.fontStyle === f.id ? 'hbk-btn-primary' : 'hbk-btn-secondary'}
                style={{ flex: 1, minHeight: 36, fontSize: 12 }}
                onClick={() => updateUiPrefs({ fontStyle: f.id })}
              >
                {f.label}
              </button>
            ))}
          </div>
        </div>
      </div>

      {/* Audio & Haptics */}
      <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        <div style={{ fontSize: 14, fontWeight: 800 }}>Звук и тактильный отклик</div>

        <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
          <span style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            {uiPrefs.soundEnabled ? <Volume2 size={16} /> : <VolumeX size={16} />}
            <span>Звуковые эффекты</span>
          </span>
          <input
            type="checkbox"
            checked={uiPrefs.soundEnabled}
            onChange={(e) => updateUiPrefs({ soundEnabled: e.target.checked })}
          />
        </label>

        <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
          <span style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <Smartphone size={16} />
            <span>Вибрация / Тактильный отклик</span>
          </span>
          <input
            type="checkbox"
            checked={uiPrefs.hapticsEnabled}
            onChange={(e) => updateUiPrefs({ hapticsEnabled: e.target.checked })}
          />
        </label>
      </div>

      {/* About College & App (v2.5.12, proper capitalization, no ALL-CAPS titles) */}
      <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 14, fontWeight: 800 }}>
          <Shield size={16} color="var(--accent)" />
          <span>О приложении и колледже</span>
        </div>
        <p style={{ margin: 0, fontSize: 13, lineHeight: 1.5, color: 'var(--text-secondary)' }}>
          <strong>{COLLEGE_SHORT_NAME}</strong> — официальное мобильное приложение
          для студентов и преподавателей. Версия {APP_VERSION_NAME}.
        </p>
        <p style={{ margin: 0, fontSize: 12.5, color: 'var(--text-secondary)' }}>
          {COLLEGE_FULL_NAME}. Все права защищены. Быстрая синхронизация расписания,
          замен, новостей и электронного пропуска.
        </p>
      </div>
    </div>
  );
};
