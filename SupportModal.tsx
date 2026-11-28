import React, { useState } from 'react';
import {
  ArrowLeft,
  LifeBuoy,
  LogOut,
  Send,
} from 'lucide-react';
import { COLLEGE_FULL_NAME, COLLEGE_SHORT_NAME } from '../data/models';
import { useHbk } from '../services/hbkStore';

interface SupportModalProps {
  onBack: () => void;
}

export const SupportModal: React.FC<SupportModalProps> = ({ onBack }) => {
  const {
    supportTickets,
    submitSupportTicket,
    linkTelegramWithGoogle,
    unlinkTelegram,
    firebaseUser,
    signOutUser,
    haptic,
  } = useHbk();

  const [category, setCategory] = useState('Технический вопрос');
  const [subject, setSubject] = useState('');
  const [message, setMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const myUid = firebaseUser?.uid || '';
  const myTickets = supportTickets.filter((t) => t.userUid === myUid);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!subject.trim() || !message.trim()) return;
    setSubmitting(true);
    haptic('medium');
    const ok = await submitSupportTicket({
      category,
      subject: subject.trim(),
      message: message.trim(),
    });
    setSubmitting(false);
    if (ok) {
      setSubject('');
      setMessage('');
    }
  };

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
        <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Поддержка</h1>
      </div>

      <form className="hbk-card" onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 4 }}>
          <LifeBuoy size={18} color="var(--accent)" />
          <span style={{ fontSize: 14.5, fontWeight: 800 }}>Создать обращение</span>
        </div>

        <select
          className="hbk-input"
          value={category}
          onChange={(e) => setCategory(e.target.value)}
        >
          {['Технический вопрос', 'Расписание и замены', 'Пропуск и UID', 'Предложение'].map((c) => (
            <option key={c} value={c} style={{ background: 'var(--bg-surface)' }}>
              {c}
            </option>
          ))}
        </select>

        <input
          className="hbk-input"
          placeholder="Тема обращения"
          value={subject}
          onChange={(e) => setSubject(e.target.value)}
          required
        />

        <textarea
          className="hbk-input"
          rows={3}
          placeholder="Опишите ваш вопрос или проблему..."
          value={message}
          onChange={(e) => setMessage(e.target.value)}
          style={{ minHeight: 80, resize: 'vertical' }}
          required
        />

        <button type="submit" className="hbk-btn-primary" disabled={submitting}>
          <Send size={16} />
          <span>{submitting ? 'Отправка...' : 'Отправить в поддержку'}</span>
        </button>
      </form>

      {/* Account Links */}
      <div className="hbk-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        <div style={{ fontSize: 14, fontWeight: 800 }}>Связка аккаунтов</div>
        <div style={{ fontSize: 12.5, color: 'var(--text-secondary)' }}>
          Вы можете привязать свой Telegram к Google-профилю для синхронизации расписания на всех устройствах.
        </div>
        <div style={{ display: 'flex', gap: 8 }}>
          <button
            type="button"
            className="hbk-btn-secondary"
            onClick={() => void linkTelegramWithGoogle()}
          >
            Привязать Telegram
          </button>
          <button
            type="button"
            className="hbk-btn-secondary"
            onClick={() => void unlinkTelegram()}
          >
            Отвязать
          </button>
        </div>
      </div>

      {/* Logout */}
      <button
        type="button"
        className="hbk-btn-secondary"
        onClick={() => void signOutUser()}
        style={{ color: '#EF4444', borderColor: 'rgba(239, 68, 68, 0.35)' }}
      >
        <LogOut size={16} />
        <span>Выйти из учётной записи</span>
      </button>

      {/* My Tickets History */}
      {myTickets.length > 0 && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          <div style={{ fontSize: 13, fontWeight: 700, color: 'var(--text-secondary)' }}>
            Мои обращения
          </div>
          {myTickets.map((t) => (
            <div key={t.id} className="hbk-card-compact">
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
                <span style={{ fontSize: 14, fontWeight: 700 }}>{t.subject}</span>
                <span
                  style={{
                    fontSize: 11,
                    fontWeight: 700,
                    color: t.status === 'answered' ? '#22C55E' : '#FACC15',
                  }}
                >
                  {t.status === 'answered' ? 'Отвечено' : 'Открыто'}
                </span>
              </div>
              <p style={{ margin: 0, fontSize: 13, color: 'var(--text-secondary)' }}>
                {t.message}
              </p>
              {t.adminReply && (
                <div
                  style={{
                    marginTop: 8,
                    padding: 10,
                    borderRadius: 10,
                    background: 'var(--accent-soft)',
                    fontSize: 12.5,
                  }}
                >
                  <strong>Ответ поддержки:</strong> {t.adminReply}
                </div>
              )}
            </div>
          ))}
        </div>
      )}

      <div style={{ textAlign: 'center', fontSize: 11, color: 'var(--text-secondary)', padding: '10px 0' }}>
        {COLLEGE_SHORT_NAME} • {COLLEGE_FULL_NAME} • v2.5.12
      </div>
    </div>
  );
};
