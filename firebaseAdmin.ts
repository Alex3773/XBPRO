import fs from 'node:fs';
import path from 'node:path';
import {
  applicationDefault,
  cert,
  getApps,
  initializeApp,
  type App,
  type ServiceAccount,
} from 'firebase-admin/app';
import { getAuth, type Auth } from 'firebase-admin/auth';
import { getFirestore, type Firestore } from 'firebase-admin/firestore';
import type { TelegramWebAppUser } from './telegramAuth.js';

export const FIREBASE_PROJECT_ID =
  process.env.FIREBASE_PROJECT_ID || 'gen-lang-client-0177720116';
export const FIREBASE_DATABASE_ID =
  process.env.FIREBASE_DATABASE_ID ||
  'ai-studio-android-e056a38d-fa3e-432c-af12-8bf2e80a42d9';
export const FIREBASE_STORAGE_BUCKET =
  process.env.FIREBASE_STORAGE_BUCKET || 'gen-lang-client-0177720116.firebasestorage.app';

export const ROOT_OWNER_EMAILS = new Set([
  'sasha.evanof.2009@gmail.com',
  'larybusiness77@gmail.com',
]);

export type CanonicalRole =
  | 'owner'
  | 'super_admin'
  | 'admin'
  | 'moderator'
  | 'junior_moderator'
  | 'tester'
  | 'user';

const ROLE_LEVELS: Record<CanonicalRole, number> = {
  owner: 5,
  super_admin: 4,
  admin: 3,
  moderator: 2,
  junior_moderator: 1,
  tester: 1,
  user: 0,
};

export function normalizeRoleString(raw?: string | null): CanonicalRole {
  const val = String(raw || '').trim().toLowerCase();
  if (val === 'owner' || val === 'developer' || val === 'владелец') return 'owner';
  if (val === 'super_admin' || val === 'superadmin' || val === 'суперадмин')
    return 'super_admin';
  if (val === 'admin' || val === 'администратор' || val === 'админ') return 'admin';
  if (val === 'moderator' || val === 'модератор') return 'moderator';
  if (val === 'junior_moderator' || val === 'juniormod' || val === 'мл. модератор')
    return 'junior_moderator';
  if (val === 'tester' || val === 'тестер') return 'tester';
  return 'user';
}

export function getRoleLevel(role: CanonicalRole): number {
  return ROLE_LEVELS[role] ?? 0;
}

interface AdminBundle {
  app: App;
  auth: Auth;
  db: Firestore;
}

let cachedBundle: AdminBundle | null = null;
let initError: string | null = null;

function parseServiceAccount(): ServiceAccount | null {
  const inlineJson = (process.env.FIREBASE_SERVICE_ACCOUNT_JSON || '').trim();
  if (inlineJson) {
    try {
      return JSON.parse(inlineJson) as ServiceAccount;
    } catch (err) {
      initError = `Ошибка разбора FIREBASE_SERVICE_ACCOUNT_JSON: ${(err as Error).message}`;
      return null;
    }
  }

  const filePathEnv = (
    process.env.FIREBASE_SERVICE_ACCOUNT_PATH || './service-account.json'
  ).trim();
  if (filePathEnv) {
    const resolved = path.isAbsolute(filePathEnv)
      ? filePathEnv
      : path.resolve(process.cwd(), filePathEnv);
    if (fs.existsSync(resolved)) {
      try {
        const content = fs.readFileSync(resolved, 'utf8');
        return JSON.parse(content) as ServiceAccount;
      } catch (err) {
        initError = `Ошибка чтения ${resolved}: ${(err as Error).message}`;
        return null;
      }
    }
  }

  return null;
}

export function getFirebaseAdmin(): AdminBundle | null {
  if (cachedBundle) return cachedBundle;
  if (initError) return null;

  try {
    const apps = getApps();
    let app: App;
    if (apps.length > 0) {
      app = apps[0];
    } else {
      const sa = parseServiceAccount();
      if (sa) {
        app = initializeApp({
          credential: cert(sa),
          projectId: sa.projectId || FIREBASE_PROJECT_ID,
          storageBucket: FIREBASE_STORAGE_BUCKET,
        });
      } else if (process.env.GOOGLE_APPLICATION_CREDENTIALS) {
        app = initializeApp({
          credential: applicationDefault(),
          projectId: FIREBASE_PROJECT_ID,
          storageBucket: FIREBASE_STORAGE_BUCKET,
        });
      } else {
        initError =
          'Не найден ключ сервисного аккаунта Firebase Admin (FIREBASE_SERVICE_ACCOUNT_PATH или FIREBASE_SERVICE_ACCOUNT_JSON).';
        return null;
      }
    }

    const auth = getAuth(app);
    const db = getFirestore(app, FIREBASE_DATABASE_ID);
    db.settings({ ignoreUndefinedProperties: true });

    cachedBundle = { app, auth, db };
    return cachedBundle;
  } catch (err) {
    initError = `Ошибка инициализации Firebase Admin: ${(err as Error).message}`;
    return null;
  }
}

