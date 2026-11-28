import React, { useMemo, useState } from 'react';
import { ArrowLeft, RefreshCw } from 'lucide-react';
import { LockedSectionView } from '../components/StateOverlays';
import { useHbk } from '../services/hbkStore';

interface SubstitutionsScreenProps {
  onBack: () => void;
}

export const SubstitutionsScreen: React.FC<SubstitutionsScreenProps> = ({
  onBack,
}) => {
  const { substitutions, selectedGroup, groups, sectionsAccess, permissions } =
    useHbk();
  const [groupFilter, setGroupFilter] = useState<string>(selectedGroup);

  const isLocked =
    sectionsAccess.lockedSections.includes('substitutions') &&
    !permissions.canManageMaintenanceAndLocks;

  const filtered = useMemo(() => {
    if (groupFilter === 'ALL') return substitutions;
    return substitutions.filter(
      (s) => s.groupName.trim().toLowerCase() === groupFilter.trim().toLowerCase()
    );
  }, [groupFilter, substitutions]);

  if (isLocked) {
    return (
      <LockedSectionView
        sectionTitle="Замены"
        message={sectionsAccess.message}
      />
    );
  }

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
          Замены расписания
        </h1>
      </div>

      <select
        className="hbk-input"
        value={groupFilter}
        onChange={(e) => setGroupFilter(e.target.value)}
      >
        <option value="ALL" style={{ background: 'var(--bg-surface)' }}>
          Все группы
        </option>
        {groups.map((g) => (
          <option key={g.id} value={g.name} style={{ background: 'var(--bg-surface)' }}>
            {g.name}
          </option>
        ))}
      </select>

      {filtered.length === 0 ? (
        <div className="hbk-card" style={{ textAlign: 'center', padding: 32, color: 'var(--text-secondary)' }}>
          <RefreshCw size={28} style={{ marginBottom: 8, opacity: 0.6 }} />
          <div>Актуальных замен для выбранного фильтра нет.</div>
        </div>
      ) : (
        filtered.map((sub) => (
          <div
            key={sub.id}
            className="hbk-card"
            style={{
              borderColor: sub.isCancelled
                ? 'rgba(239, 68, 68, 0.45)'
                : 'rgba(250, 204, 21, 0.45)',
            }}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 6 }}>
              <span className="hbk-pill">{sub.groupName}</span>
              <span style={{ fontSize: 12, color: 'var(--text-secondary)' }}>
                {sub.dateIso} • {sub.lessonNumber} пара
              </span>
            </div>
            <div style={{ fontSize: 15.5, fontWeight: 800 }}>
              {sub.isCancelled ? 'Урок отменён' : sub.newSubject}
            </div>
            {sub.originalSubject && (
              <div style={{ fontSize: 12.5, color: 'var(--text-secondary)', marginTop: 3 }}>
                Вместо: {sub.originalSubject}
              </div>
            )}
            <div style={{ fontSize: 12.5, marginTop: 4, color: 'var(--accent)' }}>
              {!sub.isCancelled && sub.newRoom ? `Кабинет: ${sub.newRoom}` : ''}
              {sub.newTeacher ? ` • ${sub.newTeacher}` : ''}
            </div>
            {sub.comment && (
              <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 6 }}>
                {sub.comment}
              </div>
            )}
          </div>
        ))
      )}
    </div>
  );
};
