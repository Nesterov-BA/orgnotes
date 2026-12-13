# TESTING.md — разработка и тестирование Org Notes

> Спецификация будущих тестов, не их реализация. Все тесты первоначально TODO. Связанные документы: [AGENTS.md](AGENTS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [ROADMAP.md](ROADMAP.md), [PROGRESS.md](PROGRESS.md).

## 1. Цель и стратегия

Разрабатывать на CachyOS (Arch Linux), в Niri или KDE, преимущественно без физического телефона и без пересборки APK при изменениях web frontend. Проверять каждый слой на минимально необходимом уровне; не считать браузер эквивалентом Android WebView.

| Уровень | Инструмент | Среда | Что проверяет |
| --- | --- | --- | --- |
| U-K | JUnit, kotlinx-coroutines-test | JVM на Linux | Сессии, дерево, пути, ревизии, конфликты, ошибки, черновики |
| U-W | Vitest | Node.js | Org AST, преобразования, протокол bridge, правила декораций |
| B | Playwright, Chromium | Linux, headless/GUI | DOM, KaTeX, изображения, CodeMirror, переключение режимов |
| A | AndroidX Test, Compose UI Test, UI Automator при необходимости | Android Emulator | SAF, Compose, настоящий WebView, lifecycle, разрешения, IME |
| M | Ручные сценарии | Эмулятор / реальный Android | Системный выбор папки, клавиатуры, Syncthing, реальный провайдер и UX |

Robolectric допустим как дополнительный инструмент при реальной необходимости, но не заменяет проверку SAF/WebView. Compose Preview полезен для нативных компонентов, но не является тестом полноценного приложения. Playwright и Vitest закреплены в `web/package-lock.json`.

## 2. Среда разработки на CachyOS

1. Установить стабильную Android Studio с официального сайта или проверенного пакета; через SDK Manager установить SDK, Platform Tools, Emulator и x86_64 system image (для x86_64 хоста). Использовать JDK, совместимый с выбранным AGP; предпочтительно встроенный JDK Studio, если совместим. Установить Node.js поддерживаемой LTS-версии и npm. Версии зафиксировать в проекте.
2. Проверить аппаратную виртуализацию (AMD-V/SVM или Intel VT-x в UEFI) и доступ к KVM:

```bash
ls -l /dev/kvm
lsmod | grep kvm
"$HOME/Android/Sdk/emulator/emulator" -accel-check
```

Путь SDK заменить фактическим, если отличается. Если устройство принадлежит группе `kvm`, а у пользователя нет доступа, проверить `id` и при необходимости добавить пользователя в группу: `sudo usermod -aG kvm "$USER"`; после этого выйти из сессии и войти заново. Не менять права устройства на глобально доступные. Если модули встроены в ядро, отсутствие в `lsmod` само по себе не доказывает отсутствие KVM.

3. В Device Manager создать AVD с актуальной стабильной версией Android, дополнительно образ minSdk (предварительно API 26) для регрессий, если доступен. Для повседневной работы держать один AVD запущенным. Выбрать аппаратную графику/Auto; при сбоях попробовать Software.
4. Niri/KDE Wayland: сначала запуск без обходных путей. Если окно эмулятора не работает, попробовать XWayland (в Niri нужен работающий XWayland, например xwayland-satellite):

```bash
QT_QPA_PLATFORM=xcb "$HOME/Android/Sdk/emulator/emulator" -list-avds
QT_QPA_PLATFORM=xcb "$HOME/Android/Sdk/emulator/emulator" -avd YOUR_AVD
```

`YOUR_AVD` заменить именем из списка. Можно также запускать Studio с `QT_QPA_PLATFORM=xcb`, чтобы переменная наследовалась эмулятором. В headless-режиме использовать `-no-window` для автоматических тестов. При необходимости отключить embedded emulator в настройках Studio. Не считать переключение Wayland/X11 обязательным.

5. В VS Code/Emacs можно редактировать весь проект; Android Studio нужна главным образом для SDK, AVD, Compose Preview, профилирования и отладки. Gradle Wrapper и npm должны позволять запускать все проверки из терминала.

## 3. Быстрый цикл разработки без APK

### P0-03: обязательный browser harness

- Vite dev server слушает loopback (`127.0.0.1`), не публикуется в LAN по умолчанию. Запуск из `web/`: `npm ci`, затем `npm run dev` и открыть `http://127.0.0.1:5173/`. Vite перенаправит на `/harness/`. CSS HMR сохраняет введённый текст. HMR общего TypeScript-модуля пересоздаёт представление и открывает fixture заново. При изменении точки входа Vite может перезагрузить страницу.
- Browser harness использует те же reader/editor/live-preview модули и типы протокола, что Android WebView. Не писать отдельную реализацию рендеринга для тестов.
- Ввести интерфейс host transport: production Android transport и browser fake transport; разделять в entry point/build config. Fake имитирует открытие документа, передачу снимков, ответы на запросы ресурсов, ошибки, конфликт, смену сессии, задержанные ответы. Не разрешать доступ к реальным пользовательским файлам через dev server.
- Fixtures доступны через контролируемый тестовый загрузчик, не произвольное чтение файлов хоста. Имитировать телефоны и планшеты через viewport, светлую/тёмную темы, длинные документы. Для навигации по тестовым заметкам в harness используется дерево fixtures с обычными HTML-элементами. Выбор папки SAF и проверка прав остаются в Compose.
- Изменения TS/CSS тестируются в браузере без Gradle. Для настоящего WebView Android Studio собирает и устанавливает debug-приложение автоматически; обычный Apply Changes не гарантирует обновления web assets. Пересобрать и развернуть, если изменился bundle. Debug WebView можно инспектировать через `chrome://inspect/#devices`, включать remote debugging только в debug build.
- Не добавлять сетевую загрузку dev server в production. В MVP не нужен отдельный режим сетевого hot reload внутри Android: браузер достаточно быстр, а интеграция проверяется установленной сборкой.
- Compose Preview для дерева, диалогов и состояния ошибок: передавать sample state, без SAF и реального WebView.

### Команды Android и web

Для Android настроить JDK 21 и указать SDK через `ANDROID_HOME` или `sdk.dir` в локальном `local.properties`. Установить SDK Platform 37.2 (`platforms;android-37.2`), Build Tools 37.0.0 и Platform Tools. Для сборки APK также нужны npm и поддерживаемая версия Node.js в PATH. Минимальные совместимые ветки Node.js — 22.12–22.x, 24.x и 26+. Gradle запускает `npm ci` и сборку web-ресурсов автоматически.

```bash
# Из корня: Kotlin unit tests, Android lint
./gradlew :app:testDebugUnitTest :app:lintDebug

# Web: typecheck, Vitest, production bundle, Playwright
cd web
npm ci
npm run typecheck
npm test
npm run build
npx playwright install chromium
npm run test:e2e
npm run test:e2e:ui
```

`npm test` запускает Vitest один раз, `npm run test:watch` повторяет тесты при изменениях. На CachyOS можно использовать проверенный системный Chromium через `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/usr/bin/chromium npm run test:e2e`. Playwright запускает Vite на loopback и проверяет T-002 и браузерную часть T-008. Для проверки HMR открыть тестовую заметку и изменить CSS и общий TypeScript-модуль в отдельной копии `web/`, затем проверить обновление интерфейса в открытой вкладке.


```bash
# Из корня: только при необходимости Android integration
adb devices
./gradlew :app:installDebug
./gradlew :app:connectedDebugAndroidTest
./gradlew :app:assembleDebug
```

`installDebug`/`connectedDebugAndroidTest` требуют запущенного AVD или подключённого устройства. Тесты автоматически собирают/устанавливают APK, ручное копирование не требуется. Для запуска через Studio — Run или Apply Changes (когда поддерживается). Для T-001 и T-003 запустить `./gradlew :app:connectedDebugAndroidTest` с запущенным AVD. Для отдельной проверки системного запуска выполнить `adb shell am start -W -n io.github.nesterovba.orgnotes/.ui.MainActivity` после `installDebug`.

### P0-05: проверка реального SAF-провайдера на AVD

`npm test` из `web/` проверяет распознавание формул Uniorg и их отрисовку KaTeX на fixtures. Android-тест WebView проверяет двустороннюю передачу Unicode на локальном origin. Это тестовые проверки, пользовательский интерфейс чтения и production bridge реализуются на этапе 2.

На отдельном AVD с системным интерфейсом на английском выполнить из корня проекта:

```bash
folder="OrgNotes-P005-$(date +%s)"
adb shell mkdir -p "/sdcard/Documents/$folder"
adb push fixtures/vault/Inbox.org "/sdcard/Documents/$folder/Inbox.org"
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.safProbeFolder=$folder"
adb exec-out cat "/sdcard/Documents/$folder/Inbox.org" | cmp fixtures/vault/Inbox.org -
```

Если подключено несколько устройств, задать `ANDROID_SERIAL` для выбранного AVD. Без параметра `safProbeFolder` выбор папки и проверка записи пропускаются. Тест использует системный диалог, проверяет authority и ID тестовой папки, пишет только в созданный им временный документ через `rwt`, читает результат и удаляет временный документ. Исходная копия остаётся доступной для проверки.

### P1-01: выбор и восстановление папки

T-006 запускается на отдельном англоязычном AVD с чистой установкой приложения. Без аргумента `safSelectionFolder` тест пропускается. Для одновременного запуска T-005 и T-006 передать оба параметра с разными тестовыми папками.

```bash
folder="OrgNotes-P101-$(date +%s)"
adb shell mkdir -p "/sdcard/Documents/$folder"
adb push fixtures/vault/Inbox.org "/sdcard/Documents/$folder/Inbox.org"
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.safSelectionFolder=$folder"
adb exec-out cat "/sdcard/Documents/$folder/Inbox.org" | cmp fixtures/vault/Inbox.org -
```

Тест нажимает кнопку приложения. ActivityMonitor задаёт начальную папку для DocumentsUI и один раз возвращает `RESULT_CANCELED` при попытке смены папки. При выборе и повторном выборе разрешения выдаёт система. После нового запуска Activity тест снимает сначала разрешение записи, затем чтения и проверяет интерфейс при возврате на экран.

Для отдельной проверки холодного запуска установить debug APK на тестовый AVD, выбрать папку, дождаться её имени на экране и выполнить команды ниже. Должны появиться имя и права ранее выбранной папки без открытия диалога.

```bash
adb shell am force-stop io.github.nesterovba.orgnotes
adb shell am start -W -n io.github.nesterovba.orgnotes/.ui.MainActivity
```

### P1-02: чтение через репозиторий документов

JVM-часть T-007 запускается через `./gradlew :app:testDebugUnitTest`. Она проверяет строгий UTF-8, BOM, окончания строк, SHA-256, превышение лимита размера и обработку ошибок. Для проверки настоящего SAF на англоязычном AVD из корня проекта выполнить команды ниже.

```bash
folder="OrgNotes-P102-$(date +%s)"
adb shell mkdir "/sdcard/Documents/$folder"
adb push fixtures/vault "/sdcard/Documents/$folder/"
adb shell mkdir "/sdcard/Documents/$folder/vault/EmptyFolder"
./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.safRepositoryFolder=$folder"
copy=$(mktemp -d)
adb pull "/sdcard/Documents/$folder/vault" "$copy/"
manifest="$PWD/fixtures/SHA256SUMS"
(cd "$copy" && sha256sum --check "$manifest")
```

Без `safRepositoryFolder` инструментальная часть T-007 пропускается. Тест выбирает вложенную папку `vault` через DocumentsUI и рекурсивно вызывает `listChildren`. Он проверяет пустой каталог, одинаковые имена в разных папках, реальные имена и типы, Unicode, чтение через URI и отказ при обращении к другому дереву. Для полного прогона передать также `safProbeFolder` и `safSelectionFolder` из предыдущих сценариев.

### P1-03: дерево файлов

В браузере открыть `http://127.0.0.1:5173/` после `npm run dev` из `web/`. Панель `fixtures/vault` расположена слева, на узком экране — над заметкой. Раскрыть `Mathematics` и открыть по очереди `Algebra/Groups.org` и `Topology/Groups.org`. Текст и путь в списке Fixture должны измениться. В режиме Source правки временные, выбор другой заметки загружает исходный текст из набора. Автоматическая проверка — `npm run test:e2e`.

`./gradlew :app:testDebugUnitTest` запускает T-008 и T-009 в `FileTreeTest`. Сценарии проверяют сортировку, фильтрацию без удаления, восстановление вложенных веток, ленивую загрузку, кеширование и повтор запроса после ошибки.

На отдельном англоязычном AVD с чистой установкой выполнить команды из P1-02. Аргумент `safRepositoryFolder` также включает Android-часть T-008. Тест выбирает `vault` через интерфейс приложения, проверяет порядок папок, раскрывает `Mathematics/Algebra` и `日本語`, сверяет имена `Groups.org` и `文法.org`. После закрытия и нового запуска Activity обе ветки должны раскрыться автоматически. Для ручной проверки холодного запуска повторить сценарий P1-01, предварительно раскрыв ветки.

## 4. Структура и тестовые данные

```text
app/src/test/             # JVM tests + fake repository/clock/dispatcher
app/src/androidTest/      # SAF / Compose / WebView / lifecycle
web/tests/unit/           # Vitest
web/tests/e2e/            # Playwright
web/src/bridge/           # общий contract + transports
fixtures/                 # вымышленные заметки и локальные ресурсы
```

Общие fixtures P0-04 хранятся в `fixtures/vault/`. Их байты проверяются по `fixtures/SHA256SUMS` в JUnit и Vitest.

```text
fixtures/vault/
  Inbox.org
  Empty.org
  Mathematics/Algebra/Groups.org
  Mathematics/Algebra/Rings.org
  Mathematics/Topology/Groups.org
  日本語/文法.org
  Русский язык/заметка с пробелами.org
  assets/diagram.png
  assets/photo.jpg
  assets/sample.webp
  assets/animation.gif
  cases/markup.org
  cases/math.org
  cases/broken-math.org
  cases/links.org
  cases/unknown-syntax.org
  cases/hostile.org
  cases/utf8-bom-crlf.org
  cases/mixed-eol.org
  cases/invalid-utf8.org
  cases/big.org
```

`Groups.org` должен иметь `#+TITLE`, отличный от имени; одноимённые документы в разных папках. Добавить валидные и битые ссылки, вложенные списки, Org tables, src blocks, properties/drawers, comments, Unicode (включая emoji/surrogate pairs), TeX inline/display и экранированные доллары. `hostile.org`: безвредные тестовые payload для XSS, javascript/data URL, traversal, remote image; тест проверяет отсутствие исполнения/запросов. Не использовать реальные личные заметки. Для записи каждый тест создаёт изолированную копию; бинарные fixtures защитить от нормализации Git (например, соответствующим `.gitattributes`); оригиналы сравнивать по SHA-256. Обычные fixtures хранятся в Git. `python fixtures/generate_big.py` детерминированно пересоздаёт `big.org`. Для проверки хешей на Linux выполнить `(cd fixtures && sha256sum --check SHA256SUMS)`. При намеренном изменении fixtures обновить соответствующие строки манифеста. В браузерном режиме доступны все 16 корректных UTF-8 заметок из манифеста. Файл `invalid-utf8.org` виден, но отключён. В папке `assets` нет заметок.

## 5. Каталог обязательных тестов

ID стабильны. В таблицах указаны целевые уровни (несколько уровней означают дополняющие проверки, а не механическое дублирование). P0 — блокирует соответствующий релиз, P1 — обычный обязательный сценарий своего этапа. Все строки изначально TODO. Привязка к ROADMAP показывает, когда писать тест, а не откладывать всё до стабилизации.

### 5.1. Основание и файловая система

| ID | Roadmap | Уровень / приоритет | Сценарий и ожидаемый результат |
| --- | --- | --- | --- |
| T-001 | P0-02 | A/P0 | Debug app запускается на AVD без crash; test runner работает |
| T-002 | P0-03 | B/P0 | Browser harness открывает fixture и переключает режимы через fake host; общий код с production |
| T-003 | P0-03 | A/P0 | Web bundle, CSS и KaTeX fonts загружаются из APK без сети; без dev transport |
| T-004 | P0-04 | U-K+U-W/P0 | Fixtures читаются тестами; байты BOM/CRLF и хеши воспроизводимы |
| T-005 | P0-05 | A+M/P0 | Spike: реальный локальный SAF-провайдер читает и корректно усекает копию файла; ошибки и ограничения записаны |
| T-006 | P1-01 | A/P0 | Выбор папки, cancel, read/write flags, повторный запуск с grant, отзыв прав и повторный выбор |
| T-007 | P1-02 | U-K+A/P0 | Рекурсивное перечисление, пустой каталог, одинаковые имена в разных папках, UTF-8, URI не трактуются как File |
| T-008 | P1-03 | U-K+A+B/P0 | Сортировка/раскрытие, настоящие имена с расширением и Unicode, `#+TITLE` не заменяет имя |
| T-009 | P1-03 | U-K/P1 | Служебные каталоги Syncthing и временные файлы скрыты, но не удалены; дерево лениво загружает детей |
| T-010 | P1-04 | U-K+A/P0 | Открытие пустой/обычной заметки и быстрый переход A→B; поздний ответ A не подменяет B, SHA-256 неизменен |
| T-011 | P1-05 | U-K+A/P0 | Внешние create/rename/delete при refresh и resume; выбранный удалённый документ обрабатывается без падения |

### 5.2. Reading, Org, LaTeX, ресурсы и безопасность

| ID | Roadmap | Уровень / приоритет | Сценарий и ожидаемый результат |
| --- | --- | --- | --- |
| T-012 | P2-01 | U-W+U-K+A/P0 | Bridge: Unicode, JSON/типизация, неизвестные поля/типы, origin/frame, session/revision, задержанные сообщения; запрещённое отклонено |
| T-013 | P2-02 | U-W+B/P0 | Заголовки разных уровней, emphasis, списки, цитаты, таблицы, код имеют ожидаемую DOM-структуру |
| T-014 | P2-02 | U-W+B/P0 | Незнакомые directives/drawers/properties безопасно отображаются или имеют fallback; исходник остаётся побайтно неизменным |
| T-015 | P2-03 | U-W+B/P0 | Inline и display math: `\(...\)`, `\[...\]`, `$...$`, `$$...$$`; поддерживаемые конструкции рендерятся, литеральные доллары не превращаются ошибочно в math |
| T-016 | P2-03 | B/P0 | Дроби, суммы, интегралы, матрицы, греческие буквы, длинные формулы; нет обрезания, overflow прокручивается |
| T-017 | P2-03 | U-W+B/P0 | Невалидная/неподдерживаемая TeX-команда даёт локальный fallback; соседние формулы и текст читаемы |
| T-018 | P2-04 | U-K+U-W+B+A/P0 | Относительные изображения, Unicode, пробелы, `../` внутри дерева, PNG/JPEG/WebP и поддерживаемый GIF; неверный путь даёт placeholder |
| T-019 | P2-04 | U-K+U-W+A/P0 | Traversal, абсолютный/закодированный путь, неожиданный URI и переход вне root не читают ресурс; проверка и на стороне Kotlin |
| T-020 | P2-05 | U-K+U-W+B+A/P0 | Внутренние ссылки открывают точный файл, одинаковые имена не путаются, битая ссылка сообщает ошибку |
| T-021 | P2-05 | B+A/P0 | Внешняя HTTP(S) ссылка требует явного нажатия; автоматической загрузки ресурсов нет; опасные схемы отклоняются |
| T-022 | P2-06 | U-W+B+A/P0 | HTML/script/event handlers, Org Babel и опасные TeX-команды не исполняются; KaTeX trust=false, ограничения expansion |
| T-023 | P2-06 | B+A/P0 | Светлая/тёмная тема, узкий viewport, Unicode; при выключенной сети формулы, шрифты и изображения работают, внешний трафик отсутствует |

### 5.3. Source, сохранение, конфликты

| ID | Roadmap | Уровень / приоритет | Сценарий и ожидаемый результат |
| --- | --- | --- | --- |
| T-024 | P3-01 | B+A/P0 | CodeMirror: ввод, выделение, вставка, undo/redo; русский/японский IME и emoji сохраняются корректно |
| T-025 | P3-02 | U-K+B+A/P0 | Reading ↔ Source использует единый буфер; dirty и позиция сохраняются по правилам; нет записи при просмотре |
| T-026 | P3-02 | U-K+U-W/P0 | Старые сообщения/ответы после смены сессии игнорируются; смена документа с dirty требует явного решения |
| T-027 | P3-03 | U-K+A/P0 | Последний подтверждённый snapshot черновика переживает process death; восстановление явное, оригинал не меняется |
| T-028 | P3-03 | U-K/P0 | Ошибка записи черновика/нехватка места не выдаёт ложного успеха и не инициирует опасную запись в SAF |
| T-029 | P3-04 | U-K+A/P0 | Без изменений save не вызывает запись; сравнить байты до/после и количество вызовов fake repo |
| T-030 | P3-04 | U-K+A/P0 | Однострочная правка сохраняет остальную разметку, UTF-8 BOM и поддерживаемые EOL; смешанные EOL/invalid UTF-8 не перезаписываются молча |
| T-031 | P3-04 | U-K+A/P0 | Запись более короткого файла не оставляет хвост; повторное чтение и хеш подтверждают точное содержимое |
| T-032 | P3-04 | U-K/P0 | Новая редакторская ревизия появилась во время save: старый snapshot подтверждён, новая ревизия остаётся dirty |
| T-033 | P3-05 | U-K+A+M/P0 | Изменение оригинала извне (включая тот же размер и mtime): hash отличается, запись блокируется, обе версии доступны |
| T-034 | P3-05 | U-K+A/P0 | Чистая заметка обновляется с диска; dirty не перезаписывается; сохранение копии не затирает существующее имя |
| T-035 | P3-06 | U-K+A/P0 | Отзыв прав, удаление, IOException, частичная запись и ошибка readback: черновик/резерв сохранены, нет статуса success |
| T-036 | P3-06 | U-K+A/P0 | Инъекция внешней правки между проверкой и записью/при readback: выявляемые расхождения сообщаются, резерв сохранён; не утверждать универсальный CAS |
| T-037 | P3-07 | M/P0 | Emacs + Syncthing + Android на отдельной тестовой папке: двунаправленная правка, конфликт, восстановление, перезапуск, сравнение байтов |

### 5.4. Управление заметками и комфорт

| ID | Roadmap | Уровень / приоритет | Сценарий и ожидаемый результат |
| --- | --- | --- | --- |
| T-038 | P4-01 | U-K+A/P0 | Create file/folder: правильный родитель, имя, коллизии без перезаписи |
| T-039 | P4-02 | U-K+A/P0 | Rename/move/delete: ограничения провайдера, новые URI, cancel/confirm, ссылки не переписываются молча |
| T-040 | P4-03 | U-K+A/P1 | Поиск по имени/тексту, Unicode, отмена и устаревшие результаты, открытие нужной заметки |
| T-041 | P4-04 | B+A/P1 | TOC, переходы по заголовкам, folding, back history и восстановление позиции |
| T-042 | P4-05 | B+A/P1 | Настройки темы/размера шрифта/переноса сохраняются после перезапуска |
| T-043 | P4-06 | U-W+B/P0 | Пользовательский макрос работает офлайн; рекурсивный или запрещённый макрос безопасно ограничен |

### 5.5. Live Preview

| ID | Roadmap | Уровень / приоритет | Сценарий и ожидаемый результат |
| --- | --- | --- | --- |
| T-044 | P5-01 | U-W+B/P0 | Декорации соответствуют диапазонам; вставка/удаление и Unicode перед конструкцией корректно сдвигают позиции |
| T-045 | P5-01 | U-W+B/P0 | Задержанный AST после новой ревизии отбрасывается; декорации не меняют исходный текст |
| T-046 | P5-02 | B/P0 | Маркеры headings/emphasis скрыты вне активной области и появляются при курсоре/выделении |
| T-047 | P5-03 | B+A/P0 | Ссылки и списки не нарушают курсор, selection, клики и ввод; ссылка не открывается случайно при редактировании |
| T-048 | P5-04 | B+A/P0 | Inline/display widgets рендерятся, курсор раскрывает исходник; многострочная формула редактируется и отменяется без потери текста |
| T-049 | P5-05 | B+A/P0 | Картинки не перезагружаются при каждом keystroke; invalid path и превышение лимитов безопасны |
| T-050 | P5-06 | B+A+M/P0 | Русский/японский IME composition, touch selection, emoji, clipboard, undo/redo в трёх режимах; побайтовая неизменность без явного редактирования |

### 5.6. Производительность, UX, выпуск

| ID | Roadmap | Уровень / приоритет | Сценарий и ожидаемый результат |
| --- | --- | --- | --- |
| T-051 | P6-01 | U-K+B+A/P1 | Дерево 1 000 и 10 000 файлов, ленивое раскрытие, поиск с отменой; измерить p50/p95 и память |
| T-052 | P6-01 | B+A/P1 | Документы 100 KiB и 1 MiB, сотни формул; измерить открытие, прокрутку, задержку ввода; без ANR/crash |
| T-053 | P6-02 | A+M/P1 | Phone/tablet, landscape, системный шрифт, back, touch, клавиатура и доступность основных controls |
| T-054 | P6-03 | A+M/P0 | Полный офлайн проход: выбор, чтение, редактирование, сохранение, конфликт, восстановление, перезапуск; на minSdk и актуальном Android по возможности |
| T-055 | P6-04 | A+M/P0 | Чистая release-сборка запускается, нет dev transport/remote debugging, все ресурсы упакованы; обновление сохраняет доступ и черновики |

## 6. Правила написания тестов

- Тестировать наблюдаемое поведение, а не private методы. Given/When/Then или Arrange/Act/Assert. Имена тестов на английском; в названии или комментарии указывать T-ID.
- Fakes для репозитория, transport, clock, dispatcher и failure injection. Mock не должен подменять предмет теста. Проверять Kotlin и JS по общей спецификации протокола.
- Для renderer проверять семантический DOM, реальные KaTeX элементы и отсутствие исполняемых узлов. Не утверждать, что формула верна математически только по наличию CSS-класса; добавить визуальные эталоны для нескольких известных формул.
- Browser tests: использовать locators по ролям/стабильным test IDs, ждать состояния, не фиксированные sleep. Скриншоты — дополнительная регрессия в закреплённой версии Chromium, одинаковый viewport/fonts/theme; не заменяют проверки поведения.
- Для файлов сравнивать байты/хеши, проверять отсутствие вызовов записи и состояние dirty/черновика. Отдельно проверять обработку ошибок, а не только happy path. Не обещать устранение неустранимой гонки SAF между проверкой и записью.
- Для coroutines и debounce использовать виртуальное время, где возможно. Не зависеть от системной даты, сети и случайных задержек. Каждый тест изолирован.
- Тесты должны работать без аккаунтов и личных данных. Не предоставлять агенту реальную папку Syncthing для автоматических destructive tests.

## 7. Запуск и CI

| Когда | Проверки |
| --- | --- |
| При каждой правке TS/CSS | Vite HMR + нужные Vitest/Playwright tests |
| При каждой правке Kotlin | JVM unit tests + применимый lint |
| Перед завершением задачи | Все затронутые unit/browser тесты, typecheck, build и lint; Android tests для изменённого Android-контракта |
| Перед merge | Воспроизводимые `npm ci`, typecheck, Vitest, Playwright headless, Gradle unit/lint/assembleDebug |
| Перед релизным рубежом | Все применимые P0/P1, AVD integration, ручные сценарии из этапа |
| Перед первым включением записи | T-005, T-027—T-037 на тестовых копиях, включая реальный провайдер и T-037 |

CI провайдер не выбран. При необходимости GitHub Actions или другой CI: Linux runner для host/browser tests, отдельный runner с доступным KVM для Android integration. Кешировать зависимости по lockfile/Wrapper, не кешировать результаты как доказательство запуска; сохранять JUnit XML/HTML, Playwright trace/screenshots при падении и Android reports. Если Android runner недоступен, статус интеграции остаётся `NOT RUN`, а не `PASS`. Не вводить flaky retries как способ скрыть проблему. Порог покрытия можно установить после измерения baseline; на старте важнее все сценарии сохранности, чем произвольный процент.

## 8. Ручная проверка и критерии приёмки

На AVD подготовить копию fixtures в доступном для SAF каталоге, например `/sdcard/Documents/OrgNotesTest` (не корень Downloads). `adb push` может загрузить тестовые данные; системный выбор папки сделать через UI. Проверить восстановление разрешений после перезапуска. Для process death использовать подходящий тестовый сценарий, например остановку приложения после подтверждённого snapshot; не путать recreation Activity с уничтожением процесса.

На реальном Android проверить фактическую папку/провайдер Syncthing, клавиатуру с русским и японским вводом, touch selection, внешние изменения при активном приложении, offline cold start. Реальная проверка не обязана происходить после каждой правки, но обязательна для безопасной записи и финального релиза. Использовать отдельную синхронизируемую тестовую папку; сделать резервную копию до проверки ошибок.

Для P6-01 зафиксировать модель/AVD, API, размер данных, cold/warm, p50/p95 и память. Числовые performance budgets согласовать после baseline, не считать выдуманные пороги результатом измерения.

### Статусы и отчётность

`TODO` — не написан; `NOT RUN` — написан, но не запускался в указанной среде; `PASS` — фактически прошёл; `FAIL` — фактически упал; `BLOCKED` — запуск невозможен по указанной причине. Для нескольких уровней одного T-ID сохранять результаты раздельно. Не переносить PASS браузера на Android.

После каждой задачи обновлять PROGRESS.md: ID, test IDs, команда, окружение, результат, commit (если есть), блокеры. Полный каталог здесь — спецификация; фактический статус ведётся в PROGRESS.md и отчётах тест-раннеров. Не отмечать задачу DONE, если обязательный для неё уровень проверки не выполнен. Исправление бага сопровождается тестом, воспроизводящим его до исправления.

## 9. Справочная документация

- Android Emulator / KVM: https://developer.android.com/studio/run/emulator-acceleration
- Emulator CLI: https://developer.android.com/studio/run/emulator-commandline
- Android testing: https://developer.android.com/studio/test/test-in-android-studio
- Gradle test commands: https://developer.android.com/studio/test/command-line
- ArchWiki Android: https://wiki.archlinux.org/title/Android
- Vite: https://vite.dev/guide/
- Vitest: https://vitest.dev/guide/
- Playwright: https://playwright.dev/docs/intro
- WebView debugging: https://developer.chrome.com/docs/devtools/remote-debugging/webviews/
