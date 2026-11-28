import React, { useState } from 'react';
import { ArrowLeft, Music, Plus, Radio, Trash2, Upload } from 'lucide-react';
import { useHbk } from '../services/hbkStore';

interface AdminRadioEditorProps {
  onBack: () => void;
}

export const AdminRadioEditor: React.FC<AdminRadioEditorProps> = ({ onBack }) => {
  const {
    currentRadioSong,
    effectiveRole,
    adminRequest,
    uploadMediaFile,
    showToast,
  } = useHbk();

  const isOwner = effectiveRole === 'owner';
  const [title, setTitle] = useState('');
  const [artist, setArtist] = useState('');
  const [audioUrl, setAudioUrl] = useState('');
  const [uploading, setUploading] = useState(false);
  const [saving, setSaving] = useState(false);

  if (!isOwner) {
    return (
      <div className="hbk-card" style={{ textAlign: 'center', padding: 32 }}>
        <h2>Доступ ограничен</h2>
        <p style={{ color: 'var(--text-secondary)' }}>
          Добавление радио-песен доступно только владельцу-разработчику.
        </p>
        <button type="button" className="hbk-btn-secondary" onClick={onBack}>
          Назад
        </button>
      </div>
    );
  }

  const handleAudioUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setUploading(true);
    try {
      const url = await uploadMediaFile(file, 'radio');
      setAudioUrl(url);
      if (!title) {
        setTitle(file.name.replace(/\.[^/.]+$/, ''));
      }
      showToast('Аудиофайл загружен!', 'success');
    } finally {
      setUploading(false);
      e.target.value = '';
    }
  };

  const handleSaveRadio = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!audioUrl || !title.trim()) return;
    setSaving(true);
    const res = await adminRequest('radio', {
      song: {
        title: title.trim(),
        artist: artist.trim() || 'ХБ Калинковичи',
        audioUrl,
        updatedAtEpochMs: Date.now(),
      },
    });
    setSaving(false);
    if (res.ok) {
      showToast('Радиостанция обновлена!', 'success');
      setTitle('');
      setArtist('');
      setAudioUrl('');
    }
  };

  const handleStopRadio = async () => {
    await adminRequest('radio', { song: null });
    showToast('Радио остановлено для всех', 'info');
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
        <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Радио (Разработчик)</h1>
      </div>

      {currentRadioSong && (
        <div className="hbk-card" style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <Radio size={20} color="var(--accent)" />
            <div>
              <div style={{ fontSize: 13, fontWeight: 700 }}>Сейчас в эфире:</div>
              <div style={{ fontSize: 14, fontWeight: 800 }}>
                {currentRadioSong.title} — {currentRadioSong.artist}
              </div>
            </div>
          </div>
          <button
            type="button"
            className="hbk-btn-secondary"
            onClick={handleStopRadio}
            style={{ color: '#EF4444', borderColor: 'rgba(239,68,68,0.35)' }}
          >
            <Trash2 size={16} />
            <span>Выключить</span>
          </button>
        </div>
      )}

      <form className="hbk-card" onSubmit={handleSaveRadio} style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 4 }}>
          <Music size={18} color="var(--accent)" />
          <span style={{ fontSize: 14, fontWeight: 800 }}>Загрузить новую песню</span>
        </div>

        <input
          className="hbk-input"
          placeholder="Название трека"
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          required
        />
        <input
          className="hbk-input"
          placeholder="Исполнитель"
          value={artist}
          onChange={(e) => setArtist(e.target.value)}
        />

        <label className="hbk-btn-secondary" style={{ cursor: 'pointer', justifyContent: 'center' }}>
          <Upload size={16} />
          <span>{uploading ? 'Загрузка аудио...' : audioUrl ? 'Аудио загружено ✓' : 'Выбрать аудиофайл с устройства'}</span>
          <input type="file" accept="audio/*" hidden disabled={uploading} onChange={handleAudioUpload} />
        </label>

        <button type="submit" className="hbk-btn-primary" disabled={saving || !audioUrl}>
          <Plus size={16} />
          <span>{saving ? 'Сохранение...' : 'Запустить в эфир'}</span>
        </button>
      </form>
    </div>
  );
};
