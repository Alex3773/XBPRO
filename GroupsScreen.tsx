import React, { useMemo, useState } from 'react';
import { Check, Search, Users } from 'lucide-react';
import { LockedSectionView } from '../components/StateOverlays';
import { useHbk } from '../services/hbkStore';

interface GroupsScreenProps {
  onGroupSelected: () => void;
}

export const GroupsScreen: React.FC<GroupsScreenProps> = ({
  onGroupSelected,
}) => {
  const {
    groups,
    selectedGroup,
    setSelectedGroup,
    sectionsAccess,
    permissions,
    haptic,
  } = useHbk();

  const [courseFilter, setCourseFilter] = useState<number | 'all'>('all');
  const [search, setSearch] = useState('');

  const isLocked =
    sectionsAccess.lockedSections.includes('groups') &&
    !permissions.canManageMaintenanceAndLocks;

  const filteredGroups = useMemo(() => {
    const q = search.trim().toLowerCase();
    return groups
      .filter((g) => g.isActive !== false)
      .filter((g) => courseFilter === 'all' || g.course === courseFilter)
      .filter((g) => !q || g.name.toLowerCase().includes(q));
  }, [courseFilter, groups, search]);

  if (isLocked) {
    return (
      <LockedSectionView
        sectionTitle="Группы"
        message={sectionsAccess.message}
      />
    );
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div>
        <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Группы</h1>
      </div>

      {/* Search */}
      <div style={{ position: 'relative' }}>
        <Search
          size={17}
          color="var(--text-secondary)"
          style={{ position: 'absolute', left: 14, top: 14 }}
        />
        <input
          className="hbk-input"
          style={{ paddingLeft: 40 }}
          placeholder="Поиск группы..."
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
      </div>

      {/* Course Filter Chips */}
      <div style={{ display: 'flex', gap: 8, overflowX: 'auto', paddingBottom: 2 }}>
        {[
          { id: 'all' as const, label: 'Все' },
          { id: 1, label: '1 курс' },
          { id: 2, label: '2 курс' },
          { id: 3, label: '3 курс' },
        ].map((tab) => {
          const active = courseFilter === tab.id;
          return (
            <button
              key={String(tab.id)}
              type="button"
              onClick={() => {
                haptic('selection');
                setCourseFilter(tab.id);
              }}
              style={{
                minHeight: 38,
                padding: '7px 14px',
                borderRadius: 999,
                border: `1px solid ${active ? 'var(--accent)' : 'var(--border-color)'}`,
                background: active ? 'var(--accent)' : 'var(--bg-card)',
                color: active ? 'var(--accent-contrast)' : 'var(--text-primary)',
                fontSize: 13,
                fontWeight: 700,
                whiteSpace: 'nowrap',
              }}
            >
              {tab.label}
            </button>
          );
        })}
      </div>

      {/* Clean Groups Grid (no lesson counts or finish times per spec) */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fill, minmax(156px, 1fr))',
          gap: 10,
        }}
      >
        {filteredGroups.map((group) => {
          const isSelected = selectedGroup === group.name;
          return (
            <button
              key={group.id}
              type="button"
              className="hbk-card"
              onClick={() => {
                haptic('medium');
                setSelectedGroup(group.name);
                onGroupSelected();
              }}
              style={{
                textAlign: 'left',
                borderColor: isSelected ? 'var(--accent)' : 'var(--border-color)',
                display: 'flex',
                flexDirection: 'column',
                justifyContent: 'space-between',
                minHeight: 108,
                gap: 10,
              }}
            >
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                }}
              >
                <div
                  style={{
                    width: 34,
                    height: 34,
                    borderRadius: 11,
                    background: isSelected
                      ? 'var(--accent)'
                      : 'var(--bg-surface-variant)',
                    color: isSelected
                      ? 'var(--accent-contrast)'
                      : 'var(--accent)',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                  }}
                >
                  {isSelected ? <Check size={18} /> : <Users size={17} />}
                </div>
                <span className="hbk-pill" style={{ fontSize: 11 }}>
                  {group.course} курс
                </span>
              </div>

              <div>
                <div style={{ fontSize: 16, fontWeight: 800 }}>{group.name}</div>
                {group.isUnderDevelopment && (
                  <div
                    style={{
                      fontSize: 11,
                      fontWeight: 600,
                      color: '#FACC15',
                      marginTop: 3,
                    }}
                  >
                    В разработке
                  </div>
                )}
              </div>
            </button>
          );
        })}
      </div>
    </div>
  );
};
