import React, { useEffect, useMemo, useState } from 'react';
import {
  ArrowLeft,
  Flag,
  Plus,
  Search,
  Star,
  Trash2,
  X,
} from 'lucide-react';
import { AvatarRenderer } from '../components/AvatarRenderer';
import type { Teacher, TeacherReview } from '../data/models';
import { formatRelativeTimeRu } from '../data/scheduleEngine';
import { useHbk } from '../services/hbkStore';

interface TeachersScreenProps {
  initialTeacherId?: string | null;
  onBack: () => void;
  onOpenPublicProfile: (uid: string) => void;
}

export const TeachersScreen: React.FC<TeachersScreenProps> = ({
  initialTeacherId = null,
  onBack,
  onOpenPublicProfile,
}) => {
  const {
    teachers,
    permissions,
    subscribeTeacherReviews,
    submitTeacherReview,
    adminRequest,
    uploadMediaFile,
    submitUserReport,
    haptic,
    showToast,
  } = useHbk();

  const [search, setSearch] = useState('');
  const [selectedTeacherId, setSelectedTeacherId] = useState<string | null>(
    initialTeacherId
  );
  const [reviews, setReviews] = useState<TeacherReview[]>([]);
  const [myRating, setMyRating] = useState(5);
  const [myComment, setMyComment] = useState('');
  const [editorOpen, setEditorOpen] = useState(false);

  const [editId, setEditId] = useState<string>('');
  const [editName, setEditName] = useState('');
  const [editSubjects, setEditSubjects] = useState('');
  const [editPosition, setEditPosition] = useState('Преподаватель');
  const [editRoom, setEditRoom] = useState('');
  const [editInfo, setEditInfo] = useState('');
  const [editPhoto, setEditPhoto] = useState('');

  useEffect(() => {
    setSelectedTeacherId(initialTeacherId);
  }, [initialTeacherId]);

  const selectedTeacher: Teacher | undefined = useMemo(
    () => teachers.find((t) => t.id === selectedTeacherId),
    [selectedTeacherId, teachers]
  );

  useEffect(() => {
    if (!selectedTeacherId) {
      setReviews([]);
      return;
    }
    return subscribeTeacherReviews(selectedTeacherId, setReviews);
  }, [selectedTeacherId, subscribeTeacherReviews]);

  // Search ONLY (no filter chips per spec)
  const filteredTeachers = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return teachers;
    return teachers.filter(
      (t) =>
        t.fullName.toLowerCase().includes(q) ||
        t.subjects.toLowerCase().includes(q) ||
        t.room.toLowerCase().includes(q)
    );
  }, [search, teachers]);

  const openEditor = (teacher?: Teacher) => {
    setEditId(teacher?.id || `t_${Date.now()}`);
    setEditName(teacher?.fullName || '');
    setEditSubjects(teacher?.subjects || '');
    setEditPosition(teacher?.position || 'Преподаватель');
    setEditRoom(teacher?.room || '');
    setEditInfo(teacher?.info || '');
    setEditPhoto(teacher?.photoUri || '');
    setEditorOpen(true);
  };

  const handleSaveTeacher = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editName.trim()) return;
    const res = await adminRequest('teacher', {
      action: 'upsert',
      id: editId,
      teacher: {
        fullName: editName.trim(),
        subjects: editSubjects.trim(),
        position: editPosition.trim() || 'Преподаватель',
        room: editRoom.trim(),
        info: editInfo.trim(),
        photoUri: editPhoto,
        tags: [],
      },
    });
    if (res.ok) {
      showToast('Данные преподавателя сохранены!', 'success');
      setEditorOpen(false);
    }
  };

  if (selectedTeacher) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <button
              type="button"
              className="hbk-btn-secondary"
              aria-label="Назад к списку"
              onClick={() => setSelectedTeacherId(null)}
              style={{ minHeight: 40, width: 40, padding: 0 }}
            >
              <ArrowLeft size={18} />
            </button>
            <h1 style={{ margin: 0, fontSize: 19, fontWeight: 800 }}>Преподаватель</h1>
          </div>

          {permissions.canManageTeachersAndGroups && (
            <div style={{ display: 'flex', gap: 6 }}>
              <button
                type="button"
                className="hbk-btn-secondary"
                onClick={() => openEditor(selectedTeacher)}
                style={{ minHeight: 36, padding: '4px 12px', fontSize: 12 }}
              >
                Изменить
              </button>
              <button
                type="button"
                className="hbk-btn-secondary"
                aria-label="Удалить"
                onClick={async () => {
                  const res = await adminRequest('teacher', {
                    action: 'delete',
                    id: selectedTeacher.id,
                  });
                  if (res.ok) setSelectedTeacherId(null);
                }}
                style={{ minHeight: 36, width: 36, padding: 0, color: '#EF4444' }}
              >
                <Trash2 size={15} />
              </button>
            </div>
          )}
        </div>

        {/* Teacher Card */}
        <div className="hbk-card" style={{ display: 'flex', gap: 14, alignItems: 'center' }}>
          <AvatarRenderer
            src={selectedTeacher.photoUri}
            name={selectedTeacher.fullName}
            size={68}
            shape="squircle"
          />
          <div style={{ minWidth: 0, flex: 1 }}>
            <h2 style={{ margin: 0, fontSize: 18, fontWeight: 800 }}>
              {selectedTeacher.fullName}
            </h2>
            <div style={{ fontSize: 13, color: 'var(--accent)', fontWeight: 600, marginTop: 2 }}>
              {selectedTeacher.position}
            </div>
            {selectedTeacher.subjects && (
              <div style={{ fontSize: 12.5, color: 'var(--text-secondary)', marginTop: 4 }}>
                Предметы: {selectedTeacher.subjects}
              </div>
            )}
            {selectedTeacher.room && (
              <div style={{ fontSize: 12.5, color: 'var(--text-secondary)', marginTop: 2 }}>
                Кабинет: {selectedTeacher.room}
              </div>
            )}
          </div>
        </div>

        {selectedTeacher.info && (
          <div className="hbk-card">
            <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 6 }}>О преподавателе</div>
            <p style={{ margin: 0, fontSize: 13.5, color: 'var(--text-secondary)', lineHeight: 1.5 }}>
              {selectedTeacher.info}
            </p>
          </div>
        )}

        {/* Rating Summary & Breakdown */}
        <div className="hbk-card">
          <div style={{ display: 'flex', alignItems: 'center', gap: 16 }}>
            <div style={{ textAlign: 'center', minWidth: 74 }}>
              <div style={{ fontSize: 30, fontWeight: 800 }}>
                {selectedTeacher.averageRating.toFixed(1)}
              </div>
              <div style={{ fontSize: 11.5, color: 'var(--text-secondary)' }}>
                {selectedTeacher.ratingsCount} оценок
              </div>
            </div>

            <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 4 }}>
              {[5, 4, 3, 2, 1].map((star) => {
                const count = selectedTeacher.starCounts?.[String(star)] || 0;
                const pct =
                  selectedTeacher.ratingsCount > 0
                    ? Math.round((count / selectedTeacher.ratingsCount) * 100)
                    : 0;
                return (
                  <div key={star} style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 11 }}>
                    <span style={{ width: 14 }}>{star}★</span>
                    <div
                      style={{
                        flex: 1,
                        height: 6,
                        borderRadius: 999,
                        background: 'var(--bg-surface-variant)',
                        overflow: 'hidden',
                      }}
                    >
                      <div style={{ width: `${pct}%`, height: '100%', background: '#FACC15' }} />
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        </div>

        {/* Review Composer */}
        <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontSize: 14, fontWeight: 700 }}>Оставить отзыв</div>
          <div style={{ display: 'flex', gap: 6 }}>
            {[1, 2, 3, 4, 5].map((star) => (
              <button
                key={star}
                type="button"
                onClick={() => {
                  haptic('selection');
                  setMyRating(star);
                }}
                style={{
                  background: 'transparent',
                  border: 'none',
                  padding: 4,
                  color: star <= myRating ? '#FACC15' : 'var(--text-secondary)',
                }}
              >
                <Star size={24} fill={star <= myRating ? '#FACC15' : 'none'} />
              </button>
            ))}
          </div>
          <textarea
            className="hbk-input"
            rows={3}
            placeholder="Ваш отзыв (отображается с вашим именем и аватаром)..."
            value={myComment}
            onChange={(e) => setMyComment(e.target.value)}
            style={{ minHeight: 76, resize: 'vertical' }}
          />
          <button
            type="button"
            className="hbk-btn-primary"
            onClick={async () => {
              const ok = await submitTeacherReview(
                selectedTeacher.id,
                myRating,
                myComment
              );
              if (ok) setMyComment('');
            }}
          >
            Отправить отзыв
          </button>
        </div>

        {/* Non-Anonymous Reviews List (Clickable Author Avatar & Name -> PublicProfileScreen) */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {reviews.map((rev) => (
            <div key={rev.id} className="hbk-card-compact">
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  gap: 8,
                  marginBottom: 6,
                }}
              >
                <div
                  style={{ display: 'flex', alignItems: 'center', gap: 8, cursor: 'pointer' }}
                  onClick={() => onOpenPublicProfile(rev.authorId)}
                >
                  <AvatarRenderer
                    src={rev.authorAvatarId}
                    name={rev.authorName}
                    size={34}
                  />
                  <div>
                    <div style={{ fontSize: 13.5, fontWeight: 700, color: 'var(--accent)' }}>
                      {rev.authorName}
                    </div>
                    <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                      {formatRelativeTimeRu(rev.updatedAtEpochMs)}
                    </div>
                  </div>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <span className="hbk-pill" style={{ fontSize: 12, color: '#FACC15' }}>
                    {rev.rating} ★
                  </span>
                  <button
                    type="button"
                    aria-label="Пожаловаться на отзыв"
                    onClick={() =>
                      void submitUserReport({
                        targetType: 'teacher_review',
                        targetId: rev.id,
                        targetLabel: `${selectedTeacher.fullName}: отзыв ${rev.authorName}`,
                        reason: 'Нарушение правил в отзыве',
                      })
                    }
                    style={{
                      background: 'transparent',
                      border: 'none',
                      color: 'var(--text-secondary)',
                      padding: 4,
                    }}
                  >
                    <Flag size={14} />
                  </button>
                </div>
              </div>
              {rev.comment && (
                <p style={{ margin: 0, fontSize: 13, lineHeight: 1.45 }}>{rev.comment}</p>
              )}
            </div>
          ))}
        </div>
      </div>
    );
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}>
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
          <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Преподаватели</h1>
        </div>

        {permissions.canManageTeachersAndGroups && (
          <button
            type="button"
            className="hbk-btn-primary"
            onClick={() => openEditor()}
            style={{ minHeight: 38, padding: '6px 14px', fontSize: 13 }}
          >
            <Plus size={15} />
            <span>Добавить</span>
          </button>
        )}
      </div>

      {/* Search Only (no filter pills per spec) */}
      <div style={{ position: 'relative' }}>
        <Search
          size={17}
          color="var(--text-secondary)"
          style={{ position: 'absolute', left: 14, top: 14 }}
        />
        <input
          className="hbk-input"
          style={{ paddingLeft: 40 }}
          placeholder="Поиск преподавателя или предмета..."
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
      </div>

      {filteredTeachers.length === 0 ? (
        <div className="hbk-card" style={{ textAlign: 'center', padding: 30, color: 'var(--text-secondary)' }}>
          Список преподавателей пуст.
        </div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {filteredTeachers.map((t) => (
            <button
              key={t.id}
              type="button"
              className="hbk-card-compact"
              onClick={() => {
                haptic('selection');
                setSelectedTeacherId(t.id);
              }}
              style={{
                textAlign: 'left',
                display: 'flex',
                alignItems: 'center',
                gap: 12,
              }}
            >
              <AvatarRenderer src={t.photoUri} name={t.fullName} size={50} shape="squircle" />
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontSize: 15, fontWeight: 800 }}>{t.fullName}</div>
                <div
                  style={{
                    fontSize: 12,
                    color: 'var(--text-secondary)',
                    overflow: 'hidden',
                    textOverflow: 'ellipsis',
                    whiteSpace: 'nowrap',
                  }}
                >
                  {t.subjects || t.position}
                </div>
              </div>
              <span className="hbk-pill" style={{ color: '#FACC15', fontSize: 12 }}>
                <Star size={12} fill="#FACC15" />
                <span>{t.averageRating > 0 ? t.averageRating.toFixed(1) : '—'}</span>
              </span>
            </button>
          ))}
        </div>
      )}

      {editorOpen && (
        <div className="hbk-modal-backdrop" onClick={() => setEditorOpen(false)}>
          <form
            className="hbk-modal-sheet"
            onClick={(e) => e.stopPropagation()}
            onSubmit={handleSaveTeacher}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
              <h2 style={{ margin: 0, fontSize: 18, fontWeight: 800 }}>Преподаватель</h2>
              <button
                type="button"
                className="hbk-btn-secondary"
                onClick={() => setEditorOpen(false)}
                style={{ minHeight: 36, width: 36, padding: 0 }}
              >
                <X size={16} />
              </button>
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              <input
                className="hbk-input"
                placeholder="ФИО полностью"
                value={editName}
                onChange={(e) => setEditName(e.target.value)}
                required
              />
              <input
                className="hbk-input"
                placeholder="Должность"
                value={editPosition}
                onChange={(e) => setEditPosition(e.target.value)}
              />
              <input
                className="hbk-input"
                placeholder="Предметы (через запятую)"
                value={editSubjects}
                onChange={(e) => setEditSubjects(e.target.value)}
              />
              <input
                className="hbk-input"
                placeholder="Кабинет"
                value={editRoom}
                onChange={(e) => setEditRoom(e.target.value)}
              />
              <textarea
                className="hbk-input"
                rows={3}
                placeholder="Краткая информация..."
                value={editInfo}
                onChange={(e) => setEditInfo(e.target.value)}
              />
              <label className="hbk-btn-secondary" style={{ cursor: 'pointer' }}>
                <span>{editPhoto ? 'Обновить фото' : 'Загрузить фото'}</span>
                <input
                  type="file"
                  accept="image/*"
                  hidden
                  onChange={async (e) => {
                    const file = e.target.files?.[0];
                    if (!file) return;
                    const url = await uploadMediaFile(file, 'teachers');
                    setEditPhoto(url);
                  }}
                />
              </label>
              <button type="submit" className="hbk-btn-primary">
                Сохранить
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
};
