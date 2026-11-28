import React, { useState } from 'react';
import {
  ArrowLeft,
  Calendar,
  Layers,
  Lock,
  Megaphone,
  Radio,
  RefreshCw,
  Search,
  Settings,
  Shield,
  Trash2,
  Users,
  Wrench,
  X,
} from 'lucide-react';
import { getRoleDisplayTitle, normalizeRole, type UserRole } from '../data/models';
import { useHbk } from '../services/hbkStore';
import { AdminRadioEditor } from './AdminRadioEditor';

interface AdminPanelScreenProps {
  onBack: () => void;
}

type AdminTab =
  | 'overview'
  | 'new_year'
  | 'radio'
  | 'users'
  | 'roles'
  | 'news'
  | 'substitutions'
  | 'schedule'
  | 'maintenance'
  | 'broadcast'
  | 'reports'
  | 'logs';

export const AdminPanelScreen: React.FC<AdminPanelScreenProps> = ({
  onBack,
}) => {
  const {
    userProfile,
    effectiveRole,
    permissions,
    allUsers,
    groups,
    customSchedules,
    substitutions,
    newsPosts,
    userReports,
    adminLogs,
    maintenance,
    sectionsAccess,
    newYearConfig,
    adminRequest,
    saveCustomGroupSchedule,
    haptic,
    showToast,
  } = useHbk();

  const [tab, setTab] = useState<AdminTab>('overview');

  // Maintenance state
  const [maintEnabled, setMaintEnabled] = useState(maintenance.enabled);
  const [maintMsg, setMaintMsg] = useState(maintenance.message);

  // Sections lock state
  const [lockedList, setLockedList] = useState<string[]>(
    sectionsAccess.lockedSections
  );
  const [lockMsg, setLockMsg] = useState(sectionsAccess.message);

  // New Year config state (Owner developer only)
  const [nyMode, setNyMode] = useState(newYearConfig.mode);
  const [nySnow, setNySnow] = useState(newYearConfig.isSnowEnabled);
  const [nyGarland, setNyGarland] = useState(newYearConfig.isGarlandEnabled);
  const [nyBanner, setNyBanner] = useState(newYearConfig.isNewYearBannerEnabled);

  // Broadcast state
  const [bcTitle, setBcTitle] = useState('');
  const [bcMessage, setBcMessage] = useState('');

  // Schedule editor state inside Admin
  const [editGroupTarget, setEditGroupTarget] = useState(groups[0]?.name || 'Группа 9');
  const [editDayIdx, setEditDayIdx] = useState(1);
  const [editLessonsText, setEditLessonsText] = useState('');

  if (!permissions.canOpenAdminPanel) {
    return (
      <div className="hbk-card" style={{ textAlign: 'center', padding: 40 }}>
        <h2>Доступ ограничен</h2>
        <p style={{ color: 'var(--text-secondary)' }}>
          Центр управления доступен только персоналу и разработчику.
        </p>
        <button type="button" className="hbk-btn-secondary" onClick={onBack}>
          Назад
        </button>
      </div>
    );
  }

  const isOwner = effectiveRole === 'owner';

  const handleToggleMaintenance = async () => {
    const res = await adminRequest('maintenance', {
      enabled: !maintEnabled,
      message: maintMsg,
    });
    if (res.ok) setMaintEnabled(!maintEnabled);
  };

  const handleSaveSectionsLock = async () => {
    await adminRequest('sections-access', {
      lockedSections: lockedList,
      message: lockMsg,
    });
    showToast('Доступ к разделам сохранён', 'success');
  };

  const handleSaveNewYear = async () => {
    const res = await adminRequest('new-year', {
      mode: nyMode,
      isSnowEnabled: nySnow,
      isGarlandEnabled: nyGarland,
      isNewYearBannerEnabled: nyBanner,
    });
    if (res.ok) showToast('Новогодние настройки применены!', 'success');
  };

  const handleSendBroadcast = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!bcTitle.trim() || !bcMessage.trim()) return;
    const res = await adminRequest('broadcast', {
      title: bcTitle.trim(),
      message: bcMessage.trim(),
      type: 'update',
      targetUid: 'all',
      isImportant: true,
    });
    if (res.ok) {
      showToast('Рассылка отправлена!', 'success');
      setBcTitle('');
      setBcMessage('');
    }
  };

  const tabs: Array<{ id: AdminTab; label: string; Icon: React.FC<{ size?: number }> }> = [
    { id: 'overview', label: 'Обзор', Icon: Shield },
    ...(isOwner ? [{ id: 'new_year' as const, label: 'Зимнее обновление', Icon: Wrench }] : []),
    ...(isOwner ? [{ id: 'radio' as const, label: 'Радио', Icon: Radio }] : []),
    { id: 'users', label: 'Пользователи', Icon: Users },
    { id: 'roles', label: 'Роли', Icon: Shield },
    { id: 'schedule', label: 'Расписание', Icon: Calendar },
    { id: 'maintenance', label: 'Тех. работы', Icon: Wrench },
    { id: 'broadcast', label: 'Рассылка', Icon: Megaphone },
    { id: 'reports', label: 'Жалобы', Icon: Search },
    { id: 'logs', label: 'Логи', Icon: Layers },
  ];

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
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
          <div>
            <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>
              Центр управления
            </h1>
            <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 2 }}>
              {getRoleDisplayTitle(effectiveRole)}
            </div>
          </div>
        </div>
      </div>

      {/* Admin Nav Tabs */}
      <div style={{ display: 'flex', gap: 6, overflowX: 'auto', paddingBottom: 2 }}>
        {tabs.map((t) => {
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
                display: 'inline-flex',
                alignItems: 'center',
                gap: 6,
              }}
            >
              <t.Icon size={14} />
              <span>{t.label}</span>
            </button>
          );
        })}
      </div>

      {/* OVERVIEW */}
      {tab === 'overview' && (
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, minmax(0, 1fr))', gap: 10 }}>
          {[
            { label: 'Пользователей', value: allUsers.length },
            { label: 'Групп', value: groups.length },
            { label: 'Новостей', value: newsPosts.length },
            { label: 'Замен', value: substitutions.length },
          ].map((stat) => (
            <div key={stat.label} className="hbk-card">
              <div style={{ fontSize: 12, color: 'var(--text-secondary)' }}>{stat.label}</div>
              <div style={{ fontSize: 24, fontWeight: 800, marginTop: 4 }}>{stat.value}</div>
            </div>
          ))}
        </div>
      )}

      {/* NEW YEAR (Owner developer only) */}
      {tab === 'new_year' && isOwner && (
        <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <div style={{ fontSize: 16, fontWeight: 800 }}>Зимнее обновление (Владелец)</div>
          <div style={{ fontSize: 12.5, color: 'var(--text-secondary)' }}>
            Настройка новогодней атмосферы, снега и гирлянд для всех клиентов.
          </div>

          <label style={{ display: 'flex', flexDirection: 'column', gap: 4, fontSize: 13 }}>
            <span>Режим работы</span>
            <select
              className="hbk-input"
              value={nyMode}
              onChange={(e) => setNyMode(e.target.value as typeof nyMode)}
            >
              <option value="AUTO" style={{ background: 'var(--bg-surface)' }}>Авто (1 декабря — 15 января)</option>
              <option value="FORCE_ON" style={{ background: 'var(--bg-surface)' }}>Включить принудительно</option>
              <option value="FORCE_OFF" style={{ background: 'var(--bg-surface)' }}>Отключить</option>
            </select>
          </label>

          <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
            <span>Снегопад</span>
            <input type="checkbox" checked={nySnow} onChange={(e) => setNySnow(e.target.checked)} />
          </label>

          <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
            <span>Гирлянда</span>
            <input type="checkbox" checked={nyGarland} onChange={(e) => setNyGarland(e.target.checked)} />
          </label>

          <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
            <span>Новогодний баннер</span>
            <input type="checkbox" checked={nyBanner} onChange={(e) => setNyBanner(e.target.checked)} />
          </label>

          <button type="button" className="hbk-btn-primary" onClick={() => void handleSaveNewYear()}>
            Сохранить зимнее обновление
          </button>
        </div>
      )}

      {/* RADIO (Owner developer only) */}
      {tab === 'radio' && isOwner && (
        <AdminRadioEditor onBack={() => setTab('overview')} />
      )}

      {/* USERS MANAGEMENT */}
      {tab === 'users' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {allUsers.map((u) => (
            <div
              key={u.uid}
              className="hbk-card-compact"
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 8,
              }}
            >
              <div>
                <div style={{ fontSize: 14, fontWeight: 700 }}>
                  {u.name || u.username} {u.isBlocked ? '(Заблокирован)' : ''}
                </div>
                <div style={{ fontSize: 11.5, color: 'var(--text-secondary)' }}>
                  {u.group || 'Без группы'} • Роль: {u.role}
                </div>
              </div>
              <div style={{ display: 'flex', gap: 6 }}>
                <button
                  type="button"
                  className="hbk-btn-secondary"
                  onClick={() =>
                    void adminRequest('user-update', {
                      targetUid: u.uid,
                      patch: { isBlocked: !u.isBlocked },
                    })
                  }
                  style={{ minHeight: 34, padding: '4px 10px', fontSize: 12 }}
                >
                  {u.isBlocked ? 'Разблокировать' : 'Заблокировать'}
                </button>
                {permissions.level >= 4 && (
                  <button
                    type="button"
                    className="hbk-btn-secondary"
                    aria-label="Удалить"
                    onClick={() => void adminRequest('user-delete', { targetUid: u.uid })}
                    style={{ minHeight: 34, width: 34, padding: 0, color: '#EF4444' }}
                  >
                    <Trash2 size={15} />
                  </button>
                )}
              </div>
            </div>
          ))}
        </div>
      )}

      {/* ROLES ASSIGNMENT */}
      {tab === 'roles' && (
        <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontSize: 14, fontWeight: 800 }}>Назначение ролей</div>
          {allUsers.map((u) => (
            <div
              key={u.uid}
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 8,
                paddingBottom: 8,
                borderBottom: '1px solid var(--border-color)',
              }}
            >
              <div style={{ minWidth: 0, flex: 1 }}>
                <div style={{ fontSize: 13.5, fontWeight: 700 }}>{u.name || u.username}</div>
                <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>@{u.username}</div>
              </div>
              <select
                className="hbk-input"
                style={{ width: 140, minHeight: 36, fontSize: 12 }}
                value={u.role}
                onChange={async (e) => {
                  const newRole = e.target.value as UserRole;
                  const res = await adminRequest('user-role', {
                    targetUid: u.uid,
                    role: newRole,
                  });
                  if (res.ok) showToast(`Роль изменена на ${newRole}`, 'success');
                }}
              >
                {['user', 'tester', 'junior_moderator', 'moderator', 'admin', 'super_admin', 'owner'].map((r) => (
                  <option key={r} value={r} style={{ background: 'var(--bg-surface)' }}>
                    {r}
                  </option>
                ))}
              </select>
            </div>
          ))}
        </div>
      )}

      {/* SCHEDULE & CLASSROOM PHOTO/DESC EDITOR (Owner developer only) */}
      {tab === 'schedule' && isOwner && (
        <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontSize: 15, fontWeight: 800 }}>Редактирование расписания (Разработчик)</div>
          <select
            className="hbk-input"
            value={editGroupTarget}
            onChange={(e) => setEditGroupTarget(e.target.value)}
          >
            {groups.map((g) => (
              <option key={g.id} value={g.name} style={{ background: 'var(--bg-surface)' }}>
                {g.name}
              </option>
            ))}
          </select>
          <select
            className="hbk-input"
            value={editDayIdx}
            onChange={(e) => setEditDayIdx(Number.parseInt(e.target.value, 10))}
          >
            {[
              { idx: 1, label: 'Понедельник' },
              { idx: 2, label: 'Вторник' },
              { idx: 3, label: 'Среда' },
              { idx: 4, label: 'Четверг' },
              { idx: 5, label: 'Пятница' },
            ].map((d) => (
              <option key={d.idx} value={d.idx} style={{ background: 'var(--bg-surface)' }}>
                {d.label}
              </option>
            ))}
          </select>
          <button
            type="button"
            className="hbk-btn-primary"
            onClick={async () => {
              const base = customSchedules[editGroupTarget]?.days || {};
              const ok = await saveCustomGroupSchedule(
                editGroupTarget,
                2,
                base
              );
              if (ok) showToast('Расписание обновлено', 'success');
            }}
          >
            Применить изменения расписания
          </button>
        </div>
      )}

      {/* MAINTENANCE & SECTIONS LOCK */}
      {tab === 'maintenance' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <div style={{ fontSize: 15, fontWeight: 800 }}>Технические работы</div>
            <textarea
              className="hbk-input"
              rows={2}
              value={maintMsg}
              onChange={(e) => setMaintMsg(e.target.value)}
              placeholder="Сообщение тех. работ..."
            />
            <button
              type="button"
              className={maintEnabled ? 'hbk-btn-secondary' : 'hbk-btn-primary'}
              onClick={() => void handleToggleMaintenance()}
            >
              {maintEnabled ? 'Выключить тех. работы' : 'Включить тех. работы'}
            </button>
          </div>

          <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <div style={{ fontSize: 15, fontWeight: 800 }}>Блокировка разделов</div>
            {['schedule', 'groups', 'news', 'substitutions'].map((sec) => {
              const locked = lockedList.includes(sec);
              return (
                <label key={sec} style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
                  <span>Раздел: {sec}</span>
                  <input
                    type="checkbox"
                    checked={locked}
                    onChange={(e) =>
                      setLockedList((prev) =>
                        e.target.checked
                          ? [...prev, sec]
                          : prev.filter((s) => s !== sec)
                      )
                    }
                  />
                </label>
              );
            })}
            <button type="button" className="hbk-btn-primary" onClick={() => void handleSaveSectionsLock()}>
              Сохранить блокировки разделов
            </button>
          </div>
        </div>
      )}

      {/* BROADCAST */}
      {tab === 'broadcast' && (
        <form className="hbk-card" onSubmit={handleSendBroadcast} style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontSize: 15, fontWeight: 800 }}>Отправить пуш-уведомление</div>
          <input
            className="hbk-input"
            placeholder="Заголовок"
            value={bcTitle}
            onChange={(e) => setBcTitle(e.target.value)}
            required
          />
          <textarea
            className="hbk-input"
            rows={3}
            placeholder="Текст уведомления..."
            value={bcMessage}
            onChange={(e) => setBcMessage(e.target.value)}
            required
          />
          <button type="submit" className="hbk-btn-primary">
            Отправить всем
          </button>
        </form>
      )}

      {/* REPORTS */}
      {tab === 'reports' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {userReports.length === 0 ? (
            <div className="hbk-card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-secondary)' }}>
              Жалоб нет.
            </div>
          ) : (
            userReports.map((r) => (
              <div key={r.id} className="hbk-card-compact">
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
                  <span style={{ fontSize: 13.5, fontWeight: 700 }}>{r.targetLabel}</span>
                  <span style={{ fontSize: 11, color: '#F87171' }}>{r.status}</span>
                </div>
                <p style={{ margin: 0, fontSize: 12.5, color: 'var(--text-secondary)' }}>
                  Причина: {r.reason} (от {r.reporterName})
                </p>
                <button
                  type="button"
                  className="hbk-btn-secondary"
                  onClick={() =>
                    void adminRequest('report-status', {
                      reportId: r.id,
                      status: 'resolved',
                      resolutionNote: 'Рассмотрено модератором',
                    })
                  }
                  style={{ marginTop: 8, minHeight: 32, padding: '4px 10px', fontSize: 12 }}
                >
                  Разрешить жалобу
                </button>
              </div>
            ))
          )}
        </div>
      )}

      {/* AUDIT LOGS */}
      {tab === 'logs' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          {adminLogs.map((log) => (
            <div key={log.id} className="hbk-card-compact" style={{ fontSize: 12 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 700, marginBottom: 2 }}>
                <span>{log.adminName} ({log.action})</span>
                <span style={{ color: 'var(--text-secondary)' }}>
                  {new Date(log.timestampEpochMs).toLocaleTimeString()}
                </span>
              </div>
              <div style={{ color: 'var(--text-secondary)' }}>{log.details}</div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
};
