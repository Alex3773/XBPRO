import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  getIdToken,
  onAuthStateChanged,
  signInWithCustomToken,
  signInWithPopup,
  signInWithRedirect,
  signOut,
  type User as FirebaseUser,
} from 'firebase/auth';
import {
  collection,
  deleteDoc,
  doc,
  onSnapshot,
  orderBy,
  query,
  runTransaction,
  setDoc,
  where,
} from 'firebase/firestore';
import { getDownloadURL, ref as storageRef, uploadBytes } from 'firebase/storage';
import { auth, db, googleProvider, storage } from '../config/firebase';
import {
  APP_VERSION_NAME,
  computeRolePermissions,
  normalizeRole,
  resolveEffectiveRole,
  resolveNewYearSeasonState,
  type AdminLogEntry,
  type AppNotification,
  type ClassroomInfo,
  type CollegeGroup,
  type FriendRequest,
  type GiftCertificate,
  type GroupScheduleDoc,
  type Lesson,
  type MaintenanceConfig,
  type NewYearConfig,
  type NewYearSeasonState,
  type NewsComment,
  type NewsPost,
  type RadioSong,
  type RoleGrantNotice,
  type RolePermissions,
  type SectionsAccessConfig,
  type StudentPass,
  type Substitution,
  type SupportTicket,
  type Teacher,
  type TeacherReview,
  type UserProfile,
  type UserReport,
  type UserRole,
} from '../data/models';
import {
  applyThemeToDocument,
  resolveThemeSpec,
  type AppThemeSpec,
  type ResolvedUiPreferences,
  type ScheduleDensityMode,
  type UiBorderStyle,
  type UiCornerStyle,
  type UiFontStyle,
  type UiNavBarStyle,
} from '../data/themes';
import { DEFAULT_COLLEGE_GROUPS } from '../data/schedulesData';
import { stableClassroomDocId } from '../data/scheduleEngine';
import { normalizeFrameId, normalizePassDesignId } from '../data/customizationCatalog';
import {
  getTelegramInitData,
  getTelegramUnsafeUser,
  initTelegramWebApp,
  isInsideTelegram,
  syncTelegramChromeColors,
  triggerHaptic,
} from '../telegram/webapp';

export interface ToastMessage {
  id: number;
  text: string;
  kind: 'info' | 'success' | 'error';
}

export interface ServerHealthStatus {
  ok: boolean;
  botConfigured: boolean;
  adminConfigured: boolean;
  authReady: boolean;
  adminHint?: string;
}

const LOCAL_PREFS_KEY = 'hbk_miniapp_ui_prefs_v1';
const PRIVACY_LOCAL_KEY = 'hbk_privacy_accepted_v1';

interface LocalUiPrefs {
  themeId: string;
  accentId: string;
  cornerStyle: UiCornerStyle;
  borderStyle: UiBorderStyle;
  navBarStyle: UiNavBarStyle;
  fontStyle: UiFontStyle;
  densityMode: ScheduleDensityMode;
  selectedGroup: string;
  soundEnabled: boolean;
  hapticsEnabled: boolean;
  notificationsEnabled: boolean;
}

const DEFAULT_LOCAL_PREFS: LocalUiPrefs = {
  themeId: 'BLACK_SILVER',
  accentId: 'theme',
  cornerStyle: 'classic',
  borderStyle: 'subtle',
  navBarStyle: 'capsule',
  fontStyle: 'inter',
  densityMode: 'standard',
  selectedGroup: 'Группа 9',
  soundEnabled: true,
  hapticsEnabled: true,
  notificationsEnabled: true,
};

function loadLocalPrefs(): LocalUiPrefs {
  try {
    const raw = localStorage.getItem(LOCAL_PREFS_KEY);
    if (!raw) return DEFAULT_LOCAL_PREFS;
    return { ...DEFAULT_LOCAL_PREFS, ...JSON.parse(raw) };
  } catch {
    return DEFAULT_LOCAL_PREFS;
  }
}

function saveLocalPrefs(prefs: LocalUiPrefs): void {
  try {
    localStorage.setItem(LOCAL_PREFS_KEY, JSON.stringify(prefs));
  } catch {
    // Ignore quota errors
  }
}

function defaultUserProfile(uid: string, overrides?: Partial<UserProfile>): UserProfile {
  return {
    uid,
    username: overrides?.username || `student_${uid.slice(0, 6)}`,
    name: overrides?.name || 'Студент',
    firstName: overrides?.firstName || '',
    lastName: overrides?.lastName || '',
    email: overrides?.email || '',
    group: overrides?.group || '',
    role: overrides?.role || 'user',
    description: overrides?.description || '',
    statusText: overrides?.statusText || '',
    telegram: overrides?.telegram || '',
    telegramId: overrides?.telegramId || '',
    steam: overrides?.steam || '',
    vk: overrides?.vk || '',
    tiktok: overrides?.tiktok || '',
    bannerUri: overrides?.bannerUri || '',
    bannerPreset: overrides?.bannerPreset || 'obsidian_mesh',
    bannerAppearEffect: overrides?.bannerAppearEffect || 'fade',
    isLiveBanner: Boolean(overrides?.isLiveBanner),
    avatarId: overrides?.avatarId || '',
    isLiveAvatar: Boolean(overrides?.isLiveAvatar),
    avatarEffect: overrides?.avatarEffect || 'none',
    avatarAppearEffect: overrides?.avatarAppearEffect || 'none',
    avatarFrame: normalizeFrameId(overrides?.avatarFrame),
    avatarShape: overrides?.avatarShape || 'circle',
    profileEffect: overrides?.profileEffect || 'none',
    profileBorderEffect: overrides?.profileBorderEffect || 'none',
    aboutGlowEffect: overrides?.aboutGlowEffect || 'none',
    isProfileEffectEnabled: overrides?.isProfileEffectEnabled ?? true,
    isAvatarEffectEnabled: overrides?.isAvatarEffectEnabled ?? true,
    effectIntensity: Number(overrides?.effectIntensity ?? 1.0),
    profileBadge: overrides?.profileBadge || '',
    profileBackground: overrides?.profileBackground || 'default',
    activeEffects: Array.isArray(overrides?.activeEffects) ? overrides.activeEffects : [],
    isPowerSaveMode: Boolean(overrides?.isPowerSaveMode),
    selectedTheme: overrides?.selectedTheme || 'BLACK_SILVER',
    showcaseItems: Array.isArray(overrides?.showcaseItems) ? overrides.showcaseItems : [],
    pointsBalance: Number(overrides?.pointsBalance ?? 0),
    lastDailyBonusEpochMs: Number(overrides?.lastDailyBonusEpochMs ?? 0),
    equippedCarId: overrides?.equippedCarId || '',
    equippedFrameId: normalizeFrameId(overrides?.equippedFrameId || overrides?.avatarFrame),
    equippedAvatarId: overrides?.equippedAvatarId || '',
    readNotificationIds: Array.isArray(overrides?.readNotificationIds)
      ? overrides.readNotificationIds
      : [],
    dismissedNotificationIds: Array.isArray(overrides?.dismissedNotificationIds)
      ? overrides.dismissedNotificationIds
      : [],
    profileMusicTitle: overrides?.profileMusicTitle || '',
    profileMusicArtist: overrides?.profileMusicArtist || '',
    profileMusicUrl: overrides?.profileMusicUrl || '',
    isProfileCompleted: Boolean(overrides?.isProfileCompleted),
    privacyPolicyAcceptedAt: Number(overrides?.privacyPolicyAcceptedAt ?? 0),
    isBlocked: Boolean(overrides?.isBlocked),
    blockReason: overrides?.blockReason || '',
    isDeleted: Boolean(overrides?.isDeleted),
    isOnline: Boolean(overrides?.isOnline),
    lastActiveEpochMs: Number(overrides?.lastActiveEpochMs ?? 0),
    createdAtEpochMs: Number(overrides?.createdAtEpochMs ?? 0),
  };
}

function mapDocToUser(id: string, data: Record<string, unknown>): UserProfile {
  return defaultUserProfile(id, {
    ...(data as Partial<UserProfile>),
    uid: String(data.uid || id),
    role: normalizeRole(data.role as string),
  });
}

async function compressImageFileToDataUri(file: File, maxDim = 900, quality = 0.78): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => {
      const img = new Image();
      img.onload = () => {
        const scale = Math.min(1, maxDim / Math.max(img.width, img.height));
        const w = Math.max(1, Math.round(img.width * scale));
        const h = Math.max(1, Math.round(img.height * scale));
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        if (!ctx) {
          reject(new Error('Canvas unavailable'));
          return;
        }
        ctx.drawImage(img, 0, 0, w, h);
        resolve(canvas.toDataURL('image/jpeg', quality));
      };
      img.onerror = () => reject(new Error('Не удалось прочитать изображение'));
      img.src = String(reader.result || '');
    };
    reader.onerror = () => reject(new Error('Ошибка чтения файла'));
    reader.readAsDataURL(file);
  });
}

