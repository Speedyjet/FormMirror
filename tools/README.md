# Инструменты для тестов на телефоне (Windows)

Связь с телефоном идёт по Wi-Fi ADB, без кабеля. Нужен Android SDK (`%LOCALAPPDATA%\Android\Sdk`, ставится с Android Studio).

**Один раз:** на телефоне включи «Для разработчиков → Беспроводная отладка» и подключи телефон к ПК (`adb pair`). Адрес вида `192.168.0.5:40549` скрипт спросит при первом запуске и запомнит в `tools\phone.txt` (файл не коммитится). Если порт сменился, скрипт спросит новый.

| Скрипт | Что делает |
|---|---|
| `deploy-to-phone.cmd` | Собирает release APK (`gradlew :app:assembleRelease`), ставит на телефон, выдаёт разрешение камеры, запускает, через 20 с собирает лог, скриншот, FPS и температурный статус в `tools\deploy-results` |
| `deploy-to-phone.cmd -FromCi` | То же, но берёт APK, собранный GitHub Actions (нужен `gh`) |
| `deploy-to-phone.cmd -SkipBuild` | Переустанавливает последнюю локальную сборку |
| `collect-perf.cmd` | 60 с записи, пока ты приседаешь: средний и минимальный FPS, p95 инференса, делегат (GPU/CPU), число повторов, память → `deploy-results\perf.txt` |
| `adb-bridge.cmd` | Пока окно открыто, Claude может ставить сборки, снимать скриншоты и читать логи через папку `tools\adb-bridge` |

Приложение раз в секунду пишет в logcat строку `FormMirror: perf fps=… inferenceMs=… delegate=…`, а на каждый повтор — `FormMirror: rep …`. Вручную: `adb logcat -s FormMirror`.