export function getAdminInitError(): string | null {
  getFirebaseAdmin();
  return initError;
}

export interface ActorContext {
  uid: string;
  email: string;
  emailVerified: boolean;
  role: CanonicalRole;
  level: number;
  isOwner: boolean;
  isSuperAdmin: boolean;
  isAdmin: boolean;
  isModerator: boolean;
  isStaff: boolean;
  isBlocked: boolean;
  isDeleted: boolean;
  userDoc: Record<string, unknown> | null;
}

export function getOwnerTelegramIds(): Set<string> {
  const raw = (process.env.OWNER_TELEGRAM_IDS || '').trim();
  const ids = new Set<string>();
  if (!raw) return ids;
  for (const part of raw.split(',')) {
    const clean = part.trim();
    if (clean) ids.add(clean);
  }
  return ids;
}

export async function resolveActorContext(
  authorizationHeader?: string
): Promise<ActorContext | null> {
  const bundle = getFirebaseAdmin();
  if (!bundle) return null;

  const header = (authorizationHeader || '').trim();
  const match = /^Bearer\s+(.+)$/i.exec(header);
  if (!match) return null;

  const idToken = match[1].trim();
  if (!idToken) return null;

  try {
    const decoded = await bundle.auth.verifyIdToken(idToken);
    const uid = decoded.uid;
    const email = String(decoded.email || '').trim().toLowerCase();
    const emailVerified = Boolean(decoded.email_verified);

    const [userSnap, adminSnap] = await Promise.all([
      bundle.db.collection('users').doc(uid).get(),
      bundle.db.collection('admins').doc(uid).get(),
    ]);

    const userDoc = userSnap.exists
      ? (userSnap.data() as Record<string, unknown>)
      : null;
    const adminDoc = adminSnap.exists
      ? (adminSnap.data() as Record<string, unknown>)
      : null;

    const ownerByEmail = emailVerified && ROOT_OWNER_EMAILS.has(email);
    const ownerByClaim = decoded.isOwner === true;

    let effectiveRole: CanonicalRole = ownerByEmail || ownerByClaim ? 'owner' : 'user';
    const userRole = normalizeRoleString(userDoc?.role as string | undefined);
    const adminRole = normalizeRoleString(adminDoc?.role as string | undefined);

    if (getRoleLevel(userRole) > getRoleLevel(effectiveRole)) {
      effectiveRole = userRole;
    }
    if (getRoleLevel(adminRole) > getRoleLevel(effectiveRole)) {
      effectiveRole = adminRole;
    }

    const level = getRoleLevel(effectiveRole);
    const isBlocked = Boolean(userDoc?.isBlocked);
    const isDeleted = Boolean(userDoc?.isDeleted);

    return {
      uid,
      email,
      emailVerified,
      role: effectiveRole,
      level,
      isOwner: effectiveRole === 'owner',
      isSuperAdmin: level >= 4,
      isAdmin: level >= 3,
      isModerator: level >= 2,
      isStaff: level >= 1,
      isBlocked,
      isDeleted,
      userDoc,
    };
  } catch {
    return null;
  }
}

