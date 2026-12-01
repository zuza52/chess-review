# Chess Review

Бесплатный разбор шахматных партий в стиле chess.com: Stockfish 19 работает **прямо на устройстве**, без аккаунта, подписки и интернета.

| Где | Как |
| --- | --- |
| Браузер / телефон | [открыть сайт](https://zuza52.github.io/chess-review/) — PWA, работает офлайн |
| Windows | [`ChessReview.exe`](https://github.com/zuza52/chess-review/releases/latest/download/ChessReview.exe) — самодостаточный файл, WebView2 |
| Android (arm64) | [`ChessReview-native.apk`](https://github.com/zuza52/chess-review/releases/latest/download/ChessReview-native.apk) — **нативное приложение на Java** |
| Android (armv7) | [`ChessReview-native-armv7.apk`](https://github.com/zuza52/chess-review/releases/latest/download/ChessReview-native-armv7.apk) — для старых 32-битных устройств |
| Android (запасной) | [`ChessReview-android.apk`](https://github.com/zuza52/chess-review/releases/latest/download/ChessReview-android.apk) — прежняя WebView-версия, 1,4 МБ |

Нативный APK: Android 7.0+, ~77 МБ — внутри лежит официальный бинарник Stockfish 19 со встроенной нейросетью. Подписан debug-ключом (для установки вручную этого достаточно).
EXE: Windows 10/11 x64, ~65 МБ, .NET внутри; нужен только WebView2 Runtime, который в Windows уже есть.

![Скриншот веб-версии](docs/screenshot-desktop.png)

## Что умеет

- **Разбор партии целиком**: оценка каждого хода, классификация (лучший, отличный, хороший, неточность, ошибка, зевок, блестящий), точность в процентах для обоих игроков.
- **График оценки** по ходам — нажатие на точку переносит на позицию.
- **Стрелки лучших ходов** на доске, метки классов ходов, подсказка дебюта по книге (3 835 вариантов).
- **Импорт PGN**: вставка текста, файл, несколько партий в одном файле (с выбором), стартовая позиция из FEN.
- **Свободная доска**: играйте ходы (drag & drop или тап-тап) и получайте анализ позиции от Stockfish.
- **Офлайн**: движок, книга дебютов и правила лежат внутри приложения.
- **Нативный Android-интерфейс**: доска рисуется на `Canvas`, без WebView; плавные анимации перетаскивания, системный back, поворот экрана без перезапуска.

## Движок

В браузере и Windows используется [Stockfish 19](https://stockfishchess.org/) в сборке `lite-single` (WebAssembly, ~1,8 МБ) — однопоточный вариант без `SharedArrayBuffer`, поэтому не требует cross-origin isolation.

В Android-приложении — **официальный бинарник Stockfish 19 для Android** (`arm64` или `armv7`), упакованный в APK как `lib/<abi>/libstockfish.so`. Приложение запускает его отдельным процессом и общается по UCI; нейросеть NNUE встроена в бинарник, поэтому APK такой большой. Это полноценный движок, а не урезанная WASM-сборка.

Глубина по умолчанию — 12 полуходов (в «Настройках» можно выбрать 10–18). Разбор партии из ~40 ходов на телефоне занимает десятки секунд; прогресс и текущая глубина показываются на экране.

## Запуск из исходников

Нужен только Python 3 (для локального сервера):

```bash
cd chess-review
python serve.py          # http://127.0.0.1:8090
```

Или `start.bat` в Windows.

## Сборка

### Windows (EXE)

Нужен .NET 8 SDK. Скрипт упаковывает веб-часть в `web.zip`, встраивает её в сборку и публикует self-contained single-file EXE:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build_desktop.ps1
```

Результат: `dist/ChessReview-win64/ChessReview.exe` (~65 МБ, .NET внутри). Требуется установленный **Microsoft Edge WebView2 Runtime** — в Windows 10/11 он уже есть.

### Android (нативное приложение)

Нужны JDK 17, Android SDK (build-tools 34.0.0, platform android-34), Python 3 для упаковки APK, библиотеки `chesslib` + `commons-lang3` и официальные бинарники Stockfish 19 для Android. Gradle и AndroidX не используются — всё собирается напрямую через `aapt2`, `javac`, `d8`, `zipalign`, `apksigner`:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build_android_native.ps1          # arm64-v8a
powershell -ExecutionPolicy Bypass -File tools\build_android_native.ps1 -Abi armv7
```

Результат: `dist/ChessReview-native.apk` (~77 МБ) и `dist/ChessReview-native-armv7.apk` (~76 МБ), minSdk 24. Подписаны debug-ключом — для установки на телефон этого достаточно, для Google Play нужен собственный ключ.

Ожидаемое расположение инструментов и данных:

```
buildtools/
  jdk/<jdk-17>/
  android-sdk/
    build-tools/34.0.0/
    platforms/android-34/
  libs/
    chesslib-1.3.4.jar
    commons-lang3-3.12.0.jar
    slf4j-api-1.7.36.jar
    slf4j-nop-1.7.36.jar
  sf19/
    arm64/stockfish/stockfish-android-arm64-universal
    armv7/stockfish/stockfish-android-armv7-neon
```

Бинарники берутся из [релизов official-stockfish/stockfish](https://github.com/official-stockfish/stockfish/releases/tag/sf_19) (`stockfish-android-arm64-universal.tar.gz` и `stockfish-android-armv7-neon.tar.gz`). Книга дебютов `data/openings.json` копируется в assets автоматически.

### Android (WebView, прежняя версия)

```powershell
powershell -ExecutionPolicy Bypass -File tools\build_android.ps1
```

Результат: `dist/ChessReview-android.apk` (~1,4 МБ) — тонкая оболочка с локальным HTTP-сервером и тем же веб-приложением. Оставлена как запасной вариант для устройств, где нативный бинарник не запускается.

### Данные (книга дебютов, спрайты фигур, иконки)

```bash
python tools/build_data.py
```

Берёт `data/a.tsv … e.tsv` (lichess `chess-openings`), собирает `data/openings.json`, генерирует `css/pieces.css` и PNG-иконки.

## Устройство

```
index.html          разметка веб-версии
css/                стили, спрайты фигур (data-URI SVG)
js/app.js           интерфейс, PGN, оркестрация разбора, свободная доска
js/engine.js        обёртка над UCI (очередь, прерывание поиска)
js/review.js        нормализация оценки, классификация ходов, точность
js/board.js         отрисовка доски, drag & drop, стрелки, бейджи
js/chart.js         график оценки (canvas)
js/book.js          поиск дебюта по книге
vendor/chess.js     правила и PGN (BSD-2-Clause)
engine/             Stockfish 19 lite-single (WASM)
data/openings.json  книга дебютов (trie по SAN)
desktop/            хост на WinForms + WebView2
android/            прежняя WebView-версия (Activity + локальный сервер)
android-native/     нативное Android-приложение (Java, без Gradle)
  src/com/chessreview/app/
    MainActivity.java   экраны, импорт PGN, настройки, оркестрация анализа
    BoardView.java      доска на Canvas: клетки, фигуры, drag & drop, стрелки, метки
    Engine.java         UCI-обёртка над процессом Stockfish
    Review.java         математика разбора (те же формулы, что в вебе)
    Pgn.java            импорт PGN через chesslib, восстановление позиций
    San.java            SAN для вариантов движка
    Book.java           дебютная книга из assets/openings.json
    EvalChart.java      график оценки
    Ui.java             палитра и размеры
  assets/               PNG-фигуры, книга дебютов, пример партии
tools/                  скрипты сборки
```

В упакованных версиях service worker отключён (файлы и так локальные), в браузере — включён для офлайн-работы.

## Лицензия и благодарности

Проект распространяется по лицензии **GPL-3.0-or-later** — см. [LICENSE](LICENSE).

- **Stockfish 19** — GPL-3.0, © Stockfish developers, <https://stockfishchess.org/>. WASM-сборка `lite-single` и официальные Android-бинарники.
- **chesslib** — Apache-2.0, © bhlangonijr, <https://github.com/bhlangonijr/chesslib>.
- **chess.js** — BSD-2-Clause, © Jeff Hlywa.
- **Фигуры Cburnett** — CC BY-SA 3.0, © Colin M.L. Burnett.
- **Книга дебютов** — данные [lichess-org/chess-openings](https://github.com/lichess-org/chess-openings), CC0.
