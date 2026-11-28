# Telegram Mini App: «ХБ Калинковичи» (Версия 2.5.12)

Полноценная автономная версия вашего Android-приложения **«ХБ Калинковичи»** (УО «Калинковичский государственный колледж мелиорации», `versionName = "2.5.12"`, `versionCode = 8`), портированная в формат **Telegram Mini App** внутри папки `/telegram-mini-app/`.

---

## 📂 Структура проекта в `/telegram-mini-app/`

- **`server/`** — серверная часть на Node.js / Express:
  - `telegramAuth.ts` — проверка подлинности Telegram WebApp `initData` через HMAC-SHA256 по вашему `BOT_TOKEN`.
  - `firebaseAdmin.ts` — инициализация Firebase Admin SDK (с учётом вашей базы данных `ai-studio-android-e056a38d-fa3e-432c-af12-8bf2e80a42d9`), разрешение роли владельца/администраторов и выпуск Firebase Custom Token для бесшовного входа.
  - `index.ts` — защищённые RBAC-эндпоинты для админ-панели (новости, расписание, замены, управление пользователями, блокировки, новогоднее обновление, аудит-логи).
- **`src/`** — клиентская часть на React 18, TypeScript и Vite:
  - `config/firebase.ts` — инициализация клиентского SDK Firebase (Auth, Firestore, Storage) с именованной базой.
  - `telegram/webapp.ts` — обёртка над `window.Telegram.WebApp` (включая `initData`, `BackButton`, `HapticFeedback`, безопасные внешние ссылки и адаптивные отступы безопасносной зоны).
  - `data/` — модели данных, все 9 тем оформления, каталог кастомизации (4 формы, 27 рамок, 18 свечений, 10 дизайнов пропуска) и движок расписания с реальным временем звонков и автобусами на Мозырь.
  - `screens/` — экраны расписания, групп, новостей, профиля, студии кастомизации, электронного пропуска, преподавателей, замен, друзей, пользователей, уведомлений, поддержки, настроек и центра управления (админ-панели).
  - `components/` — модальные окна информации об уроке, карты Мозыря, новогодней атмосферы, медиа-лайтбокса и состояний.
- **`public/assets/`** — оригинальные аудио-эффекты и иконки приложения.

---

## ⚙️ Пошаговая инструкция по запуску и развёртыванию

### Шаг 1. Получение токена бота у @BotFather
1. Откройте в Telegram [@BotFather](https://t.me/BotFather).
2. Создайте нового бота командой `/newbot` и следуйте инструкциям.
3. Скопируйте полученный **HTTP API Token** (например, `123456789:ABCDefGhIJKlmNoPQRsTUVwxyZ`).

### Шаг 2. Настройка секретов (`.env`)
Скопируйте файл `.env.example` в `.env` внутри `/telegram-mini-app/`:
```bash
cp telegram-mini-app/.env.example telegram-mini-app/.env
```
Заполните переменные:
- `BOT_TOKEN=ваш_токен_от_botfather`
- `FIREBASE_PROJECT_ID=gen-lang-client-0177720116`
- `FIREBASE_DATABASE_ID=ai-studio-android-e056a38d-fa3e-432c-af12-8bf2e80a42d9`
- `FIREBASE_STORAGE_BUCKET=gen-lang-client-0177720116.firebasestorage.app`
- Поместите ключ сервисного аккаунта Firebase в `telegram-mini-app/service-account.json` (или укажите его содержимое в `FIREBASE_SERVICE_ACCOUNT_JSON`).

### Шаг 3. Запуск в режиме разработки
```bash
cd telegram-mini-app
npm install
npm run dev
```
Сервер запустится на порту `3001`, а Vite Dev Server — на `5173` с проксированием `/api`.

### Шаг 4. Публикация в публичный HTTPS туннель (для тестирования в Telegram)
Для работы Telegram Mini App требуется публичный HTTPS адрес. Вы можете использовать `cloudflared` или `ngrok`:
```bash
npx cloudflared tunnel --url http://localhost:5173
```
Полученную HTTPS ссылку (например, `https://xxxx.trycloudflare.com`) укажите в настройках вашего бота через `@BotFather` (`/setwebapp` или в меню Mini App).

### Шаг 5. Сборка для Production
```bash
npm run build
npm start
```
Сервер Express автоматически соберёт статику из `dist/` и будет обслуживать как SPA-клиент, так и защищённые `/api/*` эндпоинты.

---

## 🧪 Запуск тестов
```bash
npx tsx --test telegram-mini-app/server/__tests__/telegramAuth.test.ts telegram-mini-app/src/__tests__/scheduleEngine.test.ts
```
Все 12 автоматических тестов (HMAC проверка подлинности Telegram, расписание 1-3 курсов, звонки, перерывы, триггер Мозыря, зимнее обновление и SHA-256 хэширование кабинетов) пройдены успешно.