export interface HbkContextValue {
  // Auth & Boot
  authReady: boolean;
  authBusy: boolean;
  authError: string | null;
  serverHealth: ServerHealthStatus | null;
  firebaseUser: FirebaseUser | null;
  userProfile: UserProfile | null;
  effectiveRole: UserRole;
  permissions: RolePermissions;
  insideTelegram: boolean;
  isPrivacyAccepted: boolean;
  acceptPrivacyPolicy: () => Promise<void>;
  signInWithTelegram: () => Promise<boolean>;
  signInWithGoogle: () => Promise<boolean>;
  linkTelegramWithGoogle: () => Promise<boolean>;
  unlinkTelegram: () => Promise<boolean>;
  signOutUser: () => Promise<void>;
  completeRegistration: (data: {
    firstName: string;
    lastName: string;
    group: string;
    username?: string;
  }) => Promise<boolean>;

  // Theme & UI Prefs
  uiPrefs: LocalUiPrefs;
  resolvedUiPrefs: ResolvedUiPreferences;
  theme: AppThemeSpec;
  updateUiPrefs: (patch: Partial<LocalUiPrefs>) => void;
  setThemeId: (themeId: string) => void;

  // Collections
  allUsers: UserProfile[];
  groups: CollegeGroup[];
  selectedGroup: string;
  setSelectedGroup: (groupName: string) => void;
  customSchedules: Record<string, GroupScheduleDoc>;
  substitutions: Substitution[];
  newsPosts: NewsPost[];
  notifications: AppNotification[];
  unreadNotificationsCount: number;
  teachers: Teacher[];
  classrooms: Record<string, ClassroomInfo>;
  myStudentPass: StudentPass | null;
  allStudentPasses: StudentPass[];
  friendRequests: FriendRequest[];
  supportTickets: SupportTicket[];
  userReports: UserReport[];
  adminLogs: AdminLogEntry[];
  giftCertificates: GiftCertificate[];
  maintenance: MaintenanceConfig;
  sectionsAccess: SectionsAccessConfig;
  newYearConfig: NewYearConfig;
  newYearState: NewYearSeasonState;
  activeRoleGrantNotice: RoleGrantNotice | null;
  currentRadioSong: RadioSong | null;
  acknowledgeRoleGrantNotice: (id: string) => Promise<void>;

  // Actions
  showToast: (text: string, kind?: 'info' | 'success' | 'error') => void;
  toasts: ToastMessage[];
  playSound: (kind: 'startup' | 'pass_added' | 'admin_onboarding') => void;
  haptic: (kind?: 'light' | 'medium' | 'heavy' | 'success' | 'warning' | 'error' | 'selection') => void;
  uploadMediaFile: (file: File, folder: string) => Promise<string>;
  updateMyProfile: (patch: Partial<UserProfile>) => Promise<boolean>;
  claimDailyBonus: () => Promise<boolean>;
  redeemGiftCertificate: (code: string) => Promise<boolean>;

  // Pass Actions
  saveMyStudentPass: (input: {
    fullName: string;
    groupName: string;
    officialPassNumber: string;
    cardUid: string;
    cardTech: string;
    cardDesignId: string;
    requestNote: string;
  }) => Promise<boolean>;
  updateMyPassDesign: (designId: string) => Promise<boolean>;

  // Teachers & Classrooms
  subscribeTeacherReviews: (
    teacherId: string,
    cb: (reviews: TeacherReview[]) => void
  ) => () => void;
  submitTeacherReview: (
    teacherId: string,
    rating: number,
    comment: string
  ) => Promise<boolean>;
  submitClassroomRating: (roomName: string, rating: number) => Promise<boolean>;

  // News Actions
  toggleNewsLike: (postId: string) => Promise<void>;
  voteNewsPoll: (postId: string, optionId: string) => Promise<void>;
  toggleNewsRsvp: (postId: string) => Promise<void>;
  subscribeNewsComments: (
    postId: string,
    cb: (comments: NewsComment[]) => void
  ) => () => void;
  addNewsComment: (postId: string, text: string) => Promise<boolean>;

  // Notifications
  markNotificationRead: (id: string) => Promise<void>;
  markAllNotificationsRead: () => Promise<void>;

  // Social & Support
  sendFriendRequest: (toUid: string) => Promise<boolean>;
  respondFriendRequest: (reqId: string, status: 'accepted' | 'declined') => Promise<void>;
  removeFriendship: (otherUid: string) => Promise<void>;
  submitSupportTicket: (data: {
    category: string;
    subject: string;
    message: string;
  }) => Promise<boolean>;
  submitUserReport: (data: {
    targetType: string;
    targetId: string;
    targetLabel: string;
    reason: string;
  }) => Promise<boolean>;

  // Admin & Owner API Bridge
  adminRequest: <T = Record<string, unknown>>(
    endpoint: string,
    body: Record<string, unknown>
  ) => Promise<{ ok: boolean; error?: string; data?: T }>;
  saveCustomGroupSchedule: (
    groupName: string,
    course: number,
    days: Record<string, Lesson[]>
  ) => Promise<boolean>;
  saveClassroomOwnerDetails: (data: {
    roomName: string;
    description: string;
    photos: string[];
  }) => Promise<boolean>;
}

const HbkContext = createContext<HbkContextValue | null>(null);

