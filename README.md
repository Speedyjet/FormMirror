# FormMirror

Домашний «зеркальный тренер»: телефон смотрит на пользователя через камеру, считает повторения
и сразу поправляет технику голосом и подсветкой суставов. Вся обработка видео — только на устройстве.

**Статус:** Этап 1, Sprint 1 — PoC на приседаниях. План работ: [docs/ROADMAP.md](docs/ROADMAP.md).

## Стек

| Слой | Технология |
|---|---|
| Платформа | Android (Kotlin, Jetpack Compose), сначала телефон, затем вывод на ТВ |
| Камера | CameraX (Preview + ImageAnalysis, 640×480, 30 FPS) |
| Поза | MediaPipe Pose Landmarker (BlazePose full, LIVE_STREAM, GPU → CPU fallback) |
| Логика упражнений | Чистый Kotlin (`:core:*`), без Android-зависимостей, тестируется на JVM |
| Описание упражнений | JSON (`squat.json`) + JSON Schema |
| Голос | Android TextToSpeech (офлайн) + SoundPool, арбитр с приоритетами и cooldown |

## Модули

```
core/pose       PoseFrame, точки BlazePose, векторная геометрия, One-Euro фильтр
core/exercise   ExerciseSpec (JSON) + валидация, признаки, FSM повторов, Rule Engine, арбитр подсказок
app             Android-приложение (появится в S1-02)
platform/*      Камера, MediaPipe, TTS, вывод на внешний экран (S1-02…S1-10)
```

Главное правило: `:core:*` получает `PoseFrame` (33 точки + время) и отдаёт поток `WorkoutEvent`.
Новое упражнение добавляется JSON-файлом; код нужен, только если требуется новый тип признака.

## Сборка

Нужен JDK 17+.

```bash
./gradlew build      # сборка + unit-тесты ядра
```

## Приватность

Видео никуда не отправляется: у приложения не будет разрешения `INTERNET` в PoC.
Отладочные записи поз (`.jsonl`) содержат только координаты точек, без изображения.
