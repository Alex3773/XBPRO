import 'dotenv/config';
import fs from 'node:fs';
import path from 'node:path';
import cors from 'cors';
import express, { type Request, type Response } from 'express';
import { FieldValue } from 'firebase-admin/firestore';
import { verifyTelegramInitData } from './telegramAuth.js';
import {
  getAdminInitError,
  getFirebaseAdmin,
  getRoleLevel,
  normalizeRoleString,
  resolveActorContext,
  resolveAndEnsureTelegramAccount,
  ROOT_OWNER_EMAILS,
  type ActorContext,
} from './firebaseAdmin.js';

const PORT = Number.parseInt(process.env.PORT || '3001', 10) || 3001;
const BOT_TOKEN = (process.env.BOT_TOKEN || '').trim();
const MAX_AUTH_AGE_SECONDS =
  Number.parseInt(process.env.TELEGRAM_AUTH_MAX_AGE_SECONDS || '86400', 10) ||
  86400;

const app = express();
app.use(cors());
app.use(express.json({ limit: '6mb' }));

function requireString(val: unknown, fallback = ''): string {
  return typeof val === 'string' ? val.trim() : fallback;
}

async function writeAuditLog(
  actor: ActorContext,
  action: string,
  targetId: string,
  details: string
): Promise<void> {
  const bundle = getFirebaseAdmin();
  if (!bundle) return;
  try {
    const id = `log_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;
    await bundle.db.collection('admin_logs').doc(id).set({
      id,
      adminUid: actor.uid,
      adminName:
        String(actor.userDoc?.name || actor.userDoc?.username || actor.email || 'Администратор'),
      action,
      targetId,
      details,
      timestampEpochMs: Date.now(),
    });
  } catch {
    // Non-fatal
  }
}

async function requireActor(
  req: Request,
  res: Response
): Promise<ActorContext | null> {
  const actor = await resolveActorContext(req.headers.authorization);
  if (!actor) {
    res.status(401).json({ ok: false, error: 'Требуется авторизация.' });
    return null;
  }
  if (actor.isBlocked || actor.isDeleted) {
    res.status(403).json({ ok: false, error: 'Доступ ограничен.' });
    return null;
  }
  return actor;
}

app.get('/api/health', (_req: Request, res: Response) => {
  const bundle = getFirebaseAdmin();
  const adminError = getAdminInitError();
  res.json({
    ok: true,
    version: '2.5.12',
    botConfigured: Boolean(BOT_TOKEN),
    adminConfigured: Boolean(bundle),
    authReady: Boolean(BOT_TOKEN && bundle),
    adminHint: bundle ? undefined : adminError || 'Firebase Admin не настроен',
  });
});

// 1. Verify Telegram WebApp initData & mint Firebase Custom Token
app.post('/api/auth/telegram', async (req: Request, res: Response) => {
  const initData = requireString(req.body?.initData);
  const verified = verifyTelegramInitData(
    initData,
    BOT_TOKEN,
    MAX_AUTH_AGE_SECONDS
  );

  if (!verified.ok) {
    res.status(401).json({
      ok: false,
      code: verified.code,
      error: verified.error,
    });
    return;
  }

  const bundle = getFirebaseAdmin();
  if (!bundle) {
    res.status(503).json({
      ok: false,
      code: 'ADMIN_NOT_CONFIGURED',
      error:
        getAdminInitError() ||
        'Сервер авторизации Firebase Admin ещё не настроен.',
    });
    return;
  }

  try {
    const result = await resolveAndEnsureTelegramAccount(verified.user);
    res.json({
      ok: true,
      uid: result.uid,
      customToken: result.customToken,
      linkedFromGoogle: result.linkedFromGoogle,
      isNewUser: result.isNewUser,
      telegramUser: {
        id: String(verified.user.id),
        firstName: verified.user.first_name,
        lastName: verified.user.last_name || '',
        username: verified.user.username || '',
        photoUrl: verified.user.photo_url || '',
      },
    });
  } catch (err) {
    res.status(500).json({
      ok: false,
      error: `Ошибка входа через Telegram: ${(err as Error).message}`,
    });
  }
});

// 2. Link existing Google Firebase account with verified Telegram initData
app.post('/api/auth/link-google', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;

  const initData = requireString(req.body?.initData);
  const verified = verifyTelegramInitData(
    initData,
    BOT_TOKEN,
    MAX_AUTH_AGE_SECONDS
  );
  if (!verified.ok) {
    res.status(401).json({ ok: false, error: verified.error });
    return;
  }

  const bundle = getFirebaseAdmin();
  if (!bundle) {
    res.status(503).json({ ok: false, error: 'Firebase Admin не настроен.' });
    return;
  }

  try {
    const tgIdStr = String(verified.user.id);
    const tgHandle = verified.user.username ? `@${verified.user.username}` : '';
    const now = Date.now();

    await bundle.db.collection('telegram_links').doc(tgIdStr).set(
      {
        tgId: tgIdStr,
        uid: actor.uid,
        tgUsername: tgHandle,
        tgFirstName: verified.user.first_name || '',
        tgLastName: verified.user.last_name || '',
        linkedByEmail: actor.email || '',
        updatedAtEpochMs: now,
      },
      { merge: true }
    );

    const userPatch: Record<string, unknown> = {
      telegramId: tgIdStr,
      lastActiveEpochMs: now,
    };
    if (tgHandle) {
      userPatch.telegram = tgHandle;
    }
    await bundle.db
      .collection('users')
      .doc(actor.uid)
      .set(userPatch, { merge: true });

    res.json({
      ok: true,
      uid: actor.uid,
      telegramId: tgIdStr,
      telegramUsername: tgHandle,
    });
  } catch (err) {
    res.status(500).json({
      ok: false,
      error: `Не удалось привязать Telegram: ${(err as Error).message}`,
    });
  }
});

// 3. Unlink Telegram from current Firebase account
app.post('/api/auth/unlink-telegram', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;

  const bundle = getFirebaseAdmin();
  if (!bundle) {
    res.status(503).json({ ok: false, error: 'Firebase Admin не настроен.' });
    return;
  }

  try {
    const tgId = requireString(actor.userDoc?.telegramId);
    if (tgId) {
      await bundle.db.collection('telegram_links').doc(tgId).delete();
    }
    await bundle.db
      .collection('users')
      .doc(actor.uid)
      .set(
        {
          telegramId: FieldValue.delete(),
          lastActiveEpochMs: Date.now(),
        },
        { merge: true }
      );
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({
      ok: false,
      error: `Не удалось отвязать Telegram: ${(err as Error).message}`,
    });
  }
});

// 4. Complete initial registration (needed because Firestore client rule forbids modifying isProfileCompleted after create)
app.post('/api/user/complete-registration', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  const bundle = getFirebaseAdmin();
  if (!bundle) {
    res.status(503).json({ ok: false, error: 'Firebase Admin не настроен.' });
    return;
  }

  const firstName = requireString(req.body?.firstName);
  const lastName = requireString(req.body?.lastName);
  const group = requireString(req.body?.group);
  const username = requireString(req.body?.username);

  if (!firstName || !lastName || !group) {
    res.status(400).json({
      ok: false,
      error: 'Укажите имя, фамилию и учебную группу.',
    });
    return;
  }

  try {
    const fullName = `${firstName} ${lastName}`.trim();
    const patch: Record<string, unknown> = {
      firstName,
      lastName,
      name: fullName,
      group,
      isProfileCompleted: true,
      lastActiveEpochMs: Date.now(),
    };
    if (username) {
      patch.username = username;
    }
    if (req.body?.acceptPrivacy === true) {
      patch.privacyPolicyAcceptedAt = Date.now();
    }
    await bundle.db.collection('users').doc(actor.uid).set(patch, { merge: true });
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({
      ok: false,
      error: `Ошибка сохранения профиля: ${(err as Error).message}`,
    });
  }
});

app.post('/api/user/accept-privacy', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  const bundle = getFirebaseAdmin();
  if (!bundle) {
    res.status(503).json({ ok: false, error: 'Firebase Admin не настроен.' });
    return;
  }

  try {
    await bundle.db.collection('users').doc(actor.uid).set(
      {
        privacyPolicyAcceptedAt: Date.now(),
      },
      { merge: true }
    );
    res.json({ ok: true });
  } catch (err) {
    res.status(500).json({ ok: false, error: (err as Error).message });
  }
});

// ================= ADMIN BRIDGE ROUTES (RBAC VERIFIED) =================

app.post('/api/admin/maintenance', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isSuperAdmin) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  const enabled = Boolean(req.body?.enabled);
  const message = requireString(
    req.body?.message,
    'Проводятся технические работы. Скоро вернёмся.'
  );
  await bundle.db.collection('app_config').doc('maintenance').set(
    {
      enabled,
      message,
      updatedByUid: actor.uid,
      updatedAtEpochMs: Date.now(),
    },
    { merge: true }
  );
  await writeAuditLog(
    actor,
    'MAINTENANCE_TOGGLE',
    'maintenance',
    `Тех. работы: ${enabled ? 'ВКЛ' : 'ВЫКЛ'}`
  );
  res.json({ ok: true });
});

app.post('/api/admin/sections-access', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isSuperAdmin) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  const lockedSections = Array.isArray(req.body?.lockedSections)
    ? req.body.lockedSections.map((s: unknown) => String(s))
    : [];
  const message = requireString(
    req.body?.message,
    'Раздел временно закрыт администратором.'
  );
  await bundle.db.collection('app_config').doc('sections_access').set(
    {
      lockedSections,
      message,
      updatedByUid: actor.uid,
      updatedAtEpochMs: Date.now(),
    },
    { merge: true }
  );
  await writeAuditLog(
    actor,
    'SECTIONS_LOCK_UPDATE',
    'sections_access',
    `Закрытые разделы: ${lockedSections.join(', ') || 'нет'}`
  );
  res.json({ ok: true });
});

app.post('/api/admin/new-year', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isOwner) {
    res.status(403).json({
      ok: false,
      error: 'Новогоднее обновление доступно только владельцу-разработчику.',
    });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  const mode = requireString(req.body?.mode, 'AUTO');
  const snowIntensity = Number(req.body?.snowIntensity ?? 0.65);
  const isNewYearBannerEnabled = req.body?.isNewYearBannerEnabled !== false;
  const isSnowEnabled = req.body?.isSnowEnabled !== false;
  const isGarlandEnabled = req.body?.isGarlandEnabled !== false;

  await bundle.db.collection('app_config').doc('new_year_config').set(
    {
      mode: ['AUTO', 'FORCE_ON', 'FORCE_OFF'].includes(mode) ? mode : 'AUTO',
      snowIntensity: Math.max(0.2, Math.min(1, snowIntensity)),
      isNewYearBannerEnabled,
      isSnowEnabled,
      isGarlandEnabled,
      updatedByUid: actor.uid,
      updatedAtEpochMs: Date.now(),
    },
    { merge: true }
  );
  await writeAuditLog(
    actor,
    'NEW_YEAR_CONFIG',
    'new_year_config',
    `Режим: ${mode}, снег: ${isSnowEnabled}, гирлянда: ${isGarlandEnabled}`
  );
  res.json({ ok: true });
});

app.post('/api/admin/user-role', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isAdmin) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }

  const targetUid = requireString(req.body?.targetUid);
  const newRole = normalizeRoleString(req.body?.role);
  if (!targetUid) {
    res.status(400).json({ ok: false, error: 'Не указан пользователь.' });
    return;
  }

  const bundle = getFirebaseAdmin()!;
  const targetSnap = await bundle.db.collection('users').doc(targetUid).get();
  if (!targetSnap.exists) {
    res.status(404).json({ ok: false, error: 'Пользователь не найден.' });
    return;
  }
  const targetData = targetSnap.data() as Record<string, unknown>;
  const targetEmail = String(targetData.email || '').trim().toLowerCase();
  const currentTargetRole = normalizeRoleString(targetData.role as string);

  if (ROOT_OWNER_EMAILS.has(targetEmail) && !actor.isOwner) {
    res.status(403).json({ ok: false, error: 'Нельзя изменять роль владельца.' });
    return;
  }
  if (!actor.isOwner) {
    if (getRoleLevel(currentTargetRole) >= actor.level) {
      res.status(403).json({
        ok: false,
        error: 'Нельзя менять роль пользователю с равным или более высоким рангом.',
      });
      return;
    }
    if (getRoleLevel(newRole) >= actor.level) {
      res.status(403).json({
        ok: false,
        error: 'Нельзя выдать роль равную или выше собственной.',
      });
      return;
    }
  }

  const now = Date.now();
  await bundle.db.collection('users').doc(targetUid).set(
    {
      role: newRole,
      lastRoleUpdatedAt: now,
    },
    { merge: true }
  );

  if (newRole === 'user') {
    await bundle.db.collection('admins').doc(targetUid).delete();
  } else {
    await bundle.db.collection('admins').doc(targetUid).set(
      {
        uid: targetUid,
        role: newRole,
        grantedByUid: actor.uid,
        updatedAtEpochMs: now,
      },
      { merge: true }
    );
  }

  // Write role grant notification notice for immediate celebration popup
  if (newRole !== 'user' && newRole !== currentTargetRole) {
    const noticeId = `role_${now}_${targetUid.slice(0, 8)}`;
    await bundle.db.collection('role_grant_notices').doc(noticeId).set({
      id: noticeId,
      targetUid,
      role: newRole,
      grantedByUid: actor.uid,
      grantedByName: String(actor.userDoc?.name || actor.userDoc?.username || 'Владелец'),
      createdAtEpochMs: now,
      acknowledged: false,
    });
  }

  await writeAuditLog(
    actor,
    'ROLE_CHANGE',
    targetUid,
    `Назначена роль: ${newRole}`
  );
  res.json({ ok: true });
});

app.post('/api/admin/user-update', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isAdmin && !actor.isModerator) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }

  const targetUid = requireString(req.body?.targetUid);
  if (!targetUid) {
    res.status(400).json({ ok: false, error: 'Не указан targetUid.' });
    return;
  }

  const bundle = getFirebaseAdmin()!;
  const targetSnap = await bundle.db.collection('users').doc(targetUid).get();
  if (!targetSnap.exists) {
    res.status(404).json({ ok: false, error: 'Пользователь не найден.' });
    return;
  }
  const targetData = targetSnap.data() as Record<string, unknown>;
  const targetRole = normalizeRoleString(targetData.role as string);
  if (!actor.isOwner && getRoleLevel(targetRole) >= actor.level) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав над этим пользователем.' });
    return;
  }

  const patch: Record<string, unknown> = {};
  const allowedFields = [
    'isBlocked',
    'blockReason',
    'isDeleted',
    'name',
    'firstName',
    'lastName',
    'username',
    'group',
    'description',
    'statusText',
    'pointsBalance',
    'isProfileCompleted',
  ];
  const incoming = (req.body?.patch || {}) as Record<string, unknown>;
  for (const key of allowedFields) {
    if (key in incoming) {
      patch[key] = incoming[key];
    }
  }
  await bundle.db.collection('users').doc(targetUid).set(patch, { merge: true });
  await writeAuditLog(
    actor,
    'USER_UPDATE',
    targetUid,
    `Изменены поля: ${Object.keys(patch).join(', ')}`
  );
  res.json({ ok: true });
});

app.post('/api/admin/user-delete', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isSuperAdmin) {
    res.status(403).json({ ok: false, error: 'Удаление доступно только Суперадмину и Владельцу.' });
    return;
  }
  const targetUid = requireString(req.body?.targetUid);
  if (!targetUid || targetUid === actor.uid) {
    res.status(400).json({ ok: false, error: 'Некорректный пользователь.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  await bundle.db.collection('users').doc(targetUid).set(
    {
      isDeleted: true,
      isOnline: false,
      lastActiveEpochMs: Date.now(),
    },
    { merge: true }
  );
  await writeAuditLog(actor, 'USER_DELETE', targetUid, 'Аккаунт помечен удалённым');
  res.json({ ok: true });
});

app.post('/api/admin/group-schedule', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isOwner) {
    res.status(403).json({
      ok: false,
      error: 'Редактирование расписания доступно только владельцу-разработчику.',
    });
    return;
  }
  const docId = requireString(req.body?.docId);
  const data = req.body?.data as Record<string, unknown> | undefined;
  if (!docId || !data) {
    res.status(400).json({ ok: false, error: 'Не указаны данные расписания.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  await bundle.db
    .collection('group_schedules')
    .doc(docId)
    .set(
      {
        ...data,
        updatedByUid: actor.uid,
        updatedAtEpochMs: Date.now(),
      },
      { merge: true }
    );
  await writeAuditLog(
    actor,
    'SCHEDULE_EDIT',
    docId,
    `Обновлено расписание: ${String(data.groupName || docId)}`
  );
  res.json({ ok: true });
});

app.post('/api/admin/classroom', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isOwner) {
    res.status(403).json({
      ok: false,
      error: 'Информацию и фото кабинета может менять только разработчик.',
    });
    return;
  }
  const roomId = requireString(req.body?.roomId);
  const roomName = requireString(req.body?.roomName);
  const description = typeof req.body?.description === 'string' ? req.body.description : '';
  const photos = Array.isArray(req.body?.photos)
    ? req.body.photos.map((p: unknown) => String(p)).slice(0, 6)
    : [];

  if (!roomId || !roomName) {
    res.status(400).json({ ok: false, error: 'Укажите номер кабинета.' });
    return;
  }

  const bundle = getFirebaseAdmin()!;
  const ref = bundle.db.collection('classrooms').doc(roomId);
  const snap = await ref.get();
  const prev = snap.exists ? (snap.data() as Record<string, unknown>) : {};
  await ref.set({
    id: roomId,
    roomName,
    description,
    photos,
    averageRating: Number(prev.averageRating ?? 0),
    ratingsCount: Number(prev.ratingsCount ?? 0),
    starCounts: prev.starCounts || { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
    updatedAtEpochMs: Date.now(),
  });
  await writeAuditLog(actor, 'CLASSROOM_UPDATE', roomId, `Кабинет ${roomName}`);
  res.json({ ok: true });
});

app.post('/api/admin/college-group', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isAdmin) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const action = requireString(req.body?.action, 'upsert');
  const groupId = requireString(req.body?.id);
  const bundle = getFirebaseAdmin()!;
  if (!groupId) {
    res.status(400).json({ ok: false, error: 'Не указан ID группы.' });
    return;
  }
  if (action === 'delete') {
    await bundle.db.collection('college_groups').doc(groupId).delete();
  } else {
    const payload = (req.body?.group || {}) as Record<string, unknown>;
    await bundle.db.collection('college_groups').doc(groupId).set(
      {
        ...payload,
        id: groupId,
        updatedAtEpochMs: Date.now(),
      },
      { merge: true }
    );
  }
  await writeAuditLog(actor, `GROUP_${action.toUpperCase()}`, groupId, groupId);
  res.json({ ok: true });
});

app.post('/api/admin/substitution', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isModerator) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const action = requireString(req.body?.action, 'upsert');
  const id = requireString(req.body?.id);
  if (!id) {
    res.status(400).json({ ok: false, error: 'Не указан ID замены.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  if (action === 'delete') {
    await bundle.db.collection('substitutions').doc(id).delete();
  } else {
    const sub = (req.body?.substitution || {}) as Record<string, unknown>;
    await bundle.db
      .collection('substitutions')
      .doc(id)
      .set(
        {
          ...sub,
          id,
          createdByUid: actor.uid,
          updatedAtEpochMs: Date.now(),
        },
        { merge: true }
      );
  }
  await writeAuditLog(actor, `SUBSTITUTION_${action.toUpperCase()}`, id, id);
  res.json({ ok: true });
});

app.post('/api/admin/news', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isModerator) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const action = requireString(req.body?.action, 'upsert');
  const id = requireString(req.body?.id);
  if (!id) {
    res.status(400).json({ ok: false, error: 'Не указан ID новости.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  if (action === 'delete') {
    await bundle.db.collection('news').doc(id).delete();
  } else {
    const post = (req.body?.post || {}) as Record<string, unknown>;
    await bundle.db.collection('news').doc(id).set(
      {
        ...post,
        id,
        updatedAtEpochMs: Date.now(),
      },
      { merge: true }
    );
  }
  await writeAuditLog(actor, `NEWS_${action.toUpperCase()}`, id, id);
  res.json({ ok: true });
});

app.post('/api/admin/teacher', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isAdmin) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const action = requireString(req.body?.action, 'upsert');
  const id = requireString(req.body?.id);
  if (!id) {
    res.status(400).json({ ok: false, error: 'Не указан ID преподавателя.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  if (action === 'delete') {
    await bundle.db.collection('teachers').doc(id).delete();
  } else {
    const t = (req.body?.teacher || {}) as Record<string, unknown>;
    const now = Date.now();
    await bundle.db.collection('teachers').doc(id).set(
      {
        id,
        fullName: String(t.fullName || ''),
        subjects: String(t.subjects || ''),
        position: String(t.position || 'Преподаватель'),
        room: String(t.room || ''),
        info: String(t.info || ''),
        photoUri: String(t.photoUri || ''),
        tags: Array.isArray(t.tags) ? t.tags.map(String) : [],
        averageRating: Number(t.averageRating ?? 0),
        ratingsCount: Number(t.ratingsCount ?? 0),
        starCounts: t.starCounts || { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
        createdAtEpochMs: Number(t.createdAtEpochMs ?? now),
        updatedAtEpochMs: now,
      },
      { merge: true }
    );
  }
  await writeAuditLog(actor, `TEACHER_${action.toUpperCase()}`, id, id);
  res.json({ ok: true });
});

app.post('/api/admin/broadcast', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isModerator) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  const id = `notif_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
  const now = Date.now();
  await bundle.db.collection('notifications').doc(id).set({
    id,
    title: requireString(req.body?.title, 'Уведомление'),
    message: requireString(req.body?.message),
    type: requireString(req.body?.type, 'info'),
    targetUid: requireString(req.body?.targetUid, 'all') || 'all',
    senderUid: actor.uid,
    senderName: String(actor.userDoc?.name || actor.userDoc?.username || 'Администрация'),
    isImportant: Boolean(req.body?.isImportant),
    createdAtEpochMs: now,
  });
  await writeAuditLog(
    actor,
    'BROADCAST',
    id,
    requireString(req.body?.title, 'Уведомление')
  );
  res.json({ ok: true, id });
});