export const HbkProvider: React.FC<{ children: React.ReactNode }> = ({
  children,
}) => {
  const [uiPrefs, setUiPrefs] = useState<LocalUiPrefs>(loadLocalPrefs);
  const [firebaseUser, setFirebaseUser] = useState<FirebaseUser | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [authBusy, setAuthBusy] = useState(false);
  const [authError, setAuthError] = useState<string | null>(null);
  const [serverHealth, setServerHealth] = useState<ServerHealthStatus | null>(null);

  const [userProfile, setUserProfile] = useState<UserProfile | null>(null);
  const [adminRoleOverride, setAdminRoleOverride] = useState<UserRole | null>(null);
  const [allUsers, setAllUsers] = useState<UserProfile[]>([]);
  const [groups, setGroups] = useState<CollegeGroup[]>(DEFAULT_COLLEGE_GROUPS);
  const [customSchedules, setCustomSchedules] = useState<Record<string, GroupScheduleDoc>>({});
  const [substitutions, setSubstitutions] = useState<Substitution[]>([]);
  const [newsPosts, setNewsPosts] = useState<NewsPost[]>([]);
  const [notifications, setNotifications] = useState<AppNotification[]>([]);
  const [teachers, setTeachers] = useState<Teacher[]>([]);
  const [classrooms, setClassrooms] = useState<Record<string, ClassroomInfo>>({});
  const [myStudentPass, setMyStudentPass] = useState<StudentPass | null>(null);
  const [allStudentPasses, setAllStudentPasses] = useState<StudentPass[]>([]);
  const [friendRequests, setFriendRequests] = useState<FriendRequest[]>([]);
  const [supportTickets, setSupportTickets] = useState<SupportTicket[]>([]);
  const [userReports, setUserReports] = useState<UserReport[]>([]);
  const [adminLogs, setAdminLogs] = useState<AdminLogEntry[]>([]);
  const [giftCertificates, setGiftCertificates] = useState<GiftCertificate[]>([]);

  const [maintenance, setMaintenance] = useState<MaintenanceConfig>({
    enabled: false,
    message: 'Проводятся технические работы. Скоро вернёмся.',
  });
  const [sectionsAccess, setSectionsAccess] = useState<SectionsAccessConfig>({
    lockedSections: [],
    message: 'Раздел временно закрыт администратором.',
  });
  const [newYearConfig, setNewYearConfig] = useState<NewYearConfig>({
    mode: 'AUTO',
    snowIntensity: 0.65,
    isNewYearBannerEnabled: true,
    isSnowEnabled: true,
    isGarlandEnabled: true,
  });
  const [activeRoleGrantNotice, setActiveRoleGrantNotice] =
    useState<RoleGrantNotice | null>(null);

  const [localPrivacyAccepted, setLocalPrivacyAccepted] = useState<boolean>(() => {
    try {
      return Number(localStorage.getItem(PRIVACY_LOCAL_KEY) || 0) > 0;
    } catch {
      return false;
    }
  });

  const [currentRadioSong, setCurrentRadioSong] = useState<RadioSong | null>(null);
  const radioAudioRef = useRef<HTMLAudioElement | null>(null);
  const radioDuckingTimerRef = useRef<number | null>(null);
  const radioDuckingIntervalRef = useRef<number | null>(null);

  const [toasts, setToasts] = useState<ToastMessage[]>([]);
  const toastCounter = useRef(1);
  const telegramAutoAttemptedRef = useRef(false);
  const startupSoundPlayedRef = useRef(false);

  const insideTelegram = useMemo(() => isInsideTelegram(), []);

  const duckRadio = useCallback((durationMs = 2800) => {
    const audio = radioAudioRef.current;
    if (!audio || audio.paused) return;
    if (radioDuckingTimerRef.current) window.clearTimeout(radioDuckingTimerRef.current);
    if (radioDuckingIntervalRef.current) window.clearInterval(radioDuckingIntervalRef.current);

    // Smoothly duck volume down to 0.04 over ~150ms
    radioDuckingIntervalRef.current = window.setInterval(() => {
      if (!audio) return;
      audio.volume = Math.max(0.04, audio.volume - 0.08);
      if (audio.volume <= 0.05) {
        audio.volume = 0.04;
        if (radioDuckingIntervalRef.current) window.clearInterval(radioDuckingIntervalRef.current);
      }
    }, 25);

    // Restore volume smoothly after sound finishes
    radioDuckingTimerRef.current = window.setTimeout(() => {
      if (!audio) return;
      if (radioDuckingIntervalRef.current) window.clearInterval(radioDuckingIntervalRef.current);
      radioDuckingIntervalRef.current = window.setInterval(() => {
        if (!audio) return;
        audio.volume = Math.min(0.42, audio.volume + 0.05);
        if (audio.volume >= 0.40) {
          audio.volume = 0.42;
          if (radioDuckingIntervalRef.current) window.clearInterval(radioDuckingIntervalRef.current);
        }
      }, 35);
    }, durationMs);
  }, []);

  const showToast = useCallback(
    (text: string, kind: 'info' | 'success' | 'error' = 'info') => {
      const id = toastCounter.current++;
      setToasts((prev) => [...prev.slice(-3), { id, text, kind }]);
      window.setTimeout(() => {
        setToasts((prev) => prev.filter((t) => t.id !== id));
      }, 3400);
    },
    []
  );

  const playSound = useCallback(
    (kind: 'startup' | 'pass_added' | 'admin_onboarding') => {
      duckRadio(kind === 'admin_onboarding' ? 4200 : 2800);
      if (!uiPrefs.soundEnabled) return;
      const src =
        kind === 'pass_added'
          ? '/assets/pass_added_sound.mp3'
          : kind === 'admin_onboarding'
            ? '/assets/admin_onboarding_sound.mp3'
            : '/assets/startup_sound.mp3';
      try {
        const audio = new Audio(src);
        audio.volume = 0.45;
        void audio.play().catch(() => {
          // Ignore browser autoplay restrictions
        });
      } catch {
        // Ignore audio errors
      }
    },
    [duckRadio, uiPrefs.soundEnabled]
  );

  const haptic = useCallback(
    (
      kind:
        | 'light'
        | 'medium'
        | 'heavy'
        | 'success'
        | 'warning'
        | 'error'
        | 'selection' = 'light'
    ) => {
      if (!uiPrefs.hapticsEnabled) return;
      triggerHaptic(kind);
    },
    [uiPrefs.hapticsEnabled]
  );

  const newYearState = useMemo(
    () => resolveNewYearSeasonState(newYearConfig),
    [newYearConfig]
  );

  const effectiveRole: UserRole = useMemo(() => {
    const base = resolveEffectiveRole(userProfile);
    if (adminRoleOverride === 'owner') return 'owner';
    if (base === 'owner') return 'owner';
    if (adminRoleOverride) {
      return adminRoleOverride;
    }
    return base;
  }, [userProfile, adminRoleOverride]);

  const permissions = useMemo(
    () => computeRolePermissions(effectiveRole),
    [effectiveRole]
  );

  const theme = useMemo(
    () =>
      resolveThemeSpec(
        uiPrefs.themeId,
        uiPrefs.accentId,
        newYearState.isSeasonActive
      ),
    [uiPrefs.themeId, uiPrefs.accentId, newYearState.isSeasonActive]
  );

  const resolvedUiPrefs: ResolvedUiPreferences = useMemo(
    () => ({
      themeId: theme.id,
      accentId: uiPrefs.accentId,
      cornerStyle: uiPrefs.cornerStyle,
      borderStyle: uiPrefs.borderStyle,
      navBarStyle: uiPrefs.navBarStyle,
      fontStyle: uiPrefs.fontStyle,
      densityMode: uiPrefs.densityMode,
    }),
    [theme.id, uiPrefs]
  );

  useEffect(() => {
    applyThemeToDocument(theme, resolvedUiPrefs);
    syncTelegramChromeColors(theme.background, theme.surface);
  }, [theme, resolvedUiPrefs]);

  useEffect(() => {
    initTelegramWebApp();
    fetch('/api/health')
      .then((r) => r.json())
      .then((data) => setServerHealth(data as ServerHealthStatus))
      .catch(() => setServerHealth(null));
  }, []);

  const updateUiPrefs = useCallback((patch: Partial<LocalUiPrefs>) => {
    setUiPrefs((prev) => {
      const next = { ...prev, ...patch };
      saveLocalPrefs(next);
      return next;
    });
  }, []);

  const setThemeId = useCallback(
    (themeId: string) => {
      updateUiPrefs({ themeId });
      if (auth.currentUser) {
        setDoc(
          doc(db, 'users', auth.currentUser.uid),
          { selectedTheme: themeId },
          { merge: true }
        ).catch(() => {});
      }
    },
    [updateUiPrefs]
  );

  const setSelectedGroup = useCallback(
    (groupName: string) => {
      updateUiPrefs({ selectedGroup: groupName });
    },
    [updateUiPrefs]
  );

  // Sync user's saved group and theme once loaded
  useEffect(() => {
    if (!userProfile) return;
    if (userProfile.group && userProfile.isProfileCompleted) {
      updateUiPrefs({ selectedGroup: userProfile.group });
    }
    if (userProfile.selectedTheme) {
      updateUiPrefs({ themeId: userProfile.selectedTheme });
    }
  }, [userProfile?.uid, userProfile?.group, userProfile?.selectedTheme]);

  const signInWithTelegram = useCallback(async (): Promise<boolean> => {
    const initData = getTelegramInitData();
    if (!initData) {
      setAuthError('Откройте приложение через Telegram для автоматического входа.');
      return false;
    }
    setAuthBusy(true);
    setAuthError(null);
    try {
      const resp = await fetch('/api/auth/telegram', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ initData }),
      });
      const json = (await resp.json()) as {
        ok: boolean;
        customToken?: string;
        error?: string;
      };
      if (!resp.ok || !json.ok || !json.customToken) {
        setAuthError(json.error || 'Не удалось выполнить вход через Telegram.');
        return false;
      }
      await signInWithCustomToken(auth, json.customToken);
      if (!startupSoundPlayedRef.current) {
        startupSoundPlayedRef.current = true;
        playSound('startup');
      }
      return true;
    } catch (err) {
      setAuthError(
        `Ошибка сети при авторизации: ${(err as Error).message}`
      );
      return false;
    } finally {
      setAuthBusy(false);
    }
  }, [playSound]);

  const signInWithGoogle = useCallback(async (): Promise<boolean> => {
    setAuthBusy(true);
    setAuthError(null);
    try {
      await signInWithPopup(auth, googleProvider);
      if (!startupSoundPlayedRef.current) {
        startupSoundPlayedRef.current = true;
        playSound('startup');
      }
      return true;
    } catch (err) {
      const code = (err as { code?: string }).code || '';
      if (
        code === 'auth/popup-blocked' ||
        code === 'auth/operation-not-supported-in-this-environment'
      ) {
        try {
          await signInWithRedirect(auth, googleProvider);
          return true;
        } catch (redirErr) {
          setAuthError((redirErr as Error).message);
          return false;
        }
      }
      setAuthError((err as Error).message || 'Не удалось войти через Google.');
      return false;
    } finally {
      setAuthBusy(false);
    }
  }, [playSound]);

  const linkTelegramWithGoogle = useCallback(async (): Promise<boolean> => {
    const user = auth.currentUser;
    const initData = getTelegramInitData();
    if (!user || !initData) {
      showToast('Откройте приложение из Telegram для привязки.', 'error');
      return false;
    }
    try {
      const idToken = await getIdToken(user, true);
      const resp = await fetch('/api/auth/link-google', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${idToken}`,
        },
        body: JSON.stringify({ initData }),
      });
      const data = (await resp.json()) as { ok: boolean; error?: string };
      if (!resp.ok || !data.ok) {
        showToast(data.error || 'Не удалось привязать аккаунт.', 'error');
        return false;
      }
      showToast('Telegram успешно привязан к вашему Google-профилю!', 'success');
      return true;
    } catch (err) {
      showToast((err as Error).message, 'error');
      return false;
    }
  }, [showToast]);

  const unlinkTelegram = useCallback(async (): Promise<boolean> => {
    const user = auth.currentUser;
    if (!user) return false;
    try {
      const idToken = await getIdToken(user, true);
      const resp = await fetch('/api/auth/unlink-telegram', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${idToken}`,
        },
        body: JSON.stringify({}),
      });
      const data = (await resp.json()) as { ok: boolean; error?: string };
      if (!resp.ok || !data.ok) {
        showToast(data.error || 'Ошибка отвязки Telegram.', 'error');
        return false;
      }
      showToast('Привязка Telegram удалена.', 'info');
      return true;
    } catch (err) {
      showToast((err as Error).message, 'error');
      return false;
    }
  }, [showToast]);

  const signOutUser = useCallback(async () => {
    if (auth.currentUser) {
      setDoc(
        doc(db, 'users', auth.currentUser.uid),
        { isOnline: false, lastActiveEpochMs: Date.now() },
        { merge: true }
      ).catch(() => {});
    }
    await signOut(auth);
    setUserProfile(null);
    setAdminRoleOverride(null);
  }, []);

  // Auth listener & auto Telegram sign-in
  useEffect(() => {
    const unsub = onAuthStateChanged(auth, async (user) => {
      setFirebaseUser(user);
      setAuthReady(true);

      if (!user && isInsideTelegram() && !telegramAutoAttemptedRef.current) {
        telegramAutoAttemptedRef.current = true;
        await signInWithTelegram();
      } else if (user) {
        // Ensure basic user doc exists for Google direct browser logins
        const uRef = doc(db, 'users', user.uid);
        setDoc(
          uRef,
          {
            uid: user.uid,
            email: user.email || '',
            isOnline: true,
            lastActiveEpochMs: Date.now(),
          },
          { merge: true }
        ).catch(() => {});
      }
    });
    return () => unsub();
  }, [signInWithTelegram]);

  // Global app_config listeners (readable before or after login)
  useEffect(() => {
    const unsubMaint = onSnapshot(
      doc(db, 'app_config', 'maintenance'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          setMaintenance({
            enabled: Boolean(d.enabled),
            message: String(
              d.message || 'Проводятся технические работы. Скоро вернёмся.'
            ),
            updatedAtEpochMs: Number(d.updatedAtEpochMs ?? 0),
          });
        }
      },
      () => {}
    );

    const unsubSections = onSnapshot(
      doc(db, 'app_config', 'sections_access'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          setSectionsAccess({
            lockedSections: Array.isArray(d.lockedSections)
              ? d.lockedSections.map(String)
              : [],
            message: String(
              d.message || 'Раздел временно закрыт администратором.'
            ),
            updatedAtEpochMs: Number(d.updatedAtEpochMs ?? 0),
          });
        }
      },
      () => {}
    );

    const unsubNewYear = onSnapshot(
      doc(db, 'app_config', 'new_year_config'),
      (snap) => {
        if (snap.exists()) {
          const d = snap.data();
          setNewYearConfig({
            mode: (['AUTO', 'FORCE_ON', 'FORCE_OFF'].includes(String(d.mode))
              ? String(d.mode)
              : 'AUTO') as NewYearConfig['mode'],
            snowIntensity: Number(d.snowIntensity ?? 0.65),
            isNewYearBannerEnabled: d.isNewYearBannerEnabled !== false,
            isSnowEnabled: d.isSnowEnabled !== false,
            isGarlandEnabled: d.isGarlandEnabled !== false,
            updatedAtEpochMs: Number(d.updatedAtEpochMs ?? 0),
          });
        }
      },
      () => {}
    );

    const unsubRadio = onSnapshot(
      doc(db, 'app_config', 'radio'),
      (snap) => {
        if (snap.exists()) {
          const song = snap.data()?.song;
          if (song && song.audioUrl) {
            setCurrentRadioSong({
              title: String(song.title || 'Радио ХБ'),
              artist: String(song.artist || 'Колледж'),
              audioUrl: String(song.audioUrl),
              updatedAtEpochMs: Number(song.updatedAtEpochMs ?? 0),
            });
          } else {
            setCurrentRadioSong(null);
          }
        } else {
          setCurrentRadioSong(null);
        }
      },
      () => setCurrentRadioSong(null)
    );

    return () => {
      unsubMaint();
      unsubSections();
      unsubNewYear();
      unsubRadio();
    };
  }, []);

  // Authenticated Firestore subscriptions
  useEffect(() => {
    if (!firebaseUser) {
      setUserProfile(null);
      setAllUsers([]);
      return;
    }

    const uid = firebaseUser.uid;
    const unsubs: Array<() => void> = [];

    // 1. Current user profile
    unsubs.push(
      onSnapshot(
        doc(db, 'users', uid),
        (snap) => {
          if (snap.exists()) {
            setUserProfile(mapDocToUser(snap.id, snap.data()));
          } else {
            const tg = getTelegramUnsafeUser();
            setUserProfile(
              defaultUserProfile(uid, {
                name:
                  firebaseUser.displayName ||
                  [tg?.first_name, tg?.last_name].filter(Boolean).join(' ') ||
                  'Студент',
                email: firebaseUser.email || '',
                avatarId: firebaseUser.photoURL || tg?.photo_url || '',
              })
            );
          }
        },
        () => {}
      )
    );

    // 2. Admin doc check
    unsubs.push(
      onSnapshot(
        doc(db, 'admins', uid),
        (snap) => {
          if (snap.exists()) {
            setAdminRoleOverride(normalizeRole(snap.data().role as string));
          } else {
            setAdminRoleOverride(null);
          }
        },
        () => setAdminRoleOverride(null)
      )
    );

    // 3. All users directory
    unsubs.push(
      onSnapshot(
        collection(db, 'users'),
        (snap) => {
          const list = snap.docs
            .map((d) => mapDocToUser(d.id, d.data()))
            .filter((u) => !u.isDeleted);
          setAllUsers(list);
        },
        () => {}
      )
    );

    // 4. College groups (fallback/merged with default 18 groups)
    unsubs.push(
      onSnapshot(
        collection(db, 'college_groups'),
        (snap) => {
          if (snap.empty) {
            setGroups(DEFAULT_COLLEGE_GROUPS);
            return;
          }
          const byName = new Map<string, CollegeGroup>();
          for (const g of DEFAULT_COLLEGE_GROUPS) byName.set(g.name, g);
          for (const d of snap.docs) {
            const data = d.data();
            const g: CollegeGroup = {
              id: d.id,
              name: String(data.name || d.id),
              course: Number(data.course ?? 2),
              isActive: data.isActive !== false,
              isUnderDevelopment: Boolean(data.isUnderDevelopment),
              curator: String(data.curator || ''),
              specialty: String(data.specialty || ''),
            };
            byName.set(g.name, g);
          }
          setGroups(Array.from(byName.values()));
        },
        () => setGroups(DEFAULT_COLLEGE_GROUPS)
      )
    );

    // 5. Custom group schedules
    unsubs.push(
      onSnapshot(
        collection(db, 'group_schedules'),
        (snap) => {
          const map: Record<string, GroupScheduleDoc> = {};
          for (const d of snap.docs) {
            const data = d.data();
            const groupName = String(data.groupName || d.id);
            map[groupName] = {
              id: d.id,
              groupName,
              course: Number(data.course ?? 2),
              days: (data.days as Record<string, Lesson[]>) || {},
              updatedByUid: String(data.updatedByUid || ''),
              updatedAtEpochMs: Number(data.updatedAtEpochMs ?? 0),
            };
          }
          setCustomSchedules(map);
        },
        () => {}
      )
    );

    // 6. Substitutions
    unsubs.push(
      onSnapshot(
        collection(db, 'substitutions'),
        (snap) => {
          const list: Substitution[] = snap.docs
            .map((d) => {
              const s = d.data();
              return {
                id: d.id,
                groupName: String(s.groupName || ''),
                dateIso: String(s.dateIso || ''),
                lessonNumber: Number(s.lessonNumber ?? 1),
                originalSubject: String(s.originalSubject || ''),
                newSubject: String(s.newSubject || ''),
                newRoom: String(s.newRoom || ''),
                newTeacher: String(s.newTeacher || ''),
                comment: String(s.comment || ''),
                isCancelled: Boolean(s.isCancelled),
                updatedAtEpochMs: Number(s.updatedAtEpochMs ?? 0),
              };
            })
            .sort((a, b) => (b.dateIso > a.dateIso ? 1 : -1));
          setSubstitutions(list);
        },
        () => {}
      )
    );

    // 7. News feed
    unsubs.push(
      onSnapshot(
        query(collection(db, 'news'), orderBy('createdAtEpochMs', 'desc')),
        (snap) => {
          const posts: NewsPost[] = snap.docs.map((d) => {
            const p = d.data();
            return {
              id: d.id,
              title: String(p.title || ''),
              body: String(p.body || ''),
              category: String(p.category || 'Колледж'),
              imageUrls: Array.isArray(p.imageUrls)
                ? p.imageUrls.map(String)
                : p.imageUrl
                  ? [String(p.imageUrl)]
                  : [],
              videoUrl: p.videoUrl ? String(p.videoUrl) : undefined,
              youtubeUrl: p.youtubeUrl ? String(p.youtubeUrl) : undefined,
              linkUrl: p.linkUrl ? String(p.linkUrl) : undefined,
              linkLabel: p.linkLabel ? String(p.linkLabel) : undefined,
              authorUid: String(p.authorUid || ''),
              authorName: String(p.authorName || 'Администрация'),
              authorAvatar: p.authorAvatar ? String(p.authorAvatar) : undefined,
              likedByUids: Array.isArray(p.likedByUids)
                ? p.likedByUids.map(String)
                : [],
              commentsCount: Number(p.commentsCount ?? 0),
              isPinned: Boolean(p.isPinned),
              poll: (p.poll as NewsPost['poll']) || null,
              miniApp: (p.miniApp as NewsPost['miniApp']) || null,
              createdAtEpochMs: Number(p.createdAtEpochMs ?? 0),
              updatedAtEpochMs: Number(p.updatedAtEpochMs ?? 0),
            };
          });
          posts.sort((a, b) => Number(Boolean(b.isPinned)) - Number(Boolean(a.isPinned)));
          setNewsPosts(posts);
        },
        () => {}
      )
    );

    // 8. Notifications
    let notifsInitialLoaded = false;
    unsubs.push(
      onSnapshot(
        query(collection(db, 'notifications'), orderBy('createdAtEpochMs', 'desc')),
        (snap) => {
          const list: AppNotification[] = snap.docs
            .map((d) => {
              const n = d.data();
              return {
                id: d.id,
                title: String(n.title || 'Уведомление'),
                message: String(n.message || ''),
                type: String(n.type || 'info'),
                targetUid: String(n.targetUid || 'all'),
                senderUid: n.senderUid ? String(n.senderUid) : undefined,
                senderName: n.senderName ? String(n.senderName) : undefined,
                isImportant: Boolean(n.isImportant),
                createdAtEpochMs: Number(n.createdAtEpochMs ?? 0),
              };
            })
            .filter((n) => n.targetUid === 'all' || n.targetUid === uid);
          if (notifsInitialLoaded && snap.docChanges().some((ch) => ch.type === 'added')) {
            duckRadio(2600);
          }
          notifsInitialLoaded = true;
          setNotifications(list);
        },
        () => {}
      )
    );

    // 9. Teachers
    unsubs.push(
      onSnapshot(
        collection(db, 'teachers'),
        (snap) => {
          const list: Teacher[] = snap.docs
            .map((d) => {
              const t = d.data();
              return {
                id: d.id,
                fullName: String(t.fullName || ''),
                subjects: String(t.subjects || ''),
                position: String(t.position || 'Преподаватель'),
                room: String(t.room || ''),
                info: String(t.info || ''),
                photoUri: String(t.photoUri || ''),
                tags: Array.isArray(t.tags) ? t.tags.map(String) : [],
                averageRating: Number(t.averageRating ?? 0),
                ratingsCount: Number(t.ratingsCount ?? 0),
                starCounts: (t.starCounts as Record<string, number>) || {
                  '1': 0,
                  '2': 0,
                  '3': 0,
                  '4': 0,
                  '5': 0,
                },
                createdAtEpochMs: Number(t.createdAtEpochMs ?? 0),
                updatedAtEpochMs: Number(t.updatedAtEpochMs ?? 0),
              };
            })
            .sort((a, b) => a.fullName.localeCompare(b.fullName, 'ru'));
          setTeachers(list);
        },
        () => {}
      )
    );

    // 10. Classrooms
    unsubs.push(
      onSnapshot(
        collection(db, 'classrooms'),
        (snap) => {
          const map: Record<string, ClassroomInfo> = {};
          for (const d of snap.docs) {
            const c = d.data();
            const roomName = String(c.roomName || '');
            const info: ClassroomInfo = {
              id: d.id,
              roomName,
              description: String(c.description || ''),
              photos: Array.isArray(c.photos) ? c.photos.map(String) : [],
              averageRating: Number(c.averageRating ?? 0),
              ratingsCount: Number(c.ratingsCount ?? 0),
              starCounts: (c.starCounts as Record<string, number>) || {
                '1': 0,
                '2': 0,
                '3': 0,
                '4': 0,
                '5': 0,
              },
              updatedAtEpochMs: Number(c.updatedAtEpochMs ?? 0),
            };
            map[d.id] = info;
            if (roomName) {
              map[roomName.trim().toLowerCase()] = info;
            }
          }
          setClassrooms(map);
        },
        () => {}
      )
    );

    // 11. Own Student Pass
    unsubs.push(
      onSnapshot(
        doc(db, 'student_passes', uid),
        (snap) => {
          if (snap.exists()) {
            setMyStudentPass(snap.data() as StudentPass);
          } else {
            setMyStudentPass(null);
          }
        },
        () => {}
      )
    );

    // 12. Friend Requests
    unsubs.push(
      onSnapshot(
        collection(db, 'friend_requests'),
        (snap) => {
          const list = snap.docs
            .map((d) => ({ id: d.id, ...(d.data() as Omit<FriendRequest, 'id'>) }))
            .filter((fr) => fr.fromUid === uid || fr.toUid === uid);
          setFriendRequests(list);
        },
        () => {}
      )
    );

    // 13. Support tickets (own or staff)
    unsubs.push(
      onSnapshot(
        query(collection(db, 'support_tickets'), orderBy('createdAtEpochMs', 'desc')),
        (snap) => {
          setSupportTickets(
            snap.docs.map((d) => ({ id: d.id, ...(d.data() as Omit<SupportTicket, 'id'>) }))
          );
        },
        () => {}
      )
    );

    // 14. Role grant celebration notice
    unsubs.push(
      onSnapshot(
        query(
          collection(db, 'role_grant_notices'),
          where('targetUid', '==', uid),
          where('acknowledged', '==', false)
        ),
        (snap) => {
          if (!snap.empty) {
            const first = snap.docs[0];
            const data = first.data();
            setActiveRoleGrantNotice({
              id: first.id,
              targetUid: String(data.targetUid || uid),
              role: normalizeRole(data.role as string),
              grantedByUid: String(data.grantedByUid || ''),
              grantedByName: String(data.grantedByName || 'Владелец'),
              createdAtEpochMs: Number(data.createdAtEpochMs ?? 0),
              acknowledged: false,
            });
            playSound('admin_onboarding');
          } else {
            setActiveRoleGrantNotice(null);
          }
        },
        () => {}
      )
    );

    return () => {
      for (const u of unsubs) u();
    };
  }, [firebaseUser, playSound]);

  // Extra admin-only listeners
  useEffect(() => {
    if (!firebaseUser || !permissions.canOpenAdminPanel) {
      setAllStudentPasses([]);
      setUserReports([]);
      setAdminLogs([]);
      setGiftCertificates([]);
      return;
    }

    const unsubs: Array<() => void> = [];

    if (permissions.canReviewPasses) {
      unsubs.push(
        onSnapshot(
          collection(db, 'student_passes'),
          (snap) => {
            setAllStudentPasses(snap.docs.map((d) => d.data() as StudentPass));
          },
          () => {}
        )
      );
    }

    if (permissions.canViewReportsAndTickets) {
      unsubs.push(
        onSnapshot(
          query(collection(db, 'user_reports'), orderBy('createdAtEpochMs', 'desc')),
          (snap) => {
            setUserReports(
              snap.docs.map((d) => ({ id: d.id, ...(d.data() as Omit<UserReport, 'id'>) }))
            );
          },
          () => {}
        )
      );
    }

    if (permissions.canViewAuditLogs) {
      unsubs.push(
        onSnapshot(
          query(collection(db, 'admin_logs'), orderBy('timestampEpochMs', 'desc')),
          (snap) => {
            setAdminLogs(
              snap.docs.slice(0, 120).map((d) => ({
                id: d.id,
                ...(d.data() as Omit<AdminLogEntry, 'id'>),
              }))
            );
          },
          () => {}
        )
      );
    }

    if (permissions.canReviewPasses) {
      unsubs.push(
        onSnapshot(
          collection(db, 'gift_certificates'),
          (snap) => {
            setGiftCertificates(
              snap.docs.map((d) => ({
                id: d.id,
                ...(d.data() as Omit<GiftCertificate, 'id'>),
              }))
            );
          },
          () => {}
        )
      );
    }

    return () => {
      for (const u of unsubs) u();
    };
  }, [firebaseUser, permissions]);

  const unreadNotificationsCount = useMemo(() => {
    const readSet = new Set(userProfile?.readNotificationIds || []);
    const dismissedSet = new Set(userProfile?.dismissedNotificationIds || []);
    return notifications.filter(
      (n) => !readSet.has(n.id) && !dismissedSet.has(n.id)
    ).length;
  }, [notifications, userProfile?.readNotificationIds, userProfile?.dismissedNotificationIds]);

  const isPrivacyAccepted = useMemo(() => {
    return (
      localPrivacyAccepted ||
      Number(userProfile?.privacyPolicyAcceptedAt || 0) > 0
    );
  }, [localPrivacyAccepted, userProfile?.privacyPolicyAcceptedAt]);

  const acceptPrivacyPolicy = useCallback(async () => {
    const now = Date.now();
    try {
      localStorage.setItem(PRIVACY_LOCAL_KEY, String(now));
    } catch {
      // Ignore
    }
    setLocalPrivacyAccepted(true);
    if (auth.currentUser) {
      try {
        const idToken = await getIdToken(auth.currentUser);
        await fetch('/api/user/accept-privacy', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${idToken}`,
          },
          body: JSON.stringify({}),
        });
      } catch {
        // Non-fatal; local accepted state persists
      }
    }
  }, []);

  // Invisible background radio engine (starts strictly after splash loading animation, ducks on sound/notifs)
  useEffect(() => {
    const isAppActive =
      authReady &&
      isPrivacyAccepted &&
      Boolean(firebaseUser) &&
      !maintenance.enabled;
    const songUrl = currentRadioSong?.audioUrl;

    if (!isAppActive || !songUrl) {
      if (radioAudioRef.current) {
        radioAudioRef.current.pause();
        radioAudioRef.current.src = '';
      }
      return;
    }

    if (!radioAudioRef.current) {
      radioAudioRef.current = new Audio();
      radioAudioRef.current.loop = true;
    }

    const audio = radioAudioRef.current;
    if (audio.src !== songUrl) {
      audio.src = songUrl;
      audio.volume = 0.42;
    }

    const playPromise = audio.play();
    if (playPromise !== undefined) {
      playPromise.catch(() => {
        // Autoplay policy: trigger play upon the first user interaction
        const onFirstInteraction = () => {
          if (radioAudioRef.current && songUrl) {
            radioAudioRef.current.play().catch(() => {});
          }
          window.removeEventListener('click', onFirstInteraction);
          window.removeEventListener('touchstart', onFirstInteraction);
        };
        window.addEventListener('click', onFirstInteraction, { once: true });
        window.addEventListener('touchstart', onFirstInteraction, { once: true });
      });
    }

    const handleVisibility = () => {
      if (!radioAudioRef.current) return;
      if (document.hidden) {
        radioAudioRef.current.pause();
      } else if (isAppActive && currentRadioSong?.audioUrl) {
        radioAudioRef.current.play().catch(() => {});
      }
    };

    document.addEventListener('visibilitychange', handleVisibility);

    return () => {
      document.removeEventListener('visibilitychange', handleVisibility);
    };
  }, [authReady, isPrivacyAccepted, firebaseUser, maintenance.enabled, currentRadioSong?.audioUrl]);

  const uploadMediaFile = useCallback(
    async (file: File, folder: string): Promise<string> => {
      const uid = auth.currentUser?.uid || 'anon';
      const safeName = `${Date.now()}_${file.name.replace(/[^a-zA-Z0-9._-]/g, '_')}`;
      try {
        const ref = storageRef(storage, `${folder}/${uid}/${safeName}`);
        await uploadBytes(ref, file);
        const url = await getDownloadURL(ref);
        return url;
      } catch {
        // Fallback to compressed inline JPEG data URI for avatars/banners/classroom photos
        return compressImageFileToDataUri(file, 960, 0.78);
      }
    },
    []
  );

  const updateMyProfile = useCallback(
    async (patch: Partial<UserProfile>): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid) return false;
      try {
        await setDoc(doc(db, 'users', uid), patch, { merge: true });
        return true;
      } catch (err) {
        showToast(`Не удалось обновить профиль: ${(err as Error).message}`, 'error');
        return false;
      }
    },
    [showToast]
  );

  const completeRegistration = useCallback(
    async (data: {
      firstName: string;
      lastName: string;
      group: string;
      username?: string;
    }): Promise<boolean> => {
      const user = auth.currentUser;
      if (!user) return false;
      try {
        const idToken = await getIdToken(user, true);
        const resp = await fetch('/api/user/complete-registration', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${idToken}`,
          },
          body: JSON.stringify({
            firstName: data.firstName.trim(),
            lastName: data.lastName.trim(),
            group: data.group.trim(),
            username: data.username?.trim() || '',
            acceptPrivacy: true,
          }),
        });
        const json = (await resp.json()) as { ok: boolean; error?: string };
        if (!resp.ok || !json.ok) {
          showToast(json.error || 'Ошибка завершения регистрации.', 'error');
          return false;
        }
        updateUiPrefs({ selectedGroup: data.group.trim() });
        showToast('Профиль заполнен!', 'success');
        return true;
      } catch (err) {
        showToast((err as Error).message, 'error');
        return false;
      }
    },
    [showToast, updateUiPrefs]
  );

  const claimDailyBonus = useCallback(async (): Promise<boolean> => {
    if (!userProfile) return false;
    const now = Date.now();
    const diff = now - (userProfile.lastDailyBonusEpochMs || 0);
    if (diff < 20 * 3600 * 1000) {
      showToast('Ежедневный бонус уже получен сегодня.', 'info');
      return false;
    }
    const ok = await updateMyProfile({
      pointsBalance: (userProfile.pointsBalance || 0) + 25,
      lastDailyBonusEpochMs: now,
    });
    if (ok) {
      haptic('success');
      showToast('+25 баллов начислено!', 'success');
    }
    return ok;
  }, [haptic, showToast, updateMyProfile, userProfile]);

  const redeemGiftCertificate = useCallback(
    async (rawCode: string): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      const code = rawCode.trim().toUpperCase();
      if (!uid || !code || !userProfile) return false;
      const cert = giftCertificates.find(
        (c) => c.code.toUpperCase() === code && c.isActive
      );
      if (!cert) {
        showToast('Сертификат не найден или неактивен.', 'error');
        return false;
      }
      if (cert.usedByUids.includes(uid)) {
        showToast('Вы уже активировали этот сертификат.', 'info');
        return false;
      }
      if (cert.usedByUids.length >= cert.maxUses) {
        showToast('Лимит активаций сертификата исчерпан.', 'error');
        return false;
      }
      try {
        await runTransaction(db, async (tx) => {
          tx.set(
            doc(db, 'gift_certificates', cert.id),
            { usedByUids: [...cert.usedByUids, uid] },
            { merge: true }
          );
          tx.set(
            doc(db, 'users', uid),
            { pointsBalance: (userProfile.pointsBalance || 0) + cert.points },
            { merge: true }
          );
        });
        haptic('success');
        showToast(`Активирован сертификат: +${cert.points} баллов!`, 'success');
        return true;
      } catch (err) {
        showToast((err as Error).message, 'error');
        return false;
      }
    },
    [giftCertificates, haptic, showToast, userProfile]
  );

  const saveMyStudentPass = useCallback(
    async (input: {
      fullName: string;
      groupName: string;
      officialPassNumber: string;
      cardUid: string;
      cardTech: string;
      cardDesignId: string;
      requestNote: string;
    }): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid) return false;
      const now = Date.now();
      const cardUid = input.cardUid.trim();
      const cardUidKey = cardUid.replace(/[:\s-]/g, '').toUpperCase() || uid;
      const designId = normalizePassDesignId(
        input.cardDesignId,
        newYearState.isSeasonActive
      );

      // Strict 21-field StudentPass schema matching /firestore.rules
      const payload: StudentPass = {
        userId: uid,
        fullName: input.fullName.trim(),
        groupName: input.groupName.trim(),
        collegeName: 'УО «Калинковичский государственный колледж хлебопродуктов»',
        officialPassNumber: input.officialPassNumber.trim(),
        cardUid,
        cardUidKey,
        cardTech: input.cardTech || 'NFC / MIFARE',
        cardDesignId: designId,
        status: myStudentPass?.status === 'VERIFIED' ? 'VERIFIED' : 'PENDING',
        preferredChannel: 'QR / NFC',
        providerId: myStudentPass?.providerId || 'unconnected',
        turnstileIntegrationReady: Boolean(myStudentPass?.turnstileIntegrationReady),
        credentialRefId: myStudentPass?.credentialRefId || '',
        requestNote: input.requestNote.trim(),
        reviewComment: myStudentPass?.reviewComment || '',
        reviewedByUid: myStudentPass?.reviewedByUid || '',
        reviewedByName: myStudentPass?.reviewedByName || '',
        requestedAtEpochMs: myStudentPass?.requestedAtEpochMs || now,
        reviewedAtEpochMs: myStudentPass?.reviewedAtEpochMs || 0,
        updatedAtEpochMs: now,
      };

      try {
        await setDoc(doc(db, 'student_passes', uid), payload);
        if (cardUid) {
          await setDoc(doc(db, 'student_pass_claims', cardUidKey), {
            cardUidKey,
            ownerUid: uid,
            updatedAtEpochMs: now,
          });
        }
        playSound('pass_added');
        haptic('success');
        showToast('Пропуск сохранён и отправлен на синхронизацию!', 'success');
        return true;
      } catch (err) {
        showToast(`Ошибка сохранения пропуска: ${(err as Error).message}`, 'error');
        return false;
      }
    },
    [haptic, myStudentPass, newYearState.isSeasonActive, playSound, showToast]
  );

  const updateMyPassDesign = useCallback(
    async (designId: string): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid || !myStudentPass) return false;
      const normalized = normalizePassDesignId(
        designId,
        newYearState.isSeasonActive
      );
      try {
        await setDoc(doc(db, 'student_passes', uid), {
          ...myStudentPass,
          cardDesignId: normalized,
          updatedAtEpochMs: Date.now(),
        });
        haptic('selection');
        return true;
      } catch (err) {
        showToast((err as Error).message, 'error');
        return false;
      }
    },
    [haptic, myStudentPass, newYearState.isSeasonActive, showToast]
  );

  const subscribeTeacherReviews = useCallback(
    (teacherId: string, cb: (reviews: TeacherReview[]) => void) => {
      const q = query(
        collection(db, 'teachers', teacherId, 'reviews'),
        orderBy('updatedAtEpochMs', 'desc')
      );
      return onSnapshot(
        q,
        (snap) => {
          cb(
            snap.docs.map((d) => ({
              id: d.id,
              ...(d.data() as Omit<TeacherReview, 'id'>),
            }))
          );
        },
        () => cb([])
      );
    },
    []
  );

  const submitTeacherReview = useCallback(
    async (teacherId: string, rating: number, comment: string): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid || !userProfile) return false;
      const cleanRating = Math.max(1, Math.min(5, Math.round(rating)));
      const now = Date.now();
      try {
        await runTransaction(db, async (tx) => {
          const teacherRef = doc(db, 'teachers', teacherId);
          const reviewRef = doc(db, 'teachers', teacherId, 'reviews', uid);
          const [tSnap, rSnap] = await Promise.all([
            tx.get(teacherRef),
            tx.get(reviewRef),
          ]);
          const tData = tSnap.data() || {};
          const starCounts: Record<string, number> = {
            '1': Number(tData.starCounts?.['1'] ?? 0),
            '2': Number(tData.starCounts?.['2'] ?? 0),
            '3': Number(tData.starCounts?.['3'] ?? 0),
            '4': Number(tData.starCounts?.['4'] ?? 0),
            '5': Number(tData.starCounts?.['5'] ?? 0),
          };
          if (rSnap.exists()) {
            const oldR = String(Math.round(Number(rSnap.data()?.rating ?? 5)));
            starCounts[oldR] = Math.max(0, (starCounts[oldR] || 0) - 1);
          }
          starCounts[String(cleanRating)] =
            (starCounts[String(cleanRating)] || 0) + 1;
          const totalCount = Object.values(starCounts).reduce((a, b) => a + b, 0);
          const totalScore = Object.entries(starCounts).reduce(
            (sum, [star, count]) => sum + Number(star) * count,
            0
          );
          const avg = totalCount > 0 ? Number((totalScore / totalCount).toFixed(2)) : 0;

          tx.set(reviewRef, {
            id: uid,
            teacherId,
            authorId: uid,
            authorName:
              userProfile.name ||
              [userProfile.firstName, userProfile.lastName].filter(Boolean).join(' ') ||
              userProfile.username ||
              'Студент',
            authorAvatarId: userProfile.avatarId || '',
            rating: cleanRating,
            comment: comment.trim(),
            createdAtEpochMs: rSnap.exists()
              ? Number(rSnap.data()?.createdAtEpochMs ?? now)
              : now,
            updatedAtEpochMs: now,
          });
          tx.set(
            teacherRef,
            {
              averageRating: avg,
              ratingsCount: totalCount,
              starCounts,
              updatedAtEpochMs: now,
            },
            { merge: true }
          );
        });
        haptic('success');
        showToast('Отзыв опубликован!', 'success');
        return true;
      } catch (err) {
        showToast(`Ошибка публикации отзыва: ${(err as Error).message}`, 'error');
        return false;
      }
    },
    [haptic, showToast, userProfile]
  );

  const submitClassroomRating = useCallback(
    async (roomName: string, rating: number): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid) return false;
      const roomId = await stableClassroomDocId(roomName);
      const cleanRating = Math.max(1, Math.min(5, Math.round(rating)));
      const now = Date.now();
      try {
        await runTransaction(db, async (tx) => {
          const roomRef = doc(db, 'classrooms', roomId);
          const ratingRef = doc(db, 'classrooms', roomId, 'ratings', uid);
          const [roomSnap, rateSnap] = await Promise.all([
            tx.get(roomRef),
            tx.get(ratingRef),
          ]);
          const data = roomSnap.data() || {};
          const starCounts: Record<string, number> = {
            '1': Number(data.starCounts?.['1'] ?? 0),
            '2': Number(data.starCounts?.['2'] ?? 0),
            '3': Number(data.starCounts?.['3'] ?? 0),
            '4': Number(data.starCounts?.['4'] ?? 0),
            '5': Number(data.starCounts?.['5'] ?? 0),
          };
          if (rateSnap.exists()) {
            const prevStar = String(Math.round(Number(rateSnap.data()?.rating ?? 5)));
            starCounts[prevStar] = Math.max(0, (starCounts[prevStar] || 0) - 1);
          }
          starCounts[String(cleanRating)] =
            (starCounts[String(cleanRating)] || 0) + 1;
          const totalCount = Object.values(starCounts).reduce((a, b) => a + b, 0);
          const totalScore = Object.entries(starCounts).reduce(
            (sum, [star, count]) => sum + Number(star) * count,
            0
          );
          const avg = totalCount > 0 ? Number((totalScore / totalCount).toFixed(2)) : 0;

          tx.set(ratingRef, {
            id: uid,
            roomId,
            userId: uid,
            rating: cleanRating,
            updatedAtEpochMs: now,
          });
          tx.set(roomRef, {
            id: roomId,
            roomName: String(data.roomName || roomName),
            description: String(data.description || ''),
            photos: Array.isArray(data.photos) ? data.photos : [],
            averageRating: avg,
            ratingsCount: totalCount,
            starCounts,
            updatedAtEpochMs: now,
          });
        });
        haptic('success');
        showToast('Оценка кабинета сохранена!', 'success');
        return true;
      } catch (err) {
        showToast(`Не удалось оценить кабинет: ${(err as Error).message}`, 'error');
        return false;
      }
    },
    [haptic, showToast]
  );

  const toggleNewsLike = useCallback(async (postId: string) => {
    const uid = auth.currentUser?.uid;
    if (!uid) return;
    const post = newsPosts.find((p) => p.id === postId);
    if (!post) return;
    const hasLiked = post.likedByUids.includes(uid);
    const nextLikes = hasLiked
      ? post.likedByUids.filter((id) => id !== uid)
      : [...post.likedByUids, uid];
    await setDoc(
      doc(db, 'news', postId),
      { likedByUids: nextLikes },
      { merge: true }
    ).catch(() => {});
  }, [newsPosts]);

  const voteNewsPoll = useCallback(
    async (postId: string, optionId: string) => {
      const uid = auth.currentUser?.uid;
      if (!uid) return;
      const post = newsPosts.find((p) => p.id === postId);
      if (!post?.poll) return;
      const updatedOptions = post.poll.options.map((opt) => {
        const cleaned = opt.voterUids.filter((id) => id !== uid);
        if (opt.id === optionId && !opt.voterUids.includes(uid)) {
          return { ...opt, voterUids: [...cleaned, uid] };
        }
        return post.poll?.allowMultiple ? opt : { ...opt, voterUids: cleaned };
      });
      await setDoc(
        doc(db, 'news', postId),
        { poll: { ...post.poll, options: updatedOptions } },
        { merge: true }
      ).catch(() => {});
    },
    [newsPosts]
  );

  const toggleNewsRsvp = useCallback(
    async (postId: string) => {
      const uid = auth.currentUser?.uid;
      if (!uid) return;
      const post = newsPosts.find((p) => p.id === postId);
      if (!post?.miniApp) return;
      const current = post.miniApp.rsvpUids || [];
      const next = current.includes(uid)
        ? current.filter((x) => x !== uid)
        : [...current, uid];
      await setDoc(
        doc(db, 'news', postId),
        { miniApp: { ...post.miniApp, rsvpUids: next } },
        { merge: true }
      ).catch(() => {});
    },
    [newsPosts]
  );

  const subscribeNewsComments = useCallback(
    (postId: string, cb: (comments: NewsComment[]) => void) => {
      const q = query(
        collection(db, 'news', postId, 'comments'),
        orderBy('createdAtEpochMs', 'asc')
      );
      return onSnapshot(
        q,
        (snap) => {
          cb(
            snap.docs.map((d) => ({
              id: d.id,
              ...(d.data() as Omit<NewsComment, 'id'>),
            }))
          );
        },
        () => cb([])
      );
    },
    []
  );

  const addNewsComment = useCallback(
    async (postId: string, text: string): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      const clean = text.trim();
      if (!uid || !clean || !userProfile) return false;
      const commentId = `c_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
      try {
        await setDoc(doc(db, 'news', postId, 'comments', commentId), {
          id: commentId,
          postId,
          authorId: uid,
          authorName:
            userProfile.name || userProfile.username || 'Студент',
          authorAvatarId: userProfile.avatarId || '',
          text: clean,
          createdAtEpochMs: Date.now(),
        });
        const post = newsPosts.find((p) => p.id === postId);
        if (post) {
          await setDoc(
            doc(db, 'news', postId),
            { commentsCount: (post.commentsCount || 0) + 1 },
            { merge: true }
          );
        }
        return true;
      } catch (err) {
        showToast((err as Error).message, 'error');
        return false;
      }
    },
    [newsPosts, showToast, userProfile]
  );

  const markNotificationRead = useCallback(
    async (id: string) => {
      if (!userProfile) return;
      const current = userProfile.readNotificationIds || [];
      if (current.includes(id)) return;
      await updateMyProfile({ readNotificationIds: [...current, id] });
    },
    [updateMyProfile, userProfile]
  );

  const markAllNotificationsRead = useCallback(async () => {
    if (!userProfile) return;
    const allIds = Array.from(
      new Set([...(userProfile.readNotificationIds || []), ...notifications.map((n) => n.id)])
    );
    await updateMyProfile({ readNotificationIds: allIds });
  }, [notifications, updateMyProfile, userProfile]);

  const sendFriendRequest = useCallback(
    async (toUid: string): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid || uid === toUid) return false;
      const existing = friendRequests.find(
        (fr) =>
          (fr.fromUid === uid && fr.toUid === toUid) ||
          (fr.fromUid === toUid && fr.toUid === uid)
      );
      if (existing) {
        showToast('Запрос или дружба уже существует.', 'info');
        return false;
      }
      const id = `fr_${[uid, toUid].sort().join('_')}`;
      try {
        await setDoc(doc(db, 'friend_requests', id), {
          fromUid: uid,
          toUid,
          status: 'pending',
          createdAtEpochMs: Date.now(),
          updatedAtEpochMs: Date.now(),
        });
        showToast('Запрос в друзья отправлен!', 'success');
        return true;
      } catch (err) {
        showToast((err as Error).message, 'error');
        return false;
      }
    },
    [friendRequests, showToast]
  );

  const respondFriendRequest = useCallback(
    async (reqId: string, status: 'accepted' | 'declined') => {
      if (status === 'declined') {
        await deleteDoc(doc(db, 'friend_requests', reqId)).catch(() => {});
      } else {
        await setDoc(
          doc(db, 'friend_requests', reqId),
          { status, updatedAtEpochMs: Date.now() },
          { merge: true }
        ).catch(() => {});
      }
    },
    []
  );

  const removeFriendship = useCallback(
    async (otherUid: string) => {
      const uid = auth.currentUser?.uid;
      if (!uid) return;
      const found = friendRequests.find(
        (fr) =>
          (fr.fromUid === uid && fr.toUid === otherUid) ||
          (fr.fromUid === otherUid && fr.toUid === uid)
      );
      if (found) {
        await deleteDoc(doc(db, 'friend_requests', found.id)).catch(() => {});
      }
    },
    [friendRequests]
  );

  const submitSupportTicket = useCallback(
    async (data: {
      category: string;
      subject: string;
      message: string;
    }): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid || !userProfile) return false;
      const id = `tkt_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
      try {
        await setDoc(doc(db, 'support_tickets', id), {
          id,
          userUid: uid,
          userName: userProfile.name || userProfile.username || 'Студент',
          userGroup: userProfile.group || 'Без группы',
          category: data.category,
          subject: data.subject.trim(),
          message: data.message.trim(),
          status: 'open',
          createdAtEpochMs: Date.now(),
          updatedAtEpochMs: Date.now(),
        });
        showToast('Обращение отправлено в поддержку!', 'success');
        return true;
      } catch (err) {
        showToast((err as Error).message, 'error');
        return false;
      }
    },
    [showToast, userProfile]
  );

  const submitUserReport = useCallback(
    async (data: {
      targetType: string;
      targetId: string;
      targetLabel: string;
      reason: string;
    }): Promise<boolean> => {
      const uid = auth.currentUser?.uid;
      if (!uid || !userProfile) return false;
      const id = `rep_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
      try {
        await setDoc(doc(db, 'user_reports', id), {
          id,
          reporterUid: uid,
          reporterName: userProfile.name || userProfile.username || 'Студент',
          targetType: data.targetType,
          targetId: data.targetId,
          targetLabel: data.targetLabel,
          reason: data.reason.trim(),
          status: 'open',
          createdAtEpochMs: Date.now(),
          updatedAtEpochMs: Date.now(),
        });
        showToast('Жалоба отправлена модераторам.', 'success');
        return true;
      } catch (err) {
        showToast((err as Error).message, 'error');
        return false;
      }
    },
    [showToast, userProfile]
  );

  const acknowledgeRoleGrantNotice = useCallback(async (id: string) => {
    setActiveRoleGrantNotice(null);
    await setDoc(
      doc(db, 'role_grant_notices', id),
      { acknowledged: true },
      { merge: true }
    ).catch(() => {});
  }, []);

  const adminRequest = useCallback(
    async <T = Record<string, unknown>>(
      endpoint: string,
      body: Record<string, unknown>
    ): Promise<{ ok: boolean; error?: string; data?: T }> => {
      const user = auth.currentUser;
      if (!user) return { ok: false, error: 'Нет активной сессии.' };
      try {
        const idToken = await getIdToken(user, true);
        const resp = await fetch(`/api/admin/${endpoint}`, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${idToken}`,
          },
          body: JSON.stringify(body),
        });
        const json = (await resp.json()) as {
          ok: boolean;
          error?: string;
        } & T;
        if (!resp.ok || !json.ok) {
          showToast(json.error || 'Ошибка выполнения операции.', 'error');
          return { ok: false, error: json.error };
        }
        return { ok: true, data: json };
      } catch (err) {
        const msg = (err as Error).message;
        showToast(msg, 'error');
        return { ok: false, error: msg };
      }
    },
    [showToast]
  );

  const saveCustomGroupSchedule = useCallback(
    async (
      groupName: string,
      course: number,
      days: Record<string, Lesson[]>
    ): Promise<boolean> => {
      const numMatch = /\d+/.exec(groupName);
      const docId = numMatch
        ? `group_${numMatch[0]}`
        : `group_${groupName.toLowerCase().replace(/[^a-z0-9_]/g, '_')}`;
      const res = await adminRequest('group-schedule', {
        docId,
        data: { id: docId, groupName, course, days },
      });
      if (res.ok) {
        showToast(`Расписание для ${groupName} сохранено!`, 'success');
      }
      return res.ok;
    },
    [adminRequest, showToast]
  );

  const saveClassroomOwnerDetails = useCallback(
    async (data: {
      roomName: string;
      description: string;
      photos: string[];
    }): Promise<boolean> => {
      const roomId = await stableClassroomDocId(data.roomName);
      const res = await adminRequest('classroom', {
        roomId,
        roomName: data.roomName.trim(),
        description: data.description.trim(),
        photos: data.photos.slice(0, 6),
      });
      if (res.ok) {
        showToast(`Кабинет ${data.roomName} обновлён!`, 'success');
      }
      return res.ok;
    },
    [adminRequest, showToast]
  );

  const value: HbkContextValue = {
    authReady,
    authBusy,
    authError,
    serverHealth,
    firebaseUser,
    userProfile,
    effectiveRole,
    permissions,
    insideTelegram,
    isPrivacyAccepted,
    acceptPrivacyPolicy,
    signInWithTelegram,
    signInWithGoogle,
    linkTelegramWithGoogle,
    unlinkTelegram,
    signOutUser,
    completeRegistration,
    uiPrefs,
    resolvedUiPrefs,
    theme,
    updateUiPrefs,
    setThemeId,
    allUsers,
    groups,
    selectedGroup: uiPrefs.selectedGroup,
    setSelectedGroup,
    customSchedules,
    substitutions,
    newsPosts,
    notifications,
    unreadNotificationsCount,
    teachers,
    classrooms,
    myStudentPass,
    allStudentPasses,
    friendRequests,
    supportTickets,
    userReports,
    adminLogs,
    giftCertificates,
    maintenance,
    sectionsAccess,
    newYearConfig,
    newYearState,
    activeRoleGrantNotice,
    currentRadioSong,
    acknowledgeRoleGrantNotice,
    showToast,
    toasts,
    playSound,
    haptic,
    uploadMediaFile,
    updateMyProfile,
    claimDailyBonus,
    redeemGiftCertificate,
    saveMyStudentPass,
    updateMyPassDesign,
    subscribeTeacherReviews,
    submitTeacherReview,
    submitClassroomRating,
    toggleNewsLike,
    voteNewsPoll,
    toggleNewsRsvp,
    subscribeNewsComments,
    addNewsComment,
    markNotificationRead,
    markAllNotificationsRead,
    sendFriendRequest,
    respondFriendRequest,
    removeFriendship,
    submitSupportTicket,
    submitUserReport,
    adminRequest,
    saveCustomGroupSchedule,
    saveClassroomOwnerDetails,
  };

  return <HbkContext.Provider value={value}>{children}</HbkContext.Provider>;
};

export function useHbk(): HbkContextValue {
  const ctx = useContext(HbkContext);
  if (!ctx) throw new Error('useHbk must be used inside HbkProvider');
  return ctx;
}
