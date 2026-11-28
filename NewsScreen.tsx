import React, { useEffect, useMemo, useState } from 'react';
import {
  CheckSquare,
  ExternalLink,
  Flag,
  Heart,
  MessageCircle,
  Pin,
  Plus,
  Search,
  Send,
  Trash2,
  X,
} from 'lucide-react';
import { AvatarRenderer } from '../components/AvatarRenderer';
import { MediaLightbox } from '../components/MediaLightbox';
import { LockedSectionView } from '../components/StateOverlays';
import type { NewsComment, NewsPost } from '../data/models';
import { formatRelativeTimeRu } from '../data/scheduleEngine';
import { useHbk } from '../services/hbkStore';
import { openExternalUrl } from '../telegram/webapp';

interface NewsScreenProps {
  onOpenPublicProfile: (uid: string) => void;
}

const CATEGORIES = ['Все', 'Колледж', 'Мероприятия', 'Учёба', 'Спорт'];

function extractYoutubeId(url?: string): string | null {
  if (!url) return null;
  const m = /(?:youtube\.com\/(?:watch\?v=|shorts\/)|youtu\.be\/)([a-zA-Z0-9_-]{6,})/.exec(url);
  return m ? m[1] : null;
}

export const NewsScreen: React.FC<NewsScreenProps> = ({
  onOpenPublicProfile,
}) => {
  const {
    newsPosts,
    firebaseUser,
    permissions,
    sectionsAccess,
    toggleNewsLike,
    voteNewsPoll,
    toggleNewsRsvp,
    subscribeNewsComments,
    addNewsComment,
    adminRequest,
    uploadMediaFile,
    submitUserReport,
    haptic,
    showToast,
  } = useHbk();

  const [category, setCategory] = useState('Все');
  const [search, setSearch] = useState('');
  const [expandedCommentsPostId, setExpandedCommentsPostId] = useState<string | null>(null);
  const [comments, setComments] = useState<NewsComment[]>([]);
  const [commentText, setCommentText] = useState('');
  const [lightbox, setLightbox] = useState<{ url: string; isVideo?: boolean } | null>(null);
  const [quizAnswers, setQuizAnswers] = useState<Record<string, number>>({});
  const [checklistState, setChecklistState] = useState<Record<string, boolean>>({});

  // Quick Post Composer (for Admins/Moderators)
  const [composerOpen, setComposerOpen] = useState(false);
  const [newTitle, setNewTitle] = useState('');
  const [newBody, setNewBody] = useState('');
  const [newCategory, setNewCategory] = useState('Колледж');
  const [newImages, setNewImages] = useState<string[]>([]);
  const [newYoutube, setNewYoutube] = useState('');
  const [newPollQuestion, setNewPollQuestion] = useState('');
  const [newPollOptions, setNewPollOptions] = useState('');
  const [newPinned, setNewPinned] = useState(false);
  const [savingPost, setSavingPost] = useState(false);

  const isLocked =
    sectionsAccess.lockedSections.includes('news') &&
    !permissions.canManageMaintenanceAndLocks;

  useEffect(() => {
    if (!expandedCommentsPostId) {
      setComments([]);
      return;
    }
    return subscribeNewsComments(expandedCommentsPostId, setComments);
  }, [expandedCommentsPostId, subscribeNewsComments]);

  const filteredPosts = useMemo(() => {
    const q = search.trim().toLowerCase();
    return newsPosts
      .filter((p) => category === 'Все' || p.category === category)
      .filter(
        (p) =>
          !q ||
          p.title.toLowerCase().includes(q) ||
          p.body.toLowerCase().includes(q)
      );
  }, [category, newsPosts, search]);

  const handleUploadNewsPhoto = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const url = await uploadMediaFile(file, 'news');
    setNewImages((prev) => [...prev, url].slice(0, 6));
    e.target.value = '';
  };

  const handlePublishPost = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newTitle.trim() || !newBody.trim()) return;
    setSavingPost(true);
    const id = `news_${Date.now()}`;
    const pollLines = newPollOptions
      .split('\n')
      .map((x) => x.trim())
      .filter(Boolean);

    const post: Partial<NewsPost> = {
      id,
      title: newTitle.trim(),
      body: newBody.trim(),
      category: newCategory,
      imageUrls: newImages,
      youtubeUrl: newYoutube.trim() || undefined,
      authorUid: firebaseUser?.uid || '',
      authorName: 'Администрация',
      likedByUids: [],
      commentsCount: 0,
      isPinned: newPinned,
      createdAtEpochMs: Date.now(),
      poll:
        newPollQuestion.trim() && pollLines.length >= 2
          ? {
              question: newPollQuestion.trim(),
              options: pollLines.map((text, idx) => ({
                id: `opt_${idx}`,
                text,
                voterUids: [],
              })),
            }
          : null,
    };

    const res = await adminRequest('news', { action: 'upsert', id, post });
    setSavingPost(false);
    if (res.ok) {
      showToast('Новость опубликована!', 'success');
      setComposerOpen(false);
      setNewTitle('');
      setNewBody('');
      setNewImages([]);
      setNewYoutube('');
      setNewPollQuestion('');
      setNewPollOptions('');
      setNewPinned(false);
    }
  };

  if (isLocked) {
    return (
      <LockedSectionView
        sectionTitle="Новости"
        message={sectionsAccess.message}
      />
    );
  }

  const uid = firebaseUser?.uid || '';

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 10,
        }}
      >
        <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Новости</h1>
        {permissions.canManageNewsAndSubstitutions && (
          <button
            type="button"
            className="hbk-btn-primary"
            style={{ minHeight: 38, padding: '6px 14px', fontSize: 13 }}
            onClick={() => setComposerOpen(true)}
          >
            <Plus size={16} />
            <span>Опубликовать</span>
          </button>
        )}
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
          placeholder="Поиск новостей..."
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
      </div>

      {/* Category Chips */}
      <div style={{ display: 'flex', gap: 8, overflowX: 'auto', paddingBottom: 2 }}>
        {CATEGORIES.map((cat) => {
          const active = category === cat;
          return (
            <button
              key={cat}
              type="button"
              onClick={() => {
                haptic('selection');
                setCategory(cat);
              }}
              style={{
                minHeight: 36,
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
              {cat}
            </button>
          );
        })}
      </div>

      {/* News List */}
      {filteredPosts.length === 0 ? (
        <div className="hbk-card" style={{ textAlign: 'center', padding: 32, color: 'var(--text-secondary)' }}>
          Пока нет опубликованных новостей.
        </div>
      ) : (
        filteredPosts.map((post) => {
          const liked = post.likedByUids.includes(uid);
          const ytId = extractYoutubeId(post.youtubeUrl);
          const totalVotes =
            post.poll?.options.reduce((s, o) => s + o.voterUids.length, 0) || 0;

          return (
            <article key={post.id} className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              {/* Post Header */}
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <span className="hbk-pill" style={{ fontSize: 11 }}>{post.category}</span>
                  {post.isPinned && (
                    <span className="hbk-pill" style={{ fontSize: 11, color: '#FACC15' }}>
                      <Pin size={12} /> Закреплено
                    </span>
                  )}
                </div>
                <span style={{ fontSize: 11.5, color: 'var(--text-secondary)' }}>
                  {formatRelativeTimeRu(post.createdAtEpochMs)}
                </span>
              </div>

              <div>
                <h2 style={{ margin: '0 0 6px', fontSize: 17, fontWeight: 800, lineHeight: 1.3 }}>
                  {post.title}
                </h2>
                <p style={{ margin: 0, fontSize: 14, lineHeight: 1.5, color: 'var(--text-secondary)', whiteSpace: 'pre-wrap' }}>
                  {post.body}
                </p>
              </div>

              {/* Images */}
              {post.imageUrls.length > 0 && (
                <div
                  style={{
                    display: 'grid',
                    gridTemplateColumns: post.imageUrls.length === 1 ? '1fr' : 'repeat(2, 1fr)',
                    gap: 8,
                  }}
                >
                  {post.imageUrls.map((url, idx) => (
                    <img
                      key={idx}
                      src={url}
                      alt={`${post.title} фото ${idx + 1}`}
                      onClick={() => setLightbox({ url })}
                      style={{
                        width: '100%',
                        maxHeight: post.imageUrls.length === 1 ? 300 : 160,
                        objectFit: 'cover',
                        borderRadius: 14,
                        cursor: 'pointer',
                        border: '1px solid var(--border-color)',
                      }}
                    />
                  ))}
                </div>
              )}

              {/* Video */}
              {post.videoUrl && (
                <video
                  src={post.videoUrl}
                  controls
                  style={{ width: '100%', borderRadius: 14, maxHeight: 280 }}
                />
              )}

              {/* YouTube */}
              {ytId && (
                <div style={{ borderRadius: 14, overflow: 'hidden', aspectRatio: '16/9' }}>
                  <iframe
                    width="100%"
                    height="100%"
                    src={`https://www.youtube.com/embed/${ytId}`}
                    title={post.title}
                    allowFullScreen
                    style={{ border: 'none' }}
                  />
                </div>
              )}

              {/* External Link */}
              {post.linkUrl && (
                <button
                  type="button"
                  className="hbk-btn-secondary"
                  onClick={() => openExternalUrl(post.linkUrl!)}
                >
                  <ExternalLink size={15} />
                  <span>{post.linkLabel || 'Открыть ссылку'}</span>
                </button>
              )}

              {/* Poll */}
              {post.poll && (
                <div className="hbk-card-compact" style={{ background: 'var(--bg-surface-variant)' }}>
                  <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 8 }}>
                    {post.poll.question}
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                    {post.poll.options.map((opt) => {
                      const voted = opt.voterUids.includes(uid);
                      const pct =
                        totalVotes > 0
                          ? Math.round((opt.voterUids.length / totalVotes) * 100)
                          : 0;
                      return (
                        <button
                          key={opt.id}
                          type="button"
                          onClick={() => {
                            haptic('selection');
                            void voteNewsPoll(post.id, opt.id);
                          }}
                          style={{
                            position: 'relative',
                            overflow: 'hidden',
                            minHeight: 40,
                            padding: '8px 12px',
                            borderRadius: 12,
                            border: `1px solid ${voted ? 'var(--accent)' : 'var(--border-color)'}`,
                            background: 'var(--bg-card)',
                            color: 'var(--text-primary)',
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'space-between',
                            textAlign: 'left',
                            fontSize: 13,
                          }}
                        >
                          <span
                            style={{
                              position: 'absolute',
                              inset: 0,
                              width: `${pct}%`,
                              background: 'var(--accent-soft)',
                              transition: 'width 0.3s ease',
                            }}
                          />
                          <span style={{ position: 'relative', zIndex: 1, fontWeight: voted ? 700 : 500 }}>
                            {opt.text}
                          </span>
                          <span style={{ position: 'relative', zIndex: 1, fontSize: 12, fontWeight: 700 }}>
                            {pct}%
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}

              {/* Mini-app widgets inside News */}
              {post.miniApp && post.miniApp.kind !== 'none' && (
                <div className="hbk-card-compact" style={{ background: 'var(--bg-surface-variant)' }}>
                  <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 8 }}>
                    {post.miniApp.title}
                  </div>

                  {post.miniApp.kind === 'event_rsvp' && (
                    <button
                      type="button"
                      className={
                        post.miniApp.rsvpUids?.includes(uid)
                          ? 'hbk-btn-secondary'
                          : 'hbk-btn-primary'
                      }
                      onClick={() => void toggleNewsRsvp(post.id)}
                    >
                      {post.miniApp.rsvpUids?.includes(uid)
                        ? `Вы записаны (${post.miniApp.rsvpUids?.length || 0})`
                        : `Участвую (${post.miniApp.rsvpUids?.length || 0})`}
                    </button>
                  )}

                  {post.miniApp.kind === 'checklist' &&
                    post.miniApp.items?.map((item, i) => {
                      const key = `${post.id}_chk_${i}`;
                      const done = Boolean(checklistState[key]);
                      return (
                        <button
                          key={key}
                          type="button"
                          onClick={() =>
                            setChecklistState((s) => ({ ...s, [key]: !done }))
                          }
                          style={{
                            width: '100%',
                            display: 'flex',
                            alignItems: 'center',
                            gap: 8,
                            padding: '6px 4px',
                            background: 'transparent',
                            border: 'none',
                            color: done ? 'var(--text-secondary)' : 'var(--text-primary)',
                            textDecoration: done ? 'line-through' : 'none',
                            textAlign: 'left',
                            fontSize: 13,
                          }}
                        >
                          <CheckSquare size={16} color={done ? 'var(--accent)' : 'var(--text-secondary)'} />
                          <span>{item}</span>
                        </button>
                      );
                    })}

                  {post.miniApp.kind === 'quiz' && (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                      <div style={{ fontSize: 13 }}>{post.miniApp.question}</div>
                      {post.miniApp.answers?.map((ans, idx) => {
                        const picked = quizAnswers[post.id];
                        const isPicked = picked === idx;
                        const isCorrect = idx === post.miniApp?.correctIndex;
                        return (
                          <button
                            key={idx}
                            type="button"
                            className="hbk-btn-secondary"
                            style={{
                              justifyContent: 'flex-start',
                              borderColor:
                                picked !== undefined && isCorrect
                                  ? '#22C55E'
                                  : isPicked
                                    ? '#EF4444'
                                    : 'var(--border-color)',
                            }}
                            onClick={() =>
                              setQuizAnswers((q) => ({ ...q, [post.id]: idx }))
                            }
                          >
                            {ans}
                          </button>
                        );
                      })}
                    </div>
                  )}
                </div>
              )}

              {/* Actions Footer */}
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  paddingTop: 6,
                  borderTop: '1px solid var(--border-color)',
                }}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                  <button
                    type="button"
                    className="hbk-btn-secondary"
                    onClick={() => {
                      haptic('selection');
                      void toggleNewsLike(post.id);
                    }}
                    style={{
                      minHeight: 36,
                      padding: '5px 12px',
                      color: liked ? '#FB7185' : 'var(--text-primary)',
                      borderColor: liked ? '#FB718566' : 'var(--border-color)',
                    }}
                  >
                    <Heart size={15} fill={liked ? '#FB7185' : 'none'} />
                    <span>{post.likedByUids.length}</span>
                  </button>

                  <button
                    type="button"
                    className="hbk-btn-secondary"
                    onClick={() =>
                      setExpandedCommentsPostId((cur) =>
                        cur === post.id ? null : post.id
                      )
                    }
                    style={{ minHeight: 36, padding: '5px 12px' }}
                  >
                    <MessageCircle size={15} />
                    <span>{post.commentsCount || 0}</span>
                  </button>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                  <button
                    type="button"
                    className="hbk-btn-secondary"
                    aria-label="Пожаловаться"
                    onClick={() => {
                      void submitUserReport({
                        targetType: 'news',
                        targetId: post.id,
                        targetLabel: post.title,
                        reason: 'Жалоба на публикацию в ленте новостей',
                      });
                    }}
                    style={{ minHeight: 36, width: 36, padding: 0 }}
                  >
                    <Flag size={14} />
                  </button>

                  {permissions.canManageNewsAndSubstitutions && (
                    <button
                      type="button"
                      className="hbk-btn-secondary"
                      aria-label="Удалить новость"
                      onClick={() => {
                        void adminRequest('news', { action: 'delete', id: post.id });
                      }}
                      style={{ minHeight: 36, width: 36, padding: 0, color: '#F87171' }}
                    >
                      <Trash2 size={14} />
                    </button>
                  )}
                </div>
              </div>

              {/* Comments Drawer */}
              {expandedCommentsPostId === post.id && (
                <div
                  style={{
                    paddingTop: 10,
                    borderTop: '1px solid var(--border-color)',
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 8,
                  }}
                >
                  {comments.map((c) => (
                    <div
                      key={c.id}
                      style={{ display: 'flex', alignItems: 'flex-start', gap: 8 }}
                    >
                      <AvatarRenderer
                        src={c.authorAvatarId}
                        name={c.authorName}
                        size={30}
                        onClick={() => onOpenPublicProfile(c.authorId)}
                      />
                      <div
                        style={{
                          flex: 1,
                          background: 'var(--bg-surface-variant)',
                          borderRadius: 12,
                          padding: '7px 10px',
                        }}
                      >
                        <button
                          type="button"
                          onClick={() => onOpenPublicProfile(c.authorId)}
                          style={{
                            background: 'transparent',
                            border: 'none',
                            padding: 0,
                            fontWeight: 700,
                            fontSize: 12.5,
                            color: 'var(--accent)',
                          }}
                        >
                          {c.authorName}
                        </button>
                        <div style={{ fontSize: 13, marginTop: 2 }}>{c.text}</div>
                      </div>
                    </div>
                  ))}

                  <div style={{ display: 'flex', gap: 8, marginTop: 4 }}>
                    <input
                      className="hbk-input"
                      placeholder="Написать комментарий..."
                      value={commentText}
                      onChange={(e) => setCommentText(e.target.value)}
                    />
                    <button
                      type="button"
                      className="hbk-btn-primary"
                      aria-label="Отправить комментарий"
                      style={{ minHeight: 44, width: 46, padding: 0 }}
                      onClick={async () => {
                        if (!commentText.trim()) return;
                        const ok = await addNewsComment(post.id, commentText);
                        if (ok) setCommentText('');
                      }}
                    >
                      <Send size={16} />
                    </button>
                  </div>
                </div>
              )}
            </article>
          );
        })
      )}

      {/* Composer Modal */}
      {composerOpen && (
        <div className="hbk-modal-backdrop" onClick={() => setComposerOpen(false)}>
          <form
            className="hbk-modal-sheet"
            onClick={(e) => e.stopPropagation()}
            onSubmit={handlePublishPost}
          >
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 14 }}>
              <h2 style={{ margin: 0, fontSize: 18, fontWeight: 800 }}>Новая публикация</h2>
              <button
                type="button"
                className="hbk-btn-secondary"
                onClick={() => setComposerOpen(false)}
                style={{ minHeight: 36, width: 36, padding: 0 }}
              >
                <X size={16} />
              </button>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              <input
                className="hbk-input"
                placeholder="Заголовок новости"
                value={newTitle}
                onChange={(e) => setNewTitle(e.target.value)}
                required
              />
              <select
                className="hbk-input"
                value={newCategory}
                onChange={(e) => setNewCategory(e.target.value)}
              >
                {CATEGORIES.filter((c) => c !== 'Все').map((c) => (
                  <option key={c} value={c} style={{ background: 'var(--bg-surface)' }}>
                    {c}
                  </option>
                ))}
              </select>
              <textarea
                className="hbk-input"
                rows={4}
                placeholder="Текст публикации..."
                value={newBody}
                onChange={(e) => setNewBody(e.target.value)}
                style={{ minHeight: 100, resize: 'vertical' }}
                required
              />
              <input
                className="hbk-input"
                placeholder="Ссылка на YouTube (необязательно)"
                value={newYoutube}
                onChange={(e) => setNewYoutube(e.target.value)}
              />
              <input
                className="hbk-input"
                placeholder="Вопрос опроса (необязательно)"
                value={newPollQuestion}
                onChange={(e) => setNewPollQuestion(e.target.value)}
              />
              {newPollQuestion.trim() && (
                <textarea
                  className="hbk-input"
                  rows={3}
                  placeholder="Варианты ответа (каждый с новой строки)"
                  value={newPollOptions}
                  onChange={(e) => setNewPollOptions(e.target.value)}
                />
              )}

              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <label className="hbk-btn-secondary" style={{ cursor: 'pointer' }}>
                  <Plus size={15} />
                  <span>Фото ({newImages.length}/6)</span>
                  <input type="file" accept="image/*" hidden onChange={handleUploadNewsPhoto} />
                </label>

                <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13 }}>
                  <input
                    type="checkbox"
                    checked={newPinned}
                    onChange={(e) => setNewPinned(e.target.checked)}
                  />
                  <span>Закрепить</span>
                </label>
              </div>

              <button
                type="submit"
                className="hbk-btn-primary"
                disabled={savingPost}
              >
                {savingPost ? 'Публикация...' : 'Опубликовать'}
              </button>
            </div>
          </form>
        </div>
      )}

      {lightbox && (
        <MediaLightbox
          url={lightbox.url}
          isVideo={lightbox.isVideo}
          onClose={() => setLightbox(null)}
        />
      )}
    </div>
  );
};
