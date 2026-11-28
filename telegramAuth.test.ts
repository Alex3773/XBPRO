import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import test from 'node:test';
import { verifyTelegramInitData } from '../telegramAuth.js';

function signInitData(
  fields: Record<string, string>,
  botToken: string
): string {
  const entries = Object.entries(fields).sort(([a], [b]) =>
    a < b ? -1 : a > b ? 1 : 0
  );
  const dataCheckString = entries.map(([k, v]) => `${k}=${v}`).join('\n');
  const secretKey = crypto
    .createHmac('sha256', 'WebAppData')
    .update(botToken)
    .digest();
  const hash = crypto
    .createHmac('sha256', secretKey)
    .update(dataCheckString)
    .digest('hex');

  const params = new URLSearchParams(fields);
  params.set('hash', hash);
  return params.toString();
}

const TEST_BOT_TOKEN = '123456789:AAH_test_bot_token_secret_value';

test('verifyTelegramInitData accepts valid HMAC-SHA256 payload', () => {
  const now = 1_760_000_000;
  const initData = signInitData(
    {
      query_id: 'AAHdF6IQAAAAAN0XohDhrOrc',
      user: JSON.stringify({
        id: 42424242,
        first_name: 'Александр',
        last_name: 'Иванов',
        username: 'alex_hb',
        language_code: 'ru',
      }),
      auth_date: String(now - 30),
    },
    TEST_BOT_TOKEN
  );

  const res = verifyTelegramInitData(initData, TEST_BOT_TOKEN, 86400, now);
  assert.equal(res.ok, true);
  if (res.ok) {
    assert.equal(res.user.id, 42424242);
    assert.equal(res.user.first_name, 'Александр');
    assert.equal(res.user.username, 'alex_hb');
    assert.equal(res.authDate, now - 30);
  }
});

test('verifyTelegramInitData rejects tampered payload', () => {
  const now = 1_760_000_000;
  const initData = signInitData(
    {
      user: JSON.stringify({ id: 1001, first_name: 'Ivan' }),
      auth_date: String(now),
    },
    TEST_BOT_TOKEN
  );

  const tampered = initData.replace('Ivan', 'Admin');
  const res = verifyTelegramInitData(tampered, TEST_BOT_TOKEN, 86400, now);
  assert.equal(res.ok, false);
  if (!res.ok) {
    assert.equal(res.code, 'HASH_MISMATCH');
  }
});

test('verifyTelegramInitData rejects wrong bot token', () => {
  const now = 1_760_000_000;
  const initData = signInitData(
    {
      user: JSON.stringify({ id: 1001, first_name: 'Ivan' }),
      auth_date: String(now),
    },
    TEST_BOT_TOKEN
  );

  const res = verifyTelegramInitData(initData, '999:OTHER_TOKEN', 86400, now);
  assert.equal(res.ok, false);
  if (!res.ok) {
    assert.equal(res.code, 'HASH_MISMATCH');
  }
});

test('verifyTelegramInitData rejects expired auth_date', () => {
  const now = 1_760_000_000;
  const initData = signInitData(
    {
      user: JSON.stringify({ id: 1001, first_name: 'Ivan' }),
      auth_date: String(now - 90000),
    },
    TEST_BOT_TOKEN
  );

  const res = verifyTelegramInitData(initData, TEST_BOT_TOKEN, 86400, now);
  assert.equal(res.ok, false);
  if (!res.ok) {
    assert.equal(res.code, 'EXPIRED_AUTH_DATE');
  }
});

test('verifyTelegramInitData rejects missing hash or user', () => {
  const noHash = verifyTelegramInitData('auth_date=1760000000', TEST_BOT_TOKEN);
  assert.equal(noHash.ok, false);
  if (!noHash.ok) {
    assert.equal(noHash.code, 'MISSING_HASH');
  }

  const noUserInit = signInitData({ auth_date: '1760000000' }, TEST_BOT_TOKEN);
  const noUser = verifyTelegramInitData(
    noUserInit,
    TEST_BOT_TOKEN,
    86400,
    1_760_000_010
  );
  assert.equal(noUser.ok, false);
  if (!noUser.ok) {
    assert.equal(noUser.code, 'MISSING_USER');
  }
});
