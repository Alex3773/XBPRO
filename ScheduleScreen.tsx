import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Bell,
  Bus,
  ChevronRight,
  Clock,
  RefreshCw,
  Settings,
  Sparkles,
} from 'lucide-react';
import { EndOfLessonsModal } from '../components/EndOfLessonsModal';
import { LessonInfoModal } from '../components/LessonInfoModal';
import { LockedSectionView } from '../components/StateOverlays';
import type { Lesson } from '../data/models';
import {
  computeLiveScheduleSnapshot,
  formatRussianDateLong,
  getJsDayToScheduleIndex,
  isValidFirestoreClassroomName,
  mergeScheduleWithOverrides,
  normalizeClassroomName,
  toIsoDateString,
} from '../data/scheduleEngine';
import { buildWeekScheduleForGroup, WEEKDAYS_META } from '../data/schedulesData';
import { useHbk } from '../services/hbkStore';

interface ScheduleScreenProps {
  onOpenGroups: () => void;
  onOpenSubstitutions: () => void;
  onOpenNotifications: () => void;
  onOpenSettings: () => void;
  onOpenTeacher: (teacherId: string) => void;
}

export const ScheduleScreen: React.FC<ScheduleScreenProps> = ({
  onOpenGroups,
  onOpenSubstitutions,
  onOpenNotifications,
  onOpenSettings,
  onOpenTeacher,
}) => {
  const {
    selectedGroup,
    customSchedules,
    substitutions,
    teachers,
    classrooms,
    effectiveRole,
    permissions,
    sectionsAccess,
    unreadNotificationsCount,
    uiPrefs,
    newYearState,
    haptic,
  } = useHbk();

  const [now, setNow] = useState(() => new Date());
  const [selectedDayIdx, setSelectedDayIdx] = useState(() =>
    getJsDayToScheduleIndex(new Date())
  );
  const [inspectedLesson, setInspectedLesson] = useState<Lesson | null>(null);
  const [endOfLessonsModalOpen, setEndOfLessonsModalOpen] = useState<{
    open: boolean;
    showMapImmediately: boolean;
  }>({ open: false, showMapImmediately: false });

  const autoTriggeredDateRef = useRef<string>('');
  const pressTimerRef = useRef<number | null>(null);

  useEffect(() => {
    const id = window.setInterval(() => setNow(new Date()), 1000);
    return () => window.clearInterval(id);
  }, []);

  const isLocked =
    sectionsAccess.lockedSections.includes('schedule') &&
    !permissions.canManageMaintenanceAndLocks;

  const todayIso = toIsoDateString(now);
  const weekDays = useMemo(() => {
    const base = buildWeekScheduleForGroup(selectedGroup);
    const customDoc = customSchedules[selectedGroup];
    return mergeScheduleWithOverrides(
      base,
      customDoc?.days,
      substitutions,
      selectedGroup,
      todayIso
    );
  }, [customSchedules, selectedGroup, substitutions, todayIso]);

  const todayDayIdx = getJsDayToScheduleIndex(now);
  const todayLessons = useMemo(
    () => weekDays.find((d) => d.dayIndex === todayDayIdx)?.lessons || [],
    [todayDayIdx, weekDays]
  );
  const displayedLessons = useMemo(
    () => weekDays.find((d) => d.dayIndex === selectedDayIdx)?.lessons || [],
    [selectedDayIdx, weekDays]
  );

  const liveSnapshot = useMemo(
    () => computeLiveScheduleSnapshot(todayLessons, now),
    [now, todayLessons]
  );

  // Auto-open End of Lessons overlay once per day during final 5 minutes
  useEffect(() => {
    if (
      liveSnapshot.shouldTriggerEndOfLessonsOverlay &&
      autoTriggeredDateRef.current !== todayIso
    ) {
      autoTriggeredDateRef.current = todayIso;
      setEndOfLessonsModalOpen({ open: true, showMapImmediately: false });
    }
  }, [liveSnapshot.shouldTriggerEndOfLessonsOverlay, todayIso]);

  const todaySubsCount = useMemo(
    () =>
      substitutions.filter(
        (s) =>
          s.groupName.trim().toLowerCase() === selectedGroup.trim().toLowerCase() &&
          s.dateIso === todayIso
      ).length,
    [selectedGroup, substitutions, todayIso]
  );

  const canOpenLessonInfo = (lesson: Lesson): boolean => {
    if (lesson.isNoLesson) return false;
    if (effectiveRole === 'owner') return true;
    const hasRoom = isValidFirestoreClassroomName(lesson.room);
    const roomInfo = hasRoom
      ? classrooms[normalizeClassroomName(lesson.room)]
      : undefined;
    const hasRoomDetails = Boolean(
      roomInfo && (roomInfo.description.trim() || roomInfo.photos.length > 0)
    );
    const sQuery = lesson.subject.trim().toLowerCase();
    const rQuery = normalizeClassroomName(lesson.room);
    const hasTeacher = teachers.some(
      (t) =>
        (sQuery.length >= 3 && t.subjects.toLowerCase().includes(sQuery)) ||
        (hasRoom && normalizeClassroomName(t.room) === rQuery)
    );
    return hasRoomDetails || hasTeacher;
  };

  const startLongPress = (lesson: Lesson) => {
    if (!canOpenLessonInfo(lesson)) return;
    if (pressTimerRef.current) window.clearTimeout(pressTimerRef.current);
    pressTimerRef.current = window.setTimeout(() => {
      haptic('medium');
      setInspectedLesson(lesson);
    }, 450);
  };

  const cancelLongPress = () => {
    if (pressTimerRef.current) {
      window.clearTimeout(pressTimerRef.current);
      pressTimerRef.current = null;
    }
  };

  const cardPad =
    uiPrefs.densityMode === 'compact'
      ? '10px 12px'
      : uiPrefs.densityMode === 'spacious'
        ? '16px 16px'
        : '13px 14px';

  if (isLocked) {
    return (
      <LockedSectionView
        sectionTitle="Расписание"
        message={sectionsAccess.message}
      />
    );
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      {/* Header Row */}
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 10,
        }}
      >
        <div style={{ minWidth: 0 }}>
          <button
            type="button"
            onClick={() => {
              haptic('selection');
              onOpenGroups();
            }}
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: 6,
              padding: '6px 12px',
              borderRadius: 999,
              background: 'var(--accent-soft)',
              border: 'var(--border-width) solid var(--border-color)',
              color: 'var(--accent)',
              fontWeight: 800,
              fontSize: 14,
            }}
          >
            <span>{selectedGroup}</span>
            <ChevronRight size={15} />
          </button>
          <div
            style={{
              fontSize: 12,
              color: 'var(--text-secondary)',
              marginTop: 5,
              textTransform: 'capitalize',
            }}
          >
            {formatRussianDateLong(now)}
          </div>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
          <button
            type="button"
            className="hbk-btn-secondary"
            aria-label="Автобус на Мозырь"
            onClick={() => {
              haptic('selection');
              setEndOfLessonsModalOpen({ open: true, showMapImmediately: true });
            }}
            style={{ minHeight: 42, width: 42, padding: 0 }}
          >
            <Bus size={18} />
          </button>

          <button
            type="button"
            className="hbk-btn-secondary"
            aria-label="Уведомления"
            onClick={() => {
              haptic('selection');
              onOpenNotifications();
            }}
            style={{ minHeight: 42, width: 42, padding: 0, position: 'relative' }}
          >
            <Bell size={18} />
            {unreadNotificationsCount > 0 && (
              <span
                style={{
                  position: 'absolute',
                  top: 7,
                  right: 7,
                  width: 8,
                  height: 8,
                  borderRadius: '50%',
                  background: '#EF4444',
                }}
              />
            )}
          </button>

          <button
            type="button"
            className="hbk-btn-secondary"
            aria-label="Настройки"
            onClick={() => {
              haptic('selection');
              onOpenSettings();
            }}
            style={{ minHeight: 42, width: 42, padding: 0 }}
          >
            <Settings size={18} />
          </button>
        </div>
      </div>

      {/* New Year Seasonal Greeting Strip */}
      {newYearState.isNewYearBannerEnabled && (
        <div
          className="hbk-card-compact"
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 10,
            background:
              'linear-gradient(120deg, rgba(14,31,56,0.92), rgba(22,78,99,0.75))',
            borderColor: 'rgba(125,211,252,0.35)',
          }}
        >
          <Sparkles size={18} color="#FCD34D" />
          <div style={{ fontSize: 12.5, lineHeight: 1.35, color: '#F0F9FF' }}>
            <strong>Зимнее обновление:</strong> доступны сезонная тема и
            зимние дизайны электронного пропуска.
          </div>
        </div>
      )}

      {/* Substitutions Alert Pill */}
      <button
        type="button"
        onClick={() => {
          haptic('selection');
          onOpenSubstitutions();
        }}
        className="hbk-card-compact"
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 10,
          width: '100%',
          textAlign: 'left',
          borderColor:
            todaySubsCount > 0 ? 'rgba(250, 204, 21, 0.45)' : 'var(--border-color)',
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <RefreshCw
            size={16}
            color={todaySubsCount > 0 ? '#FACC15' : 'var(--accent)'}
          />
          <span style={{ fontSize: 13, fontWeight: 700 }}>
            {todaySubsCount > 0
              ? `Замены на сегодня: ${todaySubsCount}`
              : 'Замены и изменения расписания'}
          </span>
        </div>
        <ChevronRight size={16} color="var(--text-secondary)" />
      </button>

      {/* Equal-Height Now & Next Cards */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
          gap: 10,
        }}
      >
        <div
          className="hbk-card"
          style={{
            minHeight: 112,
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between',
            borderColor:
              liveSnapshot.statusKind === 'in_lesson'
                ? 'var(--accent)'
                : 'var(--border-color)',
          }}
        >
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              gap: 6,
            }}
          >
            <span
              style={{
                fontSize: 11,
                fontWeight: 700,
                color: 'var(--text-secondary)',
                textTransform: 'uppercase',
              }}
            >
              Сейчас
            </span>
            <span
              style={{
                fontSize: 10.5,
                fontWeight: 700,
                padding: '2px 7px',
                borderRadius: 999,
                background: 'var(--accent-soft)',
                color: 'var(--accent)',
              }}
            >
              {liveSnapshot.statusBadgeText}
            </span>
          </div>

          <div style={{ marginTop: 8 }}>
            <div
              style={{
                fontSize: 15,
                fontWeight: 800,
                lineHeight: 1.25,
                display: '-webkit-box',
                WebkitLineClamp: 2,
                WebkitBoxOrient: 'vertical',
                overflow: 'hidden',
              }}
            >
              {liveSnapshot.currentLesson
                ? liveSnapshot.currentLesson.subject
                : liveSnapshot.statusKind === 'weekend'
                  ? 'Выходной день'
                  : liveSnapshot.statusKind === 'break'
                    ? liveSnapshot.statusBadgeText
                    : liveSnapshot.statusKind === 'before_lessons'
                      ? 'Пары скоро'
                      : 'Занятия окончены'}
            </div>
            <div
              style={{
                fontSize: 11.5,
                color: 'var(--text-secondary)',
                marginTop: 4,
              }}
            >
              {liveSnapshot.currentLesson
                ? `Каб. ${liveSnapshot.currentLesson.room} • ${liveSnapshot.currentLesson.timeRange}`
                : liveSnapshot.statusKind === 'finished'
                  ? 'Можно планировать дорогу'
                  : 'Ожидайте звонка'}
            </div>
          </div>
        </div>

        <div
          className="hbk-card"
          style={{
            minHeight: 112,
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between',
          }}
        >
          <div
            style={{
              fontSize: 11,
              fontWeight: 700,
              color: 'var(--text-secondary)',
              textTransform: 'uppercase',
            }}
          >
            Дальше
          </div>
          <div style={{ marginTop: 8 }}>
            <div
              style={{
                fontSize: 15,
                fontWeight: 800,
                lineHeight: 1.25,
                display: '-webkit-box',
                WebkitLineClamp: 2,
                WebkitBoxOrient: 'vertical',
                overflow: 'hidden',
              }}
            >
              {liveSnapshot.nextLesson
                ? liveSnapshot.nextLesson.subject
                : 'Пар больше нет'}
            </div>
            <div
              style={{
                fontSize: 11.5,
                color: 'var(--text-secondary)',
                marginTop: 4,
              }}
            >
              {liveSnapshot.nextLesson
                ? `Каб. ${liveSnapshot.nextLesson.room} • ${liveSnapshot.nextLesson.timeRange}`
                : 'Занятия на сегодня завершены'}
            </div>
          </div>
        </div>
      </div>

      {/* Equal-Size & Equal-Height 3 Metric Tiles */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(3, minmax(0, 1fr))',
          gap: 8,
        }}
      >
        {[
          { label: liveSnapshot.bellLabel, value: liveSnapshot.bellValue },
          { label: liveSnapshot.breakLabel, value: liveSnapshot.breakValue },
          { label: liveSnapshot.todayLabel, value: liveSnapshot.todayValue },
        ].map((metric) => (
          <div
            key={metric.label}
            className="hbk-card-compact"
            style={{
              minHeight: 74,
              display: 'flex',
              flexDirection: 'column',
              justifyContent: 'space-between',
              padding: '10px 10px',
            }}
          >
            <span
              style={{
                fontSize: 10.5,
                fontWeight: 700,
                color: 'var(--text-secondary)',
                whiteSpace: 'nowrap',
                overflow: 'hidden',
                textOverflow: 'ellipsis',
              }}
            >
              {metric.label}
            </span>
            <span
              style={{
                fontSize: metric.value.length > 10 ? 12.5 : 15,
                fontWeight: 800,
                lineHeight: 1.2,
                color: 'var(--text-primary)',
                wordBreak: 'break-word',
              }}
            >
              {metric.value}
            </span>
          </div>
        ))}
      </div>

      {/* Active Lesson Progress */}
      {liveSnapshot.statusKind === 'in_lesson' && (
        <div
          style={{
            height: 6,
            borderRadius: 999,
            background: 'var(--bg-surface-variant)',
            overflow: 'hidden',
          }}
        >
          <div
            style={{
              width: `${Math.round(liveSnapshot.lessonProgress * 100)}%`,
              height: '100%',
              background: 'var(--accent)',
              transition: 'width 0.8s linear',
            }}
          />
        </div>
      )}

      {/* Weekday Tabs */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(5, minmax(0, 1fr))',
          gap: 6,
        }}
      >
        {WEEKDAYS_META.map((day) => {
          const active = selectedDayIdx === day.dayIndex;
          const isToday = !liveSnapshot.isWeekend && todayDayIdx === day.dayIndex;
          return (
            <button
              key={day.dayIndex}
              type="button"
              onClick={() => {
                haptic('selection');
                setSelectedDayIdx(day.dayIndex);
              }}
              style={{
                minHeight: 44,
                borderRadius: 14,
                border: `1px solid ${active ? 'var(--accent)' : 'var(--border-color)'}`,
                background: active ? 'var(--accent)' : 'var(--bg-card)',
                color: active ? 'var(--accent-contrast)' : 'var(--text-primary)',
                fontWeight: 800,
                fontSize: 13,
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                justifyContent: 'center',
                gap: 2,
              }}
            >
              <span>{day.shortName}</span>
              {isToday && (
                <span
                  style={{
                    width: 4,
                    height: 4,
                    borderRadius: '50%',
                    background: active ? 'var(--accent-contrast)' : 'var(--accent)',
                  }}
                />
              )}
            </button>
          );
        })}
      </div>

      {/* Lessons List */}
      <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
        {displayedLessons.map((lesson) => {
          const isCurrent =
            selectedDayIdx === todayDayIdx &&
            liveSnapshot.currentLesson?.number === lesson.number;
          const isLunch = lesson.subject.trim().toUpperCase() === 'ОБЕД';

          return (
            <div
              key={`${selectedDayIdx}_${lesson.number}_${lesson.subject}`}
              className="hbk-card-compact"
              onPointerDown={() => startLongPress(lesson)}
              onPointerUp={cancelLongPress}
              onPointerLeave={cancelLongPress}
              onPointerCancel={cancelLongPress}
              onContextMenu={(e) => {
                if (canOpenLessonInfo(lesson)) {
                  e.preventDefault();
                  haptic('medium');
                  setInspectedLesson(lesson);
                }
              }}
              style={{
                padding: cardPad,
                display: 'flex',
                alignItems: 'center',
                gap: 12,
                borderColor: isCurrent
                  ? 'var(--accent)'
                  : lesson.isSubstitution
                    ? 'rgba(250, 204, 21, 0.5)'
                    : 'var(--border-color)',
                opacity: lesson.isNoLesson && !isLunch ? 0.55 : 1,
                background: isLunch
                  ? 'var(--bg-surface-variant)'
                  : 'var(--bg-card)',
              }}
            >
              <div
                style={{
                  width: 34,
                  height: 34,
                  borderRadius: 11,
                  flexShrink: 0,
                  background: isCurrent
                    ? 'var(--accent)'
                    : 'var(--bg-surface-variant)',
                  color: isCurrent
                    ? 'var(--accent-contrast)'
                    : 'var(--text-primary)',
                  fontWeight: 800,
                  fontSize: 14,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                }}
              >
                {lesson.number}
              </div>

              <div style={{ flex: 1, minWidth: 0 }}>
                <div
                  style={{
                    fontSize: 14.5,
                    fontWeight: 700,
                    color: lesson.isSubstitution ? '#FACC15' : 'var(--text-primary)',
                    overflow: 'hidden',
                    textOverflow: 'ellipsis',
                    whiteSpace: 'nowrap',
                  }}
                >
                  {lesson.subject}
                </div>
                <div
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: 8,
                    marginTop: 3,
                    fontSize: 12,
                    color: 'var(--text-secondary)',
                  }}
                >
                  <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
                    <Clock size={12} />
                    {lesson.timeRange}
                  </span>
                  {lesson.teacher && (
                    <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                      • {lesson.teacher}
                    </span>
                  )}
                </div>
              </div>

              <div
                style={{
                  padding: '5px 10px',
                  borderRadius: 10,
                  background: 'var(--bg-surface-variant)',
                  fontSize: 12,
                  fontWeight: 700,
                  color: 'var(--text-primary)',
                  flexShrink: 0,
                }}
              >
                {lesson.room || '—'}
              </div>
            </div>
          );
        })}
      </div>

      {inspectedLesson && (
        <LessonInfoModal
          lesson={inspectedLesson}
          onClose={() => setInspectedLesson(null)}
          onOpenTeacher={onOpenTeacher}
        />
      )}

      {endOfLessonsModalOpen.open && (
        <EndOfLessonsModal
          secondsToFinalBell={liveSnapshot.secondsToFinalBell}
          initialShowBusMap={endOfLessonsModalOpen.showMapImmediately}
          onClose={() =>
            setEndOfLessonsModalOpen({ open: false, showMapImmediately: false })
          }
        />
      )}
    </div>
  );
};