app.post('/api/admin/student-pass-review', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isAdmin) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const targetUid = requireString(req.body?.targetUid);
  const status = requireString(req.body?.status);
  const reviewComment = requireString(req.body?.reviewComment);
  if (!targetUid || !status) {
    res.status(400).json({ ok: false, error: 'Укажите targetUid и status.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  const now = Date.now();
  await bundle.db.collection('student_passes').doc(targetUid).set(
    {
      status,
      reviewComment,
      reviewedByUid: actor.uid,
      reviewedByName: String(actor.userDoc?.name || actor.userDoc?.username || 'Админ'),
      reviewedAtEpochMs: now,
      updatedAtEpochMs: now,
    },
    { merge: true }
  );
  await writeAuditLog(actor, 'PASS_REVIEW', targetUid, `Статус: ${status}`);
  res.json({ ok: true });
});

app.post('/api/admin/report-status', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isModerator) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const reportId = requireString(req.body?.reportId);
  const status = requireString(req.body?.status, 'resolved');
  const resolutionNote = requireString(req.body?.resolutionNote);
  const bundle = getFirebaseAdmin()!;
  await bundle.db.collection('user_reports').doc(reportId).set(
    {
      status,
      resolutionNote,
      reviewedByUid: actor.uid,
      updatedAtEpochMs: Date.now(),
    },
    { merge: true }
  );
  await writeAuditLog(actor, 'REPORT_UPDATE', reportId, `Статус: ${status}`);
  res.json({ ok: true });
});

