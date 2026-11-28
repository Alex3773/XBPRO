import React, { useEffect, useState } from 'react';
import {
  ArrowLeft,
  CheckCircle2,
  CreditCard,
  Radio,
  RotateCw,
  ShieldCheck,
  Wifi,
  XCircle,
} from 'lucide-react';
import { AvatarRenderer } from '../components/AvatarRenderer';
import { EmvCardChipIcon } from '../components/Icons';
import {
  getVisiblePassDesigns,
  normalizePassDesignId,
  PASS_CARD_DESIGNS,
} from '../data/customizationCatalog';
import { useHbk } from '../services/hbkStore';

interface StudentPassScreenProps {
  onBack: () => void;
}

export const StudentPassScreen: React.FC<StudentPassScreenProps> = ({
  onBack,
}) => {
  const {
    userProfile,
    myStudentPass,
    allStudentPasses,
    permissions,
    newYearState,
    saveMyStudentPass,
    updateMyPassDesign,
    adminRequest,
    playSound,
    haptic,
    showToast,
  } = useHbk();

  const [flipped, setFlipped] = useState(false);
  const [pulseSeconds, setPulseSeconds] = useState(0);
  const [editing, setEditing] = useState(false);
  const [nfcSupported] = useState(
    () => typeof window !== 'undefined' && 'NDEFReader' in window
  );
  const [scanningNfc, setScanningNfc] = useState(false);

  const [fullName, setFullName] = useState(
    myStudentPass?.fullName ||
      userProfile?.name ||
      [userProfile?.firstName, userProfile?.lastName].filter(Boolean).join(' ')
  );
  const [groupName, setGroupName] = useState(
    myStudentPass?.groupName || userProfile?.group || 'Группа 9'
  );
  const [officialPassNumber, setOfficialPassNumber] = useState(
    myStudentPass?.officialPassNumber || ''
  );
  const [cardUid, setCardUid] = useState(myStudentPass?.cardUid || '');
  const [requestNote, setRequestNote] = useState(
    myStudentPass?.requestNote || ''
  );

  useEffect(() => {
    if (myStudentPass) {
      setFullName(myStudentPass.fullName || userProfile?.name || '');
      setGroupName(myStudentPass.groupName || userProfile?.group || '');
      setOfficialPassNumber(myStudentPass.officialPassNumber || '');
      setCardUid(myStudentPass.cardUid || '');
      setRequestNote(myStudentPass.requestNote || '');
    }
  }, [myStudentPass, userProfile?.group, userProfile?.name]);

  useEffect(() => {
    if (pulseSeconds <= 0) return;
    const id = window.setTimeout(() => setPulseSeconds((s) => s - 1), 1000);
    return () => window.clearTimeout(id);
  }, [pulseSeconds]);

  const activeDesignId = normalizePassDesignId(
    myStudentPass?.cardDesignId,
    newYearState.isSeasonActive
  );
  const designSpec =
    PASS_CARD_DESIGNS.find((d) => d.id === activeDesignId) ||
    PASS_CARD_DESIGNS[0];

  const visibleDesigns = getVisiblePassDesigns(newYearState.isSeasonActive);

  const cardHolderDisplay = (
    myStudentPass?.fullName ||
    userProfile?.name ||
    [userProfile?.firstName, userProfile?.lastName].filter(Boolean).join(' ') ||
    'СТУДЕНТ'
  ).toUpperCase();

  const holderFontSize =
    cardHolderDisplay.length > 26
      ? 12
      : cardHolderDisplay.length > 20
        ? 13.5
        : 15;

  const statusBadge = (() => {
    const st = myStudentPass?.status || 'UNLINKED';
    if (st === 'VERIFIED') return { label: 'Подтверждён', color: '#22C55E' };
    if (st === 'PENDING') return { label: 'На проверке', color: '#FACC15' };
    if (st === 'REJECTED') return { label: 'Отклонён', color: '#EF4444' };
    return { label: 'Черновик', color: '#94A3B8' };
  })();

  const handleActivatePass = () => {
    haptic('success');
    playSound('pass_added');
    setPulseSeconds(10);
  };

  const handleWebNfcScan = async () => {
    if (!nfcSupported) return;
    try {
      setScanningNfc(true);
      // @ts-expect-error Web NFC experimental browser API
      const reader = new window.NDEFReader();
      await reader.scan();
      showToast('Приложите пластиковую карту к задней панели телефона...', 'info');
      reader.onreading = (event: { serialNumber?: string }) => {
        const uid = (event.serialNumber || '').toUpperCase();
        if (uid) {
          setCardUid(uid);
          playSound('pass_added');
          haptic('success');
          showToast(`UID карты считан: ${uid}`, 'success');
        }
        setScanningNfc(false);
      };
    } catch (err) {
      setScanningNfc(false);
      showToast(
        `Не удалось запустить NFC-сканер: ${(err as Error).message}`,
        'error'
      );
    }
  };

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
          <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Пропуск</h1>
        </div>

        <button
          type="button"
          className="hbk-btn-primary"
          onClick={handleActivatePass}
          style={{ minHeight: 38, padding: '6px 14px', fontSize: 12.5 }}
        >
          <Radio size={15} />
          <span>
            {pulseSeconds > 0
              ? `Активен (${pulseSeconds}с)`
              : 'Активировать пропуск'}
          </span>
        </button>
      </div>

      {/* 10s Activation Progress Bar */}
      {pulseSeconds > 0 && (
        <div
          style={{
            height: 5,
            borderRadius: 999,
            background: 'var(--bg-surface-variant)',
            overflow: 'hidden',
          }}
        >
          <div
            style={{
              width: `${(pulseSeconds / 10) * 100}%`,
              height: '100%',
              background: designSpec.accent,
              transition: 'width 0.9s linear',
            }}
          />
        </div>
      )}

      {/* 3D Flipping Student Pass Card (exact layout: EMV chip + contactless waves + bottom avatar + name) */}
      <div className="pass-flip-scene">
        <div
          className={`pass-flip-card ${flipped ? 'is-flipped' : ''}`}
          onClick={() => {
            haptic('selection');
            setFlipped((f) => !f);
          }}
          style={{ cursor: 'pointer' }}
        >
          {/* FRONT */}
          <div
            className="pass-flip-face"
            style={{
              background: `linear-gradient(135deg, ${designSpec.gradient.join(', ')})`,
              border: `1.5px solid ${
                pulseSeconds > 0 ? designSpec.accent : 'rgba(255,255,255,0.16)'
              }`,
              boxShadow:
                pulseSeconds > 0
                  ? `0 0 28px ${designSpec.accent}55`
                  : '0 18px 36px rgba(0,0,0,0.45)',
              padding: 18,
              display: 'flex',
              flexDirection: 'column',
              justifyContent: 'space-between',
              color: '#FFFFFF',
            }}
          >
            {/* Top row */}
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
              }}
            >
              <span
                style={{
                  fontSize: 11.5,
                  fontWeight: 800,
                  letterSpacing: '0.09em',
                  color: designSpec.accent,
                }}
              >
                ЭЛЕКТРОННЫЙ ПРОПУСК
              </span>
              <Wifi
                size={20}
                color={designSpec.accent}
                style={{ transform: 'rotate(90deg)' }}
              />
            </div>

            {/* Middle EMV Chip & short UID */}
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <EmvCardChipIcon accent={designSpec.accent} />
              <div style={{ fontSize: 12, color: 'rgba(255,255,255,0.78)' }}>
                <div style={{ fontFamily: 'monospace', fontWeight: 700 }}>
                  {myStudentPass?.cardUid
                    ? `UID: ${myStudentPass.cardUid}`
                    : myStudentPass?.officialPassNumber
                      ? `№ ${myStudentPass.officialPassNumber}`
                      : 'ID ПРИВЯЗКИ'}
                </div>
              </div>
            </div>

            {/* Bottom row: Small Avatar + Uppercase Holder Name + Group */}
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <AvatarRenderer
                src={userProfile?.avatarId}
                name={cardHolderDisplay}
                size={40}
                shape="circle"
                frameId="none"
              />
              <div style={{ minWidth: 0, flex: 1 }}>
                <div
                  style={{
                    fontSize: holderFontSize,
                    fontWeight: 800,
                    lineHeight: 1.15,
                    display: '-webkit-box',
                    WebkitLineClamp: 2,
                    WebkitBoxOrient: 'vertical',
                    overflow: 'hidden',
                  }}
                >
                  {cardHolderDisplay}
                </div>
                <div
                  style={{
                    fontSize: 11.5,
                    color: 'rgba(255,255,255,0.74)',
                    marginTop: 2,
                  }}
                >
                  {myStudentPass?.groupName || userProfile?.group || 'Без группы'}
                </div>
              </div>
              <RotateCw size={15} color="rgba(255,255,255,0.55)" />
            </div>
          </div>

          {/* BACK */}
          <div
            className="pass-flip-face pass-flip-back"
            style={{
              background: `linear-gradient(155deg, ${designSpec.gradient.join(', ')})`,
              border: '1.5px solid rgba(255,255,255,0.16)',
              display: 'flex',
              flexDirection: 'column',
              justifyContent: 'space-between',
              color: '#FFFFFF',
            }}
          >
            <div
              style={{
                marginTop: 22,
                height: 38,
                width: '100%',
                background: 'rgba(0,0,0,0.82)',
              }}
            />

            <div style={{ padding: '0 18px 18px', display: 'flex', flexDirection: 'column', gap: 6 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <span style={{ fontSize: 12, color: 'rgba(255,255,255,0.75)' }}>
                  Статус пропуска
                </span>
                <span
                  style={{
                    fontSize: 12,
                    fontWeight: 800,
                    color: statusBadge.color,
                  }}
                >
                  {statusBadge.label}
                </span>
              </div>
              {myStudentPass?.officialPassNumber && (
                <div style={{ fontSize: 12, color: 'rgba(255,255,255,0.78)' }}>
                  Билет № {myStudentPass.officialPassNumber}
                </div>
              )}
              {myStudentPass?.reviewComment && (
                <div style={{ fontSize: 11.5, color: '#FDE68A' }}>
                  Комментарий: {myStudentPass.reviewComment}
                </div>
              )}
            </div>
          </div>
        </div>
      </div>

      {/* Card Design Picker */}
      <div className="hbk-card">
        <div style={{ fontSize: 14, fontWeight: 700, marginBottom: 10 }}>
          Дизайн пропуска ({visibleDesigns.length})
        </div>
        <div style={{ display: 'flex', gap: 8, overflowX: 'auto', paddingBottom: 4 }}>
          {visibleDesigns.map((d) => {
            const selected = activeDesignId === d.id;
            return (
              <button
                key={d.id}
                type="button"
                onClick={() => {
                  if (myStudentPass) {
                    void updateMyPassDesign(d.id);
                  } else {
                    void saveMyStudentPass({
                      fullName: fullName || 'Студент',
                      groupName: groupName || 'Группа 9',
                      officialPassNumber,
                      cardUid,
                      cardTech: 'NFC',
                      cardDesignId: d.id,
                      requestNote,
                    });
                  }
                }}
                style={{
                  minWidth: 112,
                  height: 60,
                  borderRadius: 14,
                  padding: 10,
                  border: `2px solid ${selected ? d.accent : 'rgba(255,255,255,0.12)'}`,
                  background: `linear-gradient(135deg, ${d.gradient.join(', ')})`,
                  color: '#FFFFFF',
                  fontSize: 11.5,
                  fontWeight: 700,
                  display: 'flex',
                  alignItems: 'flex-end',
                  textAlign: 'left',
                  flexShrink: 0,
                }}
              >
                {d.title}
              </button>
            );
          })}
        </div>
      </div>

      {/* Bind / Update Pass Data */}
      <div className="hbk-card">
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: 10,
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <CreditCard size={18} color="var(--accent)" />
            <span style={{ fontSize: 14.5, fontWeight: 800 }}>
              Данные электронного пропуска
            </span>
          </div>
          <button
            type="button"
            className="hbk-btn-secondary"
            onClick={() => setEditing((v) => !v)}
            style={{ minHeight: 34, padding: '4px 12px', fontSize: 12 }}
          >
            {editing ? 'Свернуть' : 'Редактировать'}
          </button>
        </div>

        {!editing ? (
          <div style={{ fontSize: 13, color: 'var(--text-secondary)', lineHeight: 1.5 }}>
            <div>Владелец: {cardHolderDisplay}</div>
            <div>Группа: {myStudentPass?.groupName || userProfile?.group || '—'}</div>
            <div>Статус: {statusBadge.label}</div>
          </div>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <input
              className="hbk-input"
              placeholder="ФИО на пропуске"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
            />
            <input
              className="hbk-input"
              placeholder="Учебная группа"
              value={groupName}
              onChange={(e) => setGroupName(e.target.value)}
            />
            <input
              className="hbk-input"
              placeholder="Номер студенческого / пропуска"
              value={officialPassNumber}
              onChange={(e) => setOfficialPassNumber(e.target.value)}
            />
            <div style={{ display: 'flex', gap: 8 }}>
              <input
                className="hbk-input"
                placeholder="UID пластиковой карты (необязательно)"
                value={cardUid}
                onChange={(e) => setCardUid(e.target.value)}
                style={{ flex: 1 }}
              />
              {nfcSupported && (
                <button
                  type="button"
                  className="hbk-btn-secondary"
                  disabled={scanningNfc}
                  onClick={() => void handleWebNfcScan()}
                >
                  {scanningNfc ? 'Ждём...' : 'NFC'}
                </button>
              )}
            </div>
            <input
              className="hbk-input"
              placeholder="Комментарий для проверки"
              value={requestNote}
              onChange={(e) => setRequestNote(e.target.value)}
            />

            <div
              style={{
                fontSize: 11.5,
                color: 'var(--text-secondary)',
                lineHeight: 1.4,
              }}
            >
              Примечание: эмуляция физического NFC-чипа для аппаратного турникета
              (Android HCE) недоступна внутри браузерного WebView; электронный
              пропуск и его привязка к UID полностью синхронизируются с вашей учётной записью.
            </div>

            <button
              type="button"
              className="hbk-btn-primary"
              onClick={async () => {
                const ok = await saveMyStudentPass({
                  fullName,
                  groupName,
                  officialPassNumber,
                  cardUid,
                  cardTech: 'NFC / MIFARE',
                  cardDesignId: activeDesignId,
                  requestNote,
                });
                if (ok) setEditing(false);
              }}
            >
              Сохранить пропуск
            </button>
          </div>
        )}
      </div>

      {/* Admin Verification Queue */}
      {permissions.canReviewPasses && allStudentPasses.length > 0 && (
        <div className="hbk-card">
          <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 10 }}>
            <ShieldCheck size={18} color="var(--accent)" />
            <span style={{ fontSize: 14.5, fontWeight: 800 }}>
              Проверка пропусков ({allStudentPasses.filter((p) => p.status === 'PENDING').length} ожидают)
            </span>
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
            {allStudentPasses
              .filter((p) => p.status === 'PENDING' || p.status === 'UNLINKED')
              .slice(0, 10)
              .map((pass) => (
                <div
                  key={pass.userId}
                  className="hbk-card-compact"
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: 8,
                  }}
                >
                  <div style={{ minWidth: 0 }}>
                    <div style={{ fontSize: 13.5, fontWeight: 700 }}>{pass.fullName}</div>
                    <div style={{ fontSize: 11.5, color: 'var(--text-secondary)' }}>
                      {pass.groupName} • UID: {pass.cardUid || '—'}
                    </div>
                  </div>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <button
                      type="button"
                      className="hbk-btn-secondary"
                      aria-label="Подтвердить пропуск"
                      onClick={() =>
                        void adminRequest('student-pass-review', {
                          targetUid: pass.userId,
                          status: 'VERIFIED',
                          reviewComment: 'Подтверждено',
                        })
                      }
                      style={{ minHeight: 36, width: 36, padding: 0, color: '#22C55E' }}
                    >
                      <CheckCircle2 size={17} />
                    </button>
                    <button
                      type="button"
                      className="hbk-btn-secondary"
                      aria-label="Отклонить пропуск"
                      onClick={() =>
                        void adminRequest('student-pass-review', {
                          targetUid: pass.userId,
                          status: 'REJECTED',
                          reviewComment: 'Проверьте данные пропуска',
                        })
                      }
                      style={{ minHeight: 36, width: 36, padding: 0, color: '#EF4444' }}
                    >
                      <XCircle size={17} />
                    </button>
                  </div>
                </div>
              ))}
          </div>
        </div>
      )}
    </div>
  );
};
