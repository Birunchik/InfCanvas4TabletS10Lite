# Расширение InfCanvas: что менять

Практическая карта точек расширения. Отвечает на вопрос «хочу добавить X — какие классы трогать и что не забыть», с указанием инвариантов, которые легко сломать.

**Модули:** `app` (только MainActivity/AppContainer/AppNavHost), `core/domain` (модели/порты/геометрия), `core/data` (Room + файловое хранилище), `core/canvas` (холст, жесты, рендер), `core/designsystem` (тема), `feature/board`, `feature/home`, `core/testing` (фикстуры), `build-logic` (convention-плагины).
**Стек:** Kotlin 2.4.21 · Compose · Room 2.8.5 · бинарный формат доски (единая версия, без обратной совместимости)

> **Сокращения путей (после модуляризации).** Пути в документе даны от корня:
> `presentation/canvas/**` → `core/canvas/src/main/java/com/infinitecanvas/board/presentation/canvas/**`;
> `presentation/screen/board/**` → `feature/board/src/main/java/com/infinitecanvas/board/presentation/screen/board/**`;
> `presentation/screen/home/**` → `feature/home/...`;
> `presentation/theme/**` → `core/designsystem/...`;
> `../core/domain` → `core/domain/src/main/java/com/infinitecanvas/board/domain`;
> `../core/data` → `core/data/src/main/java/com/infinitecanvas/board/data`.
> Строки: board — `feature/board/src/main/res/values/strings.xml`, home — `feature/home/...`,
> общие (app_name) — `core/designsystem/...`.

---

## 0. Три правила, без которых всё развалится

1. **Слои.** `domain` — модели и правила (без Android), `data` — хранение, `presentation` — Compose и состояние. Новая фича идёт сверху вниз: модель → хранение → состояние → UI. UI не хранит истину: всё, что переживает рекомпозицию, живёт во ViewModel/контроллере.
2. **Формат файла.** В `board_<id>.bin` пишутся числа, а не имена. Формат единый и не версионируется назад: читается только текущая раскладка (`FORMAT_VERSION`), файл с другим номером версии даёт пустую доску. Тип кисти пишется стабильным кодом (`CODE_BALLPOINT = 0`, `CODE_HIGHLIGHTER = 3`), а не `ordinal`: порядок enum'а не важен, но коды менять нельзя.
3. **Один источник для геометрии.** Список штрихов в `BoardStrokeController` и `Quadtree` меняются **вместе и в одном потоке (Main)**. Забыл quadtree — штрих не рисуется или не стирается; забыл список — исчезнет после undo.

---

## 1. Новая кисть

| Шаг | Файл | Что делать |
|---|---|---|
| 1 | `../core/domain` | Добавить тип в enum (порядок не важен) |
| 2 | `../core/data` | Новый стабильный код типа + маппинг в `brushTypeFromCode` (`BoardFileStorage`) |
| 3 | `../core/domain` | `Stroke.create`: визуальная ширина → padding `bounds` |
| 4 | `../core/domain` | `isStrokeHitByCircle`: полуширина для ластика |
| 5 | `presentation/canvas/StrokeGeometryCache.kt` | `buildGeometry` (ветка), `Brush.calculateWidth` (множители) |
| 6 | `presentation/canvas/renderer/CanvasRenderer.kt` | `drawCachedGeometry`: как рисовать (Stroke / Fill / свои слои) |
| 7 | `presentation/screen/board/viewControllers/BoardToolController.kt` | `selectBrushType`: opacity по умолчанию |
| 8 | `presentation/screen/board/huds/BoardTopBar.kt` | Чип в `BrushSelector` |
| 9 | `feature/board/src/main/res/values/strings.xml` | Подпись `brush_*` |
| 10 | `../core/data` | Как кисть выглядит на превью (если отличается) |

