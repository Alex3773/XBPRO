import React from 'react';
import { ArrowLeft, Bell, CheckCheck } from 'lucide-react';
import { formatRelativeTimeRu } from '../data/scheduleEngine';
import { useHbk } from '../services/hbkStore';

interface NotificationsScreenProps {
  onBack: () => void;
}

export const NotificationsScreen: React.FC<NotificationsScreenProps> = ({
  onBack,
}) => {
  const {
    notifications,
    userProfile,
    markNotificationRead,
    markAllNotificationsRead,
    unreadNotificationsCount,
  } = useHbk();

  const readSet = new Set(userProfile?.readNotificationIds || []);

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
          <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>
            Уведомления
          </h1>
        </div>

        {unreadNotificationsCount > 0 && (
          <button
            type="button"
            className="hbk-btn-secondary"
            onClick={() => void markAllNotificationsRead()}
            style={{ minHeight: 36, padding: '6px 12px', fontSize: 12 }}
          >
            <CheckCheck size={15} />
            <span>Прочитать все</span>
          </button>
        )}
      </div>

      {notifications.length === 0 ? (
        <div className="hbk-card" style={{ textAlign: 'center', padding: 32, color: 'var(--text-secondary)' }}>
          <Bell size={28} style={{ marginBottom: 8, opacity: 0.6 }} />
          <div>Уведомлений пока нет.</div>
        </div>
      ) : (
        notifications.map((n) => {
          const isRead = readSet.has(n.id);
          return (
            <div
              key={n.id}
              className="hbk-card-compact"
              onClick={() => void markNotificationRead(n.id)}
              style={{
                cursor: 'pointer',
                borderColor: !isRead ? 'var(--accent)' : 'var(--border-color)',
                opacity: isRead ? 0.78 : 1,
              }}
            >
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 4 }}>
                <span style={{ fontSize: 14.5, fontWeight: 800 }}>{n.title}</span>
                {!isRead && (
                  <span
                    style={{
                      width: 8,
                      height: 8,
                      borderRadius: '50%',
                      background: 'var(--accent)',
                    }}
                  />
                )}
              </div>
              <p style={{ margin: 0, fontSize: 13, color: 'var(--text-secondary)', lineHeight: 1.45 }}>
                {n.message}
              </p>
              <div style={{ fontSize: 11, color: 'var(--text-secondary)', marginTop: 6 }}>
                {n.senderName ? `${n.senderName} • ` : ''}
                {formatRelativeTimeRu(n.createdAtEpochMs)}
              </div>
            </div>
          );
        })
      )}
    </div>
  );
};
