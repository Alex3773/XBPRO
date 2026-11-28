# Инструкция по публикации приложения ХБ Калинковичи в RuStore

## 1. Параметры приложения
- **Package Name (Application ID):** `com.aistudio.hbkalinkovichi.vjkr`
- **Версия:** `1.0` (versionCode: `1`)
- **Целевая платформа:** Android 7.0+ (minSdk 24, targetSdk 36)

---

## 2. Ключ RuStore API (Publishing API)
Ваш приватный RSA ключ добавлен в конфигурацию `.env.example`:
- Переменная: `RUSTORE_API_PRIVATE_KEY`
- Данный ключ используется для автоматической загрузки сборок через RuStore Publishing API или консольную утилиту RuStore CLI.

### Аутентификация в RuStore API
Для получения JWT токена отправляется POST запрос к эндпоинту:
`https://public-api.rustore.ru/public/auth/`
с телом запроса:
```json
{
  "keyId": "<ВАШ_KEY_ID>",
  "timestamp": "<ISO-8601-TIMESTAMP>",
  "signature": "<ПОДПИСЬ_RSA_SHA512>"
}
```

---

## 3. Сборка Release APK / AAB
Для сборки релизного APK или AAB выполните команду:
```bash
gradle :app:assembleRelease
```
или для сборки Android App Bundle:
```bash
gradle :app:bundleRelease
```
Готовый файл появится в папке `app/build/outputs/apk/release/` или `app/build/outputs/bundle/release/`.

---

## 4. Публикация через веб-кабинет RuStore Консоли
1. Перейдите в [Консоль RuStore](https://console.rustore.ru/).
2. Нажмите **Добавить приложение**.
3. Укажите название: **ХБ Калинковичи**.
4. Введите Package Name: `com.aistudio.hbkalinkovichi.vjkr`.
5. Загрузите собранный APK или AAB файл.
6. Заполните описание приложения, добавьте скриншоты и иконку (иконка уже сгенерирована в проекте `res/mipmap-xxxhdpi/ic_launcher.png`).
7. Отправьте приложение на модерацию.