**Не забыть:**
- Дорожка `Stroke.create → bounds → кэш геометрии`: кэш валидируется по `bounds`, поэтому новый тип влияет на отступы — добавление типа меняет визуальные границы выделения существующих досок.
- Константы ширины продублированы в `Stroke.kt` и `Quadtree.kt` — при добавлении вынеси их в одно место.
- Скос выделителя — `BrushDefaults.HIGHLIGHTER_CHISEL_ANGLE_DEG = 60°` (горизонтальный штрих шире вертикального), радиус ластика — `CanvasGestures.eraserScreenRadiusPx` (`baseSize × 2`, min 8). Меняешь — обнови `CalculateWidthForBrushTest`/`EraseAtScreenPositionTest`.

**Проверка:** нарисовать → сохранить → перезапустить приложение → открыть доску (проверяет формат) → ластик → лассо → undo → превью на Home.

---

## 2. Новый инструмент (`CanvasTool`)

1. `../core/domain` — добавить значение.
2. `presentation/canvas/CanvasGestureHandler.kt` — `detectCanvasGestures`: **место в приоритетах** (выше рисования, но ниже выделения/фото, если новый инструмент не должен их перебивать) + отдельный `handleXxx` по образцу `handleLassoGesture`.
3. `presentation/canvas/gestures/CanvasGestures.kt` — низкоуровневые хелперы (накопление точек, hit-test).
4. `presentation/screen/board/viewControllers/BoardToolController.kt` — `selectXxx()` (и снятие выделения через `onClearSelectionRequested`).
5. HUD: `huds/BoardTopBar.kt` или `huds/BoardBottomHud.kt` — чип/кнопка.
6. Отрисовка: новый файл в `presentation/canvas/renderer/` + вызов в `InfiniteCanvasView` **в правильном слое** (что под штрихами, что поверх).
7. Буферы состояния кадра — в `renderer/CanvasRenderState.kt` (иначе аллокации в draw).

**Hover-фичи** (без касания: воздушное удаление, превью курсора) — в
`gestures/StylusButtonManager.observeHover()`; состояние курсора (экранная позиция) выставляется
из него, а рисуется в `renderer/OverlayRenderer.kt`. Флаги таких фич — из `AppSettings`.

**Не забыть:** инструмент не должен перехватывать жесты, когда активен другой; жест нельзя начинать с чтения `State` из композиции — только через лямбды-провайдеры (`activeTool()`, `viewportState()`), как в существующих handler'ах.

---

## 3. Новый тип объекта на доске (фигуры, текст, стикеры)

Самое дорогое расширение: объект должен переживать сохранение, попадать в превью, выделяться, стираться и отменяться. Полный маршрут:

1. **Модель** — `../core/domain`: новый data-класс + поле в `BoardDocument`/`BoardModels`.
2. **Формат** — `../core/data`: новые поля в конец (порядок критичен; единая версия, без чтения старых). Для списка объектов — `writeInt(count)` перед циклом, как у `strokes`/`images`.
3. **Репозиторий** — `../core/data` + интерфейс `../core/domain`: `loadBoard`/`saveBoardContent`.
4. **Состояние** — новый `XxxController` в `presentation/screen/board/viewControllers/` по образцу `BoardImageController` (StateFlow + мутации + `onContentChanged()`), зарегистрировать в `BoardViewModel` и проксировать методы.
5. **Отрисовка** — `presentation/canvas/renderer/`: отдельный слой; порядок — в `InfiniteCanvasView` (под штрихами / над штрихами / поверх мира).
6. **Хит-тест и жесты** — `presentation/canvas/gestures/ImageGestureHandler.kt` как образец (углы, тело, приоритет в `detectCanvasGestures`).
7. **Выделение** — взаимоисключение через `onSelectionActivated` (сейчас: штрихи ↔ картинки).
8. **Undo** — единая история в `BoardViewModel` (`BoardSnapshot` = штрихи + картинки + выделение, см. §5); новый тип надо учесть в `applySnapshot`.
9. **Превью** — `../core/data`.
10. **Масштаб** — размер файла: полнохолстовый payload переписывается каждые 1.5 с; для тяжёлых объектов продумай отдельный файл или журнал.