app.post('/api/admin/ticket-reply', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isStaff) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const ticketId = requireString(req.body?.ticketId);
  const adminReply = requireString(req.body?.adminReply);
  const status = requireString(req.body?.status, 'answered');
  const bundle = getFirebaseAdmin()!;
  await bundle.db.collection('support_tickets').doc(ticketId).set(
    {
      adminReply,
      status,
      repliedByUid: actor.uid,
      updatedAtEpochMs: Date.now(),
    },
    { merge: true }
  );
  await writeAuditLog(actor, 'TICKET_REPLY', ticketId, status);
  res.json({ ok: true });
});

app.post('/api/admin/gift-certificate', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isAdmin) {
    res.status(403).json({ ok: false, error: 'Недостаточно прав.' });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  const id =
    requireString(req.body?.id) ||
    `cert_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
  const code = requireString(req.body?.code).toUpperCase();
  const points = Number(req.body?.points ?? 100);
  if (!code) {
    res.status(400).json({ ok: false, error: 'Введите код сертификата.' });
    return;
  }
  await bundle.db.collection('gift_certificates').doc(id).set({
    id,
    code,
    points: Math.max(1, points),
    maxUses: Math.max(1, Number(req.body?.maxUses ?? 1)),
    usedByUids: [],
    createdByUid: actor.uid,
    createdAtEpochMs: Date.now(),
    isActive: true,
  });
  await writeAuditLog(actor, 'GIFT_CERT_CREATE', id, `${code} (${points} баллов)`);
  res.json({ ok: true, id });
});

app.post('/api/admin/radio', async (req: Request, res: Response) => {
  const actor = await requireActor(req, res);
  if (!actor) return;
  if (!actor.isOwner) {
    res.status(403).json({
      ok: false,
      error: 'Управлять радио может только разработчик-владелец.',
    });
    return;
  }
  const bundle = getFirebaseAdmin()!;
  const song = req.body?.song || null;
  await bundle.db.collection('app_config').doc('radio').set(
    {
      song,
      updatedByUid: actor.uid,
      updatedAtEpochMs: Date.now(),
    },
    { merge: true }
  );
  await writeAuditLog(actor, 'RADIO_UPDATE', 'radio', song ? String(song.title) : 'Выключено');
  res.json({ ok: true });
});

// Serve static SPA in production
const distDir = path.resolve(process.cwd(), 'dist');
if (fs.existsSync(distDir)) {
  app.use(express.static(distDir));
  app.get('*', (req: Request, res: Response) => {
    if (req.path.startsWith('/api/')) {
      res.status(404).json({ ok: false, error: 'Маршрут не найден.' });
      return;
    }
    res.sendFile(path.join(distDir, 'index.html'));
  });
}

app.listen(PORT, () => {
  console.log(`[HBK Server] listening on http://localhost:${PORT}`);
});
