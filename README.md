<div align="center">

<img src=".github/assets/logo.svg" alt="Socaline" width="140" onerror="this.style.display='none'"/>

# Socaline

**Автономный музыкальный плеер SoundCloud для Android — без аккаунта и API-ключей**

[![Android CI](https://github.com/burmaldun6-ship-it/Socaline/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/burmaldun6-ship-it/Socaline/actions/workflows/android.yml)
[![Release](https://img.shields.io/github/v/release/burmaldun6-ship-it/Socaline?logo=github&color=2088FF)](https://github.com/burmaldun6-ship-it/Socaline/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Compose_BOM-2025.01.00-4285F4?logo=android&logoColor=white)](https://developer.android.com/jetpack/compose)
[![API](https://img.shields.io/badge/API-26%2B-34A853?logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)
[![License: MIT](https://img.shields.io/badge/License-MIT-3DA639.svg)](LICENSE)

Kotlin · Jetpack Compose · Material 3 · Media3 ExoPlayer · OkHttp · Coil · Coroutines

</div>

---

<a id="about"></a>
## О проекте

Socaline слушает музыку из SoundCloud **без регистрации, логина и персональных токенов**. Ключ доступа извлекается динамически из публичных страниц сервиса, тексты песен берутся только из открытых анонимных источников, а интерфейс построен на Material You поверх чистой AMOLED-темы со «стеклянными» панелями.

> [!IMPORTANT]
> Проект не официально связан с SoundCloud. Это независимый клиент, использующий публичные эндпоинты. Доступность зависит от внутреннего API SoundCloud и может измениться без предупреждения. Публикуется в образовательных целях.

> [!NOTE]
> Глубокое сканирование JS-ресурсов запускается **только после явного согласия** пользователя. Быстрые методы работают автоматически.

---

<a id="features"></a>
## Возможности

| Блок | Что внутри |
| --- | --- |
| **Материал-дизайн** | Material You: динамический цвет из обоев (API 31+) поверх принудительного AMOLED-чёрного; собственные стеклянные панели (`GlassPanel`) — полупрозрачный тон со спекулярной кромкой, без внешних blur-библиотек. Полная M3-шкала типографики с настраиваемым масштабом текста (80–130%). |
| **Главный экран** | Карусели как на `m.soundcloud.com/discover` из `/mixed-selections`; Stale-While-Revalidate дисковый кэш (`discovery_cache.json`) для мгновенного старта с фоновым обновлением. |
| **Поиск** | Текстовый поиск с пагинацией (догрузка по скроллу), вкладки `All / Tracks / People / Playlists / Albums`, вставка прямых ссылок `soundcloud.com` / `on.soundcloud.com`, поиск по пробелу или кнопке клавиатуры, LRU-кэш запросов. |
| **Плеер** | Интерактивное открытие свайпом вверх от мини-плеера (следует за пальцем) и сворачивание свайпом вниз, размытая обложка фоном (blur в 1/16 разрешения — дёшево на GPU), волновой скраббер с затуханием у ползунка и seek-жестами, разворачиваемая свайпом шторка очереди в стиле YT Music, префетч `streamUrl` следующего трека, автоплей похожих, повтор и перемешивание (настраиваются в Настройках → Аудио), спиннер при буферизации, фоновое воспроизведение через `MediaSessionService` и `OkHttpDataSource`. |
| **Караоке** | Для синхронизированных текстов: активная строка светится белым с плавной анимацией, остальные приглушены; клик по строке ведёт к её моменту. Несинхронизированный текст показывается ровным списком без подсветки и перехода по времени. Обратный отсчёт появляется только в реальных паузах по waveform (порог настраивается, по умолчанию 5 с); копирование, обновление и бейдж источника. |
| **Тексты песен** | Параллельная гонка до 7 анонимных провайдеров (отмена остальных при первом синхронизированном LRC) + 10-минутный negative-кэш; включение/выключение и приоритет каждого источника. Доступна только построчная синхронизация: пословные теги `<mm:ss.xx>` парсером отбрасываются. |
| **Окна тишины** | Вместо локального авто-тайминга (удалён 2026-11-23: MAE ~14–17 с, 1-D waveform не несёт информации о вокале) waveform используется для поиска инструментальных пауз и обратного отсчёта в караоке; те же данные обслуживают скраббер плеера. |
| **Артист** | Профиль с описанием (кликабельные синие ссылки с меню «Скопировать» / «Открыть» в браузере), подписчиками, карточкой свежего релиза (сингл или альбом — что новее по `created_at`), топ-10 треков и переходом по «Смотреть все» на отдельный экран `ArtistTracksScreen` со всеми треками; скачивание аватара через `MediaStore`. |
| **Загрузки** | MP3 и HLS (параллельное скачивание сегментов батчами по 4 с ретраем); по умолчанию `Music/Socaline`, допустимы также каталоги приложения. `MediaStore` используется для путей внутри `Music/` (API 29+), иначе прямая запись; понятная причина ошибки в тосте. |
| **Настройки** | Корень-категории с иконками (Аудио / Сеть / Поиск / Тексты / Загрузки / Интерфейс / Язык / Журналы) и подэкранами; качество изображений, масштаб текста, длительность кэша ключа и порог отсчёта. |
| **Логи** | `socaline-YYYY-MM-DD.log` в `filesDir/logs` с ротаацией (1 MB → архивы, до 3 шт.), 6 уровней (`OFF / VERBOSE / DEBUG / INFO / WARN / ERROR`), редакция токенов, просмотр прямо в приложении и отправка через `FileProvider`. |
| **Локализация** | Свой реестр локалей, генерируемый на сборке; смена языка без перезапуска. Сейчас: 🇬🇧 English и 🇷🇺 Русский. |

<details>
<summary><b>Как извлекается client_id</b></summary>

1. **Tier 1 + Tier 2 (параллельно)** — гонка `m.soundcloud.com` (Next.js `__NEXT_DATA__` + батчи скриптов по 3) и десктопной страницы `soundcloud.com` (побеждает первый найденный ключ).
2. **Tier 3** — только по согласию: глубокое сканирование JS-бандлов.

Ключ кэшируется на настраиваемый срок (1 / 6 / 24 часа / 7 дней). Невалидный ключ ловится retry-ом на `401` в `callApi` и обновляется молча, без глубокого сканирования. Разрешение защищено мьютексом — параллельные запросы не дублируют скрейп.

</details>

<details>
<summary><b>Провайдеры текстов (7, без аккаунтов и логинов)</b></summary>

1. LRCLIB
2. Musixmatch (анонимный runtime-токен официального Android-приложения, richsync; не пользовательский)
3. BetterLyrics / lrc.red
4. NetEase Cloud Music (анонимный гостевой доступ)
5. KuGou
6. PetitLyrics
7. Genius (веб-скрейпер, только обычный текст; служебные блоки с `data-exclude-from-selection="true"` исключаются)

Ключи, требующие логина, cookies или пользовательских токенов (Spotify, Deezer, Apple Music, YouTube-cookies) не используются. Порядок и активность провайдеров задаются в Настройках → Тексты.

Синхронизация только построчная: `LrcParser` убирает встроенные пословные метки `<mm:ss.xx>`, поэтому караоке не умеет подсвечивать отдельные слова. Если ни один провайдер не вернул тайминги, текст сохраняется с `timeMs = -1` и показывается без подсветки, кликабельного перехода и обратного отсчёта.

</details>

<details>
<summary><b>Сеть и кэш</b></summary>

- Один общий `OkHttpClient` (`ConnectionPool(16, 5 мин)`, `maxRequestsPerHost = 10`, HTTP-кэш 32 МБ, `safePublicDns` против DNS Rebinding / SSRF) на все компоненты, включая Coil и `ExoPlayer` (`OkHttpDataSource`); спец-таймауты через `newBuilder()` — пул соединений общий.
- `client_id` прогревается на старте приложения.
- LRU-кэши: поиск (60), плейлисты (40), артисты (30), треки по `id` (500), `streamUrl` по URL транскодинга (40), waveform (32, общий для скраббера и окон тишины караоке), negative-кэш текстов (100).
- Параллельные загрузки: профиль артиста (3 запроса одновременно), чанки плейлистов (до 3), провайдеры текстов (все активные параллельно), HLS-сегменты (батчи по 4).

</details>

<details>
<summary><b>Стек и версии</b></summary>

| Компонент | Версия |
| --- | --- |
| Kotlin | 2.0.21 (+ compose-compiler plugin) |
| AGP | 8.3.0 |
| Gradle | 8.13 |
| Compose BOM | 2025.01.00 |
| Material 3 | 1.3.1 |
| compileSdk / targetSdk / minSdk | 35 / 35 / 26 |
| Media3 (ExoPlayer + HLS + OkHttp + Session) | 1.2.1 |
| OkHttp | 4.12.0 |
| Coil | 2.6.0 |
| Coroutines | 1.8.0 |

</details>

---

<a id="start"></a>
## Быстрый старт

**Требования:** JDK 17, Android SDK Platform 35, интернет для загрузки зависимостей.

```bash
git clone https://github.com/burmaldun6-ship-it/Socaline.git
cd Socaline
./gradlew assembleDebug        # Linux/macOS; на Windows — gradlew.bat
```

APK появится по пути `app/build/outputs/apk/debug/app-debug.apk`.

```bash
./gradlew testDebugUnitTest    # JVM-тесты: парсеры LRC и HTML Genius, матчинг, валидатор URL (app/src/test)
python3 tests/run_tests.py     # 14 smoke-тестов: парсер SoundCloud, стриминг и 6 провайдеров текстов
```

<details>
<summary><b>Сборка релиза</b></summary>

```bash
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release-unsigned.apk

# Подпись собственным ключом:
apksigner sign --ks my-release-key.jks --out Socaline-1.0.0.apk \
    app/build/outputs/apk/release/app-release-unsigned.apk
apksigner verify --print-certs Socaline-1.0.0.apk
```

R8 minify + resource shrinking включены (`proguard-rules.pro`).

</details>

> [!TIP]
> На устройствах с `/storage/emulated/0` без `exec`-флага запускайте скрипты явно: `python3 script.py`, `sh gradlew <task>`.

---

<a id="structure"></a>
## Структура

```text
Socaline/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── res/
│   │   ├── values/ + values-ru/     # EN/RU строки
│   │   └── xml/                     # network_security_config, file_paths
│   └── java/com/socaline/app/
│       ├── MainActivity.kt          # edge-to-edge, навигация с анимацией, мини-плеер
│       ├── SocalineApp.kt           # общий OkHttpClient, плеер, lyrics engine
│       ├── core/
│       │   ├── soundcloud/          # динамический парсер ключа, клиент, модели
│       │   ├── lyrics/              # каскад из 7 провайдеров, парсеры LRC и HTML Genius, models
│       │   ├── player/              # MediaSessionService, контроллер, загрузчик (MP3+HLS)
│       │   ├── network/             # HttpProvider (общий OkHttp), WaveformRepository
│       │   ├── logging/             # файловый логгер с ротаацией и редакцией токенов
│       │   ├── locale/              # выбор языка и генерируемый реестр локалей
│       │   └── storage/             # настройки и кэш текстов
│       └── ui/
│           ├── components/          # DeepScanDialog, стеклянные панели (glass/)
│           ├── home/ search/        # discover и поиск
│           ├── player/ lyrics/      # плеер с волной-скраббером, караоке
│           ├── playlist/ artist/    # плейлисты и профиль артиста
│           ├── settings/            # категории настроек с подэкранами
│           └── theme/               # Material You + AMOLED + glass, типографика
├── app/src/test/                    # JVM-тесты (LRC, Genius HTML, матчинг, URL)
└── tests/                           # Python smoke-тесты (14)
```

---

<a id="privacy"></a>
## Приватность и безопасность

- Никаких захардкоженных `client_id`, токенов или ключей — всё добывается динамически.
- Никаких аккаунтов, cookies и персональных API-ключей.
- cleartext-трафик запрещён везде, кроме точного домена `lyrics.kugou.com` (KuGou использует `http://`).
- Ограничения размера сетевых ответов, `callTimeout` на всех клиентах.
- `safePublicDns` блокирует приватные IP (SSRF / DNS Rebinding), валидация HTTPS и доменов через `UrlValidator`.
- Редакция `client_id`, `Authorization`, `Bearer`, `access_key`, `access_token`, `user_token`, `secret`, `signature`, `cid`, `videoId`, `isrc`, названий треков/исполнителей (`title=`/`artist=`), поисковых запросов (`q=`) и длинных bare-токенов в логах.
- Каждая запись лога содержит время, уровень, тег, поток и место вызова `Класс.метод(Файл.kt:строка)`; для ошибок — тип/сообщение исключения и полный стек с файлами и строками.
- Экспорт журнала не добавляет тему письма: только вложение с логом.
- Ротация логов: 1 MB → архив, хранятся 3 архива.
- Безопасная запись файлов: `CREATE_NEW` + `NOFOLLOW_LINKS` на старых API, `MediaStore` на новых.
- `MainActivity` — единственный экспортируемый компонент (нужен лаунчеру); остальные (`PlaybackService`, `CrashShareActivity`, `FileProvider`) не экспортируются. `allowBackup=false`.

---

<a id="roadmap"></a>
## Дорожная карта

- [x] Динамический `client_id` и согласие на глубокое сканирование
- [x] 7 анонимных провайдеров текстов; локальный авто-тайминг удалён как неточный (2026-11-23)
- [x] Окна тишины по waveform для обратного отсчёта в караоке
- [x] Material You: динамический цвет, AMOLED, стеклянные панели
- [x] Главный экран `/mixed-selections` с кэшем на жизнь процесса
- [x] Волна-скраббер, шторка очереди, спиннеры буферизации
- [x] Единый `OkHttpClient` с HTTP-кэшем и общим waveform-кэшем
- [x] HLS-загрузки, категорийные настройки, ротация логов
- [x] Kotlin 2.x, CI, JVM-тесты, 14 Python smoke-тестов
- [ ] `org.json` → `kotlinx.serialization`
- [ ] SharedPreferences → DataStore
- [ ] Navigation Compose + ViewModel
- [ ] Coil 3, ACRA

---

<a id="contributing"></a>
## Участие

PR-ы и issue-репорты приветствуются. Перед PR запустите `./gradlew lint testDebugUnitTest` и `python3 tests/run_tests.py`.

---

<a id="license"></a>
## Лицензия

Распространяется по лицензии [MIT](LICENSE).

---

<a id="status"></a>
## Статус

Репозиторий публичный, активная ветка — `main`: каждый push запускает `lint`, `testDebugUnitTest` и `assembleDebug`, готовый APK прикрепляется как артефакт Actions.