**Не забыть:** абсолютные пути не хранить в модели (только имя файла); при удалении объекта удаление файла-ассета должно идти **после** сохранения ссылки, иначе останется битая ссылка.

---

## 4. Формат хранения

- Формат единый: читается только текущая `FORMAT_VERSION` (`= 2`), обратная совместимость удалена (проект — один пользователь). Файл с другим номером версии читается как пустая доска.
  Порядок: `magic, version, viewport, strokes, images, settings`; у картинки есть `cropRect` (неразрушающая обрезка), у `settings` — палитра (до 10) и размер кисти.
- `BrushType` пишется стабильным кодом (`CODE_BALLPOINT = 0`, `CODE_HIGHLIGHTER = 3`): порядок enum'а не важен, коды менять нельзя.
- Замена файла: `tmp → fsync → ATOMIC_MOVE` (сейчас `delete()` + `renameTo()` без проверки — окно потери).
- Валидация: `strokeCount`/`pointCount`/`imageCount`/`paletteCount` клампируются сверху, иначе `ArrayList(capacity)` от мусора даёт OOM.
- Ошибка чтения не должна превращаться в пустой холст: пустой `payload` → следующий автосейв затрёт доску.
- Тест: round-trip текущей раскладки (записать → прочитать) + проверка, что неверный MAGIC/версия дают пустую доску.
- **Room (метаданные)** — `AppDatabase` `version = 2`, `exportSchema = true`, json-схемы в
  `core/data/schemas/` коммитятся. **Миграций нет**: `fallbackToDestructiveMigration(dropAllTables = true)`
  пересоздаёт БД при росте `version` → доски/папки пользователя теряются (осознанное решение).
  Пин (`BoardDao.setBoardPinned`) не меняет `updated_at`.

**Файлы:** `core/data` — `BoardFileStorage.kt` (формат), `BoardRepositoryImpl.kt` (порядок «файл → БД»), `feature:board` — `BoardViewModel.kt` (кто и когда пишет).

---

## 5. Undo/redo и настройки

**Undo/redo — единая история в `BoardViewModel`.** `undoStack`/`redoStack` хранят
`BoardSnapshot(strokes: PersistentList<Stroke>, images: List<BoardImage>, selectedStrokeIds: Set<Long>)`
(до 40 записей, снапшоты — ссылки, а не копии). Контроллеры перед любой undoable-мутацией зовут
`onBeforeMutation()` → `recordHistory()`; `undo()`/`redo()` восстанавливают всё через `applySnapshot`
(пересборка quadtree, bounds-индекса, выделения). Штрихи, удаление картинки и выделение лассо — undoable;
добавление/перемещение/ресайз/пин/обрезка картинок — нет. Удалённый файл картинки стирается отложенно
(`BoardImageController.removedFileNames` → `cleanupRemovedFiles` при сохранении), чтобы undo мог её вернуть.

Как расширять:
- Новая undoable-мутация — вызвать `onBeforeMutation()` до изменения и учесть её в `BoardSnapshot`/`applySnapshot`.
- Один жест = одна запись: ластик группируется `beginEraseSession`/`endEraseSession`, перетаскивание пишется по завершении.
- Отдельные стеки в контроллерах не заводить.

**Настройки — два разных механизма:**
- `BoardSettings` — **на доску** (палитра до 10 цветов, размер кисти 4..32): хранится в файле доски
  (`BoardDocument.settings`), правит `BoardToolController`, сохраняется автосейвом.
- `AppSettings` — **глобально** (`scribbleEraseEnabled`, `airSelectDeleteEnabled`): SharedPreferences через
  порт `AppSettingsStore` (`AppSettingsStoreImpl` в `:core:data`). UI — диалог настроек на Home
  (`SettingsDialog`); `HomeViewModel`/`BoardViewModel` получают store через конструктор, тесты —
  `FakeAppSettingsStore` из `:core:testing`.

