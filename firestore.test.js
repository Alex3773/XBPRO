import test from 'node:test';
import fs from 'node:fs';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} = require('/usr/local/lib/node_modules/@firebase/rules-unit-testing');

const PROJECT_ID = process.env.GCP_PROJECT || 'demo-no-project';
const ALICE_UID = 'alice_student_1';
const BOB_UID = 'bob_student_2';
const MOD_UID = 'mod_user_1';
const JMOD_UID = 'jmod_user_1';
const ADMIN_UID = 'admin_sasha_1';

let testEnv;

test.before(async () => {
  const rules = fs.readFileSync('firestore.rules', 'utf8');
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: '127.0.0.1',
      port: 8085,
      rules
    }
  });
});

test.after(async () => {
  await testEnv?.cleanup();
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

async function seedRoles() {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection('users').doc(ALICE_UID).set({
      username: 'alice',
      name: 'Alice',
      email: 'alice@example.com',
      group: 'Группа 9',
      role: 'Ученик • Группа 9',
      userRoleCode: 'USER',
      isAdmin: false,
      isDeveloper: false,
      isStaff: false,
      isBlocked: false,
      isPremium: false,
      chatAccessGranted: false,
      chatAccessStatus: 'none'
    });
    await db.collection('users').doc(BOB_UID).set({
      username: 'bob',
      name: 'Bob',
      email: 'bob@example.com',
      group: 'Группа 10',
      role: 'Ученик • Группа 10',
      userRoleCode: 'USER',
      isAdmin: false,
      isDeveloper: false,
      isStaff: false,
      isBlocked: false,
      isPremium: false,
      chatAccessGranted: false,
      chatAccessStatus: 'none'
    });
    await db.collection('users').doc(MOD_UID).set({
      username: 'mod',
      name: 'Moderator',
      email: 'mod@example.com',
      userRoleCode: 'MODERATOR',
      isAdmin: false,
      isStaff: true
    });
    await db.collection('users').doc(JMOD_UID).set({
      username: 'jmod',
      name: 'Junior Mod',
      email: 'jmod@example.com',
      userRoleCode: 'JUNIOR_MODERATOR',
      isAdmin: false,
      isStaff: true
    });
  });
}

test('unauthenticated requests are denied across all collections', async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection('users').get());
  await assertFails(unauth.collection('substitutions').get());
  await assertFails(unauth.collection('app_news').where('isPublished', '==', true).get());
  await assertFails(unauth.collection('system').doc('maintenance').get());
  await assertFails(unauth.collection('polls').get());
});

test('user profile privilege escalation and cross-user tampering fail; safe owner updates succeed', async () => {
  await seedRoles();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: 'alice@example.com', email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: 'bob@example.com', email_verified: true }).firestore();

  // Safe profile update succeeds
  await assertSucceeds(aliceDb.collection('users').doc(ALICE_UID).update({
    description: 'Люблю программирование',
    selectedTheme: 'black_chrome',
    readNotificationIds: ['n1']
  }));

  // Self-escalation fails
  await assertFails(aliceDb.collection('users').doc(ALICE_UID).update({ isAdmin: true }));
  await assertFails(aliceDb.collection('users').doc(ALICE_UID).update({ userRoleCode: 'OWNER' }));
  await assertFails(aliceDb.collection('users').doc(ALICE_UID).update({ isPremium: true }));
  await assertFails(aliceDb.collection('users').doc(ALICE_UID).update({ chatAccessGranted: true }));

  // Bob cannot edit Alice profile description
  await assertFails(bobDb.collection('users').doc(ALICE_UID).update({ description: 'Hacked' }));

  // Bob CAN increment Alice profileViewsCount by +1
  await assertSucceeds(bobDb.collection('users').doc(ALICE_UID).update({ profileViewsCount: 1 }));
});

test('root admin email requires email_verified == true and can manage admins & maintenance', async () => {
  const spoofedAdmin = testEnv.authenticatedContext(ADMIN_UID, {
    email: 'sasha.evanof.2009@gmail.com',
    email_verified: false
  }).firestore();
  await assertFails(spoofedAdmin.collection('system').doc('maintenance').set({ isActive: true, message: 'Fake' }));

  const realAdmin = testEnv.authenticatedContext(ADMIN_UID, {
    email: 'sasha.evanof.2009@gmail.com',
    email_verified: true
  }).firestore();
  await assertSucceeds(realAdmin.collection('admins').doc(ADMIN_UID).set({
    uid: ADMIN_UID,
    email: 'sasha.evanof.2009@gmail.com',
    role: 'OWNER',
    grantedAtMs: 1000
  }));
  await assertSucceeds(realAdmin.collection('system').doc('maintenance').set({
    isActive: true,
    message: 'Planned works'
  }));
});