export async function resolveAndEnsureTelegramAccount(
  tgUser: TelegramWebAppUser
): Promise<{
  uid: string;
  customToken: string;
  linkedFromGoogle: boolean;
  isNewUser: boolean;
}> {
  const bundle = getFirebaseAdmin();
  if (!bundle) {
    throw new Error(getAdminInitError() || 'Firebase Admin не инициализирован');
  }

  const tgIdStr = String(tgUser.id);
  const linkRef = bundle.db.collection('telegram_links').doc(tgIdStr);
  const linkSnap = await linkRef.get();

  let targetUid = `tg_${tgIdStr}`;
  let linkedFromGoogle = false;

  if (linkSnap.exists) {
    const linkData = linkSnap.data() as Record<string, unknown> | undefined;
    const mappedUid = String(linkData?.uid || '').trim();
    if (mappedUid) {
      targetUid = mappedUid;
      linkedFromGoogle = !mappedUid.startsWith('tg_');
    }
  }

  const ownerTgIds = getOwnerTelegramIds();
  const isOwnerTg = ownerTgIds.has(tgIdStr);

  // Ensure Firebase Auth user exists for custom token minting
  try {
    await bundle.auth.getUser(targetUid);
  } catch {
    const fullName = [tgUser.first_name, tgUser.last_name]
      .filter(Boolean)
      .join(' ')
      .trim();
    await bundle.auth.createUser({
      uid: targetUid,
      displayName: fullName || tgUser.username || `Пользователь ${tgIdStr}`,
      photoURL:
        tgUser.photo_url && tgUser.photo_url.startsWith('https://')
          ? tgUser.photo_url
          : undefined,
    });
  }

  const userRef = bundle.db.collection('users').doc(targetUid);
  const userSnap = await userRef.get();
  const existing = userSnap.exists
    ? (userSnap.data() as Record<string, unknown>)
    : null;
  const isNewUser = !existing;
  const now = Date.now();

  const fullName = [tgUser.first_name, tgUser.last_name]
    .filter(Boolean)
    .join(' ')
    .trim();
  const tgHandle = tgUser.username ? `@${tgUser.username}` : '';

  if (isNewUser) {
    const role: CanonicalRole = isOwnerTg ? 'owner' : 'user';
    const initialUsername =
      tgUser.username?.trim() ||
      `tg_${tgIdStr}`;
    await userRef.set({
      uid: targetUid,
      username: initialUsername,
      name: fullName || tgUser.first_name,
      firstName: tgUser.first_name || '',
      lastName: tgUser.last_name || '',
      email: '',
      group: '',
      role,
      description: '',
      statusText: '',
      telegram: tgHandle,
      telegramId: tgIdStr,
      steam: '',
      vk: '',
      tiktok: '',
      bannerUri: '',
      bannerPreset: 'obsidian_mesh',
      bannerAppearEffect: 'fade',
      isLiveBanner: false,
      avatarId: tgUser.photo_url || '',
      isLiveAvatar: false,
      avatarEffect: 'none',
      avatarAppearEffect: 'none',
      avatarFrame: 'none',
      avatarShape: 'circle',
      profileEffect: 'none',
      profileBorderEffect: 'none',
      aboutGlowEffect: 'none',
      isProfileEffectEnabled: true,
      isAvatarEffectEnabled: true,
      effectIntensity: 1.0,
      profileBadge: '',
      profileBackground: 'default',
      activeEffects: [],
      isPowerSaveMode: false,
      selectedTheme: 'BLACK_SILVER',
      showcaseItems: [],
      pointsBalance: 0,
      lastDailyBonusEpochMs: 0,
      equippedCarId: '',
      equippedFrameId: 'none',
      equippedAvatarId: '',
      readNotificationIds: [],
      dismissedNotificationIds: [],
      profileMusicTitle: '',
      profileMusicArtist: '',
      profileMusicUrl: '',
      isProfileCompleted: false,
      privacyPolicyAcceptedAt: 0,
      isBlocked: false,
      blockReason: '',
      isDeleted: false,
      isOnline: true,
      lastActiveEpochMs: now,
      createdAtEpochMs: now,
    });
  } else {
    const patch: Record<string, unknown> = {
      telegramId: tgIdStr,
      isOnline: true,
      lastActiveEpochMs: now,
    };
    if (tgHandle && !existing.telegram) {
      patch.telegram = tgHandle;
    }
    if (tgUser.photo_url && !existing.avatarId) {
      patch.avatarId = tgUser.photo_url;
    }
    if (isOwnerTg && normalizeRoleString(existing.role as string) !== 'owner') {
      patch.role = 'owner';
    }
    await userRef.set(patch, { merge: true });
  }

  await linkRef.set(
    {
      tgId: tgIdStr,
      uid: targetUid,
      tgUsername: tgHandle,
      tgFirstName: tgUser.first_name || '',
      tgLastName: tgUser.last_name || '',
      updatedAtEpochMs: now,
    },
    { merge: true }
  );

  // Sync claims so Firebase client rules & app state can identify role & Telegram binding
  const refreshedSnap = await userRef.get();
  const finalUserDoc = (refreshedSnap.data() || {}) as Record<string, unknown>;
  const finalEmail = String(finalUserDoc.email || '').trim().toLowerCase();
  const isOwnerFinal =
    isOwnerTg ||
    normalizeRoleString(finalUserDoc.role as string) === 'owner' ||
    ROOT_OWNER_EMAILS.has(finalEmail);

  const customToken = await bundle.auth.createCustomToken(targetUid, {
    telegramId: tgIdStr,
    linkedFromGoogle,
    isOwner: isOwnerFinal,
  });

  return {
    uid: targetUid,
    customToken,
    linkedFromGoogle,
    isNewUser,
  };
}