**Файлы:** `BoardViewModel.kt` (история, настройки, кроп), `BoardStrokeController.kt`
(scribble-erase + группировка ластика), `BoardImageController.kt` (удаление/кроп),
`../core/data` `AppSettingsStoreImpl.kt`, `presentation/screen/home/dialog/SettingsDialog.kt`,
кнопки — `huds/BoardTopBar.kt` / `huds/BoardBottomHud.kt`.

---

## 6. Сохранение и жизненный цикл

Точки сейчас:
- `BoardViewModel.persist()` — **единственная точка записи** (снимает снапшоты штрихов/картинок/viewport/settings,
  пишет файл и Room, затем `cleanupRemovedFiles` для удалённых картинок); вызывается под `saveMutex`.
- `scheduleAutoSave()` — debounce 1.5 с, перезапускается на каждое изменение (включая пан; `regenerateThumbnail`
  только для контентных правок).
- `flushSaveAndThumbnail()` — принудительно, из `BoardScreen.handleExit` (кнопка/Back), идёт в `NonCancellable`.
- `onCleared()` — запись идёт в `applicationScope` (`SupervisorJob`), а не в отменяемый `viewModelScope`; гейт —
  `hasUnsavedChanges && !isExiting`.
- `ON_STOP` — нет; сворачивание приложения теряет до 1.5 с.

Как правильно расширять:
- Финальное сохранение — через `persist()` в собственном `application-scope`, не в `viewModelScope`.
- `LifecycleEventObserver` на `ON_STOP` в `BoardScreen` + флаг «уже сохраняем», чтобы не было двух писателей.
- Запись — под `Mutex`; уникальное имя tmp-файла; проверять результат `rename`.

**Файлы:** `BoardViewModel.kt`, `BoardScreen.kt`, `BoardFileStorage.kt`, `BoardRepositoryImpl.kt`.

---

## 7. Home: папки, доски, сортировка, превью

- **Сортировка — в домене**, а не в SQL: `List<BoardSummary>.sortedForDisplay(BoardSortOrder)`
  в `../core/domain` `model/BoardModels.kt`. Пункты меню — по иконке сортировки в TopAppBar.
  `BoardSortOrder` — презентационный enum: переставлять значения безопасно
  (в отличие от `BrushType`, где порядок — часть файла).
- **Пин — приоритет поверх сортировки:** закреплённые доски идут первыми при любом
  `BoardSortOrder`, внутри группы — выбранный порядок. Отдельного пункта «Сначала
  закреплённые» нет намеренно, поэтому не добавляй его обратно.
- **Пин не двигает `updated_at`** (`BoardDao.setBoardPinned`): иначе закрепление
  поднимало бы доску в «недавние» и ломало смысл сортировки по дате.
- **Новый фильтр** — `HomeUiState.FolderFilter` (sealed) + ветка в `HomeViewModel.boardsFlow`.
- **Поиск** — не постоянное поле, а иконка в TopAppBar, открывающая `SearchDialog`.
  Сам фильтр — подстрока без нормализации регистра в `HomeViewModel`.
- **Мультивыбор** — долгое нажатие входит в режим (`HomeUiState.selectionMode`).
  Доски и папки **взаимоисключающие**: выбор одного типа сбрасывает другой.
  В режиме одиночный клик переключает объект; клик мимо (фон грида) снимает всё и
  выходит из режима. Действия над выделенными досками — три кнопки над «Удалить»:
  переместить в папку, закрепить все, удалить.
- **Папка: цвет и меню** — `FolderSidebarItem` собран своим `Row` + `combinedClickable`
  (не `NavigationDrawerItem`): у того собственный `clickable`, который после long-press
  всё равно вызывал `onClick` и схлопывал выделение. Цвет иконки берётся из
  `Folder.colorArgb`; при активном выделении троеточие заменяется галочкой.