test('substitutions allow JUNIOR_MODERATOR+ writes and block regular students', async () => {
  await seedRoles();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const jmodDb = testEnv.authenticatedContext(JMOD_UID).firestore();

  const payload = {
    id: 'sub_1',
    type: 'SUBSTITUTION',
    title: 'Математика (Урок 1)',
    time: '09:00 – 09:45',
    room: '204',
    group: 'Группа 9',
    day: 'MON',
    lessonNumbersText: '1',
    lessonNumbers: [1],
    replacementSubject: 'Математика',
    teacher: 'Иванов И.И.'
  };

  await assertFails(aliceDb.collection('substitutions').doc('sub_1').set(payload));
  await assertSucceeds(jmodDb.collection('substitutions').doc('sub_1').set(payload));
  await assertSucceeds(aliceDb.collection('substitutions').get());
});

test('app_news isolates unpublished drafts from students while allowing published queries, likes, and comments', async () => {
  await seedRoles();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection('app_news').doc('news_pub').set({
      id: 'news_pub',
      title: 'Открытие',
      content: 'Текст новости',
      isPublished: true,
      likedUserIds: [],
      commentsCount: 0
    });
    await db.collection('app_news').doc('news_draft').set({
      id: 'news_draft',
      title: 'Черновик',
      content: 'Секрет',
      isPublished: false,
      likedUserIds: [],
      commentsCount: 0
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const modDb = testEnv.authenticatedContext(MOD_UID).firestore();

  // Filtered published query succeeds; unfiltered query fails for regular user because draft exists
  await assertSucceeds(aliceDb.collection('app_news').where('isPublished', '==', true).get());
  await assertFails(aliceDb.collection('app_news').get());
  await assertFails(aliceDb.collection('app_news').doc('news_draft').get());

  // Moderator sees all
  await assertSucceeds(modDb.collection('app_news').get());

  // Student can like & comment
  await assertSucceeds(aliceDb.collection('app_news').doc('news_pub').update({ likedUserIds: [ALICE_UID] }));
  await assertSucceeds(aliceDb.collection('app_news').doc('news_pub').collection('comments').doc('c1').set({
    id: 'c1',
    postId: 'news_pub',
    authorId: ALICE_UID,
    authorName: 'Alice',
    text: 'Круто!',
    createdAtEpochMs: 1000
  }));
});

test('direct & group chats enforce participant isolation and sender-only delete/edit', async () => {
  await seedRoles();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection('group_chats').doc('grp_1').set({
      id: 'grp_1',
      name: 'Группа 9',
      ownerId: ALICE_UID,
      adminIds: [ALICE_UID],
      memberIds: [ALICE_UID]
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const dmChatId = [ALICE_UID, BOB_UID].sort().join('_');

  await assertSucceeds(
    aliceDb.collection('chats').doc(dmChatId).collection('messages').doc('m1').set({
      id: 'm1',
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: 'Привет!',
      timestampEpochMs: 1000
    })
  );
  await assertSucceeds(bobDb.collection('chats').doc(dmChatId).collection('messages').get());

  // Bob cannot delete Alice's message or read grp_1 messages where he is not a member
  await assertFails(bobDb.collection('chats').doc(dmChatId).collection('messages').doc('m1').delete());
  await assertFails(bobDb.collection('chats').doc('grp_1').collection('messages').get());
  await assertFails(bobDb.collection('group_chats').get());

  // Alice's scoped group query succeeds
  await assertSucceeds(aliceDb.collection('group_chats').where('memberIds', 'array-contains', ALICE_UID).get());
});

test('friend_requests, friends, chat_access_requests, support_tickets, notifications enforce strict scoped queries', async () => {
  await seedRoles();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection('friend_requests').doc('fr_1').set({
      id: 'fr_1',
      senderId: BOB_UID,
      receiverId: ALICE_UID,
      status: 'pending'
    });
    await db.collection('chat_access_requests').doc('req_bob').set({
      id: 'req_bob',
      userId: BOB_UID,
      desiredUsername: 'bob_hbk',
      fullName: 'Bob Student',
      status: 'pending'
    });
    await db.collection('support_tickets').doc('tick_bob').set({
      id: 'tick_bob',
      userId: BOB_UID,
      subject: 'Баг',
      description: 'Описание бага',
      status: 'Новое'
    });
    await db.collection('notifications').doc('notif_all').set({
      id: 'notif_all',
      title: 'Важно',
      message: 'Собрание в 14:00',
      targetUserId: 'ALL',
      createdAtEpochMs: 1000
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const modDb = testEnv.authenticatedContext(MOD_UID).firestore();

  // Unfiltered scraping fails for Alice
  await assertFails(aliceDb.collection('chat_access_requests').get());
  await assertFails(aliceDb.collection('support_tickets').get());

  // Scoped queries succeed for Alice
  await assertSucceeds(aliceDb.collection('chat_access_requests').where('userId', '==', ALICE_UID).get());
  await assertSucceeds(aliceDb.collection('support_tickets').where('userId', '==', ALICE_UID).get());
  await assertSucceeds(aliceDb.collection('notifications').where('targetUserId', 'in', ['ALL', ALICE_UID]).get());

  // Staff sees requests & tickets
  await assertSucceeds(modDb.collection('chat_access_requests').get());
  await assertSucceeds(modDb.collection('support_tickets').get());
});

test('gift certificate can be redeemed atomically once to unlock premium, and cannot be forged directly', async () => {
  await seedRoles();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection('gift_certificates').doc('cert_1').set({
      id: 'cert_1',
      code: 'HBK-PREMIUM-1234',
      durationDays: 30,
      isRedeemed: false
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const futureExpiry = Date.now() + 30 * 86400 * 1000;

  await assertSucceeds(
    aliceDb.runTransaction(async (tx) => {
      const certRef = aliceDb.collection('gift_certificates').doc('cert_1');
      const userRef = aliceDb.collection('users').doc(ALICE_UID);
      await tx.get(certRef);
      tx.update(certRef, {
        isRedeemed: true,
        redeemedBy: ALICE_UID,
        redeemedAtEpochMs: Date.now()
      });
      tx.update(userRef, {
        isPremium: true,
        premiumExpiresAt: futureExpiry,
        redeemedCertId: 'cert_1'
      });
    })
  );

  // Second redemption fails
  await assertFails(
    aliceDb.collection('gift_certificates').doc('cert_1').update({
      isRedeemed: true,
      redeemedBy: ALICE_UID,
      redeemedAtEpochMs: Date.now()
    })
  );
});

test('student_passes binds 1:1 to owner UID, locks scanned NFC UID per user, allows design change, and protects REVOKED passes', async () => {
  await seedRoles();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: 'alice@example.com', email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: 'bob@example.com', email_verified: true }).firestore();
  const modDb = testEnv.authenticatedContext(MOD_UID, { email: 'mod@example.com', email_verified: true }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: 'sasha.evanof.2009@gmail.com',
    email_verified: true
  }).firestore();

  const makePassPayload = (overrides = {}) => ({
    userId: ALICE_UID,
    fullName: 'Алиса Иванова',
    groupName: 'Группа 9',
    collegeName: 'УО «Калинковичский государственный колледж хлебопродуктов»',
    officialPassNumber: '',
    cardUid: '04:A1:2F:8C',
    cardUidKey: '04A12F8C',
    cardTech: 'MIFARE Classic / NFC-A',
    cardDesignId: 'CYBER_NEON',
    status: 'SCANNED_NFC_CARD',
    preferredChannel: 'COLLEGE_SYSTEM',
    providerId: 'unconnected',
    turnstileIntegrationReady: false,
    credentialRefId: '',
    requestNote: '',
    reviewComment: '',
    reviewedByUid: '',
    reviewedByName: '',
    requestedAtEpochMs: 1000,
    reviewedAtEpochMs: 0,
    updatedAtEpochMs: 1000,
    ...overrides
  });

  // Unauthenticated access fails
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection('student_passes').doc(ALICE_UID).get());

  // Student cannot forge status, officialPassNumber, credentialRefId, or ACTIVE pass on create
  await assertFails(aliceDb.collection('student_passes').doc(ALICE_UID).set(makePassPayload({ status: 'ACTIVE' })));
  await assertFails(aliceDb.collection('student_passes').doc(ALICE_UID).set(makePassPayload({ officialPassNumber: 'HBK-0001' })));
  await assertFails(aliceDb.collection('student_passes').doc(ALICE_UID).set(makePassPayload({ turnstileIntegrationReady: true })));

  // Student cannot create or read someone else's pass
  await assertFails(bobDb.collection('student_passes').doc(ALICE_UID).set(makePassPayload({ userId: ALICE_UID })));
  await assertFails(aliceDb.collection('student_passes').get());

  // Student CAN scan & save own physical NFC pass UID immediately (claim + pass)
  await assertSucceeds(aliceDb.collection('student_pass_claims').doc('04A12F8C').set({
    cardUidKey: '04A12F8C',
    ownerUid: ALICE_UID,
    updatedAtEpochMs: 1000
  }));
  await assertSucceeds(aliceDb.collection('student_passes').doc(ALICE_UID).set(makePassPayload()));
  await assertSucceeds(aliceDb.collection('student_passes').doc(ALICE_UID).get());
  await assertFails(bobDb.collection('student_passes').doc(ALICE_UID).get());

  // Another student CANNOT hijack or bind Alice's scanned card UID to their account
  await assertFails(bobDb.collection('student_pass_claims').doc('04A12F8C').set({
    cardUidKey: '04A12F8C',
    ownerUid: BOB_UID,
    updatedAtEpochMs: 1500
  }));
  await assertFails(bobDb.collection('student_passes').doc(BOB_UID).set(makePassPayload({ userId: BOB_UID })));

  // Alice CAN customize her card design directly using curated neon glass styles
  await assertSucceeds(aliceDb.collection('student_passes').doc(ALICE_UID).update({
    cardDesignId: 'ULTRAVIOLET',
    updatedAtEpochMs: 1600
  }));

  // Moderator (level < ADMIN) cannot list or approve passes
  await assertFails(modDb.collection('student_passes').get());
  await assertFails(modDb.collection('student_passes').doc(ALICE_UID).update({
    status: 'VERIFIED_AWAITING_INTEGRATION',
    officialPassNumber: 'HBK-2026-014'
  }));

  // Admin CANNOT mark pass ACTIVE while turnstile integration is unconnected
  await assertFails(adminDb.collection('student_passes').doc(ALICE_UID).update({
    status: 'ACTIVE',
    officialPassNumber: 'HBK-2026-014',
    updatedAtEpochMs: 2000
  }));

  // Admin CAN verify pass into VERIFIED_AWAITING_INTEGRATION
  await assertSucceeds(adminDb.collection('student_passes').get());
  await assertSucceeds(adminDb.collection('student_passes').doc(ALICE_UID).update({
    status: 'VERIFIED_AWAITING_INTEGRATION',
    officialPassNumber: 'HBK-2026-014',
    reviewComment: 'Личность подтверждена в деканате',
    reviewedByUid: ADMIN_UID,
    reviewedByName: 'Администратор',
    reviewedAtEpochMs: 2000,
    updatedAtEpochMs: 2000
  }));

  // Even after admin verification, Alice can switch card design cleanly, but cannot promote to ACTIVE
  await assertSucceeds(aliceDb.collection('student_passes').doc(ALICE_UID).update({
    cardDesignId: 'SOLAR_TITAN',
    updatedAtEpochMs: 2200
  }));
  await assertFails(aliceDb.collection('student_passes').doc(ALICE_UID).update({
    status: 'ACTIVE',
    turnstileIntegrationReady: true
  }));

  // Admin revokes pass
  await assertSucceeds(adminDb.collection('student_passes').doc(ALICE_UID).update({
    status: 'REVOKED',
    reviewComment: 'Карта аннулирована по заявлению',
    reviewedByUid: ADMIN_UID,
    reviewedByName: 'Администратор',
    reviewedAtEpochMs: 3000,
    updatedAtEpochMs: 3000
  }));

  // Student CANNOT delete, change design, or resubmit over a REVOKED pass to bypass revocation
  await assertFails(aliceDb.collection('student_passes').doc(ALICE_UID).delete());
  await assertFails(aliceDb.collection('student_passes').doc(ALICE_UID).update({ cardDesignId: 'CYBER_NEON', updatedAtEpochMs: 3100 }));
  await assertFails(aliceDb.collection('student_pass_claims').doc('04A12F8C').delete());
});

test('system/new_year_config enforces admin-only global toggles and validates seasonal pass designs', async () => {
  await seedRoles();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection('users').doc('tester_user_1').set({
      username: 'tester',
      name: 'QA Tester',
      email: 'tester@example.com',
      userRoleCode: 'TESTER',
      isAdmin: false,
      isStaff: true
    });
  });

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: 'alice@example.com', email_verified: true }).firestore();
  const testerDb = testEnv.authenticatedContext('tester_user_1', { email: 'tester@example.com', email_verified: true }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: 'sasha.evanof.2009@gmail.com',
    email_verified: true
  }).firestore();

  const validConfig = (mode = 'FORCE_ON') => ({
    mode,
    updatedByUid: ADMIN_UID,
    updatedByName: 'Основатель',
    updatedAtEpochMs: 5000
  });

  // Unauthenticated cannot read or write
  await assertFails(unauthDb.collection('system').doc('new_year_config').get());
  await assertFails(unauthDb.collection('system').doc('new_year_config').set(validConfig()));

  // Students and TESTER cannot write global New Year toggle
  await assertFails(aliceDb.collection('system').doc('new_year_config').set(validConfig()));
  await assertFails(testerDb.collection('system').doc('new_year_config').set(validConfig()));

  // Admin/Owner CAN write valid config modes, but invalid mode/extra keys fail
  await assertFails(adminDb.collection('system').doc('new_year_config').set({
    ...validConfig('INVALID_MODE')
  }));
  await assertFails(adminDb.collection('system').doc('new_year_config').set({
    ...validConfig('FORCE_ON'),
    extraField: true
  }));
  await assertSucceeds(adminDb.collection('system').doc('new_year_config').set(validConfig('FORCE_ON')));
  await assertSucceeds(adminDb.collection('system').doc('new_year_config').update({
    mode: 'AUTO',
    updatedAtEpochMs: 6000
  }));

  // Signed-in students and testers CAN read the global New Year config
  await assertSucceeds(aliceDb.collection('system').doc('new_year_config').get());
  await assertSucceeds(testerDb.collection('system').doc('new_year_config').get());

  // Seasonal New Year pass card design codes are accepted by student_passes rules
  await assertSucceeds(aliceDb.collection('student_pass_claims').doc('04AABBCC').set({
    cardUidKey: '04AABBCC',
    ownerUid: ALICE_UID,
    updatedAtEpochMs: 7000
  }));
  await assertSucceeds(aliceDb.collection('student_passes').doc(ALICE_UID).set({
    userId: ALICE_UID,
    fullName: 'Алиса Иванова',
    groupName: 'Группа 9',
    collegeName: 'УО «Калинковичский государственный колледж хлебопродуктов»',
    officialPassNumber: '',
    cardUid: '04:AA:BB:CC',
    cardUidKey: '04AABBCC',
    cardTech: 'MIFARE Classic',
    cardDesignId: 'NEW_YEAR_FROST',
    status: 'SCANNED_NFC_CARD',
    preferredChannel: 'COLLEGE_SYSTEM',
    providerId: 'unconnected',
    turnstileIntegrationReady: false,
    credentialRefId: '',
    requestNote: '',
    reviewComment: '',
    reviewedByUid: '',
    reviewedByName: '',
    requestedAtEpochMs: 7000,
    reviewedAtEpochMs: 0,
    updatedAtEpochMs: 7000
  }));
  await assertSucceeds(aliceDb.collection('student_passes').doc(ALICE_UID).update({
    cardDesignId: 'NEW_YEAR_GOLD',
    updatedAtEpochMs: 7500
  }));
});

