# InfCanvas

Бесконечный холст для рисования пером: штрихи (4 кисти, давление/скорость), вставка
фотографий, закреплённые поверх экрана снимки, папки и доски с мультивыбором, сортировкой
и закреплением, бинарный формат хранения, превью на главном экране.

## Структура

| Модуль | Ответственность |
|---|---|
| `:app` | Composition root: `MainActivity`, `AppContainer`, `AppNavHost`, манифест, smoke-тесты |
| `:core:domain` | Модели (`Stroke`, `Brush`, `ViewportState`, `BoardSummary`, `BoardSortOrder`), геометрия (`Quadtree`, `LassoSelector`), контракт `BoardRepository` и порты `ImageStore`/`BoardThumbnailer`/`IdGenerator`. Без Compose/Room. |
| `:core:data` | Room (метаданные, схема v2), бинарные файлы досок и превью, импорт изображений (EXIF, downsample), реализация `BoardRepositoryImpl` |
| `:core:canvas` | `InfiniteCanvasView`, жесты, рендерер, кэш геометрии, `BoardImageCache` |
| `:core:designsystem` | `InfCanvasTheme`, палитра, типографика, `app_name` |
| `:core:testing` | Фейки и фикстуры для тестов (`FakeBoardRepository`, `MainDispatcherRule`, ...) |
| `:feature:home` | `HomeRoute`: грид досок, sidebar папок, поиск, сортировка, мультивыбор, диалоги |
| `:feature:board` | `BoardRoute`: экран доски, `BoardViewModel` + контроллеры, HUD |

Граф: `:app` → `:feature:*` → `:core:canvas`/`:core:designsystem` → `:core:domain`;
`:app` → `:core:data` (только `AppContainer`).
Границы проверяются `scripts/check-module-boundaries.ps1`.
Подробнее см. `.ai/docs/PROJECT_MAP.md`, `.ai/AGENTS.md` (правила для агентов),
`.ai/docs/TESTING.md`. Быстрый указатель для агентов — корневой `AGENTS.md`.

## Сборка и тесты

```bat
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest            # все unit-тесты (без устройства)
.\gradlew.bat :app:connectedDebugAndroidTest # нужен эмулятор/устройство
```

Требуется JDK 17+, Android SDK (compileSdk 37), Gradle wrapper 9.6.

Схема Room — `version = 2` без миграций (`fallbackToDestructiveMigration`): при смене
версии БД пересоздаётся и метаданные досок теряются (осознанное решение, см. `.ai/AGENTS.md`).

## Документация

- `docs/EXTENDING.md` — как добавлять кисти/инструменты/объекты, соглашения Home.
- `docs/Замеры после модуляризации.md` — baseline и замеры сборки/тестов/покрытия.