- **Превью** — `BoardPreviewCard.kt`: ключ Coil обязан включать `updatedAt`, иначе картинка не обновится.
- **TopAppBar Home** — порядок иконок закреплён требованием: `[сортировка] [поиск] [настройки]`
  (слева направо после заголовка). Иконка настроек открывает `SettingsDialog` (переключатели
  глобальных фич из `AppSettingsStore`). Не переставляй иконки, не спросив владельца.
- **Диалоги** — `feature/home/.../dialog/HomeDialogs.kt` (`CreateFolderDialog` с выбором
  цвета, `SearchDialog`, `TextInputDialog`, `MoveToFolderDialog`, `DeleteConfirmationDialog`) и
  `SettingsDialog.kt` (глобальные переключатели); состояние диалогов держится в `HomeScreen`,
  а не в ViewModel (это осознанно).

---

## 8. Тема, цвета, локализация

- Тема — `core/designsystem/.../presentation/theme/ui/Theme.kt` (`InfCanvasTheme`), палитра — `Color.kt`, тексты — `Type.kt`. Применяется в `MainActivity`.
- Все новые строки — сразу в `res/values/strings.xml` **своего модуля** (board/home/designsystem); захардкоженные подписи в HUD исправлены — не повторяй.
- `app_name` — в `core/designsystem/src/main/res/values/strings.xml` (сейчас «InfCanPRN», виден в лаунчере).

---

## 9. Производительность: правила, которые нельзя нарушать

1. **Никаких аллокаций в draw-фазе:** `Path`, `Rect`, `Offset`, списки, строки, `Stroke`, `Paint`. Переиспользуемые объекты — в `CanvasRenderState`, стили — в кэшах рендерера.
2. **`saveLayer` дорог** — не вызывай его на каждый объект (сейчас так у выделителя: отдельный проход, но слой на штрих).
3. **Кэш геометрии** инвалидируется по `bounds`: меняешь точки — создавай новый `Stroke` (`translated`/`copy`), не мутируй список.
4. **Quadtree** — мутируется там же, где меняется список штрихов, в Main; `query` — только на видимую область (+ запас на драг).
5. **Тяжёлое** (декод, файлы, миниатюры) — вне Main: `Dispatchers.IO`/`Default`.
6. **Новый слой** — с отсечением по `visibleWorldBounds`, иначе zoom-out убьёт кадр.
7. **`collectAsState` в корне холста** = рекомпозиция на каждое событие пана; для новых параметров, меняющихся в жесте, передавай `State`/лямбду и читай в draw.

---

## 10. Чек-лист перед мержем фичи

- [ ] Переживает перезапуск приложения (формат).
- [ ] Работает undo/redo (или осознанно не входит в историю).
- [ ] Не конфликтует с лассо, ластиком, жестами фото, обрезкой и air-hover.
- [ ] Новая глобальная фича — переключатель в `SettingsDialog` (`AppSettingsStore`), а не хардкод.
- [ ] Обновляется превью на Home.
- [ ] Поворот экрана / сворачивание не теряют данные.
- [ ] 2000+ штрихов: нет просадок при рисовании, зуме 0.15×, панорамировании.
- [ ] Новые строки — в ресурсах; новые константы — в одном месте.
- [ ] Тест на сериализацию (round-trip) и на hit-test, если добавлена геометрия.

---

## 11. Карта «фича → файлы»