test('teachers directory enforces owner-only card management and per-student anonymous ratings/reviews', async () => {
  await seedRoles();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: 'alice@example.com', email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: 'bob@example.com', email_verified: true }).firestore();
  const modDb = testEnv.authenticatedContext(MOD_UID, { email: 'mod@example.com', email_verified: true }).firestore();
  const ownerDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: 'sasha.evanof.2009@gmail.com',
    email_verified: true
  }).firestore();

  const teacherPayload = (id = 'teacher_1') => ({
    id,
    fullName: 'Иванова Мария Петровна',
    subjects: 'Информатика, Базы данных',
    position: 'Преподаватель высшей категории',
    room: 'Каб. 204',
    info: 'Требует аккуратные конспекты, на зачёте задаёт доп. вопросы по SQL.',
    photoUri: 'data:image/jpeg;base64,AAAA',
    tags: ['Строгая', 'Понятные лекции'],
    averageRating: 0,
    ratingsCount: 0,
    starCounts: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 0 },
    createdAtEpochMs: 1000,
    updatedAtEpochMs: 1000
  });

  // Unauthenticated cannot read or write teachers
  await assertFails(unauthDb.collection('teachers').get());
  await assertFails(unauthDb.collection('teachers').doc('teacher_1').set(teacherPayload()));

  // Regular student or moderator cannot create/delete teacher cards
  await assertFails(aliceDb.collection('teachers').doc('teacher_1').set(teacherPayload()));
  await assertFails(modDb.collection('teachers').doc('teacher_1').set(teacherPayload()));

  // Owner Developer CAN create and update teacher cards
  await assertSucceeds(ownerDb.collection('teachers').doc('teacher_1').set(teacherPayload()));
  await assertSucceeds(ownerDb.collection('teachers').doc('teacher_1').update({
    room: 'Каб. 305',
    updatedAtEpochMs: 2000
  }));

  // Student cannot tamper with teacher bio/name/photo
  await assertFails(aliceDb.collection('teachers').doc('teacher_1').update({
    fullName: 'Подменённое имя'
  }));
  await assertFails(aliceDb.collection('teachers').doc('teacher_1').delete());

  // Signed-in students can read teachers and submit/edit their own anonymous review
  await assertSucceeds(aliceDb.collection('teachers').get());
  await assertSucceeds(aliceDb.collection('teachers').doc('teacher_1').collection('reviews').doc(ALICE_UID).set({
    id: ALICE_UID,
    teacherId: 'teacher_1',
    rating: 5,
    comment: 'Очень понятно объясняет материал!',
    createdAtEpochMs: 3000,
    updatedAtEpochMs: 3000
  }));

  // Rating aggregate update by student succeeds ONLY for aggregate rating keys
  await assertSucceeds(aliceDb.collection('teachers').doc('teacher_1').update({
    averageRating: 5.0,
    ratingsCount: 1,
    starCounts: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 1 },
    updatedAtEpochMs: 3000
  }));

  // Student can update their own review (e.g., change 5 -> 4 stars)
  await assertSucceeds(aliceDb.collection('teachers').doc('teacher_1').collection('reviews').doc(ALICE_UID).update({
    rating: 4,
    comment: 'Обновил отзыв после экзамена',
    updatedAtEpochMs: 4000
  }));

  // Bob CANNOT spoof or overwrite Alice's review, nor submit rating out of 1..5
  await assertFails(bobDb.collection('teachers').doc('teacher_1').collection('reviews').doc(ALICE_UID).set({
    id: ALICE_UID,
    teacherId: 'teacher_1',
    rating: 1,
    comment: 'Фейк',
    createdAtEpochMs: 4500,
    updatedAtEpochMs: 4500
  }));
  await assertFails(bobDb.collection('teachers').doc('teacher_1').collection('reviews').doc(BOB_UID).set({
    id: BOB_UID,
    teacherId: 'teacher_1',
    rating: 6,
    comment: 'Недопустимая оценка',
    createdAtEpochMs: 4500,
    updatedAtEpochMs: 4500
  }));

  // Student CANNOT write inconsistent rating stats (ratingsCount mismatch with starCounts)
  await assertFails(bobDb.collection('teachers').doc('teacher_1').update({
    averageRating: 5.0,
    ratingsCount: 99,
    starCounts: { '1': 0, '2': 0, '3': 0, '4': 0, '5': 1 },
    updatedAtEpochMs: 4600
  }));

  // Owner CAN moderate/delete any review and delete the teacher card
  await assertSucceeds(ownerDb.collection('teachers').doc('teacher_1').collection('reviews').doc(ALICE_UID).delete());
  await assertSucceeds(ownerDb.collection('teachers').doc('teacher_1').delete());
});

test('user owner can update avatarShape customization without PERMISSION_DENIED', async () => {
  await seedRoles();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: 'alice@example.com', email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: 'bob@example.com', email_verified: true }).firestore();

  await assertSucceeds(aliceDb.collection('users').doc(ALICE_UID).update({
    avatarShape: 'squircle',
    avatarFrame: 'silver_glow',
    clientWriteSeq: 42
  }));

  await assertFails(bobDb.collection('users').doc(ALICE_UID).update({
    avatarShape: 'diamond'
  }));
});



