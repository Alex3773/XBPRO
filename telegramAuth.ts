import crypto from 'node:crypto';

export interface TelegramWebAppUser {
  id: number;
  first_name: string;
  last_name?: string;
  username?: string;
  language_code?: string;
  is_premium?: boolean;
  photo_url?: string;
  allows_write_to_pm?: boolean;
}

export interface VerifiedTelegramInitData {
  ok: true;
  user: TelegramWebAppUser;
  authDate: number;
  queryId?: string;
  startParam?: string;
  rawParams: Record<string, string>;
}

export interface RejectedTelegramInitData {
  ok: false;
  code:
    | 'MISSING_INIT_DATA'
    | 'MISSING_BOT_TOKEN'
    | 'MISSING_HASH'
    | 'INVALID_HASH_FORMAT'
    | 'HASH_MISMATCH'
    | 'MISSING_AUTH_DATE'
    | 'EXPIRED_AUTH_DATE'
    | 'MISSING_USER'
    | 'INVALID_USER';
  error: string;
}

export type TelegramVerificationResult =
  | VerifiedTelegramInitData
  | RejectedTelegramInitData;

export function verifyTelegramInitData(
  initDataRaw: string,
  botToken: string,
  maxAgeSeconds = 86400,
  nowSeconds = Math.floor(Date.now() / 1000)
): TelegramVerificationResult {
  const trimmed = (initDataRaw || '').trim();
  if (!trimmed) {
    return {
      ok: false,
      code: 'MISSING_INIT_DATA',
      error: 'Отсутствуют данные авторизации initData.',
    };
  }

  const token = (botToken || '').trim();
  if (!token) {
    return {
      ok: false,
      code: 'MISSING_BOT_TOKEN',
      error: 'Сервер не настроен: не задан BOT_TOKEN.',
    };
  }

  const params = new URLSearchParams(trimmed);
  const hash = (params.get('hash') || '').trim().toLowerCase();
  if (!hash) {
    return {
      ok: false,
      code: 'MISSING_HASH',
      error: 'В initData отсутствует подпись hash.',
    };
  }

  if (!/^[a-f0-9]{64}$/.test(hash)) {
    return {
      ok: false,
      code: 'INVALID_HASH_FORMAT',
      error: 'Некорректный формат подписи hash.',
    };
  }

  const entries: Array<[string, string]> = [];
  const rawParams: Record<string, string> = {};
  for (const [key, value] of params.entries()) {
    rawParams[key] = value;
    if (key !== 'hash') {
      entries.push([key, value]);
    }
  }

  entries.sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0));
  const dataCheckString = entries.map(([k, v]) => `${k}=${v}`).join('\n');

  const secretKey = crypto
    .createHmac('sha256', 'WebAppData')
    .update(token)
    .digest();

  const expectedHash = crypto
    .createHmac('sha256', secretKey)
    .update(dataCheckString)
    .digest();

  const providedHash = Buffer.from(hash, 'hex');
  if (
    providedHash.length !== expectedHash.length ||
    !crypto.timingSafeEqual(providedHash, expectedHash)
  ) {
    return {
      ok: false,
      code: 'HASH_MISMATCH',
      error: 'Подпись Telegram initData не прошла проверку подлинности.',
    };
  }

  const authDateRaw = params.get('auth_date');
  const authDate = authDateRaw ? Number.parseInt(authDateRaw, 10) : NaN;
  if (!Number.isFinite(authDate) || authDate <= 0) {
    return {
      ok: false,
      code: 'MISSING_AUTH_DATE',
      error: 'Отсутствует или некорректно поле auth_date.',
    };
  }

  if (maxAgeSeconds > 0) {
    const age = nowSeconds - authDate;
    if (age > maxAgeSeconds || authDate - nowSeconds > 300) {
      return {
        ok: false,
        code: 'EXPIRED_AUTH_DATE',
        error: 'Срок действия сессии Telegram истёк. Переоткройте приложение.',
      };
    }
  }

  const userRaw = params.get('user');
  if (!userRaw) {
    return {
      ok: false,
      code: 'MISSING_USER',
      error: 'В initData отсутствуют данные пользователя.',
    };
  }

  let parsedUser: unknown;
  try {
    parsedUser = JSON.parse(userRaw);
  } catch {
    return {
      ok: false,
      code: 'INVALID_USER',
      error: 'Не удалось разобрать JSON пользователя Telegram.',
    };
  }

  if (
    !parsedUser ||
    typeof parsedUser !== 'object' ||
    typeof (parsedUser as TelegramWebAppUser).id !== 'number' ||
    !Number.isSafeInteger((parsedUser as TelegramWebAppUser).id) ||
    (parsedUser as TelegramWebAppUser).id <= 0
  ) {
    return {
      ok: false,
      code: 'INVALID_USER',
      error: 'Некорректный идентификатор пользователя Telegram.',
    };
  }

  const user = parsedUser as TelegramWebAppUser;
  return {
    ok: true,
    user: {
      ...user,
      first_name: String(user.first_name || 'Студент').trim() || 'Студент',
    },
    authDate,
    queryId: params.get('query_id') || undefined,
    startParam: params.get('start_param') || undefined,
    rawParams,
  };
}