| Что добавляешь | domain | data | состояние | UI | отрисовка |
|---|---|---|---|---|---|
| Кисть | `Brush.kt`, `Stroke.kt` | `BoardFileStorage` | `BoardToolController` | `BoardTopBar`, strings | `StrokeGeometryCache`, `CanvasRenderer` |
| Инструмент | `CanvasTool.kt` | — | `BoardToolController` | HUD | `CanvasGestureHandler`, `gestures/*`, `renderer/*` |
| Фигуры/текст | новая модель | `BoardFileStorage` | новый `*Controller` + `BoardViewModel` | меню вставки | новый renderer + порядок в `InfiniteCanvasView` |
| Слои / z-order | `zIndex` в моделях | формат | контроллеры | панель слоёв | `InfiniteCanvasView`, `StrokeLayerRenderer` |
| Экспорт PNG/PDF | — | — | `BoardViewModel` | меню | `ThumbnailGenerator` (как основа offscreen-рендера) |
| Синхронизация | `BoardRepository` | новый remote-источник | ViewModel | индикаторы | — |
| Глобальная настройка / фича-флаг | `AppSettings.kt`, `AppSettingsStore` | `AppSettingsStoreImpl` (SharedPreferences) | `HomeViewModel` + `BoardViewModel` | `SettingsDialog`, switch | — |
| Настройка на доску (палитра/кисть) | `BoardSettings.kt` | `BoardFileStorage` (settings) | `BoardToolController` | `ColorPickerSection`, слайдер размера | — |
| Неразрушающая обрезка фото | `CropRect.kt`, `BoardImage.cropRect` | `BoardFileStorage` | `BoardViewModel` (crop state), `BoardImageController` | `BoardBottomHud` (кнопка) | `ImageLayerRenderer` (cropRect → src), `OverlayRenderer`, `ImageGestureHandler` |
| Scribble-erase (перечёркивание) | `StrokeCrossing.kt` | — | `BoardStrokeController` | флаг в `SettingsDialog` | — |
| Воздушное удаление (hover) | — | — | `BoardViewModel` (флаг) | флаг в `SettingsDialog`, `BoardHeaderBar` | `StylusButtonManager.observeHover`, `OverlayRenderer` (курсоры) |
| Пин / сортировка досок | `BoardModels.kt` (`BoardSortOrder`, `sortedForDisplay`) | `BoardDao.setBoardPinned` | `HomeViewModel` | `BoardsTopBar` (меню), `BoardCardFooter` (иконка) | — |
| Мультивыбор и пакетные действия | — | — | `HomeViewModel` (`selectionMode`, `*Selected*`) | `BoardsGridPane` (панель), `BoardPreviewCard`, `FolderSidebarItem` | — |
| Поиск по доскам | — | `BoardDao` (FTS) | `HomeViewModel` | `HomeScreen` + `SearchDialog` | — |
| Локализация | — | — | — | `strings.xml` (+ `values-en`) | — |

---

## 12. Анти-паттерны проекта (не повторять)

| Антипаттерн | Где сейчас | Чем плохо |
|---|---|---|
| `ordinal` в файле (исправлено: стабильные коды) | `BrushType` → `BoardFileStorage` | перестановка типа в enum'е портила бы уже сохранённые доски |
| Пустой payload при ошибке чтения | `readBoardPayload` | автосейв затирает доску |
| `delete()` + `renameTo()` без проверки | файловые хранилища | окно потери файла |
| Сохранение в `onCleared` | было в `BoardViewModel` — исправлено (`applicationScope`) | scope уже отменён, сохранения нет |
| Ссылка на файл удаляется раньше сохранения | было в `BoardImageController.deleteSelectedImage` — исправлено (удаление файла отложено до `cleanupRemovedFiles`) | битая ссылка/невозможный undo |
| Дублирование констант ширины | `Stroke`, `Quadtree`, `StrokeGeometryCache` | рассинхрон границ/ластика |
| Абсолютный путь в модели/БД | `BoardSummary.thumbnailPath` | ломается при переносе/бэкапе |
| Строки в коде | было в `BoardBottomHud`, `BoardTopBar` — исправлено | нет локализации |
| Рекомпозиция корня на каждое событие | `CanvasLayer` → `InfiniteCanvasView` | лишние 1.5–4 мс на кадр |
| `NavigationDrawerItem` + отдельный `detectTapGestures` | было в `FolderSidebarItem` — исправлено | встроенный clickable после long-press вызывает `onClick`: режим выделения схлопывается |
| Фон для снятия выделения без `indication = null` | было в `BoardsGridPane` — исправлено | поверх экрана проходит тёмная ripple-волна |
